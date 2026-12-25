package com.ratatoskr.mobile.source

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.ratatoskr.mobile.archive.AiArchive
import com.ratatoskr.mobile.archive.ArchiveConversationActions
import com.ratatoskr.mobile.archive.ArchiveConversationFilter
import com.ratatoskr.mobile.archive.ArchiveConversationList
import com.ratatoskr.mobile.archive.ArchiveConversationSurface
import com.ratatoskr.mobile.archive.ArchiveImportList
import com.ratatoskr.mobile.archive.ArchiveProjectList
import com.ratatoskr.mobile.archive.ArchiveProjectSurface
import com.ratatoskr.mobile.archive.ArchiveProvider
import com.ratatoskr.mobile.archive.ArchiveSurface
import com.ratatoskr.mobile.archive.ArchiveView
import com.ratatoskr.mobile.archive.ClaudeArtifactActions
import com.ratatoskr.mobile.archive.ClaudeArtifactFilter
import com.ratatoskr.mobile.archive.ClaudeArtifactList
import com.ratatoskr.mobile.archive.ClaudeArtifactSurface
import com.ratatoskr.mobile.archive.ClaudeVersionAt

sealed interface ArchiveRoute : SourceRoute {
    val provider: ArchiveProvider
}

data class ArchiveViewRoute(
    override val provider: ArchiveProvider,
    val view: ArchiveView,
) : ArchiveRoute

data class ArchiveConversationRoute(
    override val provider: ArchiveProvider,
    val id: String,
) : ArchiveRoute

data class ArchiveProjectRoute(
    override val provider: ArchiveProvider,
    val id: String,
) : ArchiveRoute

data class ClaudeArtifactRoute(
    val id: String,
) : ArchiveRoute {
    override val provider get() = ArchiveProvider.Claude
}

