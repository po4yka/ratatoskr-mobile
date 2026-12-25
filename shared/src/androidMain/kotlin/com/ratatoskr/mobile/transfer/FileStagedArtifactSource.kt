package com.ratatoskr.mobile.transfer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest

/** Reads the private copy piece by piece. */
class FileStagedArtifactSource(
    private val file: File,
    private val mediaType: String,
) : StagedArtifactSource {
    override suspend fun metadata(): TransferResult<StagedArtifactMetadata> =
        reading {
            val digest = MessageDigest.getInstance("SHA-256")
            var size = 0L
            file.inputStream().use { input ->
                val buffer = ByteArray(BUFFER_BYTES)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                    size += count
                }
            }
            StagedArtifactMetadata(size, mediaType, digest.digest().joinToString("") { "%02x".format(it) })
        }

    override suspend fun read(
        offset: Long,
        length: Int,
    ): TransferResult<ByteArray> =
        reading {
            RandomAccessFile(file, "r").use { input ->
                input.seek(offset)
                ByteArray(length).also(input::readFully)
            }
        }

    private suspend fun <T> reading(block: () -> T): TransferResult<T> =
        withContext(Dispatchers.IO) {
            try {
                TransferResult.Success(block())
            } catch (_: EOFException) {
                TransferResult.Failure(TransferFailure.LocalFile)
            } catch (_: IOException) {
                TransferResult.Failure(if (file.exists()) TransferFailure.LocalPersistence else TransferFailure.LocalFile)
            }
        }

    private companion object {
        const val BUFFER_BYTES = 64 * 1024
    }
}
