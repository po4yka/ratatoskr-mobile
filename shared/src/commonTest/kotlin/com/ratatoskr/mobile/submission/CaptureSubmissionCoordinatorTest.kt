package com.ratatoskr.mobile.submission

import com.ratatoskr.mobile.identity.Authorization
import com.ratatoskr.mobile.identity.DeviceSessionManager
import com.ratatoskr.mobile.identity.FakePlatformIdentityApi
import com.ratatoskr.mobile.identity.IdentityFailure
import com.ratatoskr.mobile.identity.IdentityResult
import com.ratatoskr.mobile.identity.MemoryCredentialStorage
import com.ratatoskr.mobile.identity.deviceCredentials
import com.ratatoskr.mobile.queue.CaptureKind
import com.ratatoskr.mobile.queue.MutableQueueClock
import com.ratatoskr.mobile.queue.NOW
import com.ratatoskr.mobile.queue.OWNER_A
import com.ratatoskr.mobile.queue.QueueState
import com.ratatoskr.mobile.queue.captureRequest
import com.ratatoskr.mobile.queue.success
import com.ratatoskr.mobile.queue.testQueue
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class CaptureSubmissionCoordinatorTest {
    @Test
    fun accepted_claim_binds_original_operation() =
        runTest {
            val fixture = fixture(listOf(PlatformCaptureResult.Accepted(OPERATION_ID)))
            val stored = fixture.queue.enqueue(captureRequest(owner = OWNER_A), IDEMPOTENCY_KEY).success()

            assertEquals(SubmissionDrainResult.Accepted, fixture.coordinator.drainOne(OWNER_A, setOf(CaptureKind.Link)))
            val accepted = assertNotNull(fixture.queue.inspect(stored.localId))
            assertEquals(QueueState.Accepted, accepted.state)
            assertEquals(OPERATION_ID, accepted.operationId)
        }

    @Test
    fun uncertain_restart_reuses_body_and_key() =
        runTest {
            val clock = MutableQueueClock()
            val fixture =
                fixture(
                    results =
                        listOf(
                            PlatformCaptureResult.Retryable(CaptureTransportFailure.Connectivity),
                            PlatformCaptureResult.Accepted(OPERATION_ID),
                        ),
                    clock = clock,
                )
            fixture.queue.enqueue(captureRequest(owner = OWNER_A), IDEMPOTENCY_KEY).success()

            assertEquals(SubmissionDrainResult.RetryScheduled, fixture.coordinator.drainOne(OWNER_A, setOf(CaptureKind.Link)))
            clock.current += 1.minutes
            assertEquals(SubmissionDrainResult.Accepted, fixture.coordinator.drainOne(OWNER_A, setOf(CaptureKind.Link)))

            assertEquals(listOf(IDEMPOTENCY_KEY, IDEMPOTENCY_KEY), fixture.api.keys)
            assertEquals(listOf(URL, URL), fixture.api.urls)
        }

    @Test
    fun connectivity_persists_retry_time() =
        runTest {
            val fixture = fixture(listOf(PlatformCaptureResult.Retryable(CaptureTransportFailure.Connectivity)))
            val stored = fixture.queue.enqueue(captureRequest(owner = OWNER_A), IDEMPOTENCY_KEY).success()

            assertEquals(SubmissionDrainResult.RetryScheduled, fixture.coordinator.drainOne(OWNER_A, setOf(CaptureKind.Link)))
            val waiting = assertNotNull(fixture.queue.inspect(stored.localId))
            assertEquals(QueueState.RetryWait, waiting.state)
            assertEquals(1, waiting.attemptCount)
        }

    @Test
    fun permanent_failure_stops() =
        runTest {
            val fixture = fixture(listOf(PlatformCaptureResult.Permanent(CaptureTransportFailure.Validation)))
            val stored = fixture.queue.enqueue(captureRequest(owner = OWNER_A), IDEMPOTENCY_KEY).success()

            assertEquals(SubmissionDrainResult.PermanentFailure, fixture.coordinator.drainOne(OWNER_A, setOf(CaptureKind.Link)))
            assertEquals(QueueState.PermanentFailure, fixture.queue.inspect(stored.localId)?.state)
        }

    @Test
    fun revocation_preserves_auth_required_capture() =
        runTest {
            val fixture = fixture(emptyList(), authorized = UnauthorizedExecutor)
            val stored = fixture.queue.enqueue(captureRequest(owner = OWNER_A), IDEMPOTENCY_KEY).success()

            assertEquals(SubmissionDrainResult.AuthRequired, fixture.coordinator.drainOne(OWNER_A, setOf(CaptureKind.Link)))
            val paused = assertNotNull(fixture.queue.inspect(stored.localId))
            assertEquals(QueueState.AuthRequired, paused.state)
            assertEquals(0, paused.attemptCount)
        }

    @Test
    fun temporary_session_failure_keeps_the_claimed_capture_retryable() =
        runTest {
            val identity =
                FakePlatformIdentityApi().apply {
                    refreshResults += IdentityResult.Failure(IdentityFailure.Uncertain)
                    recoveryResults += IdentityResult.Failure(IdentityFailure.Unavailable(retryable = true))
                }
            val sessions = DeviceSessionManager(identity, MemoryCredentialStorage(deviceCredentials()))
            sessions.restore()
            val fixture =
                fixture(
                    results = listOf(PlatformCaptureResult.Unauthorized),
                    authorized = DeviceAuthorizedRequestExecutor(sessions),
                )
            val stored = fixture.queue.enqueue(captureRequest(owner = OWNER_A), IDEMPOTENCY_KEY).success()

            assertEquals(SubmissionDrainResult.RetryScheduled, fixture.coordinator.drainOne(OWNER_A, setOf(CaptureKind.Link)))
            assertEquals(QueueState.RetryWait, fixture.queue.inspect(stored.localId)?.state)
        }

    @Test
    fun links_shared_one_after_the_other_leave_in_one_run() =
        runTest {
            val fixture = fixture(List(5) { PlatformCaptureResult.Accepted("0198f4b0-8f9a-7000-8000-00000000000$it") })
            repeat(5) { fixture.queue.enqueue(captureRequest(owner = OWNER_A)).success() }

            val run = fixture.coordinator.drain(OWNER_A, setOf(CaptureKind.Link))

            assertEquals(SubmissionRun(finishedAny = true, stoppedBy = null), run)
            assertEquals(
                5,
                fixture.api.keys
                    .toSet()
                    .size,
            )
            assertEquals(null, fixture.coordinator.nextWakeAt(OWNER_A, setOf(CaptureKind.Link), run))
        }

    @Test
    fun a_server_that_has_no_room_is_asked_once_and_the_next_run_starts_after_a_pause() =
        runTest {
            val clock = MutableQueueClock()
            val fixture =
                fixture(
                    listOf(
                        PlatformCaptureResult.Retryable(CaptureTransportFailure.StorageFull),
                        PlatformCaptureResult.Accepted("0198f4b0-8f9a-7000-8000-000000000001"),
                    ),
                    clock,
                )
            fixture.queue.enqueue(captureRequest(owner = OWNER_A), "refused").success()
            fixture.queue.enqueue(captureRequest(owner = OWNER_A), "waiting").success()

            val run = fixture.coordinator.drain(OWNER_A, setOf(CaptureKind.Link))

            assertEquals(SubmissionDrainResult.RetryScheduled, run.stoppedBy)
            assertEquals(listOf("refused"), fixture.api.keys)
            val wake = assertNotNull(fixture.coordinator.nextWakeAt(OWNER_A, setOf(CaptureKind.Link), run))
            assertEquals(NOW + 15.seconds, wake)

            clock.current = NOW + 10.seconds
            fixture.coordinator.drain(OWNER_A, setOf(CaptureKind.Link))
            assertEquals(listOf("refused", "waiting"), fixture.api.keys)
        }

    @Test
    fun a_capture_behind_a_final_conflict_is_sent_in_the_same_run() =
        runTest {
            val conflict = """{"code":"platform.request.idempotency_conflict","message":"In use.","retryable":false}"""
            val keys = mutableListOf<String?>()
            val client =
                HttpClient(
                    MockEngine { request ->
                        keys += request.headers["Idempotency-Key"]
                        if (keys.size == 1) {
                            respond(conflict, HttpStatusCode.Conflict)
                        } else {
                            respond("""{"operation_id":"$OPERATION_ID","status":"accepted"}""", HttpStatusCode.Accepted)
                        }
                    },
                )
            val queue = testQueue()
            val api = KtorPlatformCaptureApi(client, now = { NOW })
            val coordinator = CaptureSubmissionCoordinator(queue, api, PassingExecutor, noFiles(queue))
            val refused = queue.enqueue(captureRequest(owner = OWNER_A), "refused").success()
            val behind = queue.enqueue(captureRequest(owner = OWNER_A), "behind").success()

            val run = coordinator.drain(OWNER_A, setOf(CaptureKind.Link))

            assertEquals(listOf<String?>("refused", "behind"), keys)
            assertEquals(SubmissionRun(finishedAny = true, stoppedBy = null), run)
            assertEquals(QueueState.PermanentFailure, queue.inspect(refused.localId)?.state)
            assertEquals(QueueState.Accepted, queue.inspect(behind.localId)?.state)
        }

    private fun fixture(
        results: List<PlatformCaptureResult>,
        clock: MutableQueueClock = MutableQueueClock(),
        authorized: AuthorizedRequestExecutor = PassingExecutor,
    ): Fixture {
        val queue = testQueue(clock = clock)
        val api = RecordingCaptureApi(results.toMutableList())
        return Fixture(queue, api, CaptureSubmissionCoordinator(queue, api, authorized, noFiles(queue)))
    }

    private data class Fixture(
        val queue: com.ratatoskr.mobile.queue.CaptureQueue,
        val api: RecordingCaptureApi,
        val coordinator: CaptureSubmissionCoordinator,
    )

    private class RecordingCaptureApi(
        private val results: MutableList<PlatformCaptureResult>,
    ) : PlatformCaptureApi {
        val keys = mutableListOf<String>()
        val urls = mutableListOf<String>()

        override suspend fun submit(
            authorization: Authorization,
            url: String,
            idempotencyKey: String,
        ): PlatformCaptureResult {
            keys += idempotencyKey
            urls += url
            return results.removeAt(0)
        }
    }

    private object PassingExecutor : AuthorizedRequestExecutor {
        override suspend fun <T> execute(request: suspend (Authorization) -> AuthorizedResult<T>): AuthorizedResult<T> =
            request(Authorization(OWNER_A.origin, "access-token"))
    }

    private object UnauthorizedExecutor : AuthorizedRequestExecutor {
        override suspend fun <T> execute(request: suspend (Authorization) -> AuthorizedResult<T>): AuthorizedResult<T> =
            AuthorizedResult.Unauthorized
    }

    private companion object {
        const val URL = "https://example.test/article"
        const val IDEMPOTENCY_KEY = "persisted-key"
        const val OPERATION_ID = "0198f4b0-8f9a-7000-8000-000000000001"
    }
}
