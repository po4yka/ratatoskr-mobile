package com.ratatoskr.mobile.claude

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
import com.ratatoskr.mobile.api.generated.model.ClaudeArtifact
import com.ratatoskr.mobile.api.generated.model.ClaudeArtifactVersion
import com.ratatoskr.mobile.api.generated.model.ClaudeArtifactVersionDetail
import com.ratatoskr.mobile.api.generated.model.ClaudeProjectDetail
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
fun ClaudeProjectSurface(
    state: SourceState<String, ClaudeProjectDetail>,
    analysis: SourceState<SourceReference, LibrarySourceAnalysis>,
    texts: ClaudeTexts,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onRetryAnalysis: () -> Unit,
    onOpenAnalysis: (String) -> Unit,
    onConversations: (String) -> Unit,
) {
    LibraryColumn {
        SourceAction(SourceText("All projects", "Все проекты"), onClick = onBack)
        SourceContent(state, CLAUDE_ARCHIVE, NO_SUCH_PROJECT, onRetry) { project ->
            SourceHeading(projectTitle(project.title))
            project.description?.let { SourceLine(SourceText(it, it)) }
            SourceFact(SourceText("Conversations", "Разговоров"), project.conversationCount.shown())
            SourceFact(SourceText("Knowledge documents", "Документов знаний"), project.documentCount.shown())
            if (project.documentCount > 0) {
                SourceLine(SourceText("Their text cannot be read here.", "Их текст здесь прочитать нельзя."))
            }
            SourceFact(FIRST_SEEN, project.firstSeenAt.shown())
            SourceFact(AT_CLAUDE, upstreamText(project.upstreamState))
            SourceAction(SourceText("Its conversations", "Его разговоры")) { onConversations(project.sourceId) }
            SourceHeading(SourceText("Analysis", "Анализ"))
            SourceAnalysisLink(analysis, onRetryAnalysis, onOpenAnalysis)
            SourceHeading(SourceText("Instructions", "Инструкции"))
            val instructions = project.instructions
            if (instructions == null) {
                SourceLine(SourceText("The project has no instructions.", "У проекта нет инструкций."))
            } else {
                ClaudeLongText(
                    at = ClaudeTextAt.Instructions(project.sourceId),
                    first = SourcePage(listOf(instructions), project.nextCursor),
                    texts = texts,
                )
            }
        }
    }
}

data class ClaudeArtifactActions(
    val onBack: () -> Unit,
    val onRetry: () -> Unit,
    val onMoreVersions: () -> Unit,
    val onVersion: (String) -> Unit,
    val onRetryVersion: () -> Unit,
    val onConversation: (String) -> Unit,
    val onProject: (String) -> Unit,
)

/** Whatever the type of an Artifact is, its text is shown and never runs. */
@Composable
@Suppress("ktlint:standard:function-naming")
fun ClaudeArtifactSurface(
    state: SourceState<String, ClaudeArtifact>,
    versions: SourceState<String, ClaudeArtifactVersion>,
    version: SourceState<ClaudeVersionAt, ClaudeArtifactVersionDetail>,
    texts: ClaudeTexts,
    actions: ClaudeArtifactActions,
) {
    LibraryColumn {
        SourceAction(SourceText("All Artifacts", "Все артефакты"), onClick = actions.onBack)
        SourceContent(state, CLAUDE_ARCHIVE, NO_SUCH_ARTIFACT, actions.onRetry) { artifact ->
            SourceHeading(artifactTitle(artifact.title))
            SourceFact(SourceText("Type", "Тип"), artifact.type.orWords("Not known", "Неизвестно"))
            SourceFact(SourceText("Language", "Язык"), artifact.language.orWords("Not known", "Неизвестно"))
            SourceFact(FIRST_SEEN, artifact.firstSeenAt.shown())
            SourceFact(AT_CLAUDE, upstreamText(artifact.upstreamState))
            Origin(artifact, actions)
            SourceHeading(SourceText("Versions", "Версии"))
            SourceContent(versions, CLAUDE_ARCHIVE, NO_SUCH_ARTIFACT, actions.onMoreVersions, NO_VERSION) { entry ->
                SourceAction(entry.words(), enabled = entry.versionId != version.key?.versionId) {
                    actions.onVersion(entry.versionId)
                }
            }
            val at = version.key
            if (at != null) {
                SourceHeading(SourceText("Text", "Текст"))
                SourceContent(version, CLAUDE_ARCHIVE, NO_SUCH_VERSION, actions.onRetryVersion) { VersionText(at, it, texts) }
            }
        }
    }
}

