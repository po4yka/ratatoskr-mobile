package com.ratatoskr.mobile.submission

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Instant

/**
 * Keeps a run alive while something else asks for one. The native job is unique, so a new request would
 * cancel the run in the middle of an upload. Such a request waits for the end of the run.
 */
class SubmissionRuns(
    private val native: SubmissionScheduler,
) : SubmissionScheduler {
    private val oneRun = Mutex()

    /** What was asked for during the current run, or null when none is active. */
    private val active = MutableStateFlow<Requested?>(null)

    override fun schedule(nextEligibleAt: Instant?) {
        while (true) {
            val current = active.value
            if (current == null) {
                native.schedule(nextEligibleAt)
                return
            }
            if (active.compareAndSet(current, Requested(earliest(current.at, nextEligibleAt)))) return
        }
    }

    /** [block] names the time of the next run, or nothing when nothing waits. */
    suspend fun <T> run(block: suspend (nextAt: (Instant?) -> Unit) -> T): T =
        oneRun.withLock {
            var next: Instant? = null
            active.value = Requested(null)
            try {
                block { next = it }.also { finish(next) }
            } catch (cancelled: CancellationException) {
                // The system starts a stopped job again. After a local erasure nothing may start one.
                active.value = null
                throw cancelled
            } catch (failure: Throwable) {
                finish(next)
                throw failure
            }
        }

    private fun finish(next: Instant?) {
        while (true) {
            val current = active.value
            earliest(next, current?.at)?.let(native::schedule)
            // A request that came in since then is not lost: the loop schedules again with it.
            if (active.compareAndSet(current, null)) return
        }
    }

    private fun earliest(
        first: Instant?,
        second: Instant?,
    ): Instant? = listOfNotNull(first, second).minOrNull()

    /** Compared by identity, so that an equal request still counts as a new one. */
    private class Requested(
        val at: Instant?,
    )
}
