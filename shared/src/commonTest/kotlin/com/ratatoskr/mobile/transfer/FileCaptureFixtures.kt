package com.ratatoskr.mobile.transfer

import com.ratatoskr.mobile.transfer.generated.UploadChunkReceipt
import com.ratatoskr.mobile.transfer.generated.UploadSessionOpened
import com.ratatoskr.mobile.transfer.generated.UploadSessionRequest
import com.ratatoskr.mobile.transfer.generated.UploadStatusResponse
import kotlin.time.Instant

internal const val FILE_OPERATION_ID = "0198f4b0-8f9a-7000-8000-000000000001"

/** Three chunks at the default size: two whole ones and one byte. */
internal const val FILE_SIZE = 2L * FileCaptureUpload.CHUNK_SIZE_BYTES + 1

internal class MemoryArtifactSource(
    private val size: Long = FILE_SIZE,
    var digest: String = "1".repeat(64),
) : StagedArtifactSource {
    val reads = mutableListOf<Int>()

    override suspend fun metadata() = TransferResult.Success(StagedArtifactMetadata(size, "application/pdf", digest))

    override suspend fun read(
        offset: Long,
        length: Int,
    ): TransferResult<ByteArray> {
        reads += length
        return TransferResult.Success(ByteArray(length) { 1 })
    }
}

/** Behaves as the server does: one live session for a key, and one operation for a finished file. */
internal class FakeFileServer : FileCaptureTransport {
    val opened = mutableListOf<Pair<UploadSessionRequest, String>>()
    val sentChunks = mutableListOf<Int>()
    var finalizeCalls = 0
    var stored = mutableSetOf<Int>()
    var finalized = false
    var failOpen: TransferFailure? = null
    var failChunk: Pair<Int, TransferFailure>? = null
    var failFinalize: TransferFailure? = null
    var loseFinalizeAnswer = false
    var beforeChunk: suspend (Int) -> Unit = {}
    private var token: String? = null
    private var tokens = 0

    fun dropSession() {
        token = null
        stored.clear()
    }

    override suspend fun open(
        request: UploadSessionRequest,
        idempotencyKey: String,
    ): TransferResult<UploadSessionOpened> {
        failOpen?.let { return TransferResult.Failure(it) }
        opened += request to idempotencyKey
        val live = token ?: "rst_" + "0".repeat(24) + (++tokens).also { token = "rst_" + "0".repeat(24) + it }
        return TransferResult.Success(
            UploadSessionOpened(request.chunkSizeBytes, Instant.parse("2026-09-01T00:00:00Z"), live),
        )
    }

    override suspend fun status(resumptionToken: String): TransferResult<UploadStatusResponse> {
        if (resumptionToken != token) return TransferResult.Failure(TransferFailure.SessionUnknown)
        return TransferResult.Success(
            UploadStatusResponse(
                missingChunksCount = 3 - stored.size,
                receivedChunks = stored.sorted(),
                receivedChunksCount = stored.size,
                resumptionToken = resumptionToken,
                sessionState = if (finalized) "finalized" else "open",
            ),
        )
    }

    override suspend fun putChunk(
        resumptionToken: String,
        chunkIndex: Int,
        bytes: ByteArray,
    ): TransferResult<UploadChunkReceipt> {
        beforeChunk(chunkIndex)
        failChunk?.let { (index, failure) -> if (index == chunkIndex) return TransferResult.Failure(failure) }
        if (resumptionToken != token || finalized) return TransferResult.Failure(TransferFailure.SessionUnknown)
        sentChunks += chunkIndex
        stored += chunkIndex
        return TransferResult.Success(UploadChunkReceipt(chunkIndex, false, stored.size, resumptionToken))
    }

    override suspend fun finalize(resumptionToken: String): TransferResult<String> {
        finalizeCalls += 1
        failFinalize?.let { return TransferResult.Failure(it) }
        if (!finalized && stored.size != 3) return TransferResult.Failure(TransferFailure.MissingChunk)
        finalized = true
        stored.clear()
        if (loseFinalizeAnswer) {
            loseFinalizeAnswer = false
            return TransferResult.Failure(TransferFailure.Connectivity)
        }
        return TransferResult.Success(FILE_OPERATION_ID)
    }
}
