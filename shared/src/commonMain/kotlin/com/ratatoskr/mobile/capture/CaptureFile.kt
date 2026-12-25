package com.ratatoskr.mobile.capture

/** The one kind of file that Platform takes as a capture. The device checks it before the first request. */
object CaptureFile {
    const val MEDIA_TYPE: String = "application/pdf"
    const val MAX_BYTES: Long = 52_428_800L

    /** The signature may follow other bytes, but it starts and ends within this many bytes of the file. */
    const val SIGNATURE_WINDOW_BYTES: Int = 1024

    private val SIGNATURE = "%PDF-".encodeToByteArray()

    fun hasSignature(head: ByteArray): Boolean {
        val last = minOf(head.size, SIGNATURE_WINDOW_BYTES) - SIGNATURE.size
        return (0..last).any { start -> SIGNATURE.indices.all { head[start + it] == SIGNATURE[it] } }
    }
}
