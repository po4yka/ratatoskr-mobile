package com.ratatoskr.mobile.operation

import com.ratatoskr.mobile.capture.CapturePayload
import com.ratatoskr.mobile.presentation.MobileLocale
import com.ratatoskr.mobile.presentation.MobileStringKey
import com.ratatoskr.mobile.presentation.MobileStrings
import com.ratatoskr.mobile.queue.QueueFailure
import com.ratatoskr.mobile.queue.QueueRecord
import com.ratatoskr.mobile.queue.QueueState
import com.ratatoskr.mobile.storage.TERMINAL_FAILURE_RETENTION
import kotlin.time.Instant

enum class UnsentReason {
    Waiting,
    Sending,
    Retrying,
    ServerStorageFull,
    PairingRequired,
    TooLarge,
    UnsupportedFile,
    LocalFile,
    Refused,
    UnreadableAnswer,
    GaveUp,
}

/** A capture that is only on this device. Platform has no operation for it yet. */
data class UnsentCapture(
    val localId: String,
    val title: String,
    val reason: UnsentReason,
)

/** A capture that failed for good is shown for as long as its file is kept. */
fun List<QueueRecord>.unsentCaptures(now: Instant): List<UnsentCapture> =
    filterNot { record -> record.failedAt?.let { it <= now - TERMINAL_FAILURE_RETENTION } == true }
        .map { UnsentCapture(it.localId, it.title(), it.unsentReason()) }

private fun QueueRecord.title(): String =
    when (val payload = request.payload) {
        is CapturePayload.Url -> payload.value
        is CapturePayload.FileReference -> payload.displayName
        is CapturePayload.TextNote -> payload.text
    }

private fun QueueRecord.unsentReason(): UnsentReason =
    when (state) {
        QueueState.InFlight -> UnsentReason.Sending
        QueueState.AuthRequired -> UnsentReason.PairingRequired
        QueueState.RetryWait ->
            if (failure == QueueFailure.ServerStorageFull) UnsentReason.ServerStorageFull else UnsentReason.Retrying
        QueueState.PermanentFailure ->
            when (failure) {
                QueueFailure.Size -> UnsentReason.TooLarge
                QueueFailure.UnsupportedFile -> UnsentReason.UnsupportedFile
                QueueFailure.LocalFile -> UnsentReason.LocalFile
                QueueFailure.Connectivity,
                QueueFailure.ServerUnavailable,
                QueueFailure.RateLimited,
                QueueFailure.ServerStorageFull,
                -> UnsentReason.GaveUp
                QueueFailure.InvalidResponse -> UnsentReason.UnreadableAnswer
                else -> UnsentReason.Refused
            }
        else -> UnsentReason.Waiting
    }

internal fun UnsentReason.text(locale: MobileLocale): String =
    MobileStrings.value(
        when (this) {
            UnsentReason.Waiting -> MobileStringKey.UnsentWaiting
            UnsentReason.Sending -> MobileStringKey.UnsentSending
            UnsentReason.Retrying -> MobileStringKey.UnsentRetrying
            UnsentReason.ServerStorageFull -> MobileStringKey.UnsentServerStorageFull
            UnsentReason.PairingRequired -> MobileStringKey.UnsentPairingRequired
            UnsentReason.TooLarge -> MobileStringKey.UnsentTooLarge
            UnsentReason.UnsupportedFile -> MobileStringKey.UnsentUnsupportedFile
            UnsentReason.LocalFile -> MobileStringKey.UnsentLocalFile
            UnsentReason.Refused -> MobileStringKey.UnsentRefused
            UnsentReason.UnreadableAnswer -> MobileStringKey.UnsentUnreadableAnswer
            UnsentReason.GaveUp -> MobileStringKey.UnsentGaveUp
        },
        locale,
    )
