package com.ratatoskr.mobile.library

import com.ratatoskr.mobile.api.generated.model.LibraryAnalysis
import com.ratatoskr.mobile.api.generated.model.LibraryFavorite
import com.ratatoskr.mobile.api.generated.model.LibraryTag
import com.ratatoskr.mobile.api.generated.model.ReadState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryReaderStoreTest {
    private val api = ScriptedLibraryContentApi()

    @Test
    fun live_analysis_and_the_first_page_of_its_document_are_shown() =
        runTest {
            answerAnalysis()
            api.answer("document 0") { PlatformLibraryResult.Success(document("one", next = 1)) }
            val store = store()

            store.load(LIBRARY_ANALYSIS)
            advanceUntilIdle()

            val content = content(store)
            assertEquals("Title", content.analysis.title)
            assertEquals("https://example.test/a", content.analysis.sourceUrl)
            assertEquals("Summary", content.analysis.result?.summary)
            assertEquals(ReaderDocument(paragraphs("one"), hasMore = true, ReaderDocumentPhase.Ready), content.document)
        }

    @Test
    fun next_document_page_joins_a_block_that_the_page_cut() =
        runTest {
            answerAnalysis()
            api.answer("document 0") { PlatformLibraryResult.Success(document("one ", next = 7, continues = true)) }
            api.answer("document 7") { PlatformLibraryResult.Success(document("two", next = null)) }
            val store = store()
            store.load(LIBRARY_ANALYSIS)
            advanceUntilIdle()

            store.loadMoreDocument()
            store.loadMoreDocument()
            advanceUntilIdle()
            store.loadMoreDocument()
            advanceUntilIdle()

            assertEquals(
                ReaderDocument(paragraphs("one two"), hasMore = false, ReaderDocumentPhase.Ready),
                content(store).document,
            )
            assertEquals(listOf("analysis", "document 0", "document 7"), api.calls)
        }

    @Test
    fun document_failure_keeps_the_analysis_and_offline_can_be_retried() =
        runTest {
            answerAnalysis()
            api.answer("document 0") { PlatformLibraryResult.Unavailable(retryable = true) }
            val store = store()
            store.load(LIBRARY_ANALYSIS)
            advanceUntilIdle()
            assertEquals(ReaderDocumentPhase.Offline, content(store).document.phase)

            api.answer("document 0") { PlatformLibraryResult.Success(document("one", next = null)) }
            store.loadMoreDocument()
            advanceUntilIdle()

            assertEquals(paragraphs("one"), content(store).document.blocks)
        }

    @Test
    fun unavailable_states_are_told_apart() =
        runTest {
            val store = store()
            mapOf(
                PlatformLibraryResult.NotFoundOrNotOwned to LibraryUnavailability.NotFound,
                PlatformLibraryResult.Unauthorized to LibraryUnavailability.RePairingRequired,
                PlatformLibraryResult.Unavailable(retryable = true) to LibraryUnavailability.Offline,
                PlatformLibraryResult.Unavailable(retryable = false) to LibraryUnavailability.Failed,
            ).forEach { (answer, reason) ->
                api.answer("analysis") { answer }
                store.load(LIBRARY_ANALYSIS)
                advanceUntilIdle()
                assertEquals(LibraryReaderState.Unavailable(reason), store.state.value)
            }
        }

    @Test
    fun missing_capability_or_session_sends_no_request() =
        runTest {
            mapOf(
                LibraryAccess.CapabilityUnavailable to LibraryUnavailability.CapabilityUnavailable,
                LibraryAccess.PairingRequired to LibraryUnavailability.RePairingRequired,
            ).forEach { (access, reason) ->
                val store = store(access)
                store.load(LIBRARY_ANALYSIS)
                advanceUntilIdle()
                assertEquals(LibraryReaderState.Unavailable(reason), store.state.value)
            }
            assertEquals(emptyList(), api.calls)
        }

    @Test
    fun answer_after_the_session_ended_changes_nothing() =
        runTest {
            val late = CompletableDeferred<PlatformLibraryResult<LibraryAnalysis>>()
            api.answer("analysis") { late.await() }
            val store = store()
            store.load(LIBRARY_ANALYSIS)
            advanceUntilIdle()
            store.endSession()

            val first = late.complete(PlatformLibraryResult.Success(analysis()))
            advanceUntilIdle()

            assertEquals(true, first)
            assertEquals(LibraryReaderState.Unavailable(LibraryUnavailability.RePairingRequired), store.state.value)
        }

    @Test
    fun favorite_read_state_and_tags_change_only_after_platform_confirmed() =
        runTest {
            val store = loaded()
            val pending = CompletableDeferred<Unit>()
            api.answer("favorite true") {
                pending.await()
                PlatformLibraryResult.Success(LibraryFavorite(true))
            }

            store.replaceFavorite(true)
            store.replaceFavorite(true)
            advanceUntilIdle()
            assertEquals(false, content(store).analysis.favorite)
            assertEquals(true, content(store).changing)
            val released = pending.complete(Unit)
            advanceUntilIdle()
            assertEquals(true, released)
            assertEquals(true, content(store).analysis.favorite)
            assertEquals(1, api.calls.count { it == "favorite true" })

            store.replaceReadState(ReadState.READ)
            advanceUntilIdle()
            assertEquals(ReadState.READ, content(store).analysis.readState)

            api.answer("set tag $LIBRARY_TAG_2 true") { PlatformLibraryResult.Success(Unit) }
            store.setTag(LibraryTag(name = "Another", tagId = LIBRARY_TAG_2), included = true)
            advanceUntilIdle()
            assertEquals(listOf("Another", "Own"), content(store).analysis.tags.map { it.name })

            api.answer("set tag $LIBRARY_TAG false") { PlatformLibraryResult.Success(Unit) }
            store.setTag(LibraryTag(name = "Own", tagId = LIBRARY_TAG), included = false)
            advanceUntilIdle()
            assertEquals(listOf("Another"), content(store).analysis.tags.map { it.name })
            assertEquals(false, content(store).changing)
        }

    @Test
    fun new_tag_is_created_and_then_added() =
        runTest {
            var tagChanges = 0
            val store = loaded { tagChanges += 1 }
            api.answer("create tag New") { PlatformLibraryResult.Success(LibraryTag(name = "New", tagId = LIBRARY_TAG_2)) }
            api.answer("set tag $LIBRARY_TAG_2 true") { PlatformLibraryResult.Success(Unit) }

            store.createTag("  New ")
            advanceUntilIdle()

            assertEquals(listOf("New", "Own"), content(store).analysis.tags.map { it.name })
            assertEquals(1, tagChanges)
        }

    @Test
    fun refused_changes_keep_the_confirmed_data_and_name_the_reason() =
        runTest {
            val store = loaded()
            val before = content(store).analysis
            api.answer("create tag Used") { PlatformLibraryResult.Refused(LibraryRefusal.NameTaken) }
            api.answer("set tag $LIBRARY_TAG_2 true") { PlatformLibraryResult.Refused(LibraryRefusal.TagLimitReached) }
            api.answer("favorite true") { PlatformLibraryResult.Unavailable(retryable = true, outcomeUnknown = true) }

            store.createTag("x".repeat(129))
            assertEquals(LibraryMutationError.InvalidName, content(store).error)
            store.createTag("Used")
            advanceUntilIdle()
            assertEquals(LibraryMutationError.NameTaken, content(store).error)
            store.setTag(LibraryTag(name = "Another", tagId = LIBRARY_TAG_2), included = true)
            advanceUntilIdle()
            assertEquals(LibraryMutationError.TagLimitReached, content(store).error)
            store.replaceFavorite(true)
            advanceUntilIdle()

            assertEquals(LibraryMutationError.OutcomeUnknown, content(store).error)
            assertEquals(before, content(store).analysis)
        }

    private fun answerAnalysis() = api.answer("analysis") { PlatformLibraryResult.Success(analysis()) }

    private fun TestScope.loaded(onTagsChanged: () -> Unit = {}): LibraryReaderStore {
        answerAnalysis()
        api.answer("document 0") { PlatformLibraryResult.Success(document("one", next = null)) }
        return store(onTagsChanged = onTagsChanged).also {
            it.load(LIBRARY_ANALYSIS)
            advanceUntilIdle()
        }
    }

    private fun TestScope.store(
        access: LibraryAccess = LibraryAccess.Available(canReplaceReadState = true),
        onTagsChanged: () -> Unit = {},
    ) = LibraryReaderStore(
        requests = LibraryContentRequests(api, SyntheticAuthorization),
        repository = ReadStateOnlyRepository(),
        access = MutableStateFlow(access),
        scope = this,
        onTagsChanged = onTagsChanged,
    )

    private fun content(store: LibraryReaderStore) = assertIs<LibraryReaderState.Content>(store.state.value)

    private fun analysis(): LibraryAnalysis = Json.decodeFromString(libraryAnalysisJson())

    private fun document(
        text: String,
        next: Long?,
        continues: Boolean = false,
    ) = LibraryDocument(
        analysisId = LIBRARY_ANALYSIS,
        entries =
            listOf(
                Json.parseToJsonElement(
                    """{"block_id":"b","kind":"paragraph","in_context":true,"continues":$continues,"text":"$text"}""",
                ) as JsonObject,
            ),
        nextOffset = next,
    )

    private fun paragraphs(vararg texts: String) = texts.map { DocumentBlock(true, BlockContent.Paragraph(it)) }
}
