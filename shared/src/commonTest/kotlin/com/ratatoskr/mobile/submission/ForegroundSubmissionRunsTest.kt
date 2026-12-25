package com.ratatoskr.mobile.submission

import com.ratatoskr.mobile.queue.NOW
import com.ratatoskr.mobile.queue.QueueClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class ForegroundSubmissionRunsTest {
    /** When each run began, from the start of the test. */
    private val runs = mutableListOf<Instant>()
    private val background = mutableListOf<Instant?>()

    @Test
    fun a_confirmed_capture_leaves_at_once_while_the_app_is_in_front() =
        runTest {
            val queue = queue { null }
            queue.setInFront(true)
            runCurrent()

            queue.schedule(NOW)
            runCurrent()

            assertEquals(listOf(NOW, NOW), runs)
            assertEquals(listOf(null, NOW, null), background)
        }

    @Test
    fun the_app_in_front_tries_again_when_the_time_comes_and_not_before() =
        runTest {
            val queue = queue { if (runs.size < 3) now() + 5.minutes else null }
            queue.setInFront(true)

            advanceTimeBy(1.hours)
            runCurrent()

            assertEquals(listOf(NOW, NOW + 5.minutes, NOW + 10.minutes), runs)
            assertEquals(listOf(NOW + 5.minutes, NOW + 10.minutes, null), background)
        }

    @Test
    fun nothing_runs_by_time_after_the_app_left_the_screen() =
        runTest {
            val queue = queue { now() + 5.minutes }
            queue.setInFront(true)
            runCurrent()

            queue.setInFront(false)
            queue.schedule(NOW + 1.minutes)
            advanceTimeBy(1.hours)
            runCurrent()

            assertEquals(listOf(NOW), runs)
            // iOS has the request, so the time itself is not lost.
            assertEquals(listOf<Instant?>(NOW + 5.minutes, NOW + 1.minutes), background)

            queue.setInFront(true)
            runCurrent()
            assertEquals(listOf(NOW, NOW + 1.hours), runs)
        }

    @Test
    fun a_capture_during_a_run_starts_the_next_run_after_it() =
        runTest {
            val answer = CompletableDeferred<Unit>()
            var open = 0
            var most = 0
            val queue =
                queue {
                    open += 1
                    most = maxOf(most, open)
                    if (runs.size == 1) answer.await()
                    open -= 1
                    null
                }
            queue.setInFront(true)
            runCurrent()

            queue.schedule(NOW)
            queue.setInFront(true)
            runCurrent()
            assertEquals(1, runs.size)
            answer.complete(Unit)
            runCurrent()

            assertEquals(1, most)
            assertEquals(2, runs.size)
            assertEquals(null, background.last())
        }

    @Test
    fun a_later_capture_does_not_move_an_earlier_time() =
        runTest {
            val queue = queue { if (runs.size == 1) NOW + 5.minutes else null }
            queue.setInFront(true)
            runCurrent()

            queue.schedule(NOW + 30.minutes)
            advanceTimeBy(6.minutes)

            assertEquals(listOf(NOW, NOW + 5.minutes), runs)
        }

    @Test
    fun a_failed_run_is_not_repeated_and_loses_no_request() =
        runTest {
            val answer = CompletableDeferred<Unit>()
            val queue =
                queue {
                    if (runs.size > 1) return@queue null
                    answer.await()
                    error("the queue is closed")
                }
            queue.setInFront(true)
            runCurrent()
            queue.schedule(NOW + 1.minutes)
            answer.complete(Unit)
            advanceTimeBy(1.hours)
            runCurrent()

            assertEquals(listOf(NOW, NOW + 1.minutes), runs)
        }

    @Test
    fun a_failed_run_leaves_the_request_of_the_background() =
        runTest {
            val queue = queue { error("the queue is closed") }
            queue.setInFront(true)
            advanceTimeBy(1.hours)

            assertEquals(1, runs.size)
            assertEquals(emptyList(), background)
        }

    @Test
    fun a_run_that_ios_ends_early_leaves_the_queue_free() =
        runTest {
            val queue = queue { if (runs.size == 1) CompletableDeferred<Instant?>().await() else null }
            val ended = launch { queue.run() }
            runCurrent()
            ended.cancelAndJoin()

            queue.run()

            assertEquals(2, runs.size)
        }

    private fun TestScope.now() = NOW + currentTime.milliseconds

    private fun TestScope.queue(drain: suspend () -> Instant?) =
        ForegroundSubmissionRuns(
            background = { background += it },
            clock = QueueClock { now() },
            scope = backgroundScope,
            drain = {
                runs += now()
                drain()
            },
        )
}
