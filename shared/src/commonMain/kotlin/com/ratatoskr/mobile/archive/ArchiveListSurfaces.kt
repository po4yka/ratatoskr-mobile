package com.ratatoskr.mobile.archive

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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

/** The lists of an archive. */
enum class ArchiveView {
    Conversations,
    Projects,
    Artifacts,
    Imports,
}

/** One list of the archive, with the way to the others. */
@Composable
@Suppress("ktlint:standard:function-naming")
fun ArchiveSurface(
    provider: ArchiveProvider,
    view: ArchiveView,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onView: (ArchiveView) -> Unit,
    content: @Composable () -> Unit,
) {
    LibraryColumn {
        SourceAction(BACK, onClick = onBack)
        SourceHeading(SourceText("${provider.label}: ${view.words.english}", "${provider.label}: ${view.words.russian}"))
        provider.views.forEach { other ->
            if (other != view) SourceAction(other.words) { onView(other) }
        }
        SourceAction(REFRESH, onClick = onRefresh)
        content()
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
fun ArchiveConversationList(
    provider: ArchiveProvider,
    conversations: SourceState<ArchiveConversationFilter, ArchiveConversation>,
    projects: SourceState<Unit, ArchiveProject>,
    onShowProjects: () -> Unit,
    onRetryProjects: () -> Unit,
    onFilter: (ArchiveConversationFilter) -> Unit,
    onMore: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val filter = conversations.key ?: ArchiveConversationFilter()
    ProjectFilter(provider, filter, projects, onShowProjects, onRetryProjects, onFilter)
    SourceContent(
        state = conversations,
        service = provider.archive,
        missing = ARCHIVE_NOT_OFFERED,
        onMore = onMore,
        empty = if (filter.projectId == null) provider.noConversation else NO_CONVERSATION_OF_PROJECT,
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
    provider: ArchiveProvider,
    filter: ArchiveConversationFilter,
    projects: SourceState<Unit, ArchiveProject>,
    onShowProjects: () -> Unit,
    onRetryProjects: () -> Unit,
    onFilter: (ArchiveConversationFilter) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val chosen = projects.items?.firstOrNull { it.sourceId == filter.projectId }
    if (filter.projectId != null) {
        SourceFact(PROJECT, chosen?.let { projectTitle(it.title) } ?: SourceText("Chosen", "Выбран"))
        SourceAction(ANY_PROJECT) { onFilter(ArchiveConversationFilter()) }
    }
    SourceAction(
        if (open) SourceText("Hide the projects", "Скрыть проекты") else SourceText("Choose a project", "Выбрать проект"),
    ) {
        open = !open
        if (open) onShowProjects()
    }
    if (!open) return
    SourceContent(projects, provider.archive, ARCHIVE_NOT_OFFERED, onRetryProjects, provider.noProject) { project ->
        SourceAction(projectTitle(project.title), enabled = project.sourceId != filter.projectId) {
            open = false
            onFilter(ArchiveConversationFilter(project.sourceId))
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
fun ArchiveProjectList(
    provider: ArchiveProvider,
    projects: SourceState<Unit, ArchiveProject>,
    onMore: () -> Unit,
    onOpen: (String) -> Unit,
) = SourceContent(projects, provider.archive, ARCHIVE_NOT_OFFERED, onMore, provider.noProject) { project ->
    SourceEntry {
        SourceAction(projectTitle(project.title)) { onOpen(project.sourceId) }
        project.description?.let { SourceLine(SourceText(it, it)) }
        upstreamNote(project.upstreamState)?.let { SourceLine(it) }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
fun ArchiveImportList(
    provider: ArchiveProvider,
    imports: SourceState<Unit, ArchiveImport>,
    onMore: () -> Unit,
) {
    val ways = provider.waysOfAnExport
    SourceLine(
        SourceText(
            "${ways.english} This page shows what became of the exports.",
            "${ways.russian} Здесь видно, что стало с выгрузками.",
        ),
    )
    SourceContent(imports, provider.archive, ARCHIVE_NOT_OFFERED, onMore, NO_IMPORT) { import ->
        SourceEntry { import.lines(provider).forEach { SourceLine(it) } }
    }
}

private val ArchiveView.words
    get() =
        when (this) {
            ArchiveView.Conversations -> SourceText("Conversations", "Разговоры")
            ArchiveView.Projects -> SourceText("Projects", "Проекты")
            ArchiveView.Artifacts -> SourceText("Artifacts", "Артефакты")
            ArchiveView.Imports -> SourceText("Imports", "Импорт")
        }
internal val LAST_CHANGED = SourceText("Last changed", "Последнее изменение")
internal val ARCHIVE_NOT_OFFERED =
    SourceText("Your Ratatoskr does not offer this list", "Ваш Ratatoskr не предлагает этот список")
private val PROJECT = SourceText("Project", "Проект")
private val ANY_PROJECT = SourceText("In any project or in none", "В любом проекте или вне проектов")
private val ArchiveProvider.noConversation
    get() =
        SourceText(
            "Your archive has no conversation yet. ${waysOfAnExport.english}",
            "В вашем архиве пока нет разговоров. ${waysOfAnExport.russian}",
        )

/** This app is not one of them: Platform refuses its session. */
private val ArchiveProvider.waysOfAnExport
    get() =
        SourceText(
            "You can upload an export of $label in the web client, or the Export Agent on your Mac sends it.",
            "Выгрузку $label можно загрузить в веб-клиенте, или её пришлёт Export Agent на вашем Mac.",
        )
private val NO_CONVERSATION_OF_PROJECT =
    SourceText("The archive has no conversation of this project.", "В архиве нет разговоров этого проекта.")
private val ArchiveProvider.noProject
    get() =
        when (this) {
            ArchiveProvider.Claude -> SourceText("Your archive has no project yet.", "В вашем архиве пока нет проектов.")
            ArchiveProvider.ChatGpt ->
                SourceText(
                    "Your archive has no project. An export of ChatGPT can come without its projects.",
                    "В вашем архиве нет проектов. Выгрузка ChatGPT может приходить без них.",
                )
        }
private val NO_IMPORT = SourceText("No export has arrived yet.", "Ни одной выгрузки ещё не было.")
