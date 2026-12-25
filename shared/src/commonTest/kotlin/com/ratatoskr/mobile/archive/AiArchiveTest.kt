package com.ratatoskr.mobile.archive

import com.ratatoskr.mobile.source.SourceFailure
import com.ratatoskr.mobile.source.SourcePage
import kotlin.test.Test
import kotlin.test.assertEquals

class AiArchiveTest {
    private val platform = ArchivePlatform(ArchiveProvider.Claude)
    private val asked = platform.asked
    private val answers = platform.answers
    private val refused = platform.refused

    @Test
    fun the_archive_reads_the_routes_of_the_contract() =
        platform.test { archive ->
            answers["/v1/claude/conversations?project_id=$OTHER"] =
                """{"items":[{$CONVERSATION}],"next_cursor":"next"}"""
            answers["/v1/claude/conversations?project_id=$OTHER&cursor=next"] = EMPTY
            answers["/v1/claude/projects?limit=100"] = EMPTY
            answers["/v1/claude/conversations/$ID"] = """{$CONVERSATION,"message_count":2}"""
            answers["/v1/claude/conversations/$ID/messages"] = """{"items":[$MESSAGE],"next_cursor":null}"""
            answers["/v1/claude/projects"] = """{"items":[{$PROJECT}],"next_cursor":null}"""
            answers["/v1/claude/projects/$ID"] = projectDetail("Start", null)
            answers["/v1/claude/artifacts?conversation_id=$ID"] = """{"items":[$ARTIFACT],"next_cursor":null}"""
            answers["/v1/claude/artifacts/$ID"] = ARTIFACT
            answers["/v1/claude/artifacts/$ID/versions"] = """{"items":[{$VERSION}],"next_cursor":null}"""
            answers["/v1/claude/artifacts/$ID/versions/$OTHER"] = """{$VERSION,"next_cursor":null,"text":"Text"}"""
            answers["/v1/claude/imports"] = EMPTY
            answers["/v1/library/sources/ai_archive_conversation/$ID/analysis"] = ANALYSIS
            answers["/v1/library/sources/ai_archive_project/$ID/analysis"] = ANALYSIS

            archive.conversations.show(ArchiveConversationFilter(OTHER))
            archive.conversations.answered()
            archive.conversations.more()
            assertEquals(null, archive.conversations.answered().next)
            archive.projectChoices.show(Unit)
            archive.projectChoices.answered()
            archive.openConversation(ID)
            assertEquals(
                1,
                archive.messages
                    .answered()
                    .items
                    ?.size,
            )
            archive.showAnalysis(checkNotNull(archive.conversation.answered().record))
            archive.analysis.answered()
            archive.projects.show(Unit)
            archive.projects.answered()
            archive.openProject(ID)
            archive.showAnalysis(checkNotNull(archive.project.answered().record))
            archive.analysis.answered()
            archive.artifacts.show(ClaudeArtifactFilter(ID))
            archive.artifacts.answered()
            archive.openArtifact(ID)
            assertEquals(
                ID,
                archive.artifact
                    .answered()
                    .record
                    ?.artifactId,
            )
            assertEquals(
                1,
                archive.versions
                    .answered()
                    .items
                    ?.size,
            )
            archive.version.show(ClaudeVersionAt(ID, OTHER))
            assertEquals(
                "Text",
                archive.version
                    .answered()
                    .record
                    ?.text,
            )
            archive.imports.show(Unit)
            archive.imports.answered()

            assertEquals(answers.keys, asked.toSet())
        }

    @Test
    fun a_long_text_grows_by_its_cursor() =
        platform.test { archive ->
            answers["/v1/claude/conversations/$ID/messages/$OTHER/parts/3?cursor=a"] = part(3, "two", "b")
            answers["/v1/claude/conversations/$ID/messages/$OTHER/parts/3?cursor=b"] = part(3, "three", null)
            val text = archive.text(ArchiveTextAt.Part(ID, OTHER, 3), SourcePage(listOf("one"), "a"))
            assertEquals(listOf("one"), text.state.value.items)

            text.more()
            text.answered()
            text.more()

            assertEquals(listOf("one", "two", "three"), text.answered().items)
            assertEquals(null, text.answered().next)
            text.close()
        }

    @Test
    fun a_text_that_changed_is_read_from_its_start() =
        platform.test { archive ->
            refused += "/v1/claude/projects/$ID?cursor=old"
            answers["/v1/claude/projects/$ID"] = projectDetail("New", "next")
            val text = archive.text(ArchiveTextAt.Instructions(ID), SourcePage(listOf("Old"), "old"))

            text.more()
            assertEquals(listOf("Old"), text.answered().items)
            assertEquals(SourceFailure.Refused, text.answered().failure)
            text.more()

            assertEquals(listOf("New"), text.answered().items)
            assertEquals("next", text.answered().next)
            text.close()
        }

    @Test
    fun the_text_of_a_version_grows_too() =
        platform.test { archive ->
            answers["/v1/claude/artifacts/$ID/versions/$OTHER?cursor=a"] = """{$VERSION,"next_cursor":null,"text":"two"}"""
            val text = archive.text(ArchiveTextAt.Version(ClaudeVersionAt(ID, OTHER)), SourcePage(listOf("one"), "a"))

            text.more()

            assertEquals(listOf("one", "two"), text.answered().items)
            text.close()
        }

