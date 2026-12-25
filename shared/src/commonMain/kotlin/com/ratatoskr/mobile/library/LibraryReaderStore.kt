package com.ratatoskr.mobile.library

import com.ratatoskr.mobile.api.generated.model.LibraryAnalysis
import com.ratatoskr.mobile.api.generated.model.LibraryTag
import com.ratatoskr.mobile.api.generated.model.ReadState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlin.concurrent.Volatile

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

    /** Names the analysis, so that the answer for one cannot take the place of the wait for another. */
    data class Loading(
        val analysisId: String,
    ) : LibraryReaderState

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

/**
 * One analysis with its document, and what the user keeps about it. Answers come on other threads than the
 * questions, so an answer is compared with the open analysis in the same step that shows it.
 */
class LibraryReaderStore(
    private val requests: LibraryContentRequests,
    private val repository: LibraryRepository,
    private val access: StateFlow<LibraryAccess>,
    private val scope: CoroutineScope,
    private val onTagsChanged: () -> Unit = {},
) {
    private val mutableState = MutableStateFlow<LibraryReaderState>(LibraryReaderState.Idle)
    val state: StateFlow<LibraryReaderState> = mutableState.asStateFlow()

    @Volatile private var opened = OpenedDocument()

    fun load(analysisId: String) {
        val asked = OpenedDocument()
        opened = asked
        val unavailability = access.value.unavailability()
        if (unavailability != null) {
            mutableState.value = LibraryReaderState.Unavailable(unavailability)
            return
        }
        mutableState.value = LibraryReaderState.Loading(analysisId)
        scope.launch {
            val result = requests.call { analysis(it, analysisId) }
            mutableState.update { current ->
                when {
                    asked !== opened -> current
                    result is LibraryRepositoryResult.Success ->
                        LibraryReaderState.Content(
                            analysis = result.value.presentation(),
                            document = ReaderDocument(),
                            canReplaceReadState =
                                (access.value as? LibraryAccess.Available)?.canReplaceReadState == true,
                        )
                    else -> LibraryReaderState.Unavailable(result.unavailability())
                }
            }
            if (asked === opened && result is LibraryRepositoryResult.Success) loadDocumentPage(analysisId, asked)
        }
    }

    /** Reads the next part of the document, or the same part again after the network failed. */
    fun loadMoreDocument() {
        val asked = opened
        val shown = mutableState.value as? LibraryReaderState.Content ?: return
        val phase = shown.document.phase
        val wanted = phase == ReaderDocumentPhase.Offline || (phase == ReaderDocumentPhase.Ready && shown.document.hasMore)
        if (!wanted) return
        val loading = shown.copy(document = shown.document.copy(phase = ReaderDocumentPhase.Loading))
        if (!mutableState.compareAndSet(shown, loading)) return loadMoreDocument()
        scope.launch { loadDocumentPage(shown.analysis.analysisId, asked) }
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
        val asked = opened
        val valid = tagName(name)
        if (valid == null) {
            updateContent(asked) { it.copy(error = LibraryMutationError.InvalidName) }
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
        opened = OpenedDocument()
        if (mutableState.value == LibraryReaderState.Idle) return
        mutableState.value = LibraryReaderState.Unavailable(LibraryUnavailability.RePairingRequired)
    }

    private suspend fun loadDocumentPage(
        analysisId: String,
        asked: OpenedDocument,
    ) {
        val offset = asked.nextOffset ?: return
        val result = requests.call { document(it, analysisId, offset) }
        val phase =
            when (result) {
                is LibraryRepositoryResult.Success -> {
                    asked.entries += result.value.entries
                    asked.nextOffset = result.value.nextOffset
                    ReaderDocumentPhase.Ready
                }
                is LibraryRepositoryResult.Unavailable ->
                    if (result.retryable) ReaderDocumentPhase.Offline else ReaderDocumentPhase.Failed
                else -> ReaderDocumentPhase.Failed
            }
        val document = ReaderDocument(documentBlocks(asked.entries), hasMore = asked.nextOffset != null, phase)
        updateContent(asked) { it.copy(document = document) }
    }

    /** One change at a time. The screen shows the new value only after Platform confirmed it. */
    private fun <T> change(
        request: suspend (analysisId: String) -> LibraryRepositoryResult<T>,
        confirmed: AnalysisPresentation.(T) -> AnalysisPresentation,
    ) {
        val asked = opened
        val shown = mutableState.value as? LibraryReaderState.Content ?: return
        if (shown.changing) return
        if (!mutableState.compareAndSet(shown, shown.copy(changing = true, error = null))) return change(request, confirmed)
        scope.launch {
            val result = request(shown.analysis.analysisId)
            updateContent(asked) {
                it.copy(
                    analysis =
                        if (result is LibraryRepositoryResult.Success) it.analysis.confirmed(result.value) else it.analysis,
                    changing = false,
                    error = result.mutationError(),
                )
            }
        }
    }

    private fun updateContent(
        asked: OpenedDocument,
        change: (LibraryReaderState.Content) -> LibraryReaderState.Content,
    ) = mutableState.update { current ->
        if (asked === opened && current is LibraryReaderState.Content) change(current) else current
    }

    /** What was read of the document since the analysis opened. An answer for an earlier one changes only that one. */
    private class OpenedDocument {
        var entries = emptyList<JsonObject>()
        var nextOffset: Long? = 0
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
