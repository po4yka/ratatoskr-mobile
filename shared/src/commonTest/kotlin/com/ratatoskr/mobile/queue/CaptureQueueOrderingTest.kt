package com.ratatoskr.mobile.queue

import com.ratatoskr.mobile.capture.CapturePayload
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class CaptureQueueOrderingTest {
    @Test
    fun the_oldest_ready_capture_goes_first_and_one_claim_is_open_at_a_time() =
        runTest {
            val clock = MutableQueueClock(NOW + 5.minutes)
            val queue = testQueue(clock = clock)
            val second = queue.enqueue(note("second", NOW + 1.minutes)).success()
            val first = queue.enqueue(note("first", NOW)).success()

            val claim = assertNotNull(queue.claimReady(OWNER_A, 1.minutes))
            assertEquals(first.localId, claim.record.localId)
            assertNull(queue.claimReady(OWNER_A, 1.minutes))
            queue.recordFailure(first.localId, claim.token, QueueFailure.Validation).success()

            assertEquals(second.localId, assertNotNull(queue.claimReady(OWNER_A, 1.minutes)).record.localId)
        }

    @Test
    fun a_capture_whose_operation_runs_does_not_hold_back_the_next_one() =
        runTest {
            val queue = testQueue()
            val first = queue.enqueue(note("first", NOW)).success()
            val second = queue.enqueue(note("second", NOW)).success()
            assertNotNull(queue.claimReady(OWNER_A, 1.minutes))

            queue.recordAccepted(first.localId, OPERATION_ID).success()

            assertEquals(second.localId, assertNotNull(queue.claimReady(OWNER_A, 1.minutes)).record.localId)
        }

    @Test
    fun a_capture_that_waits_holds_back_only_itself() =
        runTest {
            listOf(QueueFailure.ServerStorageFull, QueueFailure.Authentication).forEach { failure ->
                val queue = testQueue()
                val first = queue.enqueue(note("first", NOW)).success()
                val second = queue.enqueue(note("second", NOW)).success()
                val claim = assertNotNull(queue.claimReady(OWNER_A, 1.minutes))
                queue.recordFailure(first.localId, claim.token, failure).success()

                assertEquals(NOW, queue.nextWakeAt(OWNER_A), "$failure")
                val next = assertNotNull(queue.claimReady(OWNER_A, 1.minutes), "$failure")
                assertEquals(second.localId, next.record.localId, "$failure")
            }
        }

    @Test
    fun while_a_claim_is_open_the_next_wake_is_its_end() =
        runTest {
            val queue = testQueue()
            queue.enqueue(note("first", NOW)).success()
            queue.enqueue(note("second", NOW)).success()
            assertNotNull(queue.claimReady(OWNER_A, 1.minutes))

            assertEquals(NOW + 1.minutes, queue.nextWakeAt(OWNER_A))
        }

    @Test
    fun expired_claim_reopens_after_restart() =
        runTest {
            val persistence = MemoryQueuePersistence()
            val clock = MutableQueueClock()
            val firstQueue = testQueue(persistence = persistence, clock = clock)
            val stored = firstQueue.enqueue(captureRequest()).success()
            val abandoned = assertNotNull(firstQueue.claimReady(OWNER_A, 1.minutes))
            firstQueue.close()

            clock.current += 2.minutes
            val reopened =
                testQueue(
                    persistence = persistence,
                    clock = clock,
                    keyGenerator = SequenceQueueKeyGenerator(100),
                )
            val reclaimed = assertNotNull(reopened.claimReady(OWNER_A, 1.minutes))

            assertEquals(stored.localId, reclaimed.record.localId)
            assertEquals(stored.idempotencyKey, reclaimed.record.idempotencyKey)
            assertNotEquals(abandoned.token, reclaimed.token)
        }

    @Test
    fun stale_claim_token_cannot_complete_new_attempt() =
        runTest {
            val clock = MutableQueueClock()
            val queue = testQueue(clock = clock)
            val stored = queue.enqueue(captureRequest()).success()
            val abandoned = assertNotNull(queue.claimReady(OWNER_A, 1.minutes))
            clock.current += 2.minutes
            val reclaimed = assertNotNull(queue.claimReady(OWNER_A, 1.minutes))

            val rejection =
                queue
                    .recordFailure(
                        stored.localId,
                        abandoned.token,
                        QueueFailure.Connectivity,
                    ).failure()

            assertEquals(QueueRejection.StaleClaim, rejection)
            assertEquals(reclaimed.token, queue.inspect(stored.localId)?.claimToken)
        }

    private fun note(
        text: String,
        createdAt: Instant,
    ) = captureRequest(payload = CapturePayload.TextNote(text), createdAt = createdAt)

    private companion object {
        const val OPERATION_ID = "0198f4b0-8f9a-7000-8000-000000000001"
    }
}
