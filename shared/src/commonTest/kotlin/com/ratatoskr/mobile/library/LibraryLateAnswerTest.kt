package com.ratatoskr.mobile.library

import com.ratatoskr.mobile.api.generated.model.LibraryAnalysis
import com.ratatoskr.mobile.api.generated.model.LibraryItem
import com.ratatoskr.mobile.api.generated.model.LibraryPage
import com.ratatoskr.mobile.api.generated.model.ReadState
import com.ratatoskr.mobile.api.generated.model.ReadStateResource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Answers come on other threads than the questions. A question can therefore come while a store puts the answer
 * to an earlier question together. The answers here ask it at that moment, when the store reads them.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LibraryLateAnswerTest {
    private val access =
        MutableStateFlow<LibraryAccess>(LibraryAccess.Available(canReplaceReadState = true))

    @Test
    fun a_next_page_does_not_bring_back_a_list_whose_session_ends_meanwhile() =
        runTest {
            lateinit var store: LibraryPagedStore<Int>
            store =
                LibraryPagedStore(access, this) { offset ->
                    val items = if (offset == 0) listOf(1) else InterruptingList(listOf(2)) { store.endSession() }
                    LibraryRepositoryResult.Success(LibrarySlice(null, items, hasMore = true))
                }
            store.refresh()
            advanceUntilIdle()

            store.loadMore()
            advanceUntilIdle()

            assertEquals(LibraryPagedState.Unavailable(LibraryUnavailability.RePairingRequired), store.state.value)
        }

    @Test
    fun results_do_not_replace_a_query_that_changes_meanwhile() =
        runTest {
            lateinit var store: LibrarySearchStore
            val repository = SearchRepository { page(InterruptingList(listOf(item(it))) { store.updateQuery("new") }, it) }
            store = LibrarySearchStore(repository, access, this)
            store.updateQuery("old")

            store.submit()
            advanceUntilIdle()

            assertEquals(LibrarySearchState.Idle("new"), store.state.value)
        }

    @Test
    fun a_next_page_of_results_does_not_replace_a_query_that_changes_meanwhile() =
        runTest {
            lateinit var store: LibrarySearchStore
            val repository =
                SearchRepository { offset ->
                    val items = listOf(item(offset))
                    page(if (offset == 0) items else InterruptingList(items) { store.updateQuery("new") }, offset)
                }
            store = LibrarySearchStore(repository, access, this)
            store.updateQuery("old")
            store.submit()
            advanceUntilIdle()

            store.loadMore()
            advanceUntilIdle()

            assertEquals(LibrarySearchState.Idle("new"), store.state.value)
        }

    @Test
    fun an_analysis_does_not_show_after_its_session_ends_meanwhile() =
        runTest {
            val api = ScriptedLibraryContentApi()
            val store = reader(api, this)
            val read = analysis()
            api.answer("analysis") {
                PlatformLibraryResult.Success(read.copy(result = InterruptingMap(read.result) { store.endSession() }))
            }

            store.load(LIBRARY_ANALYSIS)
            advanceUntilIdle()

            assertEquals(LibraryReaderState.Unavailable(LibraryUnavailability.RePairingRequired), store.state.value)
            assertEquals(listOf("analysis"), api.calls)
        }

    @Test
    fun an_analysis_does_not_show_when_another_one_opens_meanwhile() =
        runTest {
            val api = ScriptedLibraryContentApi()
            val store = reader(api, backgroundScope)
            val read = analysis()
            api.answer("analysis") {
                api.answer("analysis") { CompletableDeferred<Nothing>().await() }
                val result = InterruptingMap(read.result) { store.load("00000000-0000-4000-8000-000000000099") }
                PlatformLibraryResult.Success(read.copy(result = result))
            }

            store.load(LIBRARY_ANALYSIS)
            runCurrent()

            assertIs<LibraryReaderState.Loading>(store.state.value)
        }

    @Test
    fun a_document_part_does_not_enter_an_analysis_that_opens_meanwhile() =
        runTest {
            val api = ScriptedLibraryContentApi()
            val store = reader(api, this)
            api.answer("analysis") { PlatformLibraryResult.Success(analysis()) }
            api.answer("document 0") {
                api.answer("document 0") { PlatformLibraryResult.Success(document(listOf(entry("new")))) }
                val old = InterruptingList(listOf(entry("old"))) { store.load(LIBRARY_ANALYSIS) }
                PlatformLibraryResult.Success(document(old))
            }

            store.load(LIBRARY_ANALYSIS)
            advanceUntilIdle()

            val shown = assertIs<LibraryReaderState.Content>(store.state.value)
            assertEquals(listOf(DocumentBlock(true, BlockContent.Paragraph("new"))), shown.document.blocks)
        }

    @Test
    fun a_recent_list_that_comes_after_the_session_ended_does_not_show() =
        runTest {
            val late = CompletableDeferred<LibraryRepositoryResult<LibraryPage>>()
            val store = LibraryListStore(RecentRepository(recent = { late.await() }), access, this)
            store.refresh()
            advanceUntilIdle()

            access.value = LibraryAccess.PairingRequired
            store.refresh()
            assertEquals(LibraryListState.RePairingRequired, store.state.value)
            late.complete(page(listOf(item(0)), 0))
            advanceUntilIdle()

            assertEquals(LibraryListState.RePairingRequired, store.state.value)
        }

    @Test
    fun a_changed_read_state_that_comes_after_the_session_ended_shows_nothing() =
        runTest {
            val late = CompletableDeferred<LibraryRepositoryResult<ReadStateResource>>()
            val repository = RecentRepository(recent = { page(listOf(item(0)), 0) }, change = { late.await() })
            val store = LibraryListStore(repository, access, this)
            store.refresh()
            advanceUntilIdle()
            store.replaceReadState(id(0), ReadState.READ)
            advanceUntilIdle()

            access.value = LibraryAccess.PairingRequired
            store.refresh()
            late.complete(LibraryRepositoryResult.Success(ReadStateResource(ReadState.READ)))
            advanceUntilIdle()

            assertEquals(LibraryListState.RePairingRequired, store.state.value)
        }

    private fun reader(
        api: PlatformLibraryContentApi,
        scope: CoroutineScope,
    ) = LibraryReaderStore(
        requests = LibraryContentRequests(api, SyntheticAuthorization),
        repository = ReadStateOnlyRepository(),
        access = access,
        scope = scope,
    )

    private fun analysis(): LibraryAnalysis = Json.decodeFromString(libraryAnalysisJson())

    private fun document(entries: List<JsonObject>) = LibraryDocument(LIBRARY_ANALYSIS, entries, nextOffset = null)

    private fun entry(text: String) =
        Json.parseToJsonElement(
            """{"block_id":"b","kind":"paragraph","in_context":true,"continues":false,"text":"$text"}""",
        ) as JsonObject

    private fun id(index: Int) = "00000000-0000-4000-8000-00000000000$index"

    private fun item(index: Int) =
        LibraryItem(
            analysisId = id(index),
            documentId = "document",
            readState = ReadState.UNREAD,
            title = "Item $index",
            snippet = null,
        )

    private fun page(
        items: List<LibraryItem>,
        offset: Int,
    ) = LibraryRepositoryResult.Success(LibraryPage(hasMore = true, items = items, limit = 25, offset = offset))

    private class SearchRepository(
        private val answer: (offset: Int) -> LibraryRepositoryResult<LibraryPage>,
    ) : LibraryRepository {
        override suspend fun recent(): LibraryRepositoryResult<LibraryPage> = error("not used")

        override suspend fun search(
            query: String,
            limit: Int,
            offset: Int,
        ) = answer(offset)

        override suspend fun replaceReadState(
            analysisId: String,
            readState: ReadState,
        ): LibraryRepositoryResult<ReadStateResource> = error("not used")
    }

    private class RecentRepository(
        private val recent: suspend () -> LibraryRepositoryResult<LibraryPage>,
        private val change: suspend () -> LibraryRepositoryResult<ReadStateResource> = { error("not used") },
    ) : LibraryRepository {
        override suspend fun recent() = recent.invoke()

        override suspend fun replaceReadState(
            analysisId: String,
            readState: ReadState,
        ) = change()
    }

    /** Runs [question] once, when somebody reads the items. */
    private class InterruptingList<T>(
        private val items: List<T>,
        private val question: () -> Unit,
    ) : AbstractList<T>() {
        private var asked = false

        override val size get() = items.size

        override fun get(index: Int): T {
            if (!asked) {
                asked = true
                question()
            }
            return items[index]
        }
    }

    /** Runs [question] once, when somebody reads a value. */
    private class InterruptingMap(
        private val fields: Map<String, JsonElement>,
        private val question: () -> Unit,
    ) : Map<String, JsonElement> by fields {
        private var asked = false

        override fun get(key: String): JsonElement? {
            if (!asked) {
                asked = true
                question()
            }
            return fields[key]
        }
    }
}
