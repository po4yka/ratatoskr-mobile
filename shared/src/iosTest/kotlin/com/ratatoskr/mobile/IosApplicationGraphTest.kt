package com.ratatoskr.mobile

import com.ratatoskr.mobile.api.generated.model.OperationList
import com.ratatoskr.mobile.api.generated.model.OperationView
import com.ratatoskr.mobile.capture.CaptureOwner
import com.ratatoskr.mobile.capture.CaptureSource
import com.ratatoskr.mobile.identity.Authorization
import com.ratatoskr.mobile.library.LibraryPagedState
import com.ratatoskr.mobile.library.LibraryReaderState
import com.ratatoskr.mobile.library.LibraryUnavailability
import com.ratatoskr.mobile.operation.OperationCancelOutcome
import com.ratatoskr.mobile.operation.OperationRepositoryResult
import com.ratatoskr.mobile.operation.OperationStatusRepository
import com.ratatoskr.mobile.queue.CaptureKind
import com.ratatoskr.mobile.queue.MutableQueueClock
import com.ratatoskr.mobile.queue.QueueClock
import com.ratatoskr.mobile.queue.QueueState
import com.ratatoskr.mobile.queue.captureRequest
import com.ratatoskr.mobile.queue.success
import com.ratatoskr.mobile.queue.testQueue
import com.ratatoskr.mobile.share.ShareIntakeRejection
import com.ratatoskr.mobile.submission.AuthorizedRequestExecutor
import com.ratatoskr.mobile.submission.AuthorizedResult
import com.ratatoskr.mobile.submission.CaptureSubmissionCoordinator
import com.ratatoskr.mobile.submission.CaptureTransportFailure
import com.ratatoskr.mobile.submission.PlatformCaptureApi
import com.ratatoskr.mobile.submission.PlatformCaptureResult
import com.ratatoskr.mobile.submission.noFiles
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class IosApplicationGraphTest {
    @Test
    fun github_graph_shares_device_authorization_and_capabilities_without_provider_credentials() =
        runTest {
            val controller =
                IosApplicationController(
                    queuePath = "${NSTemporaryDirectory()}/ratatoskr-github-${NSUUID.UUID().UUIDString}.sqlite",
                    keychainAccessGroup = "com.ratatoskr.mobile.test.github",
                    scheduleNativeWake = {},
                )

            val graph = assertNotNull(controller.github)
            graph.detailStore.load("https://github.com/owner/repository")
            assertTrue(graph.detailStore.state.value is com.ratatoskr.mobile.github.GithubDetailState.RePairingRequired)
        }

    @Test
    fun library_graph_shares_device_authorization_and_reads_nothing_before_pairing() =
        runTest {
            val controller =
                IosApplicationController(
                    queuePath = "${NSTemporaryDirectory()}/ratatoskr-library-${NSUUID.UUID().UUIDString}.sqlite",
                    keychainAccessGroup = "com.ratatoskr.mobile.test.library",
                    scheduleNativeWake = {},
                )

            val graph = assertNotNull(controller.library)
            graph.readerStore.load("abcdef01-0000-4000-8000-000000000001")
            graph.tags.refresh()

            assertEquals(
                LibraryReaderState.Unavailable(LibraryUnavailability.RePairingRequired),
                graph.readerStore.state.value,
            )
            assertEquals(
                LibraryPagedState.Unavailable(LibraryUnavailability.RePairingRequired),
                graph.tags.state.value,
            )
            controller.close()
        }

    @Test
    fun an_unreadable_handoff_is_shown_until_the_person_closes_it() =
        runTest {
            val controller =
                IosApplicationController(
                    queuePath = "${NSTemporaryDirectory()}/ratatoskr-handoff-${NSUUID.UUID().UUIDString}.sqlite",
                    keychainAccessGroup = "com.ratatoskr.mobile.test.handoff",
                    scheduleNativeWake = {},
                )

            controller.reportUnreadableHandoff()
            assertEquals(ShareIntakeRejection.UnreadableHandoff, controller.shareRejection.value)

            controller.dismissShareRejection()
            assertEquals(null, controller.shareRejection.value)
            controller.close()
        }

    @Test
    fun foreground_reconcile_drains_eligible_handoff() =
        runTest {
            val fixture = fixture(listOf(PlatformCaptureResult.Accepted(OPERATION_ID)))
            val stored = fixture.queue.enqueue(request(), IDEMPOTENCY_KEY).success()

            val result = fixture.coordinator.reconcile()

            assertEquals(IosDrainOutcome.MoreWork, result.outcome)
            assertEquals(QueueState.Accepted, fixture.queue.inspect(stored.localId)?.state)
            assertEquals(OPERATION_ID, fixture.queue.inspect(stored.localId)?.operationId)
            assertEquals(listOf(IDEMPOTENCY_KEY), fixture.api.observedKeys)
            assertEquals(NOW + 15.minutes, result.nextWakeAt)
        }

    @Test
    fun offline_result_preserves_next_queue_time() =
        runTest {
            val retryAt = NOW + 5.minutes
            val fixture =
                fixture(
                    listOf(
                        PlatformCaptureResult.Retryable(
                            CaptureTransportFailure.Connectivity,
                            retryAt,
                        ),
                    ),
                )
            val stored = fixture.queue.enqueue(request(), IDEMPOTENCY_KEY).success()

            val result = fixture.coordinator.reconcile()

            assertEquals(QueueState.RetryWait, fixture.queue.inspect(stored.localId)?.state)
            assertEquals(retryAt, result.nextWakeAt)
            assertEquals(retryAt, fixture.queue.inspect(stored.localId)?.nextEligibleAt)
        }

    @Test
    fun a_run_without_capabilities_asks_for_another_one_and_not_at_once() =
        runTest {
            val queue = testQueue(clock = MutableQueueClock(NOW))
            val submission =
                CaptureSubmissionCoordinator(queue, RecordingCaptureApi(emptyList()), SuccessExecutor, noFiles(queue))
            val coordinator = graph(queue, submission, kinds = emptySet())
            assertEquals(null, coordinator.reconcile().nextWakeAt)

            queue.enqueue(request(), IDEMPOTENCY_KEY).success()

            assertEquals(NOW + 15.minutes, coordinator.reconcile().nextWakeAt)
        }

    @Test
    fun a_run_during_a_renewal_of_the_session_asks_for_another_one() =
        runTest {
            val queue = testQueue(clock = MutableQueueClock(NOW))
            val submission =
                CaptureSubmissionCoordinator(queue, RecordingCaptureApi(emptyList()), SuccessExecutor, noFiles(queue))

            assertEquals(null, graph(queue, submission, owner = null).reconcile().nextWakeAt)
            assertEquals(
                NOW + 15.minutes,
                graph(queue, submission, owner = null, isUnsettled = true).reconcile().nextWakeAt,
            )
        }

    @Test
    fun uncertain_restart_reuses_request_and_key() =
        runTest {
            val clock = MutableQueueClock(NOW)
            val fixture =
                fixture(
                    responses =
                        listOf(
                            PlatformCaptureResult.Retryable(CaptureTransportFailure.ServerUnavailable),
                            PlatformCaptureResult.Accepted(OPERATION_ID),
                        ),
                    clock = clock,
                )
            val stored = fixture.queue.enqueue(request(), IDEMPOTENCY_KEY).success()
            val first = fixture.coordinator.reconcile()
            clock.current = assertNotNull(first.nextWakeAt)

            fixture.coordinator.reconcile()

            assertEquals(listOf(IDEMPOTENCY_KEY, IDEMPOTENCY_KEY), fixture.api.observedKeys)
            assertEquals(listOf(URL, URL), fixture.api.observedUrls)
            assertEquals(QueueState.Accepted, fixture.queue.inspect(stored.localId)?.state)
        }

    @Test
    fun revocation_stops_authorization_retry() =
        runTest {
            val queue = testQueue(clock = MutableQueueClock(NOW))
            queue.enqueue(request(), IDEMPOTENCY_KEY).success()
            val api = RecordingCaptureApi(listOf(PlatformCaptureResult.Accepted(OPERATION_ID)))
            val coordinator =
                graph(
                    queue,
                    CaptureSubmissionCoordinator(queue, api, UnauthorizedExecutor, noFiles(queue)),
                )

            val result = coordinator.reconcile()

            assertEquals(IosDrainOutcome.AuthRequired, result.outcome)
            assertTrue(api.observedKeys.isEmpty())
        }

    @Test
    fun background_expiration_leaves_claim_recoverable() =
        runTest {
            val clock = MutableQueueClock(NOW)
            val queue = testQueue(clock = clock)
            val stored = queue.enqueue(request(), IDEMPOTENCY_KEY).success()
            val api = SuspendingCaptureApi()
            val coordinator =
                graph(
                    queue,
                    CaptureSubmissionCoordinator(queue, api, SuccessExecutor, noFiles(queue)),
                )
            val job = launch { coordinator.reconcile() }
            val started = withTimeoutOrNull(1_000) { api.started.await() } != null
            if (!started) job.cancelAndJoin()
            assertTrue(started, "reconcile must claim and begin the Platform request")

            job.cancelAndJoin()
            clock.current = NOW + 3.minutes

            val recovered = queue.claimReady(OWNER, 2.minutes)
            assertEquals(stored.localId, recovered?.record?.localId)
            assertEquals(IDEMPOTENCY_KEY, recovered?.record?.idempotencyKey)
        }

    private fun fixture(
        responses: List<PlatformCaptureResult>,
        clock: MutableQueueClock = MutableQueueClock(NOW),
    ): Fixture {
        val queue = testQueue(clock = clock)
        val api = RecordingCaptureApi(responses)
        val submission = CaptureSubmissionCoordinator(queue, api, SuccessExecutor, noFiles(queue))
        return Fixture(queue, api, graph(queue, submission))
    }

    private fun graph(
        queue: com.ratatoskr.mobile.queue.CaptureQueue,
        submission: CaptureSubmissionCoordinator,
        kinds: Set<CaptureKind> = setOf(CaptureKind.Link),
        owner: CaptureOwner? = OWNER,
        isUnsettled: Boolean = false,
    ) = IosQueueDrainCoordinator(
        queue = queue,
        submission = submission,
        owner = { owner },
        isUnsettled = { isUnsettled },
        kinds = { kinds },
        operationRepository = EmptyOperationRepository,
        clock = QueueClock { NOW },
    )

    private fun request() =
        captureRequest(
            owner = OWNER,
            source = CaptureSource.IosShareExtension,
            createdAt = NOW,
        )

    private data class Fixture(
        val queue: com.ratatoskr.mobile.queue.CaptureQueue,
        val api: RecordingCaptureApi,
        val coordinator: IosQueueDrainCoordinator,
    )

    private class RecordingCaptureApi(
        responses: List<PlatformCaptureResult>,
    ) : PlatformCaptureApi {
        private val remaining = responses.toMutableList()
        val observedKeys = mutableListOf<String>()
        val observedUrls = mutableListOf<String>()

        override suspend fun submit(
            authorization: Authorization,
            url: String,
            idempotencyKey: String,
        ): PlatformCaptureResult {
            observedKeys += idempotencyKey
            observedUrls += url
            return remaining.removeFirst()
        }
    }

    private class SuspendingCaptureApi : PlatformCaptureApi {
        val started = CompletableDeferred<Unit>()

        override suspend fun submit(
            authorization: Authorization,
            url: String,
            idempotencyKey: String,
        ): PlatformCaptureResult {
            started.complete(Unit)
            awaitCancellation()
        }
    }

    private object SuccessExecutor : AuthorizedRequestExecutor {
        override suspend fun <T> execute(request: suspend (Authorization) -> AuthorizedResult<T>): AuthorizedResult<T> =
            request(Authorization("https://platform.example", "access"))
    }

    private object UnauthorizedExecutor : AuthorizedRequestExecutor {
        override suspend fun <T> execute(request: suspend (Authorization) -> AuthorizedResult<T>): AuthorizedResult<T> =
            AuthorizedResult.Unauthorized
    }

    private object EmptyOperationRepository : OperationStatusRepository {
        override suspend fun list(cursor: String?): OperationRepositoryResult<OperationList> =
            OperationRepositoryResult.Success(OperationList(emptyList(), null))

        override suspend fun read(operationId: String): OperationRepositoryResult<OperationView> =
            OperationRepositoryResult.NotFoundOrNotOwned

        override suspend fun cancel(operationId: String): OperationRepositoryResult<OperationCancelOutcome> =
            OperationRepositoryResult.NotFoundOrNotOwned
    }

    private companion object {
        val NOW = Instant.parse("2026-08-29T10:00:00Z")
        val OWNER = CaptureOwner("https://platform.example", "user-1")
        const val URL = "https://example.test/article"
        const val IDEMPOTENCY_KEY = "ios-share-handoff"
        const val OPERATION_ID = "1518c249-a3d3-4a9b-954a-5a110a3f9dcb"
    }
}
