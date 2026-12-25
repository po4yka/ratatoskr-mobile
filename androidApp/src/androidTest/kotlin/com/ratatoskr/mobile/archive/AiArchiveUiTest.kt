package com.ratatoskr.mobile.archive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ratatoskr.mobile.api.generated.model.ClaudeArtifact
import com.ratatoskr.mobile.api.generated.model.ClaudeArtifactVersionDetail
import com.ratatoskr.mobile.presentation.LocalMobileLocale
import com.ratatoskr.mobile.presentation.MobileLocale
import com.ratatoskr.mobile.source.SourceFailure
import com.ratatoskr.mobile.source.SourcePage
import com.ratatoskr.mobile.source.SourceReading
import com.ratatoskr.mobile.source.SourceState
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AiArchiveUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun a_conversation_shows_one_branch_and_folds_what_was_not_said() {
        val messages =
            listOf(
                message("q", null, part("text", "Which soil?")),
                message("a1", "q", part("markdown", "Loam.")),
                message("a2", "q", part("thinking", "Roses like clay.", name = null), part("markdown", "Clay.", index = 1)),
            )
        compose.setContent {
            ArchiveConversationSurface(
                provider = ArchiveProvider.Claude,
                state = SourceState("c", listOf(CONVERSATION)),
                messages = SourceState("c", messages),
                analysis = SourceState(),
                texts = Texts,
                actions = ArchiveConversationActions({}, {}, {}, {}, {}, {}, {}),
            )
        }

        shown("Clay.").assertIsDisplayed()
        compose.onAllNodesWithText("Loam.").assertCountEquals(0)
        compose.onAllNodesWithText("Roses like clay.").assertCountEquals(0)
        shown("Show: Thinking").performClick()
        shown("Roses like clay.").assertIsDisplayed()

        shown("Previous alternative").performClick()
        shown("Loam.").assertIsDisplayed()
        shown("Alternative 1 of 2").assertIsDisplayed()
        compose.onAllNodesWithText("Clay.").assertCountEquals(0)
    }

    @Test
    fun a_conversation_of_chatgpt_loads_on_until_the_branch_that_it_showed_is_there() {
        val first = listOf(message("q", null, part("text", "Which soil?")), message("a1", "q", part("text", "Loam.")))
        val rest =
            listOf(
                message("a2", "q", part("context", "Always answer in one word."), part("text", "Clay.", index = 1)),
                message("a3", "q", part("text", "Sand.")),
            )
        var state by mutableStateOf(SourceState("c", first, next = "next"))
        var asked = 0
        compose.setContent {
            ArchiveConversationSurface(
                provider = ArchiveProvider.ChatGpt,
                state = SourceState("c", listOf(CONVERSATION.copy(upstreamState = null, currentMessageId = "a2"))),
                messages = state,
                analysis = SourceState(),
                texts = Texts,
                actions = ArchiveConversationActions({}, {}, { asked += 1 }, {}, {}, {}, {}),
            )
        }

        shown("Loading the branch that ChatGPT showed last: 2 of 3 messages").assertIsDisplayed()
        compose.onAllNodesWithText("Loam.").assertCountEquals(0)
        compose.runOnIdle {
            assertEquals(1, asked)
            state = SourceState("c", first, next = "next", failure = SourceFailure.TimedOut)
        }
        shown("The branch that ChatGPT showed last is not loaded, so this can be another one.")
            .assertIsDisplayed()
        shown("Loam.").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(1, asked)
            state = SourceState("c", first + rest)
        }
        shown("Clay.").assertIsDisplayed()
        shown("Alternative 2 of 3").assertIsDisplayed()
        shown("Show: Standing instructions").assertIsDisplayed()
        compose.onAllNodesWithText("Its Artifacts").assertCountEquals(0)
        compose.onAllNodesWithText("At Claude", substring = true).assertCountEquals(0)
    }

    @Test
    fun a_long_conversation_draws_what_is_on_the_screen_and_keeps_what_was_opened() {
        val messages =
            (0..999).map {
                val text = part("text", "Text $it.", index = 1)
                val thought = part("thinking", "Hidden", next = "n").takeIf { _ -> it == 1 }
                message("m$it", if (it == 0) null else "m${it - 1}", *listOfNotNull(thought, text).toTypedArray())
            }
        compose.setContent {
            ArchiveConversationSurface(
                provider = ArchiveProvider.ChatGpt,
                state = SourceState("c", listOf(CONVERSATION.copy(upstreamState = null, currentMessageId = "m999"))),
                messages = SourceState("c", messages),
                analysis = SourceState(),
                texts = Texts,
                actions = ArchiveConversationActions({}, {}, {}, {}, {}, {}, {}),
            )
        }
        shown("Show: Thinking").performClick()
        shown("Load more of this text").performClick()
        shown("Hidden two").assertIsDisplayed()

        shown("Text 999.").assertIsDisplayed()
        val drawn = compose.onAllNodesWithText("Text ", substring = true).fetchSemanticsNodes().size
        assertTrue("$drawn of 1000 messages are drawn", drawn < 100)
        compose.onAllNodesWithText("Hidden two").assertCountEquals(0)

        shown("Hidden two").assertIsDisplayed()
        shown("Hide: Thinking").assertIsDisplayed()
    }

    @Test
    fun an_empty_archive_names_both_ways_of_an_export() {
        val en = "You can upload an export of Claude in the web client, or the Export Agent on your Mac sends it."
        val ru = "Выгрузку Claude можно загрузить в веб-клиенте, или её пришлёт Export Agent на вашем Mac."
        var locale by mutableStateOf(MobileLocale.English)
        compose.setContent {
            CompositionLocalProvider(LocalMobileLocale provides locale) {
                ArchiveSurface(ArchiveProvider.Claude, ArchiveView.Conversations, {}, {}, {}) {
                    ArchiveConversationList(
                        provider = ArchiveProvider.Claude,
                        conversations = SourceState(ArchiveConversationFilter(), emptyList()),
                        projects = SourceState(Unit, emptyList()),
                        onShowProjects = {},
                        onRetryProjects = {},
                        onFilter = {},
                        onMore = {},
                        onOpen = {},
                    )
                    ArchiveImportList(ArchiveProvider.Claude, SourceState(Unit, emptyList())) {}
                }
            }
        }

        compose.onAllNodesWithText(en, substring = true).assertCountEquals(2)
        compose.runOnIdle { locale = MobileLocale.Russian }
        compose.onAllNodesWithText(ru, substring = true).assertCountEquals(2)
    }

    @Test
    fun an_archive_of_chatgpt_has_no_artifacts_and_can_have_no_projects() {
        compose.setContent {
            ArchiveSurface(ArchiveProvider.ChatGpt, ArchiveView.Projects, {}, {}, {}) {
                ArchiveProjectList(ArchiveProvider.ChatGpt, SourceState(Unit, emptyList()), {}, {})
            }
        }

        compose.onNodeWithText("ChatGPT: Projects").assertIsDisplayed()
        compose.onNodeWithText("Conversations").assertIsDisplayed()
        compose.onAllNodesWithText("Artifacts").assertCountEquals(0)
        compose
            .onNodeWithText("Your archive has no project. An export of ChatGPT can come without its projects.")
            .assertIsDisplayed()
    }

    @Test
    fun an_artifact_is_shown_as_text_and_its_rest_can_be_loaded() {
        compose.setContent {
            ClaudeArtifactSurface(
                state = SourceState("a", listOf(ARTIFACT)),
                versions = SourceState("a", emptyList()),
                version = SourceState(ClaudeVersionAt("a", "v"), listOf(VERSION)),
                texts = Texts,
                actions = ClaudeArtifactActions({}, {}, {}, {}, {}, {}, {}),
            )
        }

        compose.onNodeWithText("<script>one</script>").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Load more of this text").performScrollTo().performClick()
        compose.onNodeWithText("<script>one</script> two").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("Load more of this text").assertCountEquals(0)
    }

    /** An entry that is not near the screen does not exist yet, so the list itself has to look for it. */
    private fun shown(text: String): SemanticsNodeInteraction {
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text))
        return compose.onNodeWithText(text)
    }

    private object Texts : ArchiveTexts {
        override fun text(
            at: ArchiveTextAt,
            first: SourcePage<String>,
        ): SourceReading<String> {
            val state = MutableStateFlow(SourceState(Unit, first.items, first.next))
            return SourceReading(state, more = { state.value = SourceState(Unit, first.items + " two") }, close = {})
        }

        override fun parts(
            conversationId: String,
            message: ArchiveMessage,
        ): SourceReading<ArchivePart> = SourceReading(MutableStateFlow(SourceState(Unit, message.parts)), {}, {})
    }

    private fun part(
        kind: String,
        text: String,
        name: String? = null,
        index: Int = 0,
        next: String? = null,
    ) = ArchivePart(format = "plain", index = index, kind = kind, name = name, nextCursor = next, text = text)

    private fun message(
        id: String,
        parent: String?,
        vararg parts: ArchivePart,
    ) = ArchiveMessage(
        createdAt = null,
        messageId = id,
        parentMessageId = parent,
        partCount = parts.size.toLong(),
        parts = parts.toList(),
        role = "assistant",
    )

    private companion object {
        val CONVERSATION =
            ArchiveConversation(
                createdAt = null,
                messageCount = 3,
                projectId = null,
                sourceId = "c",
                title = "Soil",
                updatedAt = null,
                upstreamState = "present",
            )
        val ARTIFACT =
            ClaudeArtifact(
                artifactId = "a",
                conversationId = null,
                firstSeenAt = null,
                language = null,
                latestVersionId = "v",
                projectId = null,
                title = "Page",
                type = "text/html",
                upstreamState = "present",
                versionCount = 1,
            )
        val VERSION =
            ClaudeArtifactVersionDetail(
                firstSeenAt = null,
                index = 0,
                mediaType = "text/html",
                nextCursor = "next",
                sizeBytes = 30,
                text = "<script>one</script>",
                versionId = "v",
            )
    }
}
