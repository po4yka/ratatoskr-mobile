package com.ratatoskr.mobile.library

import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ratatoskr.mobile.api.generated.model.LibraryCollectionSummary
import com.ratatoskr.mobile.api.generated.model.LibraryTag
import com.ratatoskr.mobile.api.generated.model.LibraryTagSummary
import com.ratatoskr.mobile.api.generated.model.ReadState
import com.ratatoskr.mobile.presentation.AccessibleHeading
import com.ratatoskr.mobile.presentation.AccessibleStatus
import com.ratatoskr.mobile.presentation.AccessibleTextInput
import com.ratatoskr.mobile.presentation.MobileStringKey

/** What the reader can ask for. The tag and collection lists are read only when the user opens them. */
data class LibraryReaderActions(
    val onBack: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onLoadMoreDocument: () -> Unit = {},
    val onFavorite: (Boolean) -> Unit = {},
    val onReadState: (ReadState) -> Unit = {},
    val onShowTags: () -> Unit = {},
    val onLoadMoreTags: () -> Unit = {},
    val onSetTag: (LibraryTag, Boolean) -> Unit = { _, _ -> },
    val onCreateTag: (String) -> Unit = {},
    val onShowCollections: () -> Unit = {},
    val onLoadMoreCollections: () -> Unit = {},
    val onAddToCollection: (String) -> Unit = {},
)

@Composable
@Suppress("ktlint:standard:function-naming")
fun LibraryReaderSurface(
    state: LibraryReaderState,
    tags: LibraryPagedState<LibraryTagSummary> = LibraryPagedState.Idle,
    collections: LibraryPagedState<LibraryCollectionSummary> = LibraryPagedState.Idle,
    organize: OrganizeState = OrganizeState(),
    actions: LibraryReaderActions = LibraryReaderActions(),
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { LibraryAction(libraryString(MobileStringKey.Back), onClick = actions.onBack) }
        when (state) {
            LibraryReaderState.Idle -> Unit
            is LibraryReaderState.Loading -> item { AccessibleStatus(libraryString(MobileStringKey.LibraryLoading)) }
            is LibraryReaderState.Unavailable -> item { LibraryUnavailable(state.reason, actions.onRetry) }
            is LibraryReaderState.Content -> {
                item { AnalysisSection(state.analysis) }
                item { KeepSection(state, tags, collections, organize, actions) }
                documentSection(state.document, actions.onLoadMoreDocument)
            }
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun AnalysisSection(analysis: AnalysisPresentation) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AccessibleHeading(analysis.title ?: libraryString(MobileStringKey.LibraryUntitled))
        analysis.sourceUrl?.let { SourceAddress(it) }
        BasicText(
            "${libraryString(MobileStringKey.ReaderAnalyzedBy)}: ${analysis.provider}, ${analysis.model}, ${analysis.analyzedAt}",
            style = NoteStyle,
        )
        SectionHeading(libraryString(MobileStringKey.ReaderAnalysis))
        val result = analysis.result
        if (result == null) {
            AccessibleStatus(libraryString(MobileStringKey.ReaderUnknownAnalysis), live = false)
            return@Column
        }
        when (result.limit) {
            AnalysisLimit.LittleText -> BasicText(libraryString(MobileStringKey.ReaderLimitLittleText), style = NoteStyle)
            AnalysisLimit.NoReadme -> BasicText(libraryString(MobileStringKey.ReaderLimitNoReadme), style = NoteStyle)
            null -> Unit
        }
        BasicText(result.summary)
        if (result.points.isNotEmpty()) {
            SectionHeading(
                libraryString(
                    if (result.pointsKind == AnalysisPoints.Decisions) {
                        MobileStringKey.ReaderDecisions
                    } else {
                        MobileStringKey.ReaderKeyPoints
                    },
                ),
            )
            result.points.forEach { BasicText("• $it") }
        }
        if (result.topics.isNotEmpty()) {
            BasicText("${libraryString(MobileStringKey.ReaderTopics)}: ${result.topics.joinToString()}")
        }
        result.excerpt?.let {
            BasicText(libraryString(MobileStringKey.ReaderExcerpt), style = NoteStyle)
            QuoteText(it)
        }
    }
}

