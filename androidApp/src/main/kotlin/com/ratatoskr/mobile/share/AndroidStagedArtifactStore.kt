package com.ratatoskr.mobile.share

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.provider.OpenableColumns
import com.ratatoskr.mobile.capture.CaptureFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest

data class AndroidSourceMetadata(
    val displayName: String,
    val sizeBytes: Long?,
    val mediaType: String?,
)

interface AndroidContentSource {
    fun metadata(uri: Uri): AndroidSourceMetadata

    fun open(uri: Uri): InputStream
}

class ContentResolverAndroidContentSource(
    private val resolver: ContentResolver,
) : AndroidContentSource {
    override fun metadata(uri: Uri): AndroidSourceMetadata {
        var displayName = "shared-file"
        var size: Long? = null
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                displayName = cursor.stringOrNull(OpenableColumns.DISPLAY_NAME) ?: displayName
                size = cursor.longOrNull(OpenableColumns.SIZE)
            }
        }
        return AndroidSourceMetadata(displayName, size, resolver.getType(uri))
    }

    override fun open(uri: Uri): InputStream = requireNotNull(resolver.openInputStream(uri)) { "Shared content is unreadable" }

    private fun Cursor.stringOrNull(column: String): String? = getColumnIndex(column).takeIf { it >= 0 }?.let(::getString)

    private fun Cursor.longOrNull(column: String): Long? = getColumnIndex(column).takeIf { it >= 0 && !isNull(it) }?.let(::getLong)
}

data class AndroidStagedArtifact(
    val artifactId: String,
    val displayName: String,
    val mediaType: String,
    val sizeBytes: Long,
    val sha256Hex: String,
)

enum class AndroidStagingFailure {
    UnsupportedType,
    TypeMismatch,
    Empty,
    Oversized,
    CapacityExceeded,
    Unreadable,
    Interrupted,
}

sealed interface AndroidStagingResult {
    data class Staged(
        val artifact: AndroidStagedArtifact,
    ) : AndroidStagingResult

    data class Rejected(
        val failure: AndroidStagingFailure,
    ) : AndroidStagingResult
}

class AndroidStagedArtifactStore(
    private val root: File,
    private val source: AndroidContentSource,
    private val idFactory: () -> String,
    private val afterBytesCopied: (Long) -> Unit = {},
) {
    @Synchronized
    fun stage(candidate: AndroidFileCandidate): AndroidStagingResult {
        if (candidate.mediaType != CaptureFile.MEDIA_TYPE) {
            return AndroidStagingResult.Rejected(AndroidStagingFailure.UnsupportedType)
        }
        val metadata =
            runCatching { source.metadata(candidate.uri) }.getOrElse {
                return AndroidStagingResult.Rejected(AndroidStagingFailure.Unreadable)
            }
        if (metadata.mediaType?.lowercase() != candidate.mediaType) {
            return AndroidStagingResult.Rejected(AndroidStagingFailure.TypeMismatch)
        }
        if (metadata.sizeBytes == 0L) return AndroidStagingResult.Rejected(AndroidStagingFailure.Empty)
        if (metadata.sizeBytes?.let { it < 0 || it > CaptureFile.MAX_BYTES } == true) {
            return AndroidStagingResult.Rejected(AndroidStagingFailure.Oversized)
        }
        val artifactId = idFactory()
        if (!artifactId.matches(OPAQUE_ID)) {
            return AndroidStagingResult.Rejected(AndroidStagingFailure.Unreadable)
        }
        root.mkdirs()
        if (!root.isDirectory ||
            java.nio.file.Files
                .isSymbolicLink(root.toPath())
        ) {
            return AndroidStagingResult.Rejected(AndroidStagingFailure.Unreadable)
        }
        val existing = root.listFiles().orEmpty()
        if (existing.any {
                java.nio.file.Files
                    .isSymbolicLink(it.toPath()) ||
                    !it.isFile
            }
        ) {
            return AndroidStagingResult.Rejected(AndroidStagingFailure.Unreadable)
        }
        val publishedCount = existing.count { !it.name.endsWith(".partial") }
        val existingBytes = existing.sumOf(File::length)
        if (
            publishedCount >= MAX_ARTIFACT_COUNT ||
            metadata.sizeBytes?.let { existingBytes + it > MAX_STAGED_BYTES } == true
        ) {
            return AndroidStagingResult.Rejected(AndroidStagingFailure.CapacityExceeded)
        }
        val partial = File(root, ".$artifactId.partial")
        val published = File(root, artifactId)
        if (published.exists()) return AndroidStagingResult.Rejected(AndroidStagingFailure.Unreadable)
        var copied = 0L
        val digest = MessageDigest.getInstance("SHA-256")
        val head = ByteArrayOutputStream(CaptureFile.SIGNATURE_WINDOW_BYTES)
        try {
            source.open(candidate.uri).use { input ->
                FileOutputStream(partial).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (read == 0) continue
                        copied += read
                        if (copied > CaptureFile.MAX_BYTES) {
                            return AndroidStagingResult.Rejected(AndroidStagingFailure.Oversized)
                        }
                        if (existingBytes + copied > MAX_STAGED_BYTES) {
                            return AndroidStagingResult.Rejected(AndroidStagingFailure.CapacityExceeded)
                        }
                        head.write(buffer, 0, minOf(read, CaptureFile.SIGNATURE_WINDOW_BYTES - head.size()))
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                        afterBytesCopied(copied)
                    }
                    output.fd.sync()
                }
            }
            if (copied == 0L) return AndroidStagingResult.Rejected(AndroidStagingFailure.Empty)
            if (metadata.sizeBytes?.let { it != copied } == true) {
                return AndroidStagingResult.Rejected(AndroidStagingFailure.Unreadable)
            }
            if (!CaptureFile.hasSignature(head.toByteArray())) {
                return AndroidStagingResult.Rejected(AndroidStagingFailure.TypeMismatch)
            }
            if (!partial.renameTo(published)) {
                return AndroidStagingResult.Rejected(AndroidStagingFailure.Unreadable)
            }
            return AndroidStagingResult.Staged(
                AndroidStagedArtifact(
                    artifactId = artifactId,
                    displayName = sanitizeDisplayName(metadata.displayName),
                    mediaType = candidate.mediaType,
                    sizeBytes = copied,
                    sha256Hex = digest.digest().joinToString("") { "%02x".format(it) },
                ),
            )
        } catch (_: Throwable) {
            return AndroidStagingResult.Rejected(AndroidStagingFailure.Interrupted)
        } finally {
            partial.delete()
        }
    }

    fun publishedFiles(): List<File> = root.listFiles()?.filterNot { it.name.endsWith(".partial") } ?: emptyList()

    /** Where the copy of this identifier is, whether or not it is still there. */
    fun file(artifactId: String): File {
        require(artifactId.matches(OPAQUE_ID)) { "Not a staged file identifier" }
        return File(root, artifactId)
    }

    fun deleteUnreferenced(artifactId: String): Boolean {
        if (!artifactId.matches(OPAQUE_ID)) return false
        val file = File(root, artifactId)
        if (java.nio.file.Files
                .isSymbolicLink(file.toPath())
        ) {
            return false
        }
        return !file.exists() || file.delete()
    }

    private fun sanitizeDisplayName(value: String): String =
        File(value)
            .name
            .filterNot(Char::isISOControl)
            .trim()
            .ifEmpty { "shared-file" }
            .take(255)

    private companion object {
        const val MAX_STAGED_BYTES = 512L * 1024L * 1024L
        const val MAX_ARTIFACT_COUNT = 64
        val OPAQUE_ID = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")
    }
}
