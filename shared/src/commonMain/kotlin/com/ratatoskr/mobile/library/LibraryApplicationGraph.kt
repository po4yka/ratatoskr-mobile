package com.ratatoskr.mobile.library

import com.ratatoskr.mobile.api.generated.model.LibraryCollectionItem
import com.ratatoskr.mobile.api.generated.model.LibraryCollectionSummary
import com.ratatoskr.mobile.api.generated.model.LibraryItem
import com.ratatoskr.mobile.api.generated.model.LibraryTagSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class LibraryApplicationGraph(
    repository: LibraryRepository,
    private val requests: LibraryContentRequests,
    val access: StateFlow<LibraryAccess>,
    private val scope: CoroutineScope,
) {
    val listStore = LibraryListStore(repository, access, scope)
    val searchStore = LibrarySearchStore(repository, access, scope)
    val tags =
        LibraryPagedStore<LibraryTagSummary>(access, scope) { offset ->
            requests.call { tags(it, offset) }.map { LibrarySlice(null, it.items, it.hasMore) }
        }
    val collections =
        LibraryPagedStore<LibraryCollectionSummary>(access, scope) { offset ->
            requests.call { collections(it, offset) }.map { LibrarySlice(null, it.items, it.hasMore) }
        }
    val readerStore = LibraryReaderStore(requests, repository, access, scope, onTagsChanged = tags::refresh)
    val organizeStore = LibraryOrganizeStore(requests, access, scope, ::refreshAfter)
    private var openTag: Pair<String, LibraryPagedStore<LibraryItem>>? = null
    private var openCollection: Pair<String, LibraryPagedStore<LibraryCollectionItem>>? = null

    init {
        scope.launch {
            access.collect { current ->
                if (current == LibraryAccess.PairingRequired) forgetAccount()
            }
        }
    }

    /** The items of one tag. The store of the last opened tag is kept, so that an ended session can clear it. */
    fun tagItems(tagId: String): LibraryPagedStore<LibraryItem> {
        openTag?.let { (id, store) -> if (id == tagId) return store }
        val store =
            LibraryPagedStore<LibraryItem>(access, scope) { offset ->
                requests.call { tagItems(it, tagId, offset) }.map { LibrarySlice(null, it.items, it.hasMore) }
            }
        openTag = tagId to store
        return store
    }

    fun collectionItems(collectionId: String): LibraryPagedStore<LibraryCollectionItem> {
        openCollection?.let { (id, store) -> if (id == collectionId) return store }
        val store =
            LibraryPagedStore<LibraryCollectionItem>(access, scope) { offset ->
                requests.call { collectionItems(it, collectionId, offset) }.map { LibrarySlice(it.name, it.items, it.hasMore) }
            }
        openCollection = collectionId to store
        return store
    }

    private fun refreshAfter(command: OrganizeCommand) {
        when (command) {
            is OrganizeCommand.CreateTag, is OrganizeCommand.RenameTag, is OrganizeCommand.DeleteTag -> tags.refresh()
            else -> {
                collections.refresh()
                openCollection?.second?.takeIf { it.state.value is LibraryPagedState.Content }?.refresh()
            }
        }
    }

    /** What one account read must not be visible to the next one. */
    private fun forgetAccount() {
        if (listStore.state.value != LibraryListState.Idle) listStore.refresh()
        searchStore.updateQuery("")
        tags.endSession()
        collections.endSession()
        openTag?.second?.endSession()
        openCollection?.second?.endSession()
        readerStore.endSession()
        organizeStore.clear()
    }
}

internal fun <T, R> LibraryRepositoryResult<T>.map(transform: (T) -> R): LibraryRepositoryResult<R> =
    when (this) {
        is LibraryRepositoryResult.Success -> LibraryRepositoryResult.Success(transform(value))
        LibraryRepositoryResult.Unauthorized -> LibraryRepositoryResult.Unauthorized
        LibraryRepositoryResult.NotFoundOrNotOwned -> LibraryRepositoryResult.NotFoundOrNotOwned
        is LibraryRepositoryResult.Refused -> this
        is LibraryRepositoryResult.Unavailable -> this
    }
