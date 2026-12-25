package com.ratatoskr.mobile.submission

import com.ratatoskr.mobile.identity.DeviceSessionManager
import com.ratatoskr.mobile.identity.FakePlatformIdentityApi
import com.ratatoskr.mobile.identity.IdentityFailure
import com.ratatoskr.mobile.identity.IdentityResult
import com.ratatoskr.mobile.identity.MemoryCredentialStorage
import com.ratatoskr.mobile.identity.capabilityDocument
import com.ratatoskr.mobile.identity.deviceCredentials
import com.ratatoskr.mobile.queue.CaptureKind
import com.ratatoskr.mobile.share.ShareSubmissionAccess
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class CaptureAvailabilityTest {
    @Test
    fun a_link_and_a_file_each_need_their_own_capability() =
        runTest(UnconfinedTestDispatcher()) {
            listOf(
                "content.submit" to CaptureKind.Link,
                "content.submit_file" to CaptureKind.File,
            ).forEach { (capability, kind) ->
                val other = CaptureKind.entries.single { it != kind }
                val manager = manager(IdentityResult.Success(capabilityDocument(names = arrayOf(capability))))

                assertEquals(setOf(kind), manager.submittableKinds())
                assertEquals(ShareSubmissionAccess.Available, manager.captureAccess(kind, backgroundScope).value)
                assertEquals(
                    ShareSubmissionAccess.CapabilityUnavailable,
                    manager.captureAccess(other, backgroundScope).value,
                )
            }
        }

    @Test
    fun a_server_that_did_not_answer_is_not_called_incapable() =
        runTest(UnconfinedTestDispatcher()) {
            val manager = manager(IdentityResult.Failure(IdentityFailure.Unavailable(retryable = true)))
            val access = manager.captureAccess(CaptureKind.File, backgroundScope)
            runCurrent()

            assertEquals(ShareSubmissionAccess.ServerNotReached, access.value)
            assertEquals(emptySet(), manager.submittableKinds())
        }

    private suspend fun manager(capabilities: IdentityResult<com.ratatoskr.mobile.api.generated.model.CapabilityDocument>) =
        DeviceSessionManager(
            FakePlatformIdentityApi().apply { capabilityResults += capabilities },
            MemoryCredentialStorage(deviceCredentials()),
        ).apply { restore() }
}