/** The way to where Claude made it, as far as the archive knows. */
@Composable
@Suppress("ktlint:standard:function-naming")
private fun Origin(
    artifact: ClaudeArtifact,
    actions: ClaudeArtifactActions,
) {
    val conversation = artifact.conversationId
    val project = artifact.projectId
    when {
        conversation != null -> SourceAction(SourceText("Its conversation", "Его разговор")) { actions.onConversation(conversation) }
        project != null -> SourceAction(SourceText("Its project", "Его проект")) { actions.onProject(project) }
        else ->
            SourceLine(
                SourceText("The archive does not know where it was made.", "Архиву неизвестно, где он был создан."),
            )
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun VersionText(
    at: ClaudeVersionAt,
    version: ClaudeArtifactVersionDetail,
    texts: ClaudeTexts,
) {
    val type = version.mediaType.orWords("Unknown type", "Неизвестный тип")
    SourceLine(
        SourceText(
            "Version ${version.index + 1} · ${type.english}",
            "Версия ${version.index + 1} · ${type.russian}",
        ),
    )
    val text = version.text
    when {
        text != null ->
            ClaudeLongText(
                at = ClaudeTextAt.Version(at),
                first = SourcePage(listOf(text), version.nextCursor),
                texts = texts,
                isCode = true,
            )
        version.sizeBytes == null ->
            SourceLine(SourceText("The archive has no text for this version.", "В архиве нет текста этой версии."))
        else ->
            SourceLine(
                SourceText(
                    "The stored bytes are not text, so this page cannot show them.",
                    "Сохранённые данные не являются текстом, поэтому показать их нельзя.",
                ),
            )
    }
}

/** A text of other people or of a model, with the way to the rest of it. */
@Composable
@Suppress("ktlint:standard:function-naming")
internal fun ClaudeLongText(
    at: ClaudeTextAt,
    first: SourcePage<String>,
    texts: ClaudeTexts,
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
        service = CLAUDE_ARCHIVE,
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

internal class ClaudeReadingState<T>(
    val value: SourceState<Unit, T>,
    val more: () -> Unit,
)

/** A reading lives as long as it is on the screen. */
@Composable
internal fun <T> readingState(
    key: Any,
    open: () -> SourceReading<T>,
): ClaudeReadingState<T> {
    val reading = remember(key) { open() }
    DisposableEffect(reading) { onDispose { reading.close() } }
    val value by reading.state.collectAsState()
    return ClaudeReadingState(value, reading.more)
}

private fun ClaudeArtifactVersion.words(): SourceText {
    val seen = firstSeenAt.shown(UNKNOWN_TIME)
    return SourceText(
        "Version ${index + 1}, first seen ${seen.english}",
        "Версия ${index + 1}, впервые: ${seen.russian}",
    )
}

private val FIRST_SEEN = SourceText("First seen", "Впервые в архиве")
private val NO_VERSION = SourceText("The archive has no version of it.", "В архиве нет его версий.")
private val NO_SUCH_VERSION = SourceText("The Artifact has no such version.", "У артефакта нет такой версии.")
private val NO_SUCH_PROJECT = SourceText("Your archive has no such project.", "В вашем архиве нет такого проекта.")
private val NO_SUCH_ARTIFACT = SourceText("Your archive has no such Artifact.", "В вашем архиве нет такого артефакта.")
