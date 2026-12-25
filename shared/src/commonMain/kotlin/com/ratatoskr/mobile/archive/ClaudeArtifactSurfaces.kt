package com.ratatoskr.mobile.archive

import androidx.compose.runtime.Composable
import com.ratatoskr.mobile.api.generated.model.ClaudeArtifact
import com.ratatoskr.mobile.api.generated.model.ClaudeArtifactVersion
import com.ratatoskr.mobile.api.generated.model.ClaudeArtifactVersionDetail
import com.ratatoskr.mobile.library.LibraryColumn
import com.ratatoskr.mobile.source.SourceAction
import com.ratatoskr.mobile.source.SourceContent
import com.ratatoskr.mobile.source.SourceEntry
import com.ratatoskr.mobile.source.SourceFact
import com.ratatoskr.mobile.source.SourceHeading
import com.ratatoskr.mobile.source.SourceLine
import com.ratatoskr.mobile.source.SourcePage
import com.ratatoskr.mobile.source.SourceState
import com.ratatoskr.mobile.source.SourceText
import com.ratatoskr.mobile.source.shown

@Composable
@Suppress("ktlint:standard:function-naming")
fun ClaudeArtifactList(
    artifacts: SourceState<ClaudeArtifactFilter, ClaudeArtifact>,
    onShowAll: () -> Unit,
    onMore: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val ofConversation = artifacts.key?.conversationId != null
    if (ofConversation) {
        SourceLine(SourceText("Only those of one conversation.", "Только из одного разговора."))
        SourceAction(SourceText("Show all Artifacts", "Показать все артефакты"), onClick = onShowAll)
    }
    SourceContent(
        state = artifacts,
        service = ArchiveProvider.Claude.archive,
        missing = ARCHIVE_NOT_OFFERED,
        onMore = onMore,
        empty = if (ofConversation) NO_ARTIFACT_OF_CONVERSATION else NO_ARTIFACT,
    ) { artifact ->
        SourceEntry {
            SourceAction(artifactTitle(artifact.title)) { onOpen(artifact.artifactId) }
            SourceLine(artifact.type.orWords("Unknown type", "Неизвестный тип"))
            SourceFact(SourceText("Versions", "Версий"), artifact.versionCount.shown())
            upstreamNote(artifact.upstreamState)?.let { SourceLine(it) }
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
    texts: ArchiveTexts,
    actions: ClaudeArtifactActions,
) {
    LibraryColumn {
        SourceAction(SourceText("All Artifacts", "Все артефакты"), onClick = actions.onBack)
        SourceContent(state, ArchiveProvider.Claude.archive, NO_SUCH_ARTIFACT, actions.onRetry) { artifact ->
            SourceHeading(artifactTitle(artifact.title))
            SourceFact(SourceText("Type", "Тип"), artifact.type.orWords("Not known", "Неизвестно"))
            SourceFact(SourceText("Language", "Язык"), artifact.language.orWords("Not known", "Неизвестно"))
            SourceFact(FIRST_SEEN, artifact.firstSeenAt.shown())
            SourceFact(AT_CLAUDE, upstreamText(artifact.upstreamState))
            Origin(artifact, actions)
            SourceHeading(SourceText("Versions", "Версии"))
            SourceContent(versions, ArchiveProvider.Claude.archive, NO_SUCH_ARTIFACT, actions.onMoreVersions, NO_VERSION) { entry ->
                SourceAction(entry.words(), enabled = entry.versionId != version.key?.versionId) {
                    actions.onVersion(entry.versionId)
                }
            }
            val at = version.key
            if (at != null) {
                SourceHeading(SourceText("Text", "Текст"))
                SourceContent(
                    version,
                    ArchiveProvider.Claude.archive,
                    NO_SUCH_VERSION,
                    actions.onRetryVersion,
                ) { VersionText(at, it, texts) }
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
    texts: ArchiveTexts,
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
            ArchiveLongText(
                provider = ArchiveProvider.Claude,
                at = ArchiveTextAt.Version(at),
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

private fun ClaudeArtifactVersion.words(): SourceText {
    val seen = firstSeenAt.shown(UNKNOWN_TIME)
    return SourceText(
        "Version ${index + 1}, first seen ${seen.english}",
        "Версия ${index + 1}, впервые: ${seen.russian}",
    )
}

private val NO_ARTIFACT = SourceText("Your archive has no Artifact yet.", "В вашем архиве пока нет артефактов.")
private val NO_ARTIFACT_OF_CONVERSATION =
    SourceText("This conversation made no Artifact.", "В этом разговоре не создано артефактов.")
private val NO_VERSION = SourceText("The archive has no version of it.", "В архиве нет его версий.")
private val NO_SUCH_VERSION = SourceText("The Artifact has no such version.", "У артефакта нет такой версии.")
private val NO_SUCH_ARTIFACT = SourceText("Your archive has no such Artifact.", "В вашем архиве нет такого артефакта.")
