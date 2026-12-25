package com.ratatoskr.mobile.submission

import com.ratatoskr.mobile.capture.CaptureOwner
import com.ratatoskr.mobile.identity.Authorization
import com.ratatoskr.mobile.identity.DeviceSessionManager
import com.ratatoskr.mobile.identity.FakePlatformIdentityApi
import com.ratatoskr.mobile.identity.IdentityFailure
import com.ratatoskr.mobile.identity.IdentityResult
import com.ratatoskr.mobile.identity.MemoryCredentialStorage
import com.ratatoskr.mobile.identity.capabilityDocument
import com.ratatoskr.mobile.identity.deviceCredentials
import com.ratatoskr.mobile.queue.CaptureKind
import com.ratatoskr.mobile.queue.captureRequest
import com.ratatoskr.mobile.queue.success
import com.ratatoskr.mobile.queue.testQueue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CaptureRunTest {
    private val credentials = deviceCredentials()
    private val owner = CaptureOwner(credentials.origin, credentials.userId)
    private val away = IdentityResult.Failure(IdentityFailure.Unavailable(retryable = true))
    private val api = FakePlatformIdentityApi()
    private val sessions = DeviceSessionManager(api, MemoryCredentialStorage(credentials))
    private val queue = testQueue()

    @Test
    fun an_offline_start_is_made_up_by_one_run_when_the_network_is_back() =
        runTest {
            api.capabilityResults += away
            sessions.restore()
            repeat(3) { queue.enqueue(captureRequest(owner = owner)).success() }
            assertEquals(emptySet(), sessions.submittableKinds())

            api.capabilityResults += IdentityResult.Success(capabilityDocument(names = arrayOf("content.submit")))
            val kinds = checkNotNull(sessions.kindsForRun(queue, owner))
            submission().drain(owner, kinds)

            assertEquals(setOf(CaptureKind.Link), kinds)
            assertEquals(emptyList(), queue.unsent(owner))
        }

    @Test
    fun a_run_asks_a_server_that_is_away_exactly_once() =
        runTest {
            api.capabilityResults += away
            sessions.restore()
            queue.enqueue(captureRequest(owner = owner)).success()
            repeat(2) { run ->
                api.capabilityResults += away
                assertEquals(emptySet(), sessions.kindsForRun(queue, owner))
                assertEquals(run + 2, api.capabilityCount)
            }
        }

    @Test
    fun a_run_without_work_or_with_capabilities_reads_nothing() =
        runTest {
            api.capabilityResults += away
            sessions.restore()
            assertEquals(emptySet(), sessions.kindsForRun(queue, owner))
            assertEquals(1, api.capabilityCount)

            api.capabilityResults += IdentityResult.Success(capabilityDocument(names = arrayOf("content.submit")))
            sessions.refreshCapabilities()
            queue.enqueue(captureRequest(owner = owner)).success()
            assertEquals(setOf(CaptureKind.Link), sessions.kindsForRun(queue, owner))
            assertEquals(2, api.capabilityCount)
        }

    @Test
    fun a_run_ends_when_the_read_proves_the_end_of_the_pairing() =
        runTest {
            api.capabilityResults += away
            sessions.restore()
            val refused = IdentityResult.Failure(IdentityFailure.Unauthorized)
            api.capabilityResults += refused
            api.refreshResults += refused
            api.recoveryResults += refused
            queue.enqueue(captureRequest(owner = owner)).success()

            assertNull(sessions.kindsForRun(queue, owner))
        }

    @Test
    fun a_run_during_a_renewal_of_the_session_does_not_take_it_for_an_end() =
        runTest {
            api.capabilityResults += IdentityResult.Success(capabilityDocument(names = arrayOf("content.submit")))
            sessions.restore()
            api.refreshEntered = CompletableDeferred()
            api.refreshGate = CompletableDeferred()
            val renewal = launch { sessions.refreshSession() }
            checkNotNull(api.refreshEntered).await()

            assertEquals(emptySet(), sessions.kindsForRun(queue, owner))

            renewal.cancelAndJoin()
        }

    private fun submission() =
        CaptureSubmissionCoordinator(
            queue = queue,
            api =
                object : PlatformCaptureApi {
                    private var sent = 0

                    override suspend fun submit(
                        authorization: Authorization,
                        url: String,
                        idempotencyKey: String,
                    ) = PlatformCaptureResult.Accepted("operation-${sent++}")
                },
            authorizedRequests = DeviceAuthorizedRequestExecutor(sessions),
            files = noFiles(queue),
        )
}
