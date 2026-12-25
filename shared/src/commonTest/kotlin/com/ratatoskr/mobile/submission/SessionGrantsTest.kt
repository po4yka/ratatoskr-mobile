package com.ratatoskr.mobile.submission

import com.ratatoskr.mobile.capture.CaptureOwner
import com.ratatoskr.mobile.identity.DeviceSessionManager
import com.ratatoskr.mobile.identity.FakePlatformIdentityApi
import com.ratatoskr.mobile.identity.IdentityFailure
import com.ratatoskr.mobile.identity.IdentityResult
import com.ratatoskr.mobile.identity.MemoryCredentialStorage
import com.ratatoskr.mobile.identity.capabilityDocument
import com.ratatoskr.mobile.identity.deviceCredentials
import com.ratatoskr.mobile.identity.sessionCredentials
import com.ratatoskr.mobile.queue.CaptureQueue
import com.ratatoskr.mobile.queue.NOW
import com.ratatoskr.mobile.queue.QueueFailure
import com.ratatoskr.mobile.queue.QueueState
import com.ratatoskr.mobile.queue.captureRequest
import com.ratatoskr.mobile.queue.success
import com.ratatoskr.mobile.queue.testQueue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.time.Duration.Companion.minutes

@OptIn(ExperimentalCoroutinesApi::class)
class SessionGrantsTest {
    private val credentials = deviceCredentials()
    private val owner = CaptureOwner(credentials.origin, credentials.userId)
    private val otherAccount = CaptureOwner(credentials.origin, "another-account")

    @Test
    fun a_new_pairing_sends_what_waited_for_it_with_the_old_key() =
        runTest {
            val queue = testQueue()
            queue.refused(owner, "mine")
            queue.refused(otherAccount, "theirs")
            val api = FakePlatformIdentityApi().apply { pairResult = IdentityResult.Success(credentials) }
            val sessions = sessions(api, MemoryCredentialStorage(), queue)

            assertIs<IdentityResult.Success<Unit>>(sessions.pair(credentials.origin, "code", null))

            val claim = assertNotNull(queue.claimReady(owner, 1.minutes))
            assertEquals("mine", claim.record.idempotencyKey)
            assertEquals(null, claim.record.failure)
            assertEquals(QueueState.AuthRequired, queue.unsent(otherAccount).single().state)
        }

    @Test
    fun a_failed_pairing_changes_nothing() =
        runTest {
            val queue = testQueue()
            queue.refused(owner, "mine")

            sessions(FakePlatformIdentityApi(), MemoryCredentialStorage(credentials), queue)
                .apply { restore() }
                .pair(credentials.origin, "code", null)

            assertEquals(QueueState.AuthRequired, queue.unsent(owner).single().state)
        }

    @Test
    fun a_queue_that_cannot_be_opened_does_not_undo_the_pairing() =
        runTest {
            val api = FakePlatformIdentityApi().apply { pairResult = IdentityResult.Success(credentials) }
            val storage = MemoryCredentialStorage()
            val sessions = DeviceSessionManager(api, storage, onSessionGranted = { _, _ -> error("closed") })

            assertIs<IdentityResult.Success<Unit>>(sessions.pair(credentials.origin, "code", null))
            assertEquals(credentials, storage.credentials)
        }

    @Test
    fun a_renewed_session_tries_again_after_a_while() =
        runTest {
            val queue = testQueue()
            queue.refused(owner, "mine")
            queue.refused(otherAccount, "theirs")
            val api = FakePlatformIdentityApi().apply { refreshResults += IdentityResult.Success(sessionCredentials()) }
            val sessions = sessions(api, MemoryCredentialStorage(credentials), queue).apply { restore() }
            assertEquals(QueueState.AuthRequired, queue.unsent(owner).single().state)

            assertIs<IdentityResult.Success<*>>(sessions.refreshSession())

            val waiting = queue.unsent(owner).single()
            assertEquals(QueueState.Queued, waiting.state)
            assertEquals("mine", waiting.idempotencyKey)
            assertEquals(NOW + 15.minutes, queue.nextWakeAt(owner))
            assertEquals(QueueState.AuthRequired, queue.unsent(otherAccount).single().state)
        }

    @Test
    fun the_run_starts_once_for_a_pairing_and_not_for_a_renewed_session() =
        runTest(UnconfinedTestDispatcher()) {
            val api =
                FakePlatformIdentityApi().apply {
                    pairResult = IdentityResult.Success(credentials.copy(deviceId = "device-new"))
                    refreshResults += IdentityResult.Success(sessionCredentials())
                    capabilityResults += IdentityResult.Success(capabilityDocument(names = arrayOf("library.search")))
                    repeat(2) {
                        capabilityResults += IdentityResult.Success(capabilityDocument(names = arrayOf("content.submit")))
                    }
                }
            val sessions = sessions(api, MemoryCredentialStorage(credentials), testQueue())
            val runs = mutableListOf<String>()
            backgroundScope.launch { sessions.readyToSubmit().collect { runs += it } }

            sessions.restore()
            assertEquals(emptyList(), runs)
            sessions.refreshCapabilities()
            sessions.refreshSession()
            assertEquals(listOf(credentials.deviceId), runs)

            sessions.pair(credentials.origin, "code", null)
            assertEquals(listOf(credentials.deviceId, "device-new"), runs)
        }

    @Test
    fun the_run_starts_again_when_the_server_answers_again() =
        runTest(UnconfinedTestDispatcher()) {
            val offered = IdentityResult.Success(capabilityDocument(names = arrayOf("content.submit")))
            val api =
                FakePlatformIdentityApi().apply {
                    capabilityResults += offered
                    capabilityResults += IdentityResult.Failure(IdentityFailure.Unavailable(retryable = true))
                    capabilityResults += offered
                }
            val sessions = sessions(api, MemoryCredentialStorage(credentials), testQueue())
            var runs = 0
            backgroundScope.launch { sessions.readyToSubmit().collect { runs += 1 } }

            sessions.restore()
            sessions.refreshCapabilities()
            assertEquals(1, runs)
            sessions.refreshCapabilities()
            assertEquals(2, runs)
        }

    @Test
    fun the_run_starts_when_the_server_takes_another_kind() =
        runTest(UnconfinedTestDispatcher()) {
            val api =
                FakePlatformIdentityApi().apply {
                    capabilityResults += IdentityResult.Success(capabilityDocument(names = arrayOf("content.submit")))
                    capabilityResults +=
                        IdentityResult.Success(
                            capabilityDocument(names = arrayOf("content.submit", "content.submit_file")),
                        )
                }
            val sessions = sessions(api, MemoryCredentialStorage(credentials), testQueue())
            var runs = 0
            backgroundScope.launch { sessions.readyToSubmit().collect { runs += 1 } }

            sessions.restore()
            sessions.refreshCapabilities()

            assertEquals(2, runs)
        }

    private fun sessions(
        api: FakePlatformIdentityApi,
        storage: MemoryCredentialStorage,
        queue: CaptureQueue,
    ) = DeviceSessionManager(api, storage, onSessionGranted = queue::resumeWith)

    private suspend fun CaptureQueue.refused(
        owner: CaptureOwner,
        key: String,
    ) {
        val stored = enqueue(captureRequest(owner = owner), key).success()
        val claim = assertNotNull(claimReady(owner, 1.minutes))
        recordFailure(stored.localId, claim.token, QueueFailure.Authentication).success()
    }
}
