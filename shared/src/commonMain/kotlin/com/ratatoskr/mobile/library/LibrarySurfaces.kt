package com.ratatoskr.mobile.library

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ratatoskr.mobile.api.generated.model.ReadState
import com.ratatoskr.mobile.presentation.AccessibleAction
import com.ratatoskr.mobile.presentation.AccessibleHeading
import com.ratatoskr.mobile.presentation.AccessibleStatus
import com.ratatoskr.mobile.presentation.AccessibleTextInput
import com.ratatoskr.mobile.presentation.LocalMobileLocale
import com.ratatoskr.mobile.presentation.MobileStringKey
import com.ratatoskr.mobile.presentation.MobileStrings

@Composable
@Suppress("ktlint:standard:function-naming")
fun LibrarySearchSurface(
    state: LibrarySearchState,
    onQueryChanged: (String) -> Unit,
    onSubmit: () -> Unit,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onOpen: (LibraryItemPresentation) -> Unit,
) {
    val locale = LocalMobileLocale.current

    fun string(key: MobileStringKey) = MobileStrings.value(key, locale)
    LibraryColumn {
        AccessibleHeading(string(MobileStringKey.SearchTitle))
        BasicText("${string(MobileStringKey.SearchQueryLabel)}: ${state.query}")
        AccessibleTextInput(
            value = state.query,
            label = string(MobileStringKey.SearchHint),
            onValueChange = onQueryChanged,
        )
        LibraryAction(string(MobileStringKey.SearchAction), onClick = onSubmit)
        when (state) {
            is LibrarySearchState.Idle -> Unit
            is LibrarySearchState.Invalid -> AccessibleStatus(string(MobileStringKey.SearchInvalid))
            is LibrarySearchState.Loading -> AccessibleStatus(string(MobileStringKey.SearchLoading))
            is LibrarySearchState.Empty -> AccessibleStatus(string(MobileStringKey.SearchEmpty))
            is LibrarySearchState.CapabilityUnavailable -> {
                AccessibleStatus(string(MobileStringKey.SearchUnavailable))
            }
            is LibrarySearchState.Offline -> {
                AccessibleStatus(string(MobileStringKey.SearchOffline))
                LibraryAction(string(MobileStringKey.SearchRetry), onClick = onRetry)
            }
            is LibrarySearchState.Unavailable -> AccessibleStatus(string(MobileStringKey.SearchUnavailable))
            is LibrarySearchState.RePairingRequired -> AccessibleStatus(string(MobileStringKey.SearchRepairPairing))
            is LibrarySearchState.Content -> {
                AccessibleHeading(string(MobileStringKey.SearchResults))
                state.items.forEach { item ->
                    val readState =
                        if (item.readState == ReadState.READ) {
                            string(MobileStringKey.SearchRead)
                        } else {
                            string(MobileStringKey.SearchUnread)
                        }
                    Column(
                        modifier = Modifier.fillMaxWidth().border(1.dp, Color.LightGray).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        LibraryAction(
                            label = item.title,
                            accessibleLabel = "${item.title}, $readState",
                        ) { onOpen(item) }
                        BasicText(readState)
                        item.snippet?.let { SnippetText(it) }
                        item.score?.let { BasicText("${string(MobileStringKey.SearchRelevance)}: $it") }
                    }
                }
                when {
                    state.loadingMore -> AccessibleStatus(string(MobileStringKey.SearchLoadingMore))
                    state.nextPageRetryable -> LibraryAction(string(MobileStringKey.SearchRetry), onClick = onRetry)
                    state.hasMore -> LibraryAction(string(MobileStringKey.SearchLoadMore), onClick = onLoadMore)
                }
            }
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
fun LibraryListSurface(
    state: LibraryListState,
    onRefresh: () -> Unit,
    onReplaceReadState: (String, ReadState) -> Unit,
    onOpen: (String) -> Unit,
    onOpenSearch: () -> Unit = {},
    onOpenTags: () -> Unit = {},
    onOpenCollections: () -> Unit = {},
) {
    LibraryColumn {
        AccessibleHeading("Library")
        LibraryAction("Search library", onClick = onOpenSearch)
        LibraryAction(libraryString(MobileStringKey.TagsTitle), onClick = onOpenTags)
        LibraryAction(libraryString(MobileStringKey.CollectionsTitle), onClick = onOpenCollections)
        when (state) {
            LibraryListState.Idle -> LibraryAction("Load library", onClick = onRefresh)
            LibraryListState.Loading -> BasicText("Loading library…")
            LibraryListState.Empty -> {
                BasicText("No analyses yet")
                LibraryAction("Refresh", onClick = onRefresh)
            }
            LibraryListState.CapabilityUnavailable -> BasicText("Library is unavailable on this Ratatoskr instance")
            LibraryListState.Offline -> {
                BasicText("Library is offline")
                LibraryAction("Retry", onClick = onRefresh)
            }
            LibraryListState.RePairingRequired -> BasicText("Pair this device again")
            is LibraryListState.Failed -> {
                BasicText("Library could not be loaded")
                if (state.canRetry) LibraryAction("Retry", onClick = onRefresh)
            }
            is LibraryListState.Content -> {
                BasicText("Recent analyses")
                state.mutationError?.let { BasicText(libraryString(it.message()), style = TextStyle(color = ErrorColor)) }
                state.items.forEach { item ->
                    Column(
                        modifier = Modifier.fillMaxWidth().border(1.dp, Color.LightGray).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        BasicText(item.title, style = TextStyle(fontSize = 20.sp))
                        BasicText(if (item.readState == ReadState.READ) "Read" else "Unread")
                        item.snippet?.let { SnippetText(it) }
                        LibraryAction("Open") { onOpen(item.analysisId) }
                        if (state.canReplaceReadState) {
                            val replacement = if (item.readState == ReadState.READ) ReadState.UNREAD else ReadState.READ
                            val label = if (replacement == ReadState.READ) "Mark read" else "Mark unread"
                            LibraryAction(label, enabled = state.mutatingAnalysisId == null) {
                                onReplaceReadState(item.analysisId, replacement)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
internal fun LibraryColumn(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        content()
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
internal fun LibraryAction(
    label: String,
    accessibleLabel: String = label,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    AccessibleAction(label, accessibleLabel, enabled, onClick)
}

/** The marks of a match become bold text. Everything else in a snippet is plain text. */
@Composable
@Suppress("ktlint:standard:function-naming")
private fun SnippetText(snippet: String) {
    BasicText(
        buildAnnotatedString {
            snippetParts(snippet).forEach { part ->
                withStyle(SpanStyle(fontWeight = if (part.matched) FontWeight.Bold else null)) { append(part.text) }
            }
        },
    )
}

private val ErrorColor = Color(0xFFB00020)
