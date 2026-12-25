package com.ratatoskr.mobile.transfer

import kotlin.time.Instant

const val MIN_CHUNK_SIZE_BYTES: Int = 65_536
const val MAX_CHUNK_SIZE_BYTES: Int = 16_777_216
const val MAX_CHUNK_COUNT: Int = 10_000

enum class TransferFailure {
    InvalidDeclaration,
    InvalidResponse,
    Unauthorized,

    /** This session or device may not send a file. */
    Policy,

    /** The key already belongs to the capture of another file. */
    Conflict,
    TooLarge,
    UnsupportedFile,

    /** The bytes that the server got are not the ones that the device declared. */
    DigestMismatch,

    /** The server has no live session for the token. The same file and key open a new one. */
    SessionUnknown,

    /** The server misses a chunk that the device took for stored. */
    MissingChunk,
    StorageFull,
    RateLimited,
    ServerUnavailable,
    Connectivity,

    /** The private copy is gone or changed. */
    LocalFile,
    LocalPersistence,
}

sealed interface TransferResult<out T> {
    data class Success<T>(
        val value: T,
    ) : TransferResult<T>

    data class Failure(
        val reason: TransferFailure,
        val retryAt: Instant? = null,
    ) : TransferResult<Nothing>
}

data class UploadPlan(
    val declaredSizeBytes: Long,
    val chunkSizeBytes: Int,
    val chunkCount: Int,
) {
    fun chunkLength(index: Int): Int? {
        if (index !in 0 until chunkCount) return null
        if (index < chunkCount - 1) return chunkSizeBytes
        val remainder = (declaredSizeBytes % chunkSizeBytes).toInt()
        return if (remainder == 0) chunkSizeBytes else remainder
    }

    companion object {
        fun create(
            declaredSizeBytes: Long,
            chunkSizeBytes: Int,
        ): TransferResult<UploadPlan> {
            if (declaredSizeBytes <= 0L || chunkSizeBytes !in MIN_CHUNK_SIZE_BYTES..MAX_CHUNK_SIZE_BYTES) {
                return TransferResult.Failure(TransferFailure.InvalidDeclaration)
            }
            val chunkCount = ((declaredSizeBytes - 1L) / chunkSizeBytes + 1L)
            if (chunkCount > MAX_CHUNK_COUNT) {
                return TransferResult.Failure(TransferFailure.InvalidDeclaration)
            }
            return TransferResult.Success(
                UploadPlan(
                    declaredSizeBytes = declaredSizeBytes,
                    chunkSizeBytes = chunkSizeBytes,
                    chunkCount = chunkCount.toInt(),
                ),
            )
        }
    }
}
