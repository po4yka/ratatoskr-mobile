package com.ratatoskr.mobile.submission

import com.ratatoskr.mobile.queue.QueueClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Instant

/**
 * Runs the queue one run at a time. While the app is in front, one timer starts the next run when the queue needs it.
 * [background] gets every time too, because the app can leave the screen before it. [drain] says when it needs a run
 * again.
 */
class ForegroundSubmissionRuns(
    private val background: SubmissionScheduler,
    private val clock: QueueClock,
    private val scope: CoroutineScope,
    private val drain: suspend () -> Instant?,
) : SubmissionScheduler {
    private val oneRun = Mutex()
    private val state = MutableStateFlow(State())

    init {
        scope.launch {
            // Every change of the state ends the timer that waits, so there is one at most.
            state.collectLatest { (inFront, isRunning, wake) ->
                if (!inFront || isRunning || wake == null) return@collectLatest
                delay(wake - clock.now())
                start()
            }
        }
    }

    override fun schedule(nextEligibleAt: Instant?) {
        if (nextEligibleAt == null) return
        state.update { it.copy(wake = earliest(it.wake, nextEligibleAt)) }
        tellBackground()
    }

    /** Coming to the front starts a run, whatever the time, unless one is under way. */
    fun setInFront(inFront: Boolean) {
        state.update { it.copy(inFront = inFront, wake = if (inFront && !it.isRunning) clock.now() else it.wake) }
    }

    /** Waits for a run that is under way. Returns the time of the next one. */
    suspend fun run(): Instant? =
        oneRun.withLock {
            // This run covers the time so far. What is asked for from here on is for the next one.
            state.update { it.copy(isRunning = true, wake = null) }
            var next: Instant? = null
            var isDone = false
            try {
                next = drain()
                isDone = true
            } finally {
                state.update { it.copy(isRunning = false, wake = earliest(it.wake, next), finished = it.finished + 1) }
                // After a failure the request of the background stays, because nobody knows what waits.
                if (isDone || state.value.wake != null) tellBackground()
            }
            state.value.wake
        }

    private fun start() {
        scope.launch {
            try {
                run()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The queue keeps what a failed run left. The next activation of the app tries again.
            }
        }
    }

    private fun tellBackground() {
        do {
            val told = state.value
            if (told.isRunning && told.wake == null) return
            background.schedule(told.wake)
        } while (state.value.wake != told.wake)
    }

    private fun earliest(
        first: Instant?,
        second: Instant?,
    ): Instant? = listOfNotNull(first, second).minOrNull()

    private data class State(
        val inFront: Boolean = false,
        val isRunning: Boolean = false,
        val wake: Instant? = null,
        /** Makes the end of a run a change, also when the same time comes out of it. */
        val finished: Int = 0,
    )
}
