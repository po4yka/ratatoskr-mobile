package com.ratatoskr.mobile.source

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.ratatoskr.mobile.claude.ClaudeArchive
import com.ratatoskr.mobile.claude.ClaudeArchiveSurface
import com.ratatoskr.mobile.claude.ClaudeArtifactActions
import com.ratatoskr.mobile.claude.ClaudeArtifactFilter
import com.ratatoskr.mobile.claude.ClaudeArtifactList
import com.ratatoskr.mobile.claude.ClaudeArtifactSurface
import com.ratatoskr.mobile.claude.ClaudeConversationActions
import com.ratatoskr.mobile.claude.ClaudeConversationFilter
import com.ratatoskr.mobile.claude.ClaudeConversationList
import com.ratatoskr.mobile.claude.ClaudeConversationSurface
import com.ratatoskr.mobile.claude.ClaudeImportList
import com.ratatoskr.mobile.claude.ClaudeProjectList
import com.ratatoskr.mobile.claude.ClaudeProjectSurface
import com.ratatoskr.mobile.claude.ClaudeVersionAt
import com.ratatoskr.mobile.claude.ClaudeView

sealed interface ClaudeRoute : SourceRoute

data class ClaudeViewRoute(
    val view: ClaudeView,
) : ClaudeRoute

data class ClaudeConversationRoute(
    val id: String,
) : ClaudeRoute

data class ClaudeProjectRoute(
    val id: String,
) : ClaudeRoute

data class ClaudeArtifactRoute(
    val id: String,
) : ClaudeRoute

@Composable
@Suppress("ktlint:standard:function-naming")
internal fun ClaudeScreen(
    route: ClaudeRoute,
    archive: ClaudeArchive,
    onRoute: (SourceRoute?) -> Unit,
    onOpenAnalysis: (String) -> Unit,
) {
    when (route) {
        is ClaudeViewRoute ->
            ClaudeArchiveSurface(
                view = route.view,
                onBack = { onRoute(null) },
                onRefresh = archive::refresh,
                onView = { onRoute(ClaudeViewRoute(it)) },
            ) {
                when (route.view) {
                    ClaudeView.Conversations -> ConversationsView(archive, onRoute)
                    ClaudeView.Projects -> ProjectsView(archive, onRoute)
                    ClaudeView.Artifacts -> ArtifactsView(archive, onRoute)
                    ClaudeView.Imports -> ImportsView(archive)
                }
            }
        is ClaudeConversationRoute -> ConversationScreen(archive, route.id, onRoute, onOpenAnalysis)
        is ClaudeProjectRoute -> ProjectScreen(archive, route.id, onRoute, onOpenAnalysis)
        is ClaudeArtifactRoute -> ArtifactScreen(archive, route.id, onRoute)
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun ConversationsView(
    archive: ClaudeArchive,
    onRoute: (SourceRoute?) -> Unit,
) {
    val conversations by archive.conversations.state.collectAsState()
    val projects by archive.projectChoices.state.collectAsState()
    LaunchedEffect(archive) { archive.conversations.show(conversations.key ?: ClaudeConversationFilter()) }
    ClaudeConversationList(
        conversations = conversations,
        projects = projects,
        onShowProjects = { archive.projectChoices.show(Unit) },
        onRetryProjects = archive.projectChoices::more,
        onFilter = archive.conversations::show,
        onMore = archive.conversations::more,
        onOpen = {
            archive.openConversation(it)
            onRoute(ClaudeConversationRoute(it))
        },
    )
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun ProjectsView(
    archive: ClaudeArchive,
    onRoute: (SourceRoute?) -> Unit,
) {
    val projects by archive.projects.state.collectAsState()
    LaunchedEffect(archive) { archive.projects.show(Unit) }
    ClaudeProjectList(projects, archive.projects::more) {
        archive.openProject(it)
        onRoute(ClaudeProjectRoute(it))
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun ArtifactsView(
    archive: ClaudeArchive,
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
private fun ImportsView(archive: ClaudeArchive) {
    val imports by archive.imports.state.collectAsState()
    LaunchedEffect(archive) { archive.imports.show(Unit) }
    ClaudeImportList(imports, archive.imports::more)
}

/** The state of the record before stays until the one with this key is open. */
internal fun <K, T> SourceState<K, T>.of(key: K): SourceState<K, T> = if (this.key == key) this else SourceState(key, loading = true)

@Composable
@Suppress("ktlint:standard:function-naming")
private fun ConversationScreen(
    archive: ClaudeArchive,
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
    ClaudeConversationSurface(
        state = shown,
        messages = messages.of(id),
        analysis = analysis.of(SourceReference(SourceFamily.Conversation, id)),
        texts = archive,
        actions =
            ClaudeConversationActions(
                onBack = { onRoute(ClaudeViewRoute(ClaudeView.Conversations)) },
                onRetry = archive.conversation::more,
                onMoreMessages = archive.messages::more,
                onRetryAnalysis = archive.analysis::more,
                onOpenAnalysis = onOpenAnalysis,
                onProject = {
                    archive.openProject(it)
                    onRoute(ClaudeProjectRoute(it))
                },
                onArtifacts = {
                    archive.artifacts.open(ClaudeArtifactFilter(it))
                    onRoute(ClaudeViewRoute(ClaudeView.Artifacts))
                },
            ),
    )
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun ProjectScreen(
    archive: ClaudeArchive,
    id: String,
    onRoute: (SourceRoute?) -> Unit,
    onOpenAnalysis: (String) -> Unit,
) {
    val project by archive.project.state.collectAsState()
    val analysis by archive.analysis.state.collectAsState()
    LaunchedEffect(archive, id) { archive.project.show(id) }
    val shown = project.of(id)
    LaunchedEffect(shown.record) { shown.record?.let(archive::showAnalysis) }
    ClaudeProjectSurface(
        state = shown,
        analysis = analysis.of(SourceReference(SourceFamily.Project, id)),
        texts = archive,
        onBack = { onRoute(ClaudeViewRoute(ClaudeView.Projects)) },
        onRetry = archive.project::more,
        onRetryAnalysis = archive.analysis::more,
        onOpenAnalysis = onOpenAnalysis,
        onConversations = {
            archive.conversations.open(ClaudeConversationFilter(it))
            onRoute(ClaudeViewRoute(ClaudeView.Conversations))
        },
    )
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun ArtifactScreen(
    archive: ClaudeArchive,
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
                onBack = { onRoute(ClaudeViewRoute(ClaudeView.Artifacts)) },
                onRetry = archive.artifact::more,
                onMoreVersions = archive.versions::more,
                onVersion = { chosen = it },
                onRetryVersion = archive.version::more,
                onConversation = {
                    archive.openConversation(it)
                    onRoute(ClaudeConversationRoute(it))
                },
                onProject = {
                    archive.openProject(it)
                    onRoute(ClaudeProjectRoute(it))
                },
            ),
    )
}
