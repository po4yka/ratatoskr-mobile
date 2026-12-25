package com.ratatoskr.mobile.library

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ratatoskr.mobile.api.generated.model.LibraryCollectionItem
import com.ratatoskr.mobile.api.generated.model.LibraryCollectionSummary
import com.ratatoskr.mobile.api.generated.model.LibraryItem
import com.ratatoskr.mobile.api.generated.model.LibraryTagSummary
import com.ratatoskr.mobile.api.generated.model.ReadState
import com.ratatoskr.mobile.presentation.AccessibleHeading
import com.ratatoskr.mobile.presentation.AccessibleStatus
import com.ratatoskr.mobile.presentation.AccessibleTextInput
import com.ratatoskr.mobile.presentation.LocalMobileLocale
import com.ratatoskr.mobile.presentation.MobileStringKey
import com.ratatoskr.mobile.presentation.MobileStrings

@Composable
@Suppress("ktlint:standard:function-naming")
fun LibraryTagsSurface(
    state: LibraryPagedState<LibraryTagSummary>,
    organize: OrganizeState,
    onRun: (OrganizeCommand) -> Unit,
    onOpen: (LibraryTagSummary) -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onBack: () -> Unit,
) {
    LibraryColumn {
        LibraryAction(libraryString(MobileStringKey.Back), onClick = onBack)
        AccessibleHeading(libraryString(MobileStringKey.TagsTitle))
        organize.failure?.let { AccessibleStatus(libraryString(it.message())) }
        CreateName(MobileStringKey.TagsNewName, organize, organize.completed is OrganizeCommand.CreateTag) {
            onRun(OrganizeCommand.CreateTag(it))
        }
        LibraryPage(state, MobileStringKey.TagsEmpty, onRefresh, onLoadMore) { items ->
            items.forEach { tag ->
                NamedRow(
                    id = tag.tagId,
                    name = tag.name,
                    itemCount = tag.itemCount,
                    deleteExplanation = MobileStringKey.TagsDeleteExplanation,
                    enabled = organize.running == null,
                    onOpen = { onOpen(tag) },
                    onRename = { onRun(OrganizeCommand.RenameTag(tag.tagId, it)) },
                    onDelete = { onRun(OrganizeCommand.DeleteTag(tag.tagId)) },
                )
            }
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
fun LibraryCollectionsSurface(
    state: LibraryPagedState<LibraryCollectionSummary>,
    organize: OrganizeState,
    onRun: (OrganizeCommand) -> Unit,
    onOpen: (String) -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onBack: () -> Unit,
) {
    LibraryColumn {
        LibraryAction(libraryString(MobileStringKey.Back), onClick = onBack)
        AccessibleHeading(libraryString(MobileStringKey.CollectionsTitle))
        organize.failure?.let { AccessibleStatus(libraryString(it.message())) }
        CreateName(MobileStringKey.CollectionsNewName, organize, organize.completed is OrganizeCommand.CreateCollection) {
            onRun(OrganizeCommand.CreateCollection(it))
        }
        LibraryPage(state, MobileStringKey.CollectionsEmpty, onRefresh, onLoadMore) { items ->
            items.forEach { collection ->
                NamedRow(
                    id = collection.collectionId,
                    name = collection.name,
                    itemCount = collection.itemCount,
                    deleteExplanation = MobileStringKey.CollectionsDeleteExplanation,
                    enabled = organize.running == null,
                    onOpen = { onOpen(collection.collectionId) },
                    onRename = { onRun(OrganizeCommand.RenameCollection(collection.collectionId, it)) },
                    onDelete = { onRun(OrganizeCommand.DeleteCollection(collection.collectionId)) },
                )
            }
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
fun LibraryTagItemsSurface(
    name: String,
    state: LibraryPagedState<LibraryItem>,
    onOpen: (String) -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onBack: () -> Unit,
) {
    LibraryColumn {
        LibraryAction(libraryString(MobileStringKey.Back), onClick = onBack)
        AccessibleHeading(name)
        LibraryPage(state, MobileStringKey.ItemsEmpty, onRefresh, onLoadMore) { items ->
            items.forEach { AnalysisRow(it.title, it.readState) { onOpen(it.analysisId) } }
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
fun LibraryCollectionSurface(
    collectionId: String,
    state: LibraryPagedState<LibraryCollectionItem>,
    organize: OrganizeState,
    onRun: (OrganizeCommand) -> Unit,
    onOpen: (String) -> Unit,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onBack: () -> Unit,
) {
    LibraryColumn {
        LibraryAction(libraryString(MobileStringKey.Back), onClick = onBack)
        (state as? LibraryPagedState.Content)?.title?.let { AccessibleHeading(it) }
        organize.failure?.let { AccessibleStatus(libraryString(it.message())) }
        LibraryPage(state, MobileStringKey.ItemsEmpty, onRefresh, onLoadMore) { items ->
            items.forEach { item ->
                val title = item.title ?: libraryString(MobileStringKey.LibraryUntitled)
                val analysisId = item.analysisId
                if (analysisId == null) {
                    BasicText("$title — ${libraryString(MobileStringKey.ItemWithoutAnalysis)}")
                } else {
                    AnalysisRow(title, item.readState) { onOpen(analysisId) }
                    LibraryAction(
                        label = libraryString(MobileStringKey.CollectionItemRemove),
                        accessibleLabel = "${libraryString(MobileStringKey.CollectionItemRemove)}: $title",
                        enabled = organize.running == null,
                    ) { onRun(OrganizeCommand.RemoveFromCollection(collectionId, analysisId)) }
                }
            }
        }
    }
}

/** The states that every live list has in common, around the rows of its content. */
@Composable
@Suppress("ktlint:standard:function-naming")
internal fun <T> LibraryPage(
    state: LibraryPagedState<T>,
    empty: MobileStringKey,
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    rows: @Composable (List<T>) -> Unit,
) {
    when (state) {
        LibraryPagedState.Idle, LibraryPagedState.Loading ->
            AccessibleStatus(libraryString(MobileStringKey.LibraryLoading))
        is LibraryPagedState.Unavailable -> LibraryUnavailable(state.reason, onRefresh)
        is LibraryPagedState.Content -> {
            if (state.items.isEmpty()) BasicText(libraryString(empty))
            rows(state.items)
            if (state.nextPageFailed) AccessibleStatus(libraryString(MobileStringKey.LibraryLoadMoreFailed))
            when {
                state.loadingMore -> AccessibleStatus(libraryString(MobileStringKey.LibraryLoading))
                state.hasMore -> LibraryAction(libraryString(MobileStringKey.LibraryLoadMore), onClick = onLoadMore)
            }
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
internal fun LibraryUnavailable(
    reason: LibraryUnavailability,
    onRetry: () -> Unit,
) {
    AccessibleStatus(
        libraryString(
            when (reason) {
                LibraryUnavailability.CapabilityUnavailable -> MobileStringKey.LibraryUnavailable
                LibraryUnavailability.RePairingRequired -> MobileStringKey.SearchRepairPairing
                LibraryUnavailability.NotFound -> MobileStringKey.LibraryNotFound
                LibraryUnavailability.Offline -> MobileStringKey.LibraryOffline
                LibraryUnavailability.Failed -> MobileStringKey.LibraryFailed
            },
        ),
    )
    if (reason == LibraryUnavailability.Offline || reason == LibraryUnavailability.Failed) {
        LibraryAction(libraryString(MobileStringKey.LibraryRetry), onClick = onRetry)
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun CreateName(
    label: MobileStringKey,
    organize: OrganizeState,
    created: Boolean,
    onCreate: (String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    LaunchedEffect(organize.completed) { if (created) name = "" }
    AccessibleTextInput(name, libraryString(label)) { name = it }
    LibraryAction(
        libraryString(MobileStringKey.NameCreate),
        enabled = name.isNotBlank() && organize.running == null,
    ) { onCreate(name) }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun NamedRow(
    id: String,
    name: String,
    itemCount: Int,
    deleteExplanation: MobileStringKey,
    enabled: Boolean,
    onOpen: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
) {
    var renamed by remember(id, name) { mutableStateOf<String?>(null) }
    var deleting by remember(id) { mutableStateOf(false) }

    @Composable
    fun Action(
        key: MobileStringKey,
        actionEnabled: Boolean = enabled,
        onClick: () -> Unit,
    ) = LibraryAction(libraryString(key), "${libraryString(key)}: $name", actionEnabled, onClick)

    Column(
        modifier = Modifier.fillMaxWidth().border(1.dp, Color.LightGray).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        LibraryAction("$name ($itemCount)", onClick = onOpen)
        val draft = renamed
        when {
            draft != null -> {
                AccessibleTextInput(draft, "${libraryString(MobileStringKey.NameRename)}: $name") { renamed = it }
                Action(MobileStringKey.NameSave, enabled && draft.isNotBlank()) { onRename(draft) }
                Action(MobileStringKey.NameKeep) { renamed = null }
            }
            deleting -> {
                AccessibleStatus(libraryString(deleteExplanation))
                Action(MobileStringKey.NameDeleteConfirm) {
                    deleting = false
                    onDelete()
                }
                Action(MobileStringKey.NameKeep) { deleting = false }
            }
            else -> {
                Action(MobileStringKey.NameRename) { renamed = name }
                Action(MobileStringKey.NameDelete) { deleting = true }
            }
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun AnalysisRow(
    title: String,
    readState: ReadState?,
    onOpen: () -> Unit,
) {
    val state = readState?.let { if (it == ReadState.READ) MobileStringKey.SearchRead else MobileStringKey.SearchUnread }
    Column(
        modifier = Modifier.fillMaxWidth().border(1.dp, Color.LightGray).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        LibraryAction(title, onClick = onOpen)
        state?.let { BasicText(libraryString(it), style = TextStyle(fontSize = 13.sp)) }
    }
}

@Composable
internal fun libraryString(key: MobileStringKey): String = MobileStrings.value(key, LocalMobileLocale.current)

internal fun LibraryMutationError.message(): MobileStringKey =
    when (this) {
        LibraryMutationError.OutcomeUnknown -> MobileStringKey.ChangeOutcomeUnknown
        LibraryMutationError.ItemUnavailable -> MobileStringKey.LibraryNotFound
        LibraryMutationError.Unavailable -> MobileStringKey.ChangeFailed
        LibraryMutationError.RePairingRequired -> MobileStringKey.SearchRepairPairing
        LibraryMutationError.InvalidName -> MobileStringKey.NameInvalid
        LibraryMutationError.NameTaken -> MobileStringKey.NameTaken
        LibraryMutationError.TagLimitReached -> MobileStringKey.TagsLimitReached
    }
