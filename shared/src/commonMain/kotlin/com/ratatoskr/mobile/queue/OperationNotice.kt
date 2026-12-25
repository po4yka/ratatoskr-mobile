package com.ratatoskr.mobile.queue

/** What a read of an operation gives a notification to say. */
enum class OperationNotice {
    None,
    Progress,
    Terminal,
}

/** [before] is what the queue knew until this read. */
fun OperationProjection.noticeAfter(before: OperationProjection?): OperationNotice =
    when {
        terminatedAt != null -> if (before?.terminatedAt == null) OperationNotice.Terminal else OperationNotice.None
        stage == before?.stage && progressPercent == before?.progressPercent -> OperationNotice.None
        else -> OperationNotice.Progress
    }

/** The stage and the percentage for a notification, or null when there is neither. */
fun OperationProjection.progressText(): String? =
    listOfNotNull(
        // A lock screen can show it, so nothing passes that is not a name of the contract.
        stage?.takeIf(STAGE::matches)?.replace('_', ' '),
        progressPercent?.let { "$it%" },
    ).joinToString(" · ").ifEmpty { null }

private val STAGE = Regex("^[a-z][a-z0-9_]{0,63}$")
