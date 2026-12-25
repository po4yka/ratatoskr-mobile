package com.ratatoskr.mobile.capture

import com.ratatoskr.mobile.queue.QueueLimits
import com.ratatoskr.mobile.queue.QueueRejection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

class CaptureModelsTest {
    @Test
    fun supported_capture_kinds_round_trip() {
        val payloads =
            listOf(
                CapturePayload.Url("https://example.test/path?q=original"),
                CapturePayload.TextNote("Synthetic note"),
                CapturePayload.FileReference("stage-018f", "paper.pdf", "application/pdf", 4096),
            )

        payloads.forEach { payload ->
            val request = request(payload)
            assertNull(CaptureCodec.validate(request))
            assertEquals(request, CaptureCodec.decode(CaptureCodec.encode(request)))
        }
    }

    @Test
    fun invalid_capture_input_is_rejected_atomically() {
        val limits = QueueLimits(maxTextBytes = 4, maxStagedFileBytes = 10)
        val invalid =
            listOf(
                CapturePayload.Url("file:///private/item"),
                CapturePayload.Url("https://example.test/" + "x".repeat(2049)),
                CapturePayload.TextNote(""),
                CapturePayload.TextNote("12345"),
                CapturePayload.FileReference("../outside", "x", "application/pdf", 1),
                CapturePayload.FileReference("stage-1", "x", "application/pdf", 11),
            )

        invalid.forEach { payload ->
            assertEquals(QueueRejection.InvalidCapture, CaptureCodec.validate(request(payload), limits))
        }
    }

    @Test
    fun only_a_pdf_of_at_most_50_mebibytes_can_be_captured_as_a_file() {
        fun check(
            mediaType: String,
            byteSize: Long,
        ) = CaptureCodec.validate(request(CapturePayload.FileReference("stage-1", "x", mediaType, byteSize)))

        assertNull(check("application/pdf", 1))
        assertNull(check("application/pdf", 52_428_800))
        assertEquals(QueueRejection.InvalidCapture, check("application/pdf", 0))
        assertEquals(QueueRejection.InvalidCapture, check("application/pdf", 52_428_801))
        assertEquals(QueueRejection.InvalidCapture, check("image/png", 1))
        assertEquals(QueueRejection.InvalidCapture, check("text/plain", 1))
    }

    private fun request(payload: CapturePayload) =
        CaptureRequest(
            owner = CaptureOwner("https://platform.example", "user-1"),
            source = CaptureSource.MainApp,
            payload = payload,
            createdAt = Instant.parse("2026-08-28T12:00:00Z"),
        )
}