/** The whole address is always readable, so that the user sees which host the browser opens. */
@Composable
@Suppress("ktlint:standard:function-naming")
internal fun SourceAddress(address: String) {
    val browser = LocalUriHandler.current
    var notOpened by remember(address) { mutableStateOf(false) }
    BasicText("${libraryString(MobileStringKey.ReaderSource)}: $address")
    val openable = openableSourceAddress(address) ?: return
    LibraryAction(libraryString(MobileStringKey.ReaderSourceOpen)) {
        notOpened =
            try {
                browser.openUri(openable)
                false
            } catch (_: IllegalArgumentException) {
                true
            }
    }
    if (notOpened) AccessibleStatus(libraryString(MobileStringKey.ReaderSourceNotOpened))
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun KeepSection(
    state: LibraryReaderState.Content,
    tags: LibraryPagedState<LibraryTagSummary>,
    collections: LibraryPagedState<LibraryCollectionSummary>,
    organize: OrganizeState,
    actions: LibraryReaderActions,
) {
    val analysis = state.analysis
    var showTags by remember(analysis.analysisId) { mutableStateOf(false) }
    var showCollections by remember(analysis.analysisId) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LibraryAction(
            libraryString(
                if (analysis.favorite) MobileStringKey.ReaderFavoriteRemove else MobileStringKey.ReaderFavoriteAdd,
            ),
            enabled = !state.changing,
        ) { actions.onFavorite(!analysis.favorite) }
        if (state.canReplaceReadState) {
            val read = analysis.readState == ReadState.READ
            LibraryAction(
                libraryString(if (read) MobileStringKey.ReaderMarkUnread else MobileStringKey.ReaderMarkRead),
                enabled = !state.changing,
            ) { actions.onReadState(if (read) ReadState.UNREAD else ReadState.READ) }
        }
        val names = analysis.tags.joinToString { it.name }.ifEmpty { libraryString(MobileStringKey.ReaderNoTags) }
        BasicText("${libraryString(MobileStringKey.TagsTitle)}: $names")
        state.error?.let { AccessibleStatus(libraryString(it.message())) }
        if (showTags) {
            TagPicker(state, tags, actions)
        } else {
            LibraryAction(libraryString(MobileStringKey.ReaderChangeTags)) {
                showTags = true
                actions.onShowTags()
            }
        }
        if (showCollections) {
            CollectionPicker(analysis.analysisId, collections, organize, actions)
        } else {
            LibraryAction(libraryString(MobileStringKey.ReaderAddToCollection)) {
                showCollections = true
                actions.onShowCollections()
            }
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun TagPicker(
    state: LibraryReaderState.Content,
    tags: LibraryPagedState<LibraryTagSummary>,
    actions: LibraryReaderActions,
) {
    var name by remember { mutableStateOf("") }
    val own = state.analysis.tags
    LaunchedEffect(own) { name = "" }
    own.forEach { tag ->
        LibraryAction("${libraryString(MobileStringKey.ReaderTagRemove)}: ${tag.name}", enabled = !state.changing) {
            actions.onSetTag(tag, false)
        }
    }
    LibraryPage(tags, MobileStringKey.TagsEmpty, actions.onShowTags, actions.onLoadMoreTags) { items ->
        items.filter { tag -> own.none { it.tagId == tag.tagId } }.forEach { tag ->
            LibraryAction("${libraryString(MobileStringKey.ReaderTagAdd)}: ${tag.name}", enabled = !state.changing) {
                actions.onSetTag(LibraryTag(name = tag.name, tagId = tag.tagId), true)
            }
        }
    }
    AccessibleTextInput(name, libraryString(MobileStringKey.TagsNewName)) { name = it }
    LibraryAction(
        libraryString(MobileStringKey.ReaderTagCreate),
        enabled = name.isNotBlank() && !state.changing,
    ) { actions.onCreateTag(name) }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun CollectionPicker(
    analysisId: String,
    collections: LibraryPagedState<LibraryCollectionSummary>,
    organize: OrganizeState,
    actions: LibraryReaderActions,
) {
    organize.failure?.let { AccessibleStatus(libraryString(it.message())) }
    LibraryPage(
        collections,
        MobileStringKey.CollectionsEmpty,
        actions.onShowCollections,
        actions.onLoadMoreCollections,
    ) { items ->
        items.forEach { collection ->
            if (organize.completed == OrganizeCommand.AddToCollection(collection.collectionId, analysisId)) {
                AccessibleStatus("${libraryString(MobileStringKey.ReaderCollectionAdded)}: ${collection.name}")
            } else {
                LibraryAction(
                    "${libraryString(MobileStringKey.ReaderCollectionAdd)}: ${collection.name}",
                    enabled = organize.running == null,
                ) { actions.onAddToCollection(collection.collectionId) }
            }
        }
    }
}

private fun LazyListScope.documentSection(
    document: ReaderDocument,
    onLoadMore: () -> Unit,
) {
    item { SectionHeading(libraryString(MobileStringKey.ReaderDocument)) }
    itemsIndexed(document.blocks) { index, block ->
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (block.inContext != (document.blocks.getOrNull(index - 1)?.inContext ?: true)) {
                BasicText(
                    libraryString(
                        if (block.inContext) MobileStringKey.ReaderSeenAgain else MobileStringKey.ReaderNotSeen,
                    ),
                    style = NoteStyle,
                )
            }
            BlockText(block.content)
        }
    }
    item {
        when (document.phase) {
            ReaderDocumentPhase.Loading -> AccessibleStatus(libraryString(MobileStringKey.LibraryLoading))
            ReaderDocumentPhase.Offline -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AccessibleStatus(libraryString(MobileStringKey.LibraryOffline))
                    LibraryAction(libraryString(MobileStringKey.LibraryRetry), onClick = onLoadMore)
                }
            }
            ReaderDocumentPhase.Failed -> AccessibleStatus(libraryString(MobileStringKey.ReaderDocumentFailed))
            ReaderDocumentPhase.Ready ->
                when {
                    document.hasMore ->
                        LibraryAction(libraryString(MobileStringKey.ReaderDocumentMore), onClick = onLoadMore)
                    document.blocks.isEmpty() -> BasicText(libraryString(MobileStringKey.ReaderDocumentEmpty))
                }
        }
    }
}

/** Draws text and nothing else: no markup, link, image or script of the source has an effect. */
@Composable
@Suppress("ktlint:standard:function-naming")
private fun BlockText(content: BlockContent) {
    when (content) {
        is BlockContent.Heading ->
            BasicText(
                content.text,
                modifier = Modifier.semantics { heading() },
                style = TextStyle(fontSize = (24 - 2 * content.level).sp, fontWeight = FontWeight.Bold),
            )
        is BlockContent.Paragraph -> BasicText(content.text)
        is BlockContent.Quote -> QuoteText(content.text)
        is BlockContent.Markdown -> BasicText(content.text)
        is BlockContent.Message -> {
            BasicText(libraryString(content.role.label()), style = NoteStyle)
            BasicText(content.text)
        }
        is BlockContent.Entries ->
            content.marked().forEach { entry ->
                BasicText(
                    "${entry.marker} ${entry.text}",
                    modifier = Modifier.padding(start = (16 * entry.depth.coerceAtMost(MAX_INDENT)).dp),
                )
            }
        is BlockContent.Code -> {
            content.language?.let { BasicText(it, style = NoteStyle) }
            BasicText(
                content.text,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .border(1.dp, Color.Gray)
                        .horizontalScroll(rememberScrollState())
                        .padding(8.dp),
                style = TextStyle(fontFamily = FontFamily.Monospace),
                softWrap = false,
            )
        }
        is BlockContent.Table -> TableBlock(content)
        is BlockContent.Other -> BasicText(content.text ?: libraryString(MobileStringKey.ReaderUnknownBlock))
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun TableBlock(table: BlockContent.Table) {
    Column(modifier = Modifier.horizontalScroll(rememberScrollState()).border(1.dp, Color.Gray)) {
        if (table.header.isNotEmpty()) TableRow(table.header, TextStyle(fontWeight = FontWeight.Bold))
        table.rows.forEach { TableRow(it, TextStyle.Default) }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun TableRow(
    cells: List<String>,
    style: TextStyle,
) {
    Row {
        cells.forEach { BasicText(it, modifier = Modifier.width(CELL_WIDTH).padding(8.dp), style = style) }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun QuoteText(text: String) {
    BasicText(
        text,
        modifier = Modifier.fillMaxWidth().border(1.dp, Color.LightGray).padding(12.dp),
        style = TextStyle(fontStyle = FontStyle.Italic),
    )
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun SectionHeading(text: String) {
    BasicText(text, modifier = Modifier.semantics { heading() }, style = TextStyle(fontSize = 22.sp))
}

private fun MessageRole.label() =
    when (this) {
        MessageRole.User -> MobileStringKey.ReaderRoleUser
        MessageRole.Assistant -> MobileStringKey.ReaderRoleAssistant
        MessageRole.System -> MobileStringKey.ReaderRoleSystem
        MessageRole.Tool -> MobileStringKey.ReaderRoleTool
        MessageRole.Unknown -> MobileStringKey.ReaderRoleUnknown
    }

private const val MAX_INDENT = 6
private val CELL_WIDTH = 160.dp
private val NoteStyle = TextStyle(color = Color.DarkGray, fontSize = 13.sp)
