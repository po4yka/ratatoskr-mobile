package com.ratatoskr.mobile.archive

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ratatoskr.mobile.api.generated.model.LibrarySourceAnalysis
import com.ratatoskr.mobile.presentation.AccessibleStatus
import com.ratatoskr.mobile.presentation.LocalMobileLocale
import com.ratatoskr.mobile.source.SourceAction
import com.ratatoskr.mobile.source.SourceAnalysisLink
import com.ratatoskr.mobile.source.SourceContent
import com.ratatoskr.mobile.source.SourceEntry
import com.ratatoskr.mobile.source.SourceFact
import com.ratatoskr.mobile.source.SourceFoot
import com.ratatoskr.mobile.source.SourceHeading
import com.ratatoskr.mobile.source.SourceLine
import com.ratatoskr.mobile.source.SourcePage
import com.ratatoskr.mobile.source.SourceReference
import com.ratatoskr.mobile.source.SourceState
import com.ratatoskr.mobile.source.SourceText
import com.ratatoskr.mobile.source.shown

data class ArchiveConversationActions(
    val onBack: () -> Unit,
    val onRetry: () -> Unit,
    val onMoreMessages: () -> Unit,
    val onRetryAnalysis: () -> Unit,
    val onOpenAnalysis: (String) -> Unit,
    val onProject: (String) -> Unit,
    val onArtifacts: (String) -> Unit,
)

