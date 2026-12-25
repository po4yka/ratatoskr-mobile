package com.ratatoskr.mobile.claude

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ratatoskr.mobile.api.generated.model.ClaudeArtifact
import com.ratatoskr.mobile.api.generated.model.ClaudeArtifactVersionDetail
import com.ratatoskr.mobile.api.generated.model.ClaudeConversationDetail
import com.ratatoskr.mobile.api.generated.model.ClaudeMessage
import com.ratatoskr.mobile.api.generated.model.ClaudeMessagePart
import com.ratatoskr.mobile.source.SourcePage
import com.ratatoskr.mobile.source.SourceReading
import com.ratatoskr.mobile.source.SourceState
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ClaudeArchiveUiTest {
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
            ClaudeConversationSurface(
                state = SourceState("c", listOf(CONVERSATION)),
                messages = SourceState("c", messages),
                analysis = SourceState(),
                texts = Texts,
                actions = ClaudeConversationActions({}, {}, {}, {}, {}, {}, {}),
            )
        }

        compose.onNodeWithText("Clay.").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("Loam.").assertCountEquals(0)
        compose.onAllNodesWithText("Roses like clay.").assertCountEquals(0)
        compose.onNodeWithText("Show: Thinking").performScrollTo().performClick()
        compose.onNodeWithText("Roses like clay.").performScrollTo().assertIsDisplayed()

        compose.onNodeWithText("Previous alternative").performScrollTo().performClick()
        compose.onNodeWithText("Loam.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Alternative 1 of 2").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("Clay.").assertCountEquals(0)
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

    private object Texts : ClaudeTexts {
        override fun text(
            at: ClaudeTextAt,
            first: SourcePage<String>,
        ): SourceReading<String> {
            val state = MutableStateFlow(SourceState(Unit, first.items, first.next))
            return SourceReading(state, more = { state.value = SourceState(Unit, first.items + " two") }, close = {})
        }

        override fun parts(
            conversationId: String,
            message: ClaudeMessage,
        ): SourceReading<ClaudeMessagePart> = SourceReading(MutableStateFlow(SourceState(Unit, message.parts)), {}, {})
    }

    private fun part(
        kind: String,
        text: String,
        name: String? = null,
        index: Int = 0,
    ) = ClaudeMessagePart(format = "plain", index = index, kind = kind, name = name, nextCursor = null, text = text)

    private fun message(
        id: String,
        parent: String?,
        vararg parts: ClaudeMessagePart,
    ) = ClaudeMessage(
        createdAt = null,
        messageId = id,
        parentMessageId = parent,
        partCount = parts.size.toLong(),
        parts = parts.toList(),
        role = "assistant",
    )

    private companion object {
        val CONVERSATION =
            ClaudeConversationDetail(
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
