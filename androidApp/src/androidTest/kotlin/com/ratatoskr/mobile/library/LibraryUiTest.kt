package com.ratatoskr.mobile.library

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ratatoskr.mobile.api.generated.model.LibraryCollectionSummary
import com.ratatoskr.mobile.api.generated.model.LibraryTag
import com.ratatoskr.mobile.api.generated.model.LibraryTagSummary
import com.ratatoskr.mobile.api.generated.model.ReadState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Instant

@RunWith(AndroidJUnit4::class)
class LibraryUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun renders_recent_read_state_and_dispatches_one_replacement() {
        var replacement: Pair<String, ReadState>? = null
        compose.setContent {
            LibraryListSurface(
                state =
                    LibraryListState.Content(
                        items =
                            listOf(
                                LibraryItemPresentation(ID, "document", "Recent analysis", ReadState.UNREAD, "Evidence"),
                            ),
                        canReplaceReadState = true,
                    ),
                onRefresh = {},
                onReplaceReadState = { id, value -> replacement = id to value },
                onOpen = {},
            )
        }

        compose.onNodeWithText("Recent analysis").assertIsDisplayed()
        compose.onNodeWithText("Unread").assertIsDisplayed()
        compose.onNodeWithText("Mark read").performClick()
        compose.runOnIdle { assertEquals(ID to ReadState.READ, replacement) }
    }

    @Test
    fun matched_words_of_a_snippet_are_shown_without_their_marks() {
        compose.setContent {
            LibraryListSurface(
                state =
                    LibraryListState.Content(
                        listOf(LibraryItemPresentation(ID, "d", "Title", ReadState.READ, "a <b>hit</b> <i>x</i>")),
                        canReplaceReadState = false,
                    ),
                onRefresh = {},
                onReplaceReadState = { _, _ -> },
                onOpen = {},
            )
        }

        compose.onNodeWithText("a hit <i>x</i>").assertIsDisplayed()
    }

    @Test
    fun reader_shows_the_analysis_and_every_kind_of_block_as_plain_text() {
        compose.setContent { LibraryReaderSurface(reader()) }

        shown("Evidence")
        shown("Source: https://example.test/evidence")
        shown("Summary text")
        shown("• First point")
        shown("Tags: Contracts")
        scrollTo("Chapter").assert(isHeading())
        shown("<script>alert('inert')</script>")
        shown("1. first")
        shown("Quoted words")
        shown("val answer = 42")
        shown("Column")
        shown("Cell")
        shown("The analysis did not see the text from here.")
        shown("This version of the app cannot show this block.")
    }

    @Test
    fun reader_opens_a_web_source_only_after_a_tap_and_says_when_nothing_can_open_it() {
        val opened = mutableListOf<String>()
        var refuses by mutableStateOf(false)
        val browser =
            object : UriHandler {
                override fun openUri(uri: String) {
                    require(!refuses)
                    opened += uri
                }
            }
        compose.setContent {
            CompositionLocalProvider(LocalUriHandler provides browser) { LibraryReaderSurface(reader()) }
        }

        shown("Open source in browser")
        compose.runOnIdle { assertEquals(emptyList<String>(), opened) }
        scrollTo("Open source in browser").performClick()
        compose.runOnIdle { assertEquals(listOf("https://example.test/evidence"), opened) }
        compose.onNodeWithText("No app could open this address").assertDoesNotExist()

        compose.runOnIdle { refuses = true }
        scrollTo("Open source in browser").performClick()
        shown("No app could open this address")
    }

    @Test
    fun reader_shows_a_source_with_another_scheme_as_text_only() {
        val state = reader()
        compose.setContent {
            LibraryReaderSurface(state.copy(analysis = state.analysis.copy(sourceUrl = "intent://example.test/a")))
        }

        shown("Source: intent://example.test/a")
        compose.onNodeWithText("Open source in browser").assertDoesNotExist()
    }

    @Test
    fun reader_dispatches_what_the_user_keeps() {
        val calls = mutableListOf<String>()
        compose.setContent {
            LibraryReaderSurface(
                state = reader(),
                tags =
                    LibraryPagedState.Content(
                        null,
                        listOf(LibraryTagSummary(itemCount = 0, name = "Later", tagId = TAG_2)),
                        hasMore = false,
                    ),
                collections = LibraryPagedState.Content(null, listOf(COLLECTION), hasMore = false),
                actions =
                    LibraryReaderActions(
                        onFavorite = { calls += "favorite $it" },
                        onReadState = { calls += "read ${it.name}" },
                        onSetTag = { tag, included -> calls += "tag ${tag.name} $included" },
                        onAddToCollection = { calls += "collection $it" },
                        onLoadMoreDocument = { calls += "more" },
                    ),
            )
        }

        scrollTo("Add to favorites").performClick()
        scrollTo("Mark read").performClick()
        scrollTo("Change tags").performClick()
        scrollTo("Remove tag: Contracts").performClick()
        scrollTo("Add tag: Later").performClick()
        scrollTo("Add to a collection").performClick()
        scrollTo("Add to: Reading").performClick()
        scrollTo("Load more of the document").performClick()

        compose.runOnIdle {
            assertEquals(
                listOf(
                    "favorite true",
                    "read READ",
                    "tag Contracts false",
                    "tag Later true",
                    "collection $COLLECTION_ID",
                    "more",
                ),
                calls,
            )
        }
    }

    @Test
    fun tag_is_deleted_only_after_the_user_read_what_happens() {
        val commands = mutableListOf<OrganizeCommand>()
        compose.setContent {
            LibraryTagsSurface(
                state =
                    LibraryPagedState.Content(
                        null,
                        listOf(LibraryTagSummary(itemCount = 3, name = "Later", tagId = TAG_2)),
                        hasMore = false,
                    ),
                organize = OrganizeState(),
                onRun = { commands += it },
                onOpen = {},
                onRefresh = {},
                onLoadMore = {},
                onBack = {},
            )
        }

        compose.onNodeWithText("Later (3)").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Delete").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(emptyList<OrganizeCommand>(), commands) }
        compose
            .onNodeWithText("The tag is removed from every analysis. The analyses stay.")
            .performScrollTo()
            .assertIsDisplayed()
        compose.onNodeWithText("Delete now").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf<OrganizeCommand>(OrganizeCommand.DeleteTag(TAG_2)), commands) }
    }

    @Test
    fun loading_empty_offline_reauth_and_not_found_states_are_visible() {
        var state: LibraryListState by mutableStateOf(LibraryListState.Loading)
        var reader: LibraryReaderState? by mutableStateOf(null)
        compose.setContent {
            val readerState = reader
            if (readerState == null) {
                LibraryListSurface(state, {}, { _, _ -> }, {})
            } else {
                LibraryReaderSurface(readerState)
            }
        }
        compose.onNodeWithText("Loading library…").assertIsDisplayed()
        compose.runOnIdle { state = LibraryListState.Empty }
        compose.onNodeWithText("No analyses yet").assertIsDisplayed()
        compose.runOnIdle { state = LibraryListState.Offline }
        compose.onNodeWithText("Library is offline").assertIsDisplayed()
        compose.runOnIdle { state = LibraryListState.RePairingRequired }
        compose.onNodeWithText("Pair this device again").assertIsDisplayed()

        compose.runOnIdle { reader = LibraryReaderState.Unavailable(LibraryUnavailability.NotFound) }
        compose.onNodeWithText("This is no longer available").assertIsDisplayed()
        compose.onNodeWithText("Retry").assertDoesNotExist()
        compose.runOnIdle { reader = LibraryReaderState.Unavailable(LibraryUnavailability.Offline) }
        compose.onNodeWithText("Retry").assertIsDisplayed()
    }

    private fun shown(text: String) {
        val node = scrollTo(text)
        node.assertIsDisplayed()
    }

    private fun scrollTo(text: String): SemanticsNodeInteraction {
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text))
        return compose.onNodeWithText(text)
    }

    private fun reader() =
        LibraryReaderState.Content(
            analysis =
                AnalysisPresentation(
                    analysisId = ID,
                    title = "Evidence",
                    sourceUrl = "https://example.test/evidence",
                    analyzedAt = "2026-08-29T00:00:00Z",
                    provider = "provider",
                    model = "model",
                    result = AnalysisResultView("Summary text", AnalysisPoints.KeyPoints, listOf("First point")),
                    tags = listOf(LibraryTag(name = "Contracts", tagId = TAG_1)),
                    readState = ReadState.UNREAD,
                    favorite = false,
                ),
            document =
                ReaderDocument(
                    blocks =
                        listOf(
                            DocumentBlock(true, BlockContent.Heading(2, "Chapter")),
                            DocumentBlock(true, BlockContent.Paragraph("<script>alert('inert')</script>")),
                            DocumentBlock(true, BlockContent.Entries(true, listOf(ListEntry(0, "first")))),
                            DocumentBlock(true, BlockContent.Quote("Quoted words")),
                            DocumentBlock(true, BlockContent.Code("kotlin", "val answer = 42")),
                            DocumentBlock(true, BlockContent.Table(listOf("Column"), listOf(listOf("Cell")))),
                            DocumentBlock(false, BlockContent.Other(null)),
                        ),
                    hasMore = true,
                    phase = ReaderDocumentPhase.Ready,
                ),
            canReplaceReadState = true,
        )

    private companion object {
        const val ID = "abcdef01-0000-4000-8000-000000000001"
        const val TAG_1 = "abcdef01-0000-4000-8000-0000000000a1"
        const val TAG_2 = "abcdef01-0000-4000-8000-0000000000a2"
        const val COLLECTION_ID = "abcdef01-0000-4000-8000-0000000000c1"
        val COLLECTION =
            LibraryCollectionSummary(
                collectionId = COLLECTION_ID,
                itemCount = 0,
                name = "Reading",
                updatedAt = Instant.parse("2026-08-29T00:00:00Z"),
            )
    }
}
