package com.ratatoskr.mobile.submission

import kotlin.time.Instant

/** Starts a run at once while the app is in front. The background request stays, in case the run does not finish. */
class ForegroundSubmissionScheduler(
    private val background: SubmissionScheduler,
    private val inFront: () -> Boolean,
    private val startRun: () -> Unit,
) : SubmissionScheduler {
    override fun schedule(nextEligibleAt: Instant?) {
        background.schedule(nextEligibleAt)
        if (nextEligibleAt != null && inFront()) startRun()
    }
}
