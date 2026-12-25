package com.ratatoskr.mobile.operation

import com.ratatoskr.mobile.presentation.MobileLocale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class OperationProblemTextTest {
    @Test
    fun every_known_code_has_its_own_sentence_in_both_languages() {
        MobileLocale.entries.forEach { locale ->
            val unknown = operationProblemText("some.service.new_code", locale)
            val sentences = KNOWN_CODES.map { operationProblemText(it, locale) }

            assertTrue(unknown !in sentences)
            assertEquals(KNOWN_CODES.size, sentences.toSet().size)
            sentences.forEach { assertTrue(it.endsWith("."), it) }
        }
        KNOWN_CODES.forEach {
            assertNotEquals(operationProblemText(it, MobileLocale.English), operationProblemText(it, MobileLocale.Russian))
        }
    }

    @Test
    fun only_a_deferred_analysis_promises_a_later_one() {
        val promising = KNOWN_CODES.filter { "later" in operationProblemText(it, MobileLocale.English) }

        assertEquals(listOf("knowledge.analysis.deferred"), promising)
    }

    @Test
    fun unknown_code_is_not_shown_to_the_user() {
        MobileLocale.entries.forEach { assertTrue("private.code" !in operationProblemText("private.code.canary", it)) }
    }

    private companion object {
        val KNOWN_CODES =
            listOf(
                "knowledge.analysis.deferred",
                "knowledge.analysis.document_empty",
                "knowledge.analysis.document_too_large",
                "knowledge.analysis.post_without_text",
                "knowledge.analysis.source_removed",
                "knowledge.analysis.provider_refused",
                "knowledge.analysis.answer_invalid",
                "knowledge.analysis.failed",
                "content.extraction.no_text_layer",
                "content.extraction.encrypted",
                "content.extraction.unsupported_media",
                "content.extraction.source_unavailable",
                "content.extraction.failed",
                "content.document.not_ingested",
                "platform.operation.stale",
            )
    }
}
