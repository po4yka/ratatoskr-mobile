package com.ratatoskr.mobile.operation

import com.ratatoskr.mobile.capture.CapturePayload
import com.ratatoskr.mobile.queue.MutableQueueClock
import com.ratatoskr.mobile.queue.NOW
import com.ratatoskr.mobile.queue.OWNER_A
import com.ratatoskr.mobile.queue.OWNER_B
import com.ratatoskr.mobile.queue.QueueFailure
import com.ratatoskr.mobile.queue.captureRequest
import com.ratatoskr.mobile.queue.success
import com.ratatoskr.mobile.queue.testQueue
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes

class UnsentCapturesTest {
    private val clock = MutableQueueClock()
    private val queue = testQueue(clock = clock)

    @Test
    fun only_captures_of_this_account_without_an_operation_are_listed() =
        runTest {
            val sent = queue.enqueue(captureRequest()).success()
            queue.recordAccepted(sent.localId, "0198f4b0-8f9a-7000-8000-000000000001")
            queue.enqueue(captureRequest(owner = OWNER_B))
            val waiting = queue.enqueue(captureRequest(payload = PDF)).success()

            assertEquals(
                listOf(UnsentCapture(waiting.localId, "paper.pdf", UnsentReason.Waiting)),
                queue.unsent(OWNER_A).unsentCaptures(clock.current),
            )
        }

    @Test
    fun each_failure_has_its_own_reason() =
        runTest {
            mapOf(
                QueueFailure.Connectivity to UnsentReason.Retrying,
                QueueFailure.ServerStorageFull to UnsentReason.ServerStorageFull,
                QueueFailure.Authentication to UnsentReason.PairingRequired,
                QueueFailure.Size to UnsentReason.TooLarge,
                QueueFailure.UnsupportedFile to UnsentReason.UnsupportedFile,
                QueueFailure.LocalFile to UnsentReason.LocalFile,
                QueueFailure.Validation to UnsentReason.Refused,
            ).forEach { (failure, reason) ->
                val single = testQueue()
                single.enqueue(captureRequest(payload = PDF))
                val claim = checkNotNull(single.claimReady(OWNER_A, 1.minutes))
                assertEquals(UnsentReason.Sending, single.reason())

                single.recordFailure(claim.record.localId, claim.token, failure)

                assertEquals(reason, single.reason(), failure.name)
            }
        }

    @Test
    fun a_final_failure_is_shown_as_long_as_its_file_is_kept() =
        runTest {
            queue.enqueue(captureRequest(payload = PDF))
            val claim = checkNotNull(queue.claimReady(OWNER_A, 1.minutes))
            queue.recordFailure(claim.record.localId, claim.token, QueueFailure.Size)

            assertEquals(1, queue.unsent(OWNER_A).unsentCaptures(NOW + 6.days).size)
            assertEquals(0, queue.unsent(OWNER_A).unsentCaptures(NOW + 7.days).size)
        }

    private suspend fun com.ratatoskr.mobile.queue.CaptureQueue.reason() = unsent(OWNER_A).unsentCaptures(NOW).single().reason

    private companion object {
        val PDF = CapturePayload.FileReference("artifact-1", "paper.pdf", "application/pdf", 3)
    }
}
