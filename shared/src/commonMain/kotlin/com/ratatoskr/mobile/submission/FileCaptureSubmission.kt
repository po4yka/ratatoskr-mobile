package com.ratatoskr.mobile.submission

import com.ratatoskr.mobile.capture.CaptureOwner
import com.ratatoskr.mobile.capture.CapturePayload
import com.ratatoskr.mobile.queue.CaptureQueue
import com.ratatoskr.mobile.queue.QueueClaim
import com.ratatoskr.mobile.queue.QueueResult
import com.ratatoskr.mobile.transfer.FileCaptureTransport
import com.ratatoskr.mobile.transfer.FileCaptureUpload
import com.ratatoskr.mobile.transfer.StagedArtifactSource
import com.ratatoskr.mobile.transfer.TransferFailure
import com.ratatoskr.mobile.transfer.TransferResult
import kotlin.time.Duration

/** Sends the staged file of a claimed capture and deletes the private copy when an operation has it. */
class FileCaptureSubmission(
    private val queue: CaptureQueue,
    private val transport: (CaptureOwner) -> FileCaptureTransport,
    private val artifact: (CapturePayload.FileReference) -> StagedArtifactSource,
    private val deleteArtifact: suspend (String) -> Unit,
) {
    suspend fun submit(
        claim: QueueClaim,
        file: CapturePayload.FileReference,
        lease: Duration,
    ): PlatformCaptureResult {
        val record = claim.record
        val result =
            FileCaptureUpload(transport(record.request.owner)).send(
                captureLocalId = record.localId,
                idempotencyKey = record.idempotencyKey,
                source = artifact(file),
                checkpoint = record.uploadCheckpoint,
                persist = { checkpoint ->
                    when (queue.recordUploadCheckpoint(record.localId, claim.token, checkpoint, lease)) {
                        is QueueResult.Success -> TransferResult.Success(Unit)
                        is QueueResult.Failure -> TransferResult.Failure(TransferFailure.LocalPersistence)
                    }
                },
            )
        return when (result) {
            is TransferResult.Success -> PlatformCaptureResult.Accepted(result.value)
            is TransferResult.Failure -> result.captureResult()
        }
    }

    /** Best effort: the storage cleanup finds a copy that stays. */
    suspend fun release(file: CapturePayload.FileReference) {
        runCatching { deleteArtifact(file.stagedFileId) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
    }

    private fun TransferResult.Failure.captureResult(): PlatformCaptureResult =
        when (reason) {
            TransferFailure.Unauthorized -> PlatformCaptureResult.Unauthorized
            // The next attempt asks the server what it has, and sends the rest or starts again.
            TransferFailure.SessionUnknown,
            TransferFailure.MissingChunk,
            TransferFailure.ServerUnavailable,
            -> PlatformCaptureResult.Retryable(CaptureTransportFailure.ServerUnavailable)
            TransferFailure.StorageFull -> PlatformCaptureResult.Retryable(CaptureTransportFailure.StorageFull)
            TransferFailure.RateLimited -> PlatformCaptureResult.Retryable(CaptureTransportFailure.RateLimited, retryAt)
            TransferFailure.Connectivity,
            TransferFailure.LocalPersistence,
            -> PlatformCaptureResult.Retryable(CaptureTransportFailure.Connectivity)
            TransferFailure.Policy -> PlatformCaptureResult.Permanent(CaptureTransportFailure.Policy)
            TransferFailure.TooLarge -> PlatformCaptureResult.Permanent(CaptureTransportFailure.TooLarge)
            TransferFailure.UnsupportedFile -> PlatformCaptureResult.Permanent(CaptureTransportFailure.UnsupportedFile)
            TransferFailure.DigestMismatch,
            TransferFailure.LocalFile,
            -> PlatformCaptureResult.Permanent(CaptureTransportFailure.LocalFile)
            TransferFailure.InvalidDeclaration,
            TransferFailure.Conflict,
            -> PlatformCaptureResult.Permanent(CaptureTransportFailure.Validation)
            TransferFailure.InvalidResponse -> PlatformCaptureResult.Permanent(CaptureTransportFailure.InvalidResponse)
        }
}
