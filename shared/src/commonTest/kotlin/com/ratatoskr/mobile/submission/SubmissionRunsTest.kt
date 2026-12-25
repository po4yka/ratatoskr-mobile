package com.ratatoskr.mobile.submission

import com.ratatoskr.mobile.queue.NOW
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class SubmissionRunsTest {
    private val requested = mutableListOf<Instant?>()
    private val native = SubmissionScheduler { requested += it }

    @Test
    fun a_request_during_a_run_waits_for_its_end() =
        runTest {
            val runs = SubmissionRuns(native)
            val finish = CompletableDeferred<Unit>()
            launch {
                runs.run { nextAt ->
                    nextAt(NOW + 15.minutes)
                    finish.await()
                }
            }
            runCurrent()

            runs.schedule(NOW)
            assertEquals(emptyList(), requested)

            finish.complete(Unit)
            runCurrent()
            assertEquals(listOf<Instant?>(NOW), requested)
            runs.schedule(NOW + 1.minutes)
            assertEquals(listOf<Instant?>(NOW, NOW + 1.minutes), requested)
        }

    @Test
    fun a_run_that_leaves_nothing_behind_asks_for_no_other_one() =
        runTest {
            SubmissionRuns(native).run { nextAt -> nextAt(null) }

            assertEquals(emptyList(), requested)
        }

    @Test
    fun a_cancelled_run_asks_for_nothing() =
        runTest {
            val runs = SubmissionRuns(native)
            val run =
                launch {
                    runs.run { nextAt ->
                        nextAt(NOW + 15.minutes)
                        awaitCancellation()
                    }
                }
            runCurrent()
            runs.schedule(NOW)

            run.cancelAndJoin()

            assertEquals(emptyList(), requested)
            runs.schedule(NOW + 1.minutes)
            assertEquals(listOf<Instant?>(NOW + 1.minutes), requested)
        }

    @Test
    fun a_request_survives_a_run_that_fails() =
        runTest {
            val runs = SubmissionRuns(native)

            assertFailsWith<IllegalStateException> {
                runs.run {
                    runs.schedule(NOW)
                    error("synthetic")
                }
            }

            assertEquals(listOf<Instant?>(NOW), requested)
        }
}
