package com.ratatoskr.mobile.archive

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.ratatoskr.mobile.api.generated.model.LibrarySourceAnalysis
import com.ratatoskr.mobile.library.LibraryColumn
import com.ratatoskr.mobile.source.SourceAction
import com.ratatoskr.mobile.source.SourceAnalysisLink
import com.ratatoskr.mobile.source.SourceContent
import com.ratatoskr.mobile.source.SourceFact
import com.ratatoskr.mobile.source.SourceFoot
import com.ratatoskr.mobile.source.SourceHeading
import com.ratatoskr.mobile.source.SourceLine
import com.ratatoskr.mobile.source.SourcePage
import com.ratatoskr.mobile.source.SourceReading
import com.ratatoskr.mobile.source.SourceReference
import com.ratatoskr.mobile.source.SourceState
import com.ratatoskr.mobile.source.SourceText
import com.ratatoskr.mobile.source.shown

@Composable
@Suppress("ktlint:standard:function-naming")
fun ArchiveProjectSurface(
    provider: ArchiveProvider,
    state: SourceState<String, ArchiveProject>,
    analysis: SourceState<SourceReference, LibrarySourceAnalysis>,
    texts: ArchiveTexts,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onRetryAnalysis: () -> Unit,
    onOpenAnalysis: (String) -> Unit,
    onConversations: (String) -> Unit,
) {
    LibraryColumn {
        SourceAction(SourceText("All projects", "Все проекты"), onClick = onBack)
        SourceContent(state, provider.archive, NO_SUCH_PROJECT, onRetry) { project ->
            SourceHeading(projectTitle(project.title))
            project.description?.let { SourceLine(SourceText(it, it)) }
            SourceFact(SourceText("Conversations", "Разговоров"), project.conversationCount.shown())
            val documents = project.documentCount
            documents?.let { SourceFact(SourceText("Knowledge documents", "Документов знаний"), it.shown()) }
            if (documents != null && documents > 0) {
                SourceLine(SourceText("Their text cannot be read here.", "Их текст здесь прочитать нельзя."))
            }
            SourceFact(FIRST_SEEN, project.firstSeenAt.shown())
            project.upstreamState?.let { SourceFact(AT_CLAUDE, upstreamText(it)) }
            SourceAction(SourceText("Its conversations", "Его разговоры")) { onConversations(project.sourceId) }
            SourceHeading(SourceText("Analysis", "Анализ"))
            SourceAnalysisLink(analysis, onRetryAnalysis, onOpenAnalysis)
            SourceHeading(SourceText("Instructions", "Инструкции"))
            val instructions = project.instructions
            if (instructions == null) {
                SourceLine(SourceText("The project has no instructions.", "У проекта нет инструкций."))
            } else {
                ArchiveLongText(
                    provider = provider,
                    at = ArchiveTextAt.Instructions(project.sourceId),
                    first = SourcePage(listOf(instructions), project.nextCursor),
                    texts = texts,
                )
            }
        }
    }
}

/** A text of other people or of a model, with the way to the rest of it. */
@Composable
@Suppress("ktlint:standard:function-naming")
internal fun ArchiveLongText(
    provider: ArchiveProvider,
    at: ArchiveTextAt,
    first: SourcePage<String>,
    texts: ArchiveTexts,
    isCode: Boolean = false,
) {
    if (first.next == null) {
        PlainText(first.items, isCode)
        return
    }
    val reading = readingState(at to first) { texts.text(at, first) }
    PlainText(reading.value.items.orEmpty(), isCode)
    SourceFoot(
        state = reading.value,
        service = provider.archive,
        missing = SourceText("The archive no longer has this text.", "В архиве больше нет этого текста."),
        onMore = reading.more,
        more = SourceText("Load more of this text", "Загрузить продолжение текста"),
    )
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun PlainText(
    pages: List<String>,
    isCode: Boolean,
) {
    val text = remember(pages) { pages.joinToString("") }
    if (isCode) {
        BasicText(
            text,
            modifier = Modifier.fillMaxWidth().border(1.dp, Color.Gray).padding(8.dp),
            style = TextStyle(fontFamily = FontFamily.Monospace),
        )
    } else {
        BasicText(text)
    }
}

internal class ArchiveReadingState<T>(
    val value: SourceState<Unit, T>,
    val more: () -> Unit,
)

/** A reading lives as long as it is on the screen. */
@Composable
internal fun <T> readingState(
    key: Any,
    open: () -> SourceReading<T>,
): ArchiveReadingState<T> {
    val reading = remember(key) { open() }
    DisposableEffect(reading) { onDispose { reading.close() } }
    val value by reading.state.collectAsState()
    return ArchiveReadingState(value, reading.more)
}

internal val FIRST_SEEN = SourceText("First seen", "Впервые в архиве")
private val NO_SUCH_PROJECT = SourceText("Your archive has no such project.", "В вашем архиве нет такого проекта.")