@Composable
@Suppress("ktlint:standard:function-naming")
internal fun ArchiveScreen(
    route: ArchiveRoute,
    archive: AiArchive,
    onRoute: (SourceRoute?) -> Unit,
    onOpenAnalysis: (String) -> Unit,
) {
    when (route) {
        is ArchiveViewRoute ->
            ArchiveSurface(
                provider = archive.provider,
                view = route.view,
                onBack = { onRoute(null) },
                onRefresh = archive::refresh,
                onView = { onRoute(ArchiveViewRoute(archive.provider, it)) },
            ) {
                when (route.view) {
                    ArchiveView.Conversations -> ConversationsView(archive, onRoute)
                    ArchiveView.Projects -> ProjectsView(archive, onRoute)
                    ArchiveView.Artifacts -> ArtifactsView(archive, onRoute)
                    ArchiveView.Imports -> ImportsView(archive)
                }
            }
        is ArchiveConversationRoute -> ConversationScreen(archive, route.id, onRoute, onOpenAnalysis)
        is ArchiveProjectRoute -> ProjectScreen(archive, route.id, onRoute, onOpenAnalysis)
        is ClaudeArtifactRoute -> ArtifactScreen(archive, route.id, onRoute)
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun ConversationsView(
    archive: AiArchive,
    onRoute: (SourceRoute?) -> Unit,
) {
    val conversations by archive.conversations.state.collectAsState()
    val projects by archive.projectChoices.state.collectAsState()
    LaunchedEffect(archive) { archive.conversations.show(conversations.key ?: ArchiveConversationFilter()) }
    ArchiveConversationList(
        provider = archive.provider,
        conversations = conversations,
        projects = projects,
        onShowProjects = { archive.projectChoices.show(Unit) },
        onRetryProjects = archive.projectChoices::more,
        onFilter = archive.conversations::show,
        onMore = archive.conversations::more,
        onOpen = {
            archive.openConversation(it)
            onRoute(ArchiveConversationRoute(archive.provider, it))
        },
    )
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun ProjectsView(
    archive: AiArchive,
    onRoute: (SourceRoute?) -> Unit,
) {
    val projects by archive.projects.state.collectAsState()
    LaunchedEffect(archive) { archive.projects.show(Unit) }
    ArchiveProjectList(archive.provider, projects, archive.projects::more) {
        archive.openProject(it)
        onRoute(ArchiveProjectRoute(archive.provider, it))
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun ArtifactsView(
    archive: AiArchive,
    onRoute: (SourceRoute?) -> Unit,
) {
    val artifacts by archive.artifacts.state.collectAsState()
    LaunchedEffect(archive) { archive.artifacts.show(artifacts.key ?: ClaudeArtifactFilter()) }
    ClaudeArtifactList(
        artifacts = artifacts,
        onShowAll = { archive.artifacts.show(ClaudeArtifactFilter()) },
        onMore = archive.artifacts::more,
        onOpen = {
            archive.openArtifact(it)
            onRoute(ClaudeArtifactRoute(it))
        },
    )
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun ImportsView(archive: AiArchive) {
    val imports by archive.imports.state.collectAsState()
    LaunchedEffect(archive) { archive.imports.show(Unit) }
    ArchiveImportList(archive.provider, imports, archive.imports::more)
}

/** The state of the record before stays until the one with this key is open. */
internal fun <K, T> SourceState<K, T>.of(key: K): SourceState<K, T> = if (this.key == key) this else SourceState(key, loading = true)

@Composable
@Suppress("ktlint:standard:function-naming")
private fun ConversationScreen(
    archive: AiArchive,
    id: String,
    onRoute: (SourceRoute?) -> Unit,
    onOpenAnalysis: (String) -> Unit,
) {
    val conversation by archive.conversation.state.collectAsState()
    val messages by archive.messages.state.collectAsState()
    val analysis by archive.analysis.state.collectAsState()
    LaunchedEffect(archive, id) {
        archive.conversation.show(id)
        archive.messages.show(id)
    }
    val shown = conversation.of(id)
    LaunchedEffect(shown.record) { shown.record?.let(archive::showAnalysis) }
    ArchiveConversationSurface(
        provider = archive.provider,
        state = shown,
        messages = messages.of(id),
        analysis = analysis.of(SourceReference(SourceFamily.Conversation, id)),
        texts = archive,
        actions =
            ArchiveConversationActions(
                onBack = { onRoute(ArchiveViewRoute(archive.provider, ArchiveView.Conversations)) },
                onRetry = archive.conversation::more,
                onMoreMessages = archive.messages::more,
                onRetryAnalysis = archive.analysis::more,
                onOpenAnalysis = onOpenAnalysis,
                onProject = {
                    archive.openProject(it)
                    onRoute(ArchiveProjectRoute(archive.provider, it))
                },
                onArtifacts = {
                    archive.artifacts.open(ClaudeArtifactFilter(it))
                    onRoute(ArchiveViewRoute(archive.provider, ArchiveView.Artifacts))
                },
            ),
    )
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun ProjectScreen(
    archive: AiArchive,
    id: String,
    onRoute: (SourceRoute?) -> Unit,
    onOpenAnalysis: (String) -> Unit,
) {
    val project by archive.project.state.collectAsState()
    val analysis by archive.analysis.state.collectAsState()
    LaunchedEffect(archive, id) { archive.project.show(id) }
    val shown = project.of(id)
    LaunchedEffect(shown.record) { shown.record?.let(archive::showAnalysis) }
    ArchiveProjectSurface(
        provider = archive.provider,
        state = shown,
        analysis = analysis.of(SourceReference(SourceFamily.Project, id)),
        texts = archive,
        onBack = { onRoute(ArchiveViewRoute(archive.provider, ArchiveView.Projects)) },
        onRetry = archive.project::more,
        onRetryAnalysis = archive.analysis::more,
        onOpenAnalysis = onOpenAnalysis,
        onConversations = {
            archive.conversations.open(ArchiveConversationFilter(it))
            onRoute(ArchiveViewRoute(archive.provider, ArchiveView.Conversations))
        },
    )
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun ArtifactScreen(
    archive: AiArchive,
    id: String,
    onRoute: (SourceRoute?) -> Unit,
) {
    val artifact by archive.artifact.state.collectAsState()
    val versions by archive.versions.state.collectAsState()
    val version by archive.version.state.collectAsState()
    var chosen by remember(id) { mutableStateOf<String?>(null) }
    LaunchedEffect(archive, id) {
        archive.artifact.show(id)
        archive.versions.show(id)
    }
    val shown = artifact.of(id)
    val at = (chosen ?: shown.record?.latestVersionId)?.let { ClaudeVersionAt(id, it) }
    LaunchedEffect(archive, at) { at?.let(archive.version::show) }
    ClaudeArtifactSurface(
        state = shown,
        versions = versions.of(id),
        version = if (at == null) SourceState() else version.of(at),
        texts = archive,
        actions =
            ClaudeArtifactActions(
                onBack = { onRoute(ArchiveViewRoute(archive.provider, ArchiveView.Artifacts)) },
                onRetry = archive.artifact::more,
                onMoreVersions = archive.versions::more,
                onVersion = { chosen = it },
                onRetryVersion = archive.version::more,
                onConversation = {
                    archive.openConversation(it)
                    onRoute(ArchiveConversationRoute(archive.provider, it))
                },
                onProject = {
                    archive.openProject(it)
                    onRoute(ArchiveProjectRoute(archive.provider, it))
                },
            ),
    )
}
