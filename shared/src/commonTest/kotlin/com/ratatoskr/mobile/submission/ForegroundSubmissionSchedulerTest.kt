package com.ratatoskr.mobile.submission

import com.ratatoskr.mobile.queue.NOW
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class ForegroundSubmissionSchedulerTest {
    private val requested = mutableListOf<Instant?>()
    private val native = SubmissionScheduler { requested += it }

    @Test
    fun a_confirmed_capture_leaves_at_once_while_the_app_is_in_front() {
        var inFront = true
        var runs = 0
        val scheduler = ForegroundSubmissionScheduler(native, { inFront }, { runs += 1 })

        scheduler.schedule(NOW)
        assertEquals(1, runs)
        assertEquals(listOf<Instant?>(NOW), requested)

        inFront = false
        scheduler.schedule(NOW + 1.minutes)
        assertEquals(1, runs)
        assertEquals(listOf<Instant?>(NOW, NOW + 1.minutes), requested)
    }
}
