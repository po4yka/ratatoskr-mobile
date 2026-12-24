package com.ratatoskr.mobile.library

import com.ratatoskr.mobile.api.generated.model.LibraryAnalysis
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AnalysisContentTest {
    @Test
    fun every_known_kind_keeps_its_own_fields() {
        val blocks =
            blocks(
                """{"block_id":"1","kind":"heading","in_context":true,"continues":false,"level":2,"text":"Title"}""",
                """{"block_id":"2","kind":"paragraph","in_context":true,"continues":false,"text":"<script>x</script>"}""",
                """{"block_id":"3","kind":"quote","in_context":true,"continues":false,"text":"Said"}""",
                """{"block_id":"4","kind":"markdown","in_context":true,"continues":false,"text":"**raw**"}""",
                """{"block_id":"5","kind":"message","in_context":true,"continues":false,"role":"assistant","text":"Hi"}""",
                """{"block_id":"6","kind":"list","in_context":true,"continues":false,"ordered":true,"items":[{"depth":0,"text":"a"},{"depth":1,"text":"b"}]}""",
                """{"block_id":"7","kind":"code","in_context":true,"continues":false,"language":"kotlin","text":"val a = 1"}""",
                """{"block_id":"8","kind":"table","in_context":false,"continues":false,"header":["h"],"rows":[["1"],["2"]]}""",
            )

        assertEquals(
            listOf(
                BlockContent.Heading(2, "Title"),
                BlockContent.Paragraph("<script>x</script>"),
                BlockContent.Quote("Said"),
                BlockContent.Markdown("**raw**"),
                BlockContent.Message(MessageRole.Assistant, "Hi"),
                BlockContent.Entries(true, listOf(ListEntry(0, "a"), ListEntry(1, "b"))),
                BlockContent.Code("kotlin", "val a = 1"),
                BlockContent.Table(listOf("h"), listOf(listOf("1"), listOf("2"))),
            ),
            blocks.map { it.content },
        )
        assertEquals(List(7) { true } + false, blocks.map { it.inContext })
    }

    @Test
    fun entries_of_one_long_block_are_joined_only_while_it_continues() {
        val blocks =
            blocks(
                """{"block_id":"1","kind":"paragraph","in_context":true,"continues":true,"text":"one "}""",
                """{"block_id":"1","kind":"paragraph","in_context":true,"continues":false,"text":"two"}""",
                """{"block_id":"1","kind":"paragraph","in_context":true,"continues":false,"text":"three"}""",
                """{"block_id":"2","kind":"table","in_context":true,"continues":true,"header":["h"],"rows":[["1"]]}""",
                """{"block_id":"2","kind":"table","in_context":true,"continues":false,"header":["h"],"rows":[["2"]]}""",
            )

        assertEquals(
            listOf(
                BlockContent.Paragraph("one two"),
                BlockContent.Paragraph("three"),
                BlockContent.Table(listOf("h"), listOf(listOf("1"), listOf("2"))),
            ),
            blocks.map { it.content },
        )
    }

    @Test
    fun unknown_kind_shows_its_text_and_broken_fields_do_not_fail() {
        val blocks =
            blocks(
                """{"block_id":"1","kind":"figure","in_context":true,"continues":false,"text":"Caption"}""",
                """{"block_id":"2","kind":"figure","in_context":true,"continues":false}""",
                """{"block_id":"3","kind":"heading","in_context":true,"continues":false,"level":99,"text":null}""",
                """{"block_id":"4","kind":"list","in_context":true,"continues":false,"items":"no list"}""",
                """{"block_id":"5","kind":"message","in_context":true,"continues":false,"role":"robot","text":"?"}""",
            )

        assertEquals(
            listOf(
                BlockContent.Other("Caption"),
                BlockContent.Other(null),
                BlockContent.Heading(6, ""),
                BlockContent.Entries(false, emptyList()),
                BlockContent.Message(MessageRole.Unknown, "?"),
            ),
            blocks.map { it.content },
        )
    }

    @Test
    fun list_items_are_numbered_at_the_top_and_nested_under_the_last_shallower_one() {
        val list =
            BlockContent.Entries(
                ordered = true,
                items = listOf(ListEntry(0, "a"), ListEntry(3, "b"), ListEntry(3, "c"), ListEntry(0, "d")),
            )

        assertEquals(
            listOf(MarkedEntry(0, "1.", "a"), MarkedEntry(1, "•", "b"), MarkedEntry(1, "•", "c"), MarkedEntry(0, "2.", "d")),
            list.marked(),
        )
    }

    @Test
    fun result_versions_map_to_their_own_fields() {
        val article = analysis("article_v1", """{"summary":"S","key_points":[{"text":"P","source_block_indexes":[1]}]}""")
        val archive = analysis("archive_analysis_v1", """{"summary":"S","decisions":[{"text":"D","message_id":"m"}]}""")
        val social =
            analysis("social_analysis_v1", """{"summary":"S","topics":["t"],"evidence_excerpt":"E","confidence":"limited"}""")
        val repository =
            analysis("repository_analysis_v1", """{"summary":"S","topics":[],"evidence_excerpt":"E","readme_evidence":"absent"}""")

        assertEquals(AnalysisResultView("S", AnalysisPoints.KeyPoints, listOf("P")), analysisResultView(article))
        assertEquals(AnalysisResultView("S", AnalysisPoints.Decisions, listOf("D")), analysisResultView(archive))
        assertEquals(
            AnalysisResultView("S", topics = listOf("t"), excerpt = "E", limit = AnalysisLimit.LittleText),
            analysisResultView(social),
        )
        assertEquals(AnalysisLimit.NoReadme, analysisResultView(repository)?.limit)
    }

    @Test
    fun unknown_result_version_is_not_guessed() {
        assertNull(analysisResultView(analysis("article_v9", """{"summary":"S"}""")))
        assertNull(analysisResultView(analysis("article_v1", """{"key_points":[]}""")))
    }

    @Test
    fun snippet_marks_become_parts_and_other_markup_stays_text() {
        assertEquals(
            listOf(SnippetPart("a ", false), SnippetPart("hit", true), SnippetPart(" <i>b</i>", false)),
            snippetParts("a <b>hit</b> <i>b</i>"),
        )
        assertEquals(listOf(SnippetPart("cut ", false), SnippetPart("ma", true)), snippetParts("cut <b>ma</"))
    }

    private fun blocks(vararg entries: String): List<DocumentBlock> =
        documentBlocks(entries.map { Json.parseToJsonElement(it) as JsonObject })

    private fun analysis(
        version: String,
        result: String,
    ): LibraryAnalysis = Json.decodeFromString(libraryAnalysisJson(version = version, result = result))
}
