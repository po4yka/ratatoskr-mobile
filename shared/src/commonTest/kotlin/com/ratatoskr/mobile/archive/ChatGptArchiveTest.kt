package com.ratatoskr.mobile.archive

import com.ratatoskr.mobile.source.SourceFailure
import kotlin.test.Test
import kotlin.test.assertEquals

class ChatGptArchiveTest {
    private val platform = ArchivePlatform(ArchiveProvider.ChatGpt)
    private val asked = platform.asked
    private val answers = platform.answers

    @Test
    fun the_archive_reads_the_routes_of_the_contract_and_no_artifact() =
        platform.test { archive ->
            answers["$API/conversations"] = ChatGptExamples.CONVERSATIONS
            answers["$API/conversations?project_id=$PROJECT"] = EMPTY
            answers["$API/conversations/$CONVERSATION"] = ChatGptExamples.CONVERSATION
            answers["$API/conversations/$CONVERSATION/messages?limit=100"] = ChatGptExamples.MESSAGES
            answers["$API/projects"] = ChatGptExamples.PROJECTS
            answers["$API/projects?limit=100"] = ChatGptExamples.PROJECTS
            answers["$API/projects/$PROJECT"] = ChatGptExamples.PROJECT
            answers["$API/imports"] = ChatGptExamples.IMPORTS
            answers["/v1/library/sources/ai_archive_conversation/$CONVERSATION/analysis"] = ANALYSIS
            answers["/v1/library/sources/ai_archive_project/$PROJECT/analysis"] = ANALYSIS

            archive.conversations.show(ArchiveConversationFilter())
            assertEquals(
                listOf("Synthetic project conversation", "Soil", "Hello"),
                archive.conversations
                    .answered()
                    .items
                    ?.map { it.title },
            )
            archive.openConversation(CONVERSATION)
            val conversation = checkNotNull(archive.conversation.answered().record)
            assertEquals(6, conversation.messageCount)
            assertEquals(null, conversation.upstreamState)
            assertEquals(
                6,
                archive.messages
                    .answered()
                    .items
                    ?.size,
            )
            archive.showAnalysis(conversation)
            archive.analysis.answered()
            archive.conversations.show(ArchiveConversationFilter(PROJECT))
            archive.conversations.answered()
            archive.projectChoices.show(Unit)
            archive.projectChoices.answered()
            archive.projects.show(Unit)
            archive.projects.answered()
            archive.openProject(PROJECT)
            val project = checkNotNull(archive.project.answered().record)
            assertEquals("Preserve evidence.\n\nStay inert.", project.instructions)
            assertEquals(null, project.documentCount)
            archive.showAnalysis(project)
            archive.analysis.answered()
            archive.imports.show(Unit)
            archive.imports.answered()
            archive.refresh()

            assertEquals(answers.keys, asked.toSet())
            assertEquals(false, ArchiveView.Artifacts in archive.provider.views)
        }

    @Test
    fun a_conversation_opens_on_the_branch_that_chatgpt_showed() =
        platform.test { archive ->
            answers["$API/conversations/$CONVERSATION/messages?limit=100"] = ChatGptExamples.MESSAGES
            archive.messages.show(CONVERSATION)
            val messages =
                archive.messages
                    .answered()
                    .items
                    .orEmpty()

            fun last(current: String) =
                archiveBranch(messages, current, hasMore = false, emptyMap())
                    .path
                    .last()
                    .message
                    .parts
                    .single()
                    .text

            assertEquals("Loam.", last("01991000-0000-7000-8000-000000000010"))
            assertEquals("Clay works too.", last("01991000-0000-7000-8000-000000000005"))
        }

    @Test
    fun only_what_was_said_is_open_and_a_file_and_a_tool_have_their_names() =
        platform.test { archive ->
            answers["$API/conversations/$CONVERSATION/messages?limit=100"] =
                ChatGptExamples.MESSAGES.replaceFirst("\"kind\": \"thinking\"", "\"kind\": \"context\"")
            archive.messages.show(CONVERSATION)
            val messages =
                archive.messages
                    .answered()
                    .items
                    .orEmpty()

            assertEquals(
                listOf(null, "Attachment: soil.txt", "Standing instructions", "Tool call: python", "Tool result: python", null, null),
                messages.flatMap { it.parts }.map { it.foldedName()?.english },
            )
            assertEquals("User · 2026-11-01 08:00 UTC", messages.first().heading(archive.provider).english)
            assertEquals("ChatGPT · 2026-11-01 08:00 UTC", messages.last().heading(archive.provider).english)
        }

    @Test
    fun a_place_in_the_messages_that_is_gone_starts_the_list_again() =
        platform.test { archive ->
            val first = ChatGptExamples.MESSAGES.replace("\"next_cursor\": null\n        }\n", "\"next_cursor\": \"old\"\n        }\n")
            answers["$API/conversations/$CONVERSATION/messages?limit=100"] = first
            platform.refused += "$API/conversations/$CONVERSATION/messages?limit=100&cursor=old"
            archive.messages.show(CONVERSATION)
            assertEquals("old", archive.messages.answered().next)

            archive.messages.more()
            assertEquals(SourceFailure.Refused, archive.messages.answered().failure)
            assertEquals(
                6,
                archive.messages
                    .answered()
                    .items
                    ?.size,
            )
            answers["$API/conversations/$CONVERSATION/messages?limit=100"] = ChatGptExamples.MESSAGES
            archive.messages.more()

            assertEquals(null, archive.messages.answered().failure)
            assertEquals(null, archive.messages.answered().next)
            assertEquals(
                6,
                archive.messages
                    .answered()
                    .items
                    ?.size,
            )
        }

    @Test
    fun an_account_without_projects_is_no_failure() =
        platform.test { archive ->
            answers["$API/projects"] = EMPTY
            archive.projects.show(Unit)

            assertEquals(emptyList(), archive.projects.answered().items)
            assertEquals(null, archive.projects.answered().failure)
        }

    @Test
    fun an_import_says_what_it_found() =
        platform.test { archive ->
            answers["$API/imports"] = ChatGptExamples.IMPORTS
            archive.imports.show(Unit)
            val import = checkNotNull(archive.imports.answered().record)

            assertEquals(
                listOf(
                    "Partly imported",
                    "Export of ChatGPT · 3093 bytes · Arrived 2026-12-24 12:00 UTC · Ended 2026-12-24 12:00 UTC",
                    "Not everything of the export was understood.",
                    "Warnings: missing file.",
                    "The import found: conversations: 2, gaps: 1, messages: 7, missing files: 1",
                ),
                import.lines(archive.provider).map { it.english },
            )
        }

    private companion object {
        const val API = "/v1/chatgpt"
        const val PROJECT = "01991000-0000-7000-8000-000000000001"
        const val CONVERSATION = "01991000-0000-7000-8000-000000000003"
        const val EMPTY = """{"items":[],"next_cursor":null}"""
        const val ANALYSIS =
            """{"analysis_id":"00000000-0000-4000-8000-000000000004","analyzed_at":"2026-08-29T10:15:30Z","title":null}"""
    }
}
