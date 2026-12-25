package com.ratatoskr.mobile.library

import com.ratatoskr.mobile.api.generated.model.LibraryAnalysis
import com.ratatoskr.mobile.api.generated.model.LibraryTag
import com.ratatoskr.mobile.api.generated.model.ReadState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

data class AnalysisPresentation(
    val analysisId: String,
    val title: String?,
    val sourceUrl: String?,
    val analyzedAt: String,
    val provider: String,
    val model: String,
    /** Null when the version of the result is unknown to this app. */
    val result: AnalysisResultView?,
    val tags: List<LibraryTag>,
    val readState: ReadState,
    val favorite: Boolean,
)

enum class ReaderDocumentPhase { Loading, Ready, Offline, Failed }

data class ReaderDocument(
    val blocks: List<DocumentBlock> = emptyList(),
    val hasMore: Boolean = false,
    val phase: ReaderDocumentPhase = ReaderDocumentPhase.Loading,
)

sealed interface LibraryReaderState {
    data object Idle : LibraryReaderState

    data object Loading : LibraryReaderState

    data class Unavailable(
        val reason: LibraryUnavailability,
    ) : LibraryReaderState

    data class Content(
        val analysis: AnalysisPresentation,
        val document: ReaderDocument,
        val canReplaceReadState: Boolean,
        val changing: Boolean = false,
        val error: LibraryMutationError? = null,
    ) : LibraryReaderState
}

