package com.ratatoskr.mobile.queue

import com.ratatoskr.mobile.capture.CaptureOwner
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class CaptureQueueRetryTest {
    @Test
    fun retry_outcome_persists_attempt_and_next_eligible_time() =
        runTest {
            val clock = MutableQueueClock()
            val queue = testQueue(clock = clock)
            val stored = queue.enqueue(captureRequest()).success()
            val claim = assertNotNull(queue.claimReady(OWNER_A, 1.minutes))

            val retry = queue.recordFailure(stored.localId, claim.token, QueueFailure.Connectivity).success()

            assertEquals(1, retry.attemptCount)
            assertEquals(QueueState.RetryWait, retry.state)
            assertEquals(NOW + 15.seconds, retry.nextEligibleAt)
            assertEquals(retry, queue.inspect(stored.localId))
        }

    @Test
    fun server_hint_controls_dequeue_eligibility() =
        runTest {
            val clock = MutableQueueClock()
            val queue = testQueue(clock = clock)
            val stored = queue.enqueue(captureRequest()).success()
            val claim = assertNotNull(queue.claimReady(OWNER_A, 1.minutes))
            queue
                .recordFailure(
                    stored.localId,
                    claim.token,
                    QueueFailure.RateLimited,
                    serverRetryAt = NOW + 5.minutes,
                ).success()

            clock.current = NOW + 4.minutes
            assertNull(queue.claimReady(OWNER_A, 1.minutes))
            clock.current = NOW + 5.minutes
            assertEquals(stored.localId, assertNotNull(queue.claimReady(OWNER_A, 1.minutes)).record.localId)
        }

    @Test
    fun a_server_that_is_away_for_two_days_loses_nothing() =
        runTest {
            val clock = MutableQueueClock()
            val queue = testQueue(clock = clock)
            repeat(3) { queue.enqueue(captureRequest()).success() }

            while (clock.current < NOW + 2.days) {
                queue.failNext(QueueFailure.Connectivity)
                clock.current = maxOf(clock.current, assertNotNull(queue.nextWakeAt(OWNER_A)))
            }

            val waiting = queue.unsent(OWNER_A)
            assertEquals(List(3) { QueueState.RetryWait }, waiting.map { it.state })
            assertTrue(waiting.all { it.attemptCount > 12 && it.nextEligibleAt <= clock.current + 6.hours })
            repeat(3) {
                val claim = assertNotNull(queue.claimReady(OWNER_A, 1.minutes))
                queue.recordAccepted(claim.record.localId, "operation-$it").success()
            }
            assertEquals(emptyList(), queue.unsent(OWNER_A))
        }

    @Test
    fun a_capture_is_given_up_thirty_days_after_it_was_created() =
        runTest {
            val clock = MutableQueueClock(NOW + 30.days - 1.seconds)
            val queue = testQueue(clock = clock)
            queue.enqueue(captureRequest()).success()

            val late = queue.failNext(QueueFailure.ServerUnavailable)
            assertEquals(QueueState.RetryWait, late.state)

            clock.current = late.nextEligibleAt
            val givenUp = queue.failNext(QueueFailure.ServerUnavailable)
            assertEquals(QueueState.PermanentFailure, givenUp.state)
            assertEquals(clock.current, givenUp.failedAt)
            assertNull(queue.claimReady(OWNER_A, 1.minutes))
        }

    @Test
    fun an_accepted_capture_makes_the_waiting_ones_of_its_owner_ready() =
        runTest {
            val clock = MutableQueueClock()
            val queue = testQueue(clock = clock)
            queue.enqueue(captureRequest(), "unreachable").success()
            queue.failNext(QueueFailure.Connectivity)
            queue.enqueue(captureRequest(), "limited").success()
            queue.failNext(QueueFailure.RateLimited, NOW + 5.minutes)
            queue.enqueue(captureRequest(), "full").success()
            queue.failNext(QueueFailure.ServerStorageFull)
            queue.enqueue(captureRequest(owner = OWNER_B), "theirs").success()
            queue.failNext(QueueFailure.Connectivity, owner = OWNER_B)
            queue.enqueue(captureRequest(), "sent").success()

            clock.current = NOW + 1.seconds
            val claim = assertNotNull(queue.claimReady(OWNER_A, 1.minutes))
            assertEquals("sent", claim.record.idempotencyKey)
            queue.recordAccepted(claim.record.localId, "operation").success()

            assertEquals(
                mapOf(
                    "unreachable" to NOW + 1.seconds,
                    "limited" to NOW + 5.minutes,
                    "full" to NOW + 15.seconds,
                ),
                queue.unsent(OWNER_A).associate { it.idempotencyKey to it.nextEligibleAt },
            )
            assertEquals(NOW + 15.seconds, queue.nextWakeAt(OWNER_B))
        }

    @Test
    fun a_capture_that_fails_on_its_own_goes_behind_the_released_ones() =
        runTest {
            val clock = MutableQueueClock()
            val queue = testQueue(clock = clock)
            val keys = listOf("broken", "first", "second", "third")
            keys.forEach { queue.enqueue(captureRequest(), it).success() }
            repeat(4) { queue.failNext(QueueFailure.ServerUnavailable) }
            clock.current = NOW + 1.minutes

            suspend fun acceptNext(operationId: String): String {
                val claim = assertNotNull(queue.claimReady(OWNER_A, 1.minutes))
                queue.recordAccepted(claim.record.localId, operationId).success()
                return claim.record.idempotencyKey
            }

            assertEquals("broken", queue.failNext(QueueFailure.ServerUnavailable).idempotencyKey)
            assertEquals("first", acceptNext("operation-1"))
            assertEquals("second", acceptNext("operation-2"))
            assertEquals("third", acceptNext("operation-3"))
            assertEquals("broken", acceptNext("operation-4"))
        }

    @Test
    fun permanent_failure_is_never_dequeued() =
        runTest {
            val queue = testQueue()
            val stored = queue.enqueue(captureRequest()).success()
            val claim = assertNotNull(queue.claimReady(OWNER_A, 1.minutes))

            val failed = queue.recordFailure(stored.localId, claim.token, QueueFailure.Policy).success()

            assertEquals(QueueState.PermanentFailure, failed.state)
            assertNull(queue.claimReady(OWNER_A, 1.minutes))
        }

    @Test
    fun authentication_failure_does_not_consume_retry_budget() =
        runTest {
            val queue = testQueue()
            val stored = queue.enqueue(captureRequest()).success()
            val claim = assertNotNull(queue.claimReady(OWNER_A, 1.minutes))

            val paused = queue.recordFailure(stored.localId, claim.token, QueueFailure.Authentication).success()

            assertEquals(QueueState.AuthRequired, paused.state)
            assertEquals(0, paused.attemptCount)
        }

    private suspend fun CaptureQueue.failNext(
        failure: QueueFailure,
        serverRetryAt: Instant? = null,
        owner: CaptureOwner = OWNER_A,
    ): QueueRecord {
        val claim = assertNotNull(claimReady(owner, 1.minutes))
        return recordFailure(claim.record.localId, claim.token, failure, serverRetryAt).success()
    }
}
