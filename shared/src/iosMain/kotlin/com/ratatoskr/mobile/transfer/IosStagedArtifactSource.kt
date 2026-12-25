package com.ratatoskr.mobile.transfer

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import platform.CoreCrypto.CC_SHA256_CTX
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH
import platform.CoreCrypto.CC_SHA256_Final
import platform.CoreCrypto.CC_SHA256_Init
import platform.CoreCrypto.CC_SHA256_Update
import platform.Foundation.NSFileManager
import platform.posix.FILE
import platform.posix.SEEK_SET
import platform.posix.fclose
import platform.posix.ferror
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fseeko

/** Reads the private copy piece by piece. Data protection may refuse it until the first unlock. */
@OptIn(ExperimentalForeignApi::class)
class IosStagedArtifactSource(
    private val path: String,
    private val mediaType: String,
) : StagedArtifactSource {
    override suspend fun metadata(): TransferResult<StagedArtifactMetadata> =
        reading { file ->
            memScoped {
                val context = alloc<CC_SHA256_CTX>()
                CC_SHA256_Init(context.ptr)
                val buffer = ByteArray(BUFFER_BYTES)
                var size = 0L
                buffer.usePinned { pinned ->
                    while (true) {
                        val count = fread(pinned.addressOf(0), 1.convert(), BUFFER_BYTES.convert(), file).toInt()
                        if (count == 0) break
                        CC_SHA256_Update(context.ptr, pinned.addressOf(0), count.convert())
                        size += count
                    }
                }
                if (ferror(file) != 0) return@reading TransferResult.Failure(TransferFailure.LocalPersistence)
                val digest = UByteArray(CC_SHA256_DIGEST_LENGTH)
                digest.usePinned { CC_SHA256_Final(it.addressOf(0), context.ptr) }
                val hex = digest.joinToString("") { it.toString(radix = 16).padStart(2, '0') }
                TransferResult.Success(StagedArtifactMetadata(size, mediaType, hex))
            }
        }

    override suspend fun read(
        offset: Long,
        length: Int,
    ): TransferResult<ByteArray> =
        reading { file ->
            val bytes = ByteArray(length)
            val count =
                if (length == 0 || fseeko(file, offset, SEEK_SET) != 0) {
                    0
                } else {
                    bytes.usePinned { fread(it.addressOf(0), 1.convert(), length.convert(), file).toInt() }
                }
            when {
                count == length -> TransferResult.Success(bytes)
                ferror(file) != 0 -> TransferResult.Failure(TransferFailure.LocalPersistence)
                else -> TransferResult.Failure(TransferFailure.LocalFile)
            }
        }

    private suspend fun <T> reading(block: (CPointer<FILE>) -> TransferResult<T>): TransferResult<T> =
        withContext(Dispatchers.IO) {
            val file =
                fopen(path, "rb")
                    ?: return@withContext TransferResult.Failure(
                        if (NSFileManager.defaultManager.fileExistsAtPath(path)) {
                            TransferFailure.LocalPersistence
                        } else {
                            TransferFailure.LocalFile
                        },
                    )
            try {
                block(file)
            } finally {
                fclose(file)
            }
        }

    private companion object {
        const val BUFFER_BYTES = 64 * 1024
    }
}