/** One analysis with its document, and what the user keeps about it. */
class LibraryReaderStore(
    private val requests: LibraryContentRequests,
    private val repository: LibraryRepository,
    private val access: StateFlow<LibraryAccess>,
    private val scope: CoroutineScope,
    private val onTagsChanged: () -> Unit = {},
) {
    private val mutableState = MutableStateFlow<LibraryReaderState>(LibraryReaderState.Idle)
    val state: StateFlow<LibraryReaderState> = mutableState.asStateFlow()

    private var generation = 0
    private var entries = emptyList<JsonObject>()
    private var nextOffset: Long? = null

    fun load(analysisId: String) {
        generation += 1
        entries = emptyList()
        nextOffset = 0
        val unavailability = access.value.unavailability()
        if (unavailability != null) {
            mutableState.value = LibraryReaderState.Unavailable(unavailability)
            return
        }
        mutableState.value = LibraryReaderState.Loading
        val requested = generation
        scope.launch {
            val result = requests.call { analysis(it, analysisId) }
            if (requested != generation) return@launch
            if (result is LibraryRepositoryResult.Success) {
                mutableState.value =
                    LibraryReaderState.Content(
                        analysis = result.value.presentation(),
                        document = ReaderDocument(),
                        canReplaceReadState =
                            (access.value as? LibraryAccess.Available)?.canReplaceReadState == true,
                    )
                loadDocumentPage(analysisId, requested)
            } else {
                mutableState.value = LibraryReaderState.Unavailable(result.unavailability())
            }
        }
    }

    /** Reads the next part of the document, or the same part again after the network failed. */
    fun loadMoreDocument() {
        val shown = mutableState.value as? LibraryReaderState.Content ?: return
        val phase = shown.document.phase
        val wanted = phase == ReaderDocumentPhase.Offline || (phase == ReaderDocumentPhase.Ready && nextOffset != null)
        if (!wanted) return
        mutableState.value = shown.copy(document = shown.document.copy(phase = ReaderDocumentPhase.Loading))
        val requested = generation
        scope.launch { loadDocumentPage(shown.analysis.analysisId, requested) }
    }

    fun replaceFavorite(favorite: Boolean) =
        change(
            request = { id -> requests.call { replaceFavorite(it, id, favorite) } },
            confirmed = { copy(favorite = it.favorite) },
        )

    fun replaceReadState(readState: ReadState) {
        if ((mutableState.value as? LibraryReaderState.Content)?.canReplaceReadState != true) return
        change(
            request = { id -> repository.replaceReadState(id, readState) },
            confirmed = { copy(readState = it.readState) },
        )
    }

    fun setTag(
        tag: LibraryTag,
        included: Boolean,
    ) = change(
        request = { id -> requests.call { setTag(it, id, tag.tagId, included) } },
        confirmed = { copy(tags = if (included) tags.with(tag) else tags.filter { it.tagId != tag.tagId }) },
    )

    /** Creates the tag and adds it. When only the second step fails, the tag stays in the list of tags. */
    fun createTag(name: String) {
        val shown = mutableState.value as? LibraryReaderState.Content ?: return
        val valid = tagName(name)
        if (valid == null) {
            mutableState.value = shown.copy(error = LibraryMutationError.InvalidName)
            return
        }
        change<LibraryTag>(
            request = { id ->
                val created = requests.call { createTag(it, valid) }
                if (created is LibraryRepositoryResult.Success) {
                    onTagsChanged()
                    val added = requests.call { setTag(it, id, created.value.tagId, included = true) }
                    added.map { created.value }
                } else {
                    created
                }
            },
            confirmed = { copy(tags = tags.with(it)) },
        )
    }

    /** Removes what the ended session read. A reader that was never opened stays idle. */
    fun endSession() {
        generation += 1
        entries = emptyList()
        nextOffset = null
        if (mutableState.value == LibraryReaderState.Idle) return
        mutableState.value = LibraryReaderState.Unavailable(LibraryUnavailability.RePairingRequired)
    }

    private suspend fun loadDocumentPage(
        analysisId: String,
        requested: Int,
    ) {
        val offset = nextOffset ?: return
        val result = requests.call { document(it, analysisId, offset) }
        if (requested != generation) return
        val phase =
            when (result) {
                is LibraryRepositoryResult.Success -> {
                    entries = entries + result.value.entries
                    nextOffset = result.value.nextOffset
                    ReaderDocumentPhase.Ready
                }
                is LibraryRepositoryResult.Unavailable ->
                    if (result.retryable) ReaderDocumentPhase.Offline else ReaderDocumentPhase.Failed
                else -> ReaderDocumentPhase.Failed
            }
        updateContent {
            it.copy(document = ReaderDocument(documentBlocks(entries), hasMore = nextOffset != null, phase))
        }
    }

    /** One change at a time. The screen shows the new value only after Platform confirmed it. */
    private fun <T> change(
        request: suspend (analysisId: String) -> LibraryRepositoryResult<T>,
        confirmed: AnalysisPresentation.(T) -> AnalysisPresentation,
    ) {
        val shown = mutableState.value as? LibraryReaderState.Content ?: return
        if (shown.changing) return
        mutableState.value = shown.copy(changing = true, error = null)
        val requested = generation
        scope.launch {
            val result = request(shown.analysis.analysisId)
            if (requested != generation) return@launch
            updateContent {
                it.copy(
                    analysis =
                        if (result is LibraryRepositoryResult.Success) it.analysis.confirmed(result.value) else it.analysis,
                    changing = false,
                    error = result.mutationError(),
                )
            }
        }
    }

    private fun updateContent(update: (LibraryReaderState.Content) -> LibraryReaderState.Content) {
        val shown = mutableState.value as? LibraryReaderState.Content ?: return
        mutableState.value = update(shown)
    }
}

private fun List<LibraryTag>.with(tag: LibraryTag): List<LibraryTag> =
    (filter { it.tagId != tag.tagId } + tag).sortedBy { it.name.lowercase() }

private fun LibraryAnalysis.presentation() =
    AnalysisPresentation(
        analysisId = analysisId,
        title = title,
        sourceUrl = sourceUrl,
        analyzedAt = analyzedAt.toString(),
        provider = provider,
        model = model,
        result = analysisResultView(this),
        tags = tags,
        readState = readState,
        favorite = favorite,
    )
