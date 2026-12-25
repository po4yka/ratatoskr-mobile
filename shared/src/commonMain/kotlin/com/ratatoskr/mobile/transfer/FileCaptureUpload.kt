package com.ratatoskr.mobile.transfer

import com.ratatoskr.mobile.transfer.generated.TransferContentDigest
import com.ratatoskr.mobile.transfer.generated.UploadChunkReceipt
import com.ratatoskr.mobile.transfer.generated.UploadSessionOpened
import com.ratatoskr.mobile.transfer.generated.UploadSessionRequest
import com.ratatoskr.mobile.transfer.generated.UploadStatusResponse
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

data class StagedArtifactMetadata(
    val sizeBytes: Long,
    val mediaType: String,
    val sha256Hex: String,
)

/** The private copy of a shared file. Only one chunk of it is in memory at a time. */
interface StagedArtifactSource {
    suspend fun metadata(): TransferResult<StagedArtifactMetadata>

    suspend fun read(
        offset: Long,
        length: Int,
    ): TransferResult<ByteArray>
}

/** The four routes under `/v1/captures/files` (`docs/specs/file-capture.md` of Platform). */
interface FileCaptureTransport {
    suspend fun open(
        request: UploadSessionRequest,
        idempotencyKey: String,
    ): TransferResult<UploadSessionOpened>

    suspend fun status(resumptionToken: String): TransferResult<UploadStatusResponse>

    suspend fun putChunk(
        resumptionToken: String,
        chunkIndex: Int,
        bytes: ByteArray,
    ): TransferResult<UploadChunkReceipt>

    /** The operation of the capture. A repeated call returns the same one. */
    suspend fun finalize(resumptionToken: String): TransferResult<String>
}

/** What the device knows of an upload. The server's own account of the chunks always wins over it. */
@Serializable
data class UploadCheckpoint(
    val captureLocalId: String,
    val captureIdempotencyKey: String,
    val declaration: UploadSessionRequest,
    val resumptionToken: String,
    val receivedChunks: Set<Int> = emptySet(),
)

/**
 * Sends one file and returns the operation of its capture.
 *
 * An attempt that stops leaves a session that the next attempt continues, with the same key. Nothing
 * is captured before the last request, so an upload that never ends leaves nothing behind but chunks,
 * which the server drops after a day.
 */
class FileCaptureUpload(
    private val transport: FileCaptureTransport,
    private val chunkSizeBytes: Int = CHUNK_SIZE_BYTES,
) {
    suspend fun send(
        captureLocalId: String,
        idempotencyKey: String,
        source: StagedArtifactSource,
        checkpoint: UploadCheckpoint?,
        persist: suspend (UploadCheckpoint) -> TransferResult<Unit>,
    ): TransferResult<String> {
        val metadata = source.metadata().orReturn { return it }
        // The same key must carry the same declaration, so a resumed upload keeps the first one.
        val declaration =
            checkpoint?.declaration
                ?: UploadSessionRequest(
                    chunkSizeBytes = chunkSizeBytes,
                    declaredSizeBytes = metadata.sizeBytes,
                    digest = TransferContentDigest(DIGEST_ALGORITHM, metadata.sha256Hex),
                    mediaType = metadata.mediaType,
                )
        if (
            declaration.declaredSizeBytes != metadata.sizeBytes ||
            declaration.mediaType != metadata.mediaType ||
            declaration.digest != TransferContentDigest(DIGEST_ALGORITHM, metadata.sha256Hex)
        ) {
            return TransferResult.Failure(TransferFailure.LocalFile)
        }
        val plan = UploadPlan.create(declaration.declaredSizeBytes, declaration.chunkSizeBytes).orReturn { return it }

        suspend fun open(): TransferResult<UploadCheckpoint> {
            val opened = transport.open(declaration, idempotencyKey).orReturn { return it }
            if (opened.chunkSizeBytes != declaration.chunkSizeBytes) {
                return TransferResult.Failure(TransferFailure.InvalidResponse)
            }
            return TransferResult.Success(
                UploadCheckpoint(captureLocalId, idempotencyKey, declaration, opened.resumptionToken),
            )
        }

        var session = checkpoint ?: open().orReturn { return it }
        var answer = transport.status(session.resumptionToken)
        if (checkpoint != null && answer == TransferResult.Failure(TransferFailure.SessionUnknown)) {
            session = open().orReturn { return it }
            answer = transport.status(session.resumptionToken)
        }
        val status = answer.orReturn { return it }
        if (status.resumptionToken != session.resumptionToken) {
            return TransferResult.Failure(TransferFailure.InvalidResponse)
        }
        // The capture was accepted and its answer was lost. The chunks are gone, and finalize repeats the answer.
        if (status.sessionState == FINALIZED) return transport.finalize(session.resumptionToken)
        val received = status.receivedChunks.toSet()
        if (status.sessionState != OPEN || received.any { it !in 0 until plan.chunkCount }) {
            return TransferResult.Failure(TransferFailure.InvalidResponse)
        }
        session = session.copy(receivedChunks = received)
        keep(session, persist).orReturn { return it }
        for (index in 0 until plan.chunkCount) {
            if (index in received) continue
            val length = checkNotNull(plan.chunkLength(index))
            val bytes = source.read(index.toLong() * plan.chunkSizeBytes, length).orReturn { return it }
            if (bytes.size != length) return TransferResult.Failure(TransferFailure.LocalFile)
            val receipt = transport.putChunk(session.resumptionToken, index, bytes).orReturn { return it }
            if (receipt.resumptionToken != session.resumptionToken || receipt.chunkIndex != index) {
                return TransferResult.Failure(TransferFailure.InvalidResponse)
            }
            session = session.copy(receivedChunks = session.receivedChunks + index)
            keep(session, persist).orReturn { return it }
        }
        return transport.finalize(session.resumptionToken)
    }

    private suspend fun keep(
        checkpoint: UploadCheckpoint,
        persist: suspend (UploadCheckpoint) -> TransferResult<Unit>,
    ): TransferResult<Unit> =
        try {
            persist(checkpoint)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            TransferResult.Failure(TransferFailure.LocalPersistence)
        }

    companion object {
        /** Small enough for a phone's memory and for a lost connection, and at most 50 requests a file. */
        const val CHUNK_SIZE_BYTES: Int = 1_048_576
        private const val DIGEST_ALGORITHM = "sha256"
        private const val OPEN = "open"
        private const val FINALIZED = "finalized"
    }
}

private inline fun <T> TransferResult<T>.orReturn(onFailure: (TransferResult.Failure) -> Nothing): T =
    when (this) {
        is TransferResult.Success -> value
        is TransferResult.Failure -> onFailure(this)
    }
