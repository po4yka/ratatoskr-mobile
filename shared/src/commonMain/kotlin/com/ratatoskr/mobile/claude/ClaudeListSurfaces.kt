package com.ratatoskr.mobile.claude

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.ratatoskr.mobile.api.generated.model.ClaudeArtifact
import com.ratatoskr.mobile.api.generated.model.ClaudeConversation
import com.ratatoskr.mobile.api.generated.model.ClaudeImport
import com.ratatoskr.mobile.api.generated.model.ClaudeProject
import com.ratatoskr.mobile.library.LibraryColumn
import com.ratatoskr.mobile.source.BACK
import com.ratatoskr.mobile.source.REFRESH
import com.ratatoskr.mobile.source.SourceAction
import com.ratatoskr.mobile.source.SourceContent
import com.ratatoskr.mobile.source.SourceEntry
import com.ratatoskr.mobile.source.SourceFact
import com.ratatoskr.mobile.source.SourceHeading
import com.ratatoskr.mobile.source.SourceLine
import com.ratatoskr.mobile.source.SourceState
import com.ratatoskr.mobile.source.SourceText
import com.ratatoskr.mobile.source.shown

/** The four lists of the archive. */
enum class ClaudeView {
    Conversations,
    Projects,
    Artifacts,
    Imports,
}

/** One list of the archive, with the way to the others. */
@Composable
@Suppress("ktlint:standard:function-naming")
fun ClaudeArchiveSurface(
    view: ClaudeView,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onView: (ClaudeView) -> Unit,
    content: @Composable () -> Unit,
) {
    LibraryColumn {
        SourceAction(BACK, onClick = onBack)
        SourceHeading(SourceText("Claude: ${view.words.english}", "Claude: ${view.words.russian}"))
        ClaudeView.entries.forEach { other ->
            if (other != view) SourceAction(other.words) { onView(other) }
        }
        SourceAction(REFRESH, onClick = onRefresh)
        content()
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
fun ClaudeConversationList(
    conversations: SourceState<ClaudeConversationFilter, ClaudeConversation>,
    projects: SourceState<Unit, ClaudeProject>,
    onShowProjects: () -> Unit,
    onRetryProjects: () -> Unit,
    onFilter: (ClaudeConversationFilter) -> Unit,
    onMore: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val filter = conversations.key ?: ClaudeConversationFilter()
    ProjectFilter(filter, projects, onShowProjects, onRetryProjects, onFilter)
    SourceContent(
        state = conversations,
        service = CLAUDE_ARCHIVE,
        missing = CLAUDE_NOT_OFFERED,
        onMore = onMore,
        empty = if (filter.projectId == null) NO_CONVERSATION else NO_CONVERSATION_OF_PROJECT,
    ) { conversation ->
        SourceEntry {
            SourceAction(conversationTitle(conversation.title)) { onOpen(conversation.sourceId) }
            SourceFact(LAST_CHANGED, conversation.updatedAt.shown(UNKNOWN_TIME))
            upstreamNote(conversation.upstreamState)?.let { SourceLine(it) }
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun ProjectFilter(
    filter: ClaudeConversationFilter,
    projects: SourceState<Unit, ClaudeProject>,
    onShowProjects: () -> Unit,
    onRetryProjects: () -> Unit,
    onFilter: (ClaudeConversationFilter) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val chosen = projects.items?.firstOrNull { it.sourceId == filter.projectId }
    if (filter.projectId != null) {
        SourceFact(PROJECT, chosen?.let { projectTitle(it.title) } ?: SourceText("Chosen", "Выбран"))
        SourceAction(ANY_PROJECT) { onFilter(ClaudeConversationFilter()) }
    }
    SourceAction(
        if (open) SourceText("Hide the projects", "Скрыть проекты") else SourceText("Choose a project", "Выбрать проект"),
    ) {
        open = !open
        if (open) onShowProjects()
    }
    if (!open) return
    SourceContent(projects, CLAUDE_ARCHIVE, CLAUDE_NOT_OFFERED, onRetryProjects, NO_PROJECT) { project ->
        SourceAction(projectTitle(project.title), enabled = project.sourceId != filter.projectId) {
            open = false
            onFilter(ClaudeConversationFilter(project.sourceId))
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
fun ClaudeProjectList(
    projects: SourceState<Unit, ClaudeProject>,
    onMore: () -> Unit,
    onOpen: (String) -> Unit,
) = SourceContent(projects, CLAUDE_ARCHIVE, CLAUDE_NOT_OFFERED, onMore, NO_PROJECT) { project ->
    SourceEntry {
        SourceAction(projectTitle(project.title)) { onOpen(project.sourceId) }
        project.description?.let { SourceLine(SourceText(it, it)) }
        upstreamNote(project.upstreamState)?.let { SourceLine(it) }
    }
}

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
        service = CLAUDE_ARCHIVE,
        missing = CLAUDE_NOT_OFFERED,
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

@Composable
@Suppress("ktlint:standard:function-naming")
fun ClaudeImportList(
    imports: SourceState<Unit, ClaudeImport>,
    onMore: () -> Unit,
) {
    SourceLine(
        SourceText(
            "The Export Agent on your computer brings the exports of Claude. This page shows what became of them.",
            "Выгрузки Claude приносит Export Agent на вашем компьютере. Здесь видно, что с ними стало.",
        ),
    )
    SourceContent(imports, CLAUDE_ARCHIVE, CLAUDE_NOT_OFFERED, onMore, NO_IMPORT) { import ->
        SourceEntry { import.lines().forEach { SourceLine(it) } }
    }
}

private val ClaudeView.words
    get() =
        when (this) {
            ClaudeView.Conversations -> SourceText("Conversations", "Разговоры")
            ClaudeView.Projects -> SourceText("Projects", "Проекты")
            ClaudeView.Artifacts -> SourceText("Artifacts", "Артефакты")
            ClaudeView.Imports -> SourceText("Imports", "Импорт")
        }
internal val CLAUDE_ARCHIVE = SourceText("The Claude archive", "Архив Claude")
internal val LAST_CHANGED = SourceText("Last changed", "Последнее изменение")
private val CLAUDE_NOT_OFFERED =
    SourceText("Your Ratatoskr does not offer this list", "Ваш Ratatoskr не предлагает этот список")
private val PROJECT = SourceText("Project", "Проект")
private val ANY_PROJECT = SourceText("In any project or in none", "В любом проекте или вне проектов")
private val NO_CONVERSATION =
    SourceText(
        "Your archive has no conversation yet. The Export Agent on your computer brings the exports of Claude.",
        "В вашем архиве пока нет разговоров. Выгрузки Claude приносит Export Agent на вашем компьютере.",
    )
private val NO_CONVERSATION_OF_PROJECT =
    SourceText("The archive has no conversation of this project.", "В архиве нет разговоров этого проекта.")
private val NO_PROJECT = SourceText("Your archive has no project yet.", "В вашем архиве пока нет проектов.")
private val NO_ARTIFACT = SourceText("Your archive has no Artifact yet.", "В вашем архиве пока нет артефактов.")
private val NO_ARTIFACT_OF_CONVERSATION =
    SourceText("This conversation made no Artifact.", "В этом разговоре не создано артефактов.")
private val NO_IMPORT = SourceText("No export has arrived yet.", "Ни одной выгрузки ещё не было.")