@Composable
@Suppress("ktlint:standard:function-naming")
fun ArchiveConversationSurface(
    provider: ArchiveProvider,
    state: SourceState<String, ArchiveConversation>,
    messages: SourceState<String, ArchiveMessage>,
    analysis: SourceState<SourceReference, LibrarySourceAnalysis>,
    texts: ArchiveTexts,
    actions: ArchiveConversationActions,
) {
    val conversation = state.record
    val id = conversation?.sourceId
    val readings = remember(texts, id) { ArchiveReadings(texts) }
    DisposableEffect(readings) { onDispose { readings.closeAll() } }
    var choices by remember(id) { mutableStateOf(emptyMap<String, String>()) }
    val items = messages.items.orEmpty()
    val current = conversation?.currentMessageId
    val branch =
        remember(items, messages.next, current, choices) {
            archiveBranch(items, current, hasMore = messages.next != null, choices)
        }
    val isSearching = conversation != null && branch.isOpen
    LaunchedEffect(messages, isSearching) {
        if (isSearching && !messages.loading && messages.failure == null) actions.onMoreMessages()
    }
    // The other branch is shown only when the search for the right one failed.
    val path = if (conversation == null || (isSearching && messages.failure == null)) emptyList() else branch.path
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        contentPadding = PaddingValues(vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SourceAction(SourceText("All conversations", "Все разговоры"), onClick = actions.onBack)
                SourceContent(state, provider.archive, NO_SUCH_CONVERSATION, actions.onRetry) {
                    Record(provider, it, analysis, actions)
                    BeforeMessages(provider, it, messages, branch)
                }
            }
        }
        items(path) { step ->
            SourceEntry {
                if (step.alternatives.size > 1) Alternatives(step) { choices = choices + (step.parent to it) }
                Message(provider, checkNotNull(id), step.message, readings)
            }
        }
        if (conversation != null && !(isSearching && messages.failure == null)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SourceFoot(messages, provider.archive, NO_SUCH_CONVERSATION, onMore = {
                        // A newer alternative that arrives must not take the branch of the reader.
                        if (!isSearching) choices = choices + path.choices()
                        actions.onMoreMessages()
                    })
                }
            }
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun Record(
    provider: ArchiveProvider,
    conversation: ArchiveConversation,
    analysis: SourceState<SourceReference, LibrarySourceAnalysis>,
    actions: ArchiveConversationActions,
) {
    SourceHeading(conversationTitle(conversation.title))
    SourceFact(SourceText("Began", "Начат"), conversation.createdAt.shown())
    SourceFact(LAST_CHANGED, conversation.updatedAt.shown())
    SourceFact(
        SourceText("Messages in all branches", "Сообщений во всех ветках"),
        conversation.messageCount.shown(),
    )
    conversation.upstreamState?.let { SourceFact(AT_CLAUDE, upstreamText(it)) }
    val project = conversation.projectId
    if (project == null) {
        SourceLine(SourceText("The archive knows no project of it.", "Проект этого разговора архиву неизвестен."))
    } else {
        SourceAction(SourceText("Its project", "Его проект")) { actions.onProject(project) }
    }
    if (ArchiveView.Artifacts in provider.views) {
        SourceAction(SourceText("Its Artifacts", "Его артефакты")) { actions.onArtifacts(conversation.sourceId) }
    }
    SourceHeading(SourceText("Analysis", "Анализ"))
    SourceAnalysisLink(analysis, actions.onRetryAnalysis, actions.onOpenAnalysis)
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun BeforeMessages(
    provider: ArchiveProvider,
    conversation: ArchiveConversation,
    messages: SourceState<String, ArchiveMessage>,
    branch: ArchiveBranch,
) {
    val loaded = messages.items.orEmpty().size
    SourceHeading(SourceText("Messages", "Сообщения"))
    if (branch.isOpen && messages.failure == null) {
        AccessibleStatus(searching(provider, loaded, conversation.messageCount).of(LocalMobileLocale.current))
        return
    }
    if (branch.isOpen) {
        SourceLine(
            SourceText(
                "The branch that ${provider.label} showed last is not loaded, so this can be another one.",
                "Ветка, которую последней показал ${provider.label}, не загружена, поэтому здесь может быть другая.",
            ),
        )
    }
    if (messages.items != null && loaded == 0 && messages.next == null) {
        SourceLine(SourceText("The archive has no message of it.", "В архиве нет его сообщений."))
    }
    val hidden = loaded - branch.path.size
    if (hidden > 0) SourceLine(hiddenText(hidden))
}

private fun searching(
    provider: ArchiveProvider,
    loaded: Int,
    count: Long?,
) = SourceText(
    "Loading the branch that ${provider.label} showed last: $loaded of ${count ?: loaded} messages",
    "Загружается ветка, которую последней показал ${provider.label}: сообщений $loaded из ${count ?: loaded}",
)

@Composable
@Suppress("ktlint:standard:function-naming")
private fun Alternatives(
    step: ArchiveStep,
    onChoose: (String) -> Unit,
) {
    val place = step.alternatives.indexOf(step.message.messageId)
    val before = step.alternatives.getOrNull(place - 1)
    val after = step.alternatives.getOrNull(place + 1)
    SourceLine(
        SourceText(
            "Alternative ${place + 1} of ${step.alternatives.size}",
            "Вариант ${place + 1} из ${step.alternatives.size}",
        ),
    )
    SourceAction(SourceText("Previous alternative", "Предыдущий вариант"), enabled = before != null) {
        before?.let(onChoose)
    }
    SourceAction(SourceText("Next alternative", "Следующий вариант"), enabled = after != null) { after?.let(onChoose) }
}

/** The answer can hold only the first parts of a message. */
@Composable
@Suppress("ktlint:standard:function-naming")
private fun Message(
    provider: ArchiveProvider,
    conversationId: String,
    message: ArchiveMessage,
    texts: ArchiveReadings,
) {
    SourceLine(message.heading(provider))
    if (message.partAfter(message.parts.size) == null) {
        message.parts.forEach { Part(provider, conversationId, message.messageId, it, texts) }
        return
    }
    val state = readingState(message) { texts.parts(conversationId, message) }
    state.value.items
        .orEmpty()
        .forEach { Part(provider, conversationId, message.messageId, it, texts) }
    val next =
        state.value.items
            .orEmpty()
            .size + 1
    SourceFoot(
        state = state.value,
        service = provider.archive,
        missing = SourceText("The message has no such part.", "В сообщении нет такой части."),
        onMore = state.more,
        more = SourceText("Load part $next of ${message.partCount}", "Загрузить часть $next из ${message.partCount}"),
    )
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun Part(
    provider: ArchiveProvider,
    conversationId: String,
    messageId: String,
    part: ArchivePart,
    texts: ArchiveReadings,
) {
    val folded = part.foldedName()
    val at = ArchiveTextAt.Part(conversationId, messageId, part.index)
    val open = texts.isOpen(at)
    if (folded != null) {
        SourceAction(
            if (open) {
                SourceText("Hide: ${folded.english}", "Скрыть: ${folded.russian}")
            } else {
                SourceText("Show: ${folded.english}", "Показать: ${folded.russian}")
            },
        ) { texts.fold(at) }
        if (!open) return
    }
    val text = part.text
    if (text == null) {
        SourceLine(SourceText("The archive has no text for this part.", "В архиве нет текста этой части."))
    } else {
        ArchiveLongText(
            provider = provider,
            at = at,
            first = SourcePage(listOf(text), part.nextCursor),
            texts = texts,
            isCode = part.format == "json" || part.kind == "code",
        )
    }
}

private fun hiddenText(count: Int) =
    SourceText(
        if (count == 1) "1 loaded message is in another branch." else "$count loaded messages are in other branches.",
        "Загруженных сообщений в других ветках: $count.",
    )

internal val AT_CLAUDE = SourceText("At Claude", "В Claude")
private val NO_SUCH_CONVERSATION =
    SourceText("Your archive has no such conversation.", "В вашем архиве нет такого разговора.")
