package com.ratatoskr.mobile.archive

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.ratatoskr.mobile.api.generated.model.LibrarySourceAnalysis
import com.ratatoskr.mobile.library.LibraryColumn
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
    LibraryColumn {
        SourceAction(SourceText("All conversations", "Все разговоры"), onClick = actions.onBack)
        SourceContent(state, provider.archive, NO_SUCH_CONVERSATION, actions.onRetry) { conversation ->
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
            SourceHeading(SourceText("Messages", "Сообщения"))
            Messages(provider, conversation, messages, texts, actions.onMoreMessages)
        }
    }
}

/** One branch at a time. */
@Composable
@Suppress("ktlint:standard:function-naming")
private fun Messages(
    provider: ArchiveProvider,
    conversation: ArchiveConversation,
    state: SourceState<String, ArchiveMessage>,
    texts: ArchiveTexts,
    onMore: () -> Unit,
) {
    val conversationId = conversation.sourceId
    var choices by remember(conversationId) { mutableStateOf(emptyMap<String, String>()) }
    var limit by remember(conversationId) { mutableStateOf(STEPS) }
    val items = state.items.orEmpty()
    val branch =
        remember(items, state.next, conversation.currentMessageId, choices) {
            archiveBranch(items, conversation.currentMessageId, hasMore = state.next != null, choices)
        }
    if (branch.isOpen) {
        LaunchedEffect(state) { if (!state.loading && state.failure == null) onMore() }
        if (state.failure == null) {
            AccessibleStatus(searching(provider, items.size, conversation.messageCount).of(LocalMobileLocale.current))
            return
        }
        SourceLine(
            SourceText(
                "The branch that ${provider.label} showed last is not loaded, so this can be another one.",
                "Ветка, которую последней показал ${provider.label}, не загружена, поэтому здесь может быть другая.",
            ),
        )
    }
    val path = branch.path
    if (state.items != null && items.isEmpty() && state.next == null) {
        SourceLine(SourceText("The archive has no message of it.", "В архиве нет его сообщений."))
    }
    val hidden = items.size - path.size
    if (hidden > 0) SourceLine(hiddenText(hidden))
    path.take(limit).forEach { step ->
        SourceEntry {
            if (step.alternatives.size > 1) Alternatives(step) { choices = choices + (step.parent to it) }
            Message(provider, conversationId, step.message, texts)
        }
    }
    if (path.size > limit) {
        SourceAction(SourceText("Show more messages", "Показать ещё сообщения")) { limit += STEPS }
        if (state.failure == null) return
    }
    SourceFoot(state, provider.archive, NO_SUCH_CONVERSATION, onMore = {
        // A newer alternative that arrives must not take the branch of the reader.
        if (!branch.isOpen) choices = choices + path.choices()
        limit += STEPS
        onMore()
    })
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
    texts: ArchiveTexts,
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
    texts: ArchiveTexts,
) {
    val folded = part.foldedName()
    var open by remember(messageId, part.index) { mutableStateOf(false) }
    if (folded != null) {
        SourceAction(
            if (open) {
                SourceText("Hide: ${folded.english}", "Скрыть: ${folded.russian}")
            } else {
                SourceText("Show: ${folded.english}", "Показать: ${folded.russian}")
            },
        ) { open = !open }
        if (!open) return
    }
    val text = part.text
    if (text == null) {
        SourceLine(SourceText("The archive has no text for this part.", "В архиве нет текста этой части."))
    } else {
        ArchiveLongText(
            provider = provider,
            at = ArchiveTextAt.Part(conversationId, messageId, part.index),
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

/** How many messages come on the screen at once. */
private const val STEPS = 100

internal val AT_CLAUDE = SourceText("At Claude", "В Claude")
private val NO_SUCH_CONVERSATION =
    SourceText("Your archive has no such conversation.", "В вашем архиве нет такого разговора.")
