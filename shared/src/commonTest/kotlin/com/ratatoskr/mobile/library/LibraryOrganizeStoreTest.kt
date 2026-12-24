package com.ratatoskr.mobile.library

import com.ratatoskr.mobile.api.generated.model.LibraryAnalysis
import com.ratatoskr.mobile.api.generated.model.LibraryCollection
import com.ratatoskr.mobile.api.generated.model.LibraryCollectionItem
import com.ratatoskr.mobile.api.generated.model.LibraryCollectionItemPage
import com.ratatoskr.mobile.api.generated.model.LibraryCollectionPage
import com.ratatoskr.mobile.api.generated.model.LibraryCollectionSummary
import com.ratatoskr.mobile.api.generated.model.LibraryPage
import com.ratatoskr.mobile.api.generated.model.LibraryTag
import com.ratatoskr.mobile.api.generated.model.LibraryTagPage
import com.ratatoskr.mobile.api.generated.model.LibraryTagSummary
import com.ratatoskr.mobile.api.generated.model.ReadState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryOrganizeStoreTest {
    private val api = ScriptedLibraryContentApi()
    private val access = MutableStateFlow<LibraryAccess>(LibraryAccess.Available(canReplaceReadState = true))

    @Test
    fun list_pages_are_added_in_order_and_requested_once() =
        runTest {
            api.answer("tags 0") { tagPage(listOf("a", "b"), hasMore = true) }
            api.answer("tags 2") { tagPage(listOf("c"), hasMore = false, offset = 2) }
            val tags = graph().tags

            tags.refresh()
            runCurrent()
            tags.loadMore()
            tags.loadMore()
            runCurrent()
            tags.loadMore()
            runCurrent()

            val content = assertIs<LibraryPagedState.Content<LibraryTagSummary>>(tags.state.value)
            assertEquals(listOf("a", "b", "c"), content.items.map { it.name })
            assertEquals(false, content.hasMore)
            assertEquals(listOf("tags 0", "tags 2"), api.calls)
        }

    @Test
    fun failed_next_page_keeps_the_rows_and_can_be_retried() =
        runTest {
            api.answer("tags 0") { tagPage(listOf("a"), hasMore = true) }
            api.answer("tags 1") { PlatformLibraryResult.Unavailable(retryable = true) }
            val tags = graph().tags
            tags.refresh()
            runCurrent()

            tags.loadMore()
            runCurrent()

            val failed = assertIs<LibraryPagedState.Content<LibraryTagSummary>>(tags.state.value)
            assertEquals(listOf("a"), failed.items.map { it.name })
            assertEquals(true, failed.nextPageFailed && failed.hasMore && !failed.loadingMore)
        }

    @Test
    fun created_tag_appears_from_platform_and_not_from_the_field() =
        runTest {
            api.answer("tags 0") { tagPage(emptyList(), hasMore = false) }
            api.answer("create tag New") { PlatformLibraryResult.Success(LibraryTag(name = "New", tagId = LIBRARY_TAG)) }
            val graph = graph()
            graph.tags.refresh()
            runCurrent()
            api.answer("tags 0") { tagPage(listOf("New"), hasMore = false) }

            graph.organizeStore.run(OrganizeCommand.CreateTag(" New "))
            runCurrent()

            assertEquals(listOf("tags 0", "create tag New", "tags 0"), api.calls)
            assertEquals(OrganizeState(completed = OrganizeCommand.CreateTag(" New ")), graph.organizeStore.state.value)
            assertEquals(
                listOf("New"),
                assertIs<LibraryPagedState.Content<LibraryTagSummary>>(graph.tags.state.value).items.map { it.name },
            )
        }

    @Test
    fun invalid_name_sends_nothing_and_a_used_name_is_named() =
        runTest {
            api.answer("rename collection Used") { PlatformLibraryResult.Refused(LibraryRefusal.NameTaken) }
            val organize = graph().organizeStore

            listOf(
                OrganizeCommand.CreateTag("  "),
                OrganizeCommand.CreateTag("x".repeat(129)),
                OrganizeCommand.CreateCollection("x".repeat(257)),
                OrganizeCommand.RenameTag(LIBRARY_TAG, "a\u0000b"),
            ).forEach { command ->
                organize.run(command)
                runCurrent()
                assertEquals(LibraryMutationError.InvalidName, organize.state.value.failure)
            }
            assertEquals(emptyList(), api.calls)

            organize.run(OrganizeCommand.RenameCollection(LIBRARY_COLLECTION, "Used"))
            runCurrent()
            assertEquals(LibraryMutationError.NameTaken, organize.state.value.failure)
        }

    @Test
    fun removed_item_leaves_the_open_collection_after_confirmation() =
        runTest {
            api.answer("collection items 0") { itemPage(listOf("a", "b")) }
            api.answer("collections 0") { collectionPage() }
            api.answer("set collection item false") { PlatformLibraryResult.Success(Unit) }
            val graph = graph()
            val items = graph.collectionItems(LIBRARY_COLLECTION)
            items.refresh()
            runCurrent()
            api.answer("collection items 0") { itemPage(listOf("b")) }

            graph.organizeStore.run(OrganizeCommand.RemoveFromCollection(LIBRARY_COLLECTION, LIBRARY_ANALYSIS))
            runCurrent()

            val content = assertIs<LibraryPagedState.Content<LibraryCollectionItem>>(items.state.value)
            assertEquals("Reading", content.title)
            assertEquals(listOf("b"), content.items.map { it.title })
        }

    @Test
    fun collection_commands_reach_platform_and_refresh_the_list() =
        runTest {
            api.answer("collections 0") { collectionPage() }
            api.answer("create collection Reading") {
                PlatformLibraryResult.Success(LibraryCollection(collectionId = LIBRARY_COLLECTION, name = "Reading"))
            }
            api.answer("set collection item true") { PlatformLibraryResult.Success(Unit) }
            api.answer("delete collection") { PlatformLibraryResult.Success(Unit) }
            val organize = graph().organizeStore

            listOf(
                OrganizeCommand.CreateCollection("Reading"),
                OrganizeCommand.AddToCollection(LIBRARY_COLLECTION, LIBRARY_ANALYSIS),
                OrganizeCommand.DeleteCollection(LIBRARY_COLLECTION),
            ).forEach { command ->
                organize.run(command)
                runCurrent()
                assertEquals(command, organize.state.value.completed)
            }

            assertEquals(3, api.calls.count { it == "collections 0" })
        }

    @Test
    fun ended_session_clears_what_the_account_read_on_every_open_screen() =
        runTest {
            api.answer("tags 0") { tagPage(listOf("private"), hasMore = false) }
            api.answer("tag items 0") {
                PlatformLibraryResult.Success(LibraryPage(hasMore = false, items = emptyList(), limit = 100, offset = 0))
            }
            api.answer("collection items 0") { itemPage(listOf("private")) }
            api.answer("analysis") {
                PlatformLibraryResult.Success(Json.decodeFromString<LibraryAnalysis>(libraryAnalysisJson()))
            }
            api.answer("document 0") { PlatformLibraryResult.Unavailable(retryable = false) }
            val graph = graph()
            val tagItems = graph.tagItems(LIBRARY_TAG)
            val collectionItems = graph.collectionItems(LIBRARY_COLLECTION)
            graph.tags.refresh()
            tagItems.refresh()
            collectionItems.refresh()
            graph.readerStore.load(LIBRARY_ANALYSIS)
            runCurrent()
            assertIs<LibraryPagedState.Content<*>>(tagItems.state.value)
            val sent = api.calls.size

            access.value = LibraryAccess.PairingRequired
            runCurrent()

            val ended = LibraryUnavailability.RePairingRequired
            listOf(graph.tags, tagItems, collectionItems).forEach {
                assertEquals(LibraryPagedState.Unavailable(ended), it.state.value)
            }
            assertEquals(LibraryReaderState.Unavailable(ended), graph.readerStore.state.value)
            graph.tags.refresh()
            runCurrent()
            assertEquals(sent, api.calls.size)
        }

    private fun TestScope.graph() =
        LibraryApplicationGraph(
            repository = ReadStateOnlyRepository(),
            requests = LibraryContentRequests(api, SyntheticAuthorization),
            access = access,
            scope = backgroundScope,
        )

    private fun tagPage(
        names: List<String>,
        hasMore: Boolean,
        offset: Int = 0,
    ) = PlatformLibraryResult.Success(
        LibraryTagPage(
            hasMore = hasMore,
            items = names.map { LibraryTagSummary(itemCount = 1, name = it, tagId = LIBRARY_TAG) },
            limit = 100,
            offset = offset,
        ),
    )

    private fun collectionPage() =
        PlatformLibraryResult.Success(
            LibraryCollectionPage(
                hasMore = false,
                items =
                    listOf(
                        LibraryCollectionSummary(
                            collectionId = LIBRARY_COLLECTION,
                            itemCount = 1,
                            name = "Reading",
                            updatedAt = Instant.parse("2026-08-29T00:00:00Z"),
                        ),
                    ),
                limit = 100,
                offset = 0,
            ),
        )

    private fun itemPage(titles: List<String>) =
        PlatformLibraryResult.Success(
            LibraryCollectionItemPage(
                hasMore = false,
                itemCount = titles.size,
                items =
                    titles.mapIndexed { index, title ->
                        LibraryCollectionItem(
                            documentId = "opaque",
                            position = index,
                            analysisId = LIBRARY_ANALYSIS,
                            readState = ReadState.UNREAD,
                            title = title,
                        )
                    },
                limit = 100,
                name = "Reading",
                offset = 0,
            ),
        )
}
