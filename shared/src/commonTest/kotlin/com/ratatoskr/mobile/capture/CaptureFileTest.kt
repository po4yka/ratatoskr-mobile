package com.ratatoskr.mobile.capture

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CaptureFileTest {
    @Test
    fun the_signature_counts_only_inside_the_first_1024_bytes() {
        val signature = "%PDF-".encodeToByteArray()

        assertTrue(CaptureFile.hasSignature(signature))
        assertTrue(CaptureFile.hasSignature(ByteArray(1019) { 1 } + signature))
        assertFalse(CaptureFile.hasSignature(ByteArray(1020) { 1 } + signature))
        assertFalse(CaptureFile.hasSignature("%PDF".encodeToByteArray()))
        assertFalse(CaptureFile.hasSignature(ByteArray(0)))
    }
}