    @Test
    fun a_part_that_did_not_fit_its_message_is_read_alone() =
        platform.test { archive ->
            answers["/v1/claude/conversations/$ID/messages/$OTHER/parts/1"] = part(1, "second", null)
            answers["/v1/claude/conversations/$ID/messages/$OTHER/parts/2"] = part(2, "third", "more")
            answers["/v1/claude/conversations/$ID/messages"] = """{"items":[$MESSAGE],"next_cursor":null}"""
            archive.messages.show(ID)
            val message = checkNotNull(archive.messages.answered().record)
            val parts = archive.parts(ID, message)
            assertEquals("1", parts.state.value.next)

            parts.more()
            parts.answered()
            parts.more()

            assertEquals(listOf("first", "second", "third"), parts.answered().items?.map { it.text })
            assertEquals(null, parts.answered().next)
            parts.close()
        }

    @Test
    fun only_what_was_said_to_the_reader_is_open() {
        fun name(
            kind: String,
            format: String = "plain",
            name: String? = null,
        ) = ArchivePart(format = format, index = 0, kind = kind, name = name, nextCursor = null, text = "")
            .foldedName()
            ?.english

        assertEquals(null, name("text"))
        assertEquals(null, name("markdown"))
        assertEquals("text", name("text", format = "json"))
        assertEquals("Thinking", name("thinking"))
        assertEquals("Tool call: artifacts", name("tool_call", "json", "artifacts"))
        assertEquals("new_kind", name("new_kind"))
    }

    @Test
    fun an_import_says_how_much_was_read_and_shows_no_count_of_zero() =
        platform.test { archive ->
            suspend fun lines(completeness: String): List<String> {
                answers["/v1/claude/imports"] =
                    """{"items":[{"acquisition":"consumer_export","archive_id":"$ID","completeness":$completeness,""" +
                    """"finished_at":"$TIME","import_id":"$ID","received_at":"$TIME","size_bytes":1900,"state":"partial"}],""" +
                    """"next_cursor":null}"""
                archive.imports.open(Unit)
                val import = checkNotNull(archive.imports.answered().record)
                return import.lines(archive.provider).map { it.english }
            }

            val facts = "Export of Claude · 1900 bytes · Arrived 2026-08-29 10:15 UTC · Ended 2026-08-29 10:15 UTC"
            assertEquals(listOf("Partly imported", facts, "There is no report yet."), lines("null"))
            assertEquals(
                listOf(
                    "Partly imported",
                    facts,
                    "Not everything of the export was understood.",
                    "Warnings: parts unconfirmed.",
                    "Files of the export that are not proven to have arrived: part-2.zip.",
                    "The import found: conversations: 2, unconfirmed parts: 1",
                ),
                lines(
                    """{"counts":{"conversations":2,"missing_uploads":0,"unconfirmed_parts":1},"status":"structurally_partial",""" +
                        """"unconfirmed_part_names":["part-2.zip"],"warnings":["parts_unconfirmed"]}""",
                ),
            )
            assertEquals(
                listOf("Partly imported", facts, "new_status"),
                lines("""{"counts":{},"status":"new_status","unconfirmed_part_names":[],"warnings":[]}"""),
            )
        }

    private fun part(
        index: Int,
        text: String,
        next: String?,
    ) = """{"format":"plain","index":$index,"kind":"text","name":null,"next_cursor":${next?.let { "\"$it\"" }},"text":"$text"}"""

    private fun projectDetail(
        instructions: String,
        next: String?,
    ) = """{$PROJECT,"conversation_count":1,"document_count":1,"instructions":"$instructions",""" +
        """"next_cursor":${next?.let { "\"$it\"" }}}"""

    private companion object {
        const val ID = "00000000-0000-4000-8000-000000000001"
        const val OTHER = "00000000-0000-4000-8000-000000000002"
        const val TIME = "2026-08-29T10:15:30Z"
        const val EMPTY = """{"items":[],"next_cursor":null}"""
        const val ANALYSIS = """{"analysis_id":"$OTHER","analyzed_at":"$TIME","title":null}"""
        const val CONVERSATION =
            """"created_at":null,"project_id":null,"source_id":"$ID","title":null,"updated_at":null,"upstream_state":"present""""
        const val PROJECT =
            """"description":null,"first_seen_at":null,"source_id":"$ID","title":"Garden","upstream_state":"present""""
        const val VERSION = """"first_seen_at":null,"index":1,"media_type":null,"size_bytes":4,"version_id":"$OTHER""""
        const val ARTIFACT =
            """{"artifact_id":"$ID","conversation_id":null,"first_seen_at":null,"language":null,"latest_version_id":"$OTHER",""" +
                """"project_id":null,"title":null,"type":null,"upstream_state":"present","version_count":1}"""
        const val MESSAGE =
            """{"created_at":null,"message_id":"$OTHER","parent_message_id":null,"part_count":3,"parts":[{"format":"plain",""" +
                """"index":0,"kind":"text","name":null,"next_cursor":null,"text":"first"}],"role":"user"}"""
    }
}
