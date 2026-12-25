package com.ratatoskr.mobile.library

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile

/** Why a live library screen has nothing to show. */
enum class LibraryUnavailability {
    CapabilityUnavailable,
    RePairingRequired,
    NotFound,
    Offline,
    Failed,
}

data class LibrarySlice<T>(
    val title: String?,
    val items: List<T>,
    val hasMore: Boolean,
)

sealed interface LibraryPagedState<out T> {
    data object Idle : LibraryPagedState<Nothing>

    data object Loading : LibraryPagedState<Nothing>

    data class Unavailable(
        val reason: LibraryUnavailability,
    ) : LibraryPagedState<Nothing>

    data class Content<T>(
        val title: String?,
        val items: List<T>,
        val hasMore: Boolean,
        val loadingMore: Boolean = false,
        val nextPageFailed: Boolean = false,
    ) : LibraryPagedState<T>
}

/**
 * One live list of the library that is read page by page. Answers come on other threads than the questions, so
 * an answer is compared with the last question in the same step that shows it.
 */
class LibraryPagedStore<T>(
    private val access: StateFlow<LibraryAccess>,
    private val scope: CoroutineScope,
    private val load: suspend (offset: Int) -> LibraryRepositoryResult<LibrarySlice<T>>,
) {
    private val mutableState = MutableStateFlow<LibraryPagedState<T>>(LibraryPagedState.Idle)
    val state: StateFlow<LibraryPagedState<T>> = mutableState.asStateFlow()

    @Volatile private var generation = 0

    /** Reads the list from its start. Rows that are already shown stay until the answer replaces them. */
    fun refresh() {
        generation += 1
        val requested = generation
        val unavailability = access.value.unavailability()
        if (unavailability != null) {
            mutableState.value = LibraryPagedState.Unavailable(unavailability)
            return
        }
        mutableState.update { current ->
            if (requested != generation || current is LibraryPagedState.Content) current else LibraryPagedState.Loading
        }
        scope.launch {
            val result = load(0)
            mutableState.update { current ->
                when {
                    requested != generation -> current
                    result is LibraryRepositoryResult.Success ->
                        LibraryPagedState.Content(result.value.title, result.value.items, result.value.hasMore)
                    else -> LibraryPagedState.Unavailable(result.unavailability())
                }
            }
        }
    }

    fun loadMore() {
        val requested = generation
        val shown = mutableState.value as? LibraryPagedState.Content ?: return
        if (!shown.hasMore || shown.loadingMore) return
        if (!mutableState.compareAndSet(shown, shown.copy(loadingMore = true, nextPageFailed = false))) return loadMore()
        scope.launch {
            val result = load(shown.items.size)
            mutableState.update { current ->
                if (requested != generation || current !is LibraryPagedState.Content) return@update current
                when (result) {
                    is LibraryRepositoryResult.Success ->
                        shown.copy(
                            items = shown.items + result.value.items,
                            // An empty page that promises more would repeat for ever.
                            hasMore = result.value.hasMore && result.value.items.isNotEmpty(),
                            nextPageFailed = false,
                        )
                    LibraryRepositoryResult.Unauthorized ->
                        LibraryPagedState.Unavailable(LibraryUnavailability.RePairingRequired)
                    else -> shown.copy(nextPageFailed = true)
                }
            }
        }
    }

    /** Removes what the ended session read. A list that was never read stays idle. */
    fun endSession() {
        generation += 1
        if (mutableState.value == LibraryPagedState.Idle) return
        mutableState.value = LibraryPagedState.Unavailable(LibraryUnavailability.RePairingRequired)
    }
}

/** Null when the library can be read. */
internal fun LibraryAccess.unavailability(): LibraryUnavailability? =
    when (this) {
        LibraryAccess.PairingRequired -> LibraryUnavailability.RePairingRequired
        LibraryAccess.CapabilityUnavailable -> LibraryUnavailability.CapabilityUnavailable
        is LibraryAccess.Available -> null
    }

internal fun LibraryRepositoryResult<*>.unavailability(): LibraryUnavailability =
    when (this) {
        LibraryRepositoryResult.Unauthorized -> LibraryUnavailability.RePairingRequired
        LibraryRepositoryResult.NotFoundOrNotOwned -> LibraryUnavailability.NotFound
        is LibraryRepositoryResult.Unavailable ->
            if (retryable) LibraryUnavailability.Offline else LibraryUnavailability.Failed
        is LibraryRepositoryResult.Refused, is LibraryRepositoryResult.Success -> LibraryUnavailability.Failed
    }
