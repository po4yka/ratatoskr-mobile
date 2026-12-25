package com.ratatoskr.mobile.source

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.navigation3.runtime.NavKey
import com.ratatoskr.mobile.archive.AiArchive
import com.ratatoskr.mobile.archive.ArchiveProvider
import com.ratatoskr.mobile.archive.ArchiveView
import com.ratatoskr.mobile.github.GithubCatalog
import com.ratatoskr.mobile.github.GithubCatalogActions
import com.ratatoskr.mobile.github.GithubCatalogSurface
import com.ratatoskr.mobile.github.GithubFilter
import com.ratatoskr.mobile.github.GithubRepositorySurface
import com.ratatoskr.mobile.identity.DeviceSessionManager
import com.ratatoskr.mobile.identity.analysisAccess
import com.ratatoskr.mobile.identity.serviceAccess
import com.ratatoskr.mobile.social.SocialArchive
import com.ratatoskr.mobile.social.SocialArchiveActions
import com.ratatoskr.mobile.social.SocialArchiveSurface
import com.ratatoskr.mobile.social.SocialPostSurface
import com.ratatoskr.mobile.social.SocialProvider
import com.ratatoskr.mobile.submission.AuthorizedRequestExecutor
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope

/** The live views of the source services behind Platform. They only read. */
class SourceApplicationGraph(
    sessions: DeviceSessionManager,
    client: HttpClient,
    authorizedRequests: AuthorizedRequestExecutor,
    scope: CoroutineScope,
) {
    private val requests = SourceRequests(client, authorizedRequests)
    private val analysis = sourceAnalysisStore(requests, sessions.analysisAccess(scope), scope)
    val github = GithubCatalog(requests, sessions.serviceAccess(scope, "github"), analysis, scope)
    val social =
        SocialProvider.entries.associateWith {
            SocialArchive(it, requests, sessions.serviceAccess(scope, it.service), analysis, scope)
        }
    val archives =
        ArchiveProvider.entries.associateWith {
            AiArchive(it, requests, sessions.serviceAccess(scope, it.service), analysis, scope)
        }
}

/** One way from the start screen into a service. [open] reads it again and gives its route. */
internal class SourceStart(
    val label: String,
    val open: () -> SourceRoute,
)

/** The services that Platform offers now. */
@Composable
internal fun SourceApplicationGraph.starts(): List<SourceStart> =
    buildList {
        if (github.access.collectAsState().value == SourceAccess.Available) {
            add(
                SourceStart("GitHub") {
                    github.refresh()
                    GithubCatalogRoute
                },
            )
        }
        social.values.forEach { archive ->
            if (archive.access.collectAsState().value == SourceAccess.Available) {
                add(
                    SourceStart(archive.provider.label) {
                        archive.refresh()
                        SocialArchiveRoute(archive.provider)
                    },
                )
            }
        }
        archives.values.forEach { archive ->
            if (archive.access.collectAsState().value == SourceAccess.Available) {
                add(
                    SourceStart(archive.provider.label) {
                        archive.refresh()
                        ArchiveViewRoute(archive.provider, ArchiveView.Conversations)
                    },
                )
            }
        }
    }

sealed interface SourceRoute : NavKey

data object GithubCatalogRoute : SourceRoute

data class GithubCatalogRepositoryRoute(
    val id: String,
) : SourceRoute

data class SocialArchiveRoute(
    val provider: SocialProvider,
) : SourceRoute

data class SocialPostRoute(
    val provider: SocialProvider,
    val id: String,
) : SourceRoute

@Composable
@Suppress("ktlint:standard:function-naming")
internal fun SourceScreen(
    route: SourceRoute,
    graph: SourceApplicationGraph,
    onRoute: (SourceRoute?) -> Unit,
    onOpenAnalysis: (String) -> Unit,
) {
    when (route) {
        GithubCatalogRoute -> GithubCatalogScreen(graph.github, onRoute)
        is GithubCatalogRepositoryRoute -> GithubRepositoryScreen(graph.github, route.id, onRoute, onOpenAnalysis)
        is ArchiveRoute -> ArchiveScreen(route, graph.archives.getValue(route.provider), onRoute, onOpenAnalysis)
        is SocialArchiveRoute -> SocialArchiveScreen(graph.social.getValue(route.provider), onRoute)
        is SocialPostRoute ->
            SocialPostScreen(graph.social.getValue(route.provider), route.id, onRoute, onOpenAnalysis)
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun GithubCatalogScreen(
    catalog: GithubCatalog,
    onRoute: (SourceRoute?) -> Unit,
) {
    val account by catalog.account.state.collectAsState()
    val lists by catalog.lists.state.collectAsState()
    val repositories by catalog.repositories.state.collectAsState()
    LaunchedEffect(catalog) {
        catalog.account.show(Unit)
        catalog.repositories.show(repositories.key ?: GithubFilter())
    }
    GithubCatalogSurface(
        account = account,
        lists = lists,
        repositories = repositories,
        actions =
            GithubCatalogActions(
                onBack = { onRoute(null) },
                onRefresh = catalog::refresh,
                onRetryAccount = catalog.account::more,
                onShowLists = { catalog.lists.show(Unit) },
                onRetryLists = catalog.lists::more,
                onFilter = catalog.repositories::show,
                onMore = catalog.repositories::more,
                onOpen = {
                    catalog.openRepository(it)
                    onRoute(GithubCatalogRepositoryRoute(it))
                },
            ),
    )
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun GithubRepositoryScreen(
    catalog: GithubCatalog,
    id: String,
    onRoute: (SourceRoute?) -> Unit,
    onOpenAnalysis: (String) -> Unit,
) {
    val repository by catalog.repository.state.collectAsState()
    val analysis by catalog.analysis.state.collectAsState()
    LaunchedEffect(catalog, id) { catalog.repository.show(id) }
    val shown = repository.of(id)
    LaunchedEffect(shown.record) { shown.record?.let(catalog::showAnalysis) }
    GithubRepositorySurface(
        state = shown,
        analysis = if (analysis.key?.sourceId == shown.record?.sourceId) analysis else SourceState(loading = true),
        onBack = { onRoute(GithubCatalogRoute) },
        onRetry = catalog.repository::more,
        onRetryAnalysis = catalog.analysis::more,
        onOpenAnalysis = onOpenAnalysis,
    )
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun SocialArchiveScreen(
    archive: SocialArchive,
    onRoute: (SourceRoute?) -> Unit,
) {
    val posts by archive.posts.state.collectAsState()
    val exports by archive.exports.state.collectAsState()
    LaunchedEffect(archive) {
        archive.posts.show(Unit)
        if (archive.provider.hasExports) archive.exports.show(Unit)
    }
    SocialArchiveSurface(
        provider = archive.provider,
        posts = posts,
        exports = exports,
        actions =
            SocialArchiveActions(
                onBack = { onRoute(null) },
                onRefresh = archive::refresh,
                onMorePosts = archive.posts::more,
                onMoreExports = archive.exports::more,
                onOpen = {
                    archive.openPost(it)
                    onRoute(SocialPostRoute(archive.provider, it))
                },
            ),
    )
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun SocialPostScreen(
    archive: SocialArchive,
    id: String,
    onRoute: (SourceRoute?) -> Unit,
    onOpenAnalysis: (String) -> Unit,
) {
    val post by archive.post.state.collectAsState()
    val analysis by archive.analysis.state.collectAsState()
    LaunchedEffect(archive, id) { archive.post.show(id) }
    val shown = post.of(id)
    LaunchedEffect(shown.record) { shown.record?.let(archive::showAnalysis) }
    SocialPostSurface(
        provider = archive.provider,
        state = shown,
        analysis = if (analysis.key?.sourceId == id) analysis else SourceState(loading = true),
        onBack = { onRoute(SocialArchiveRoute(archive.provider)) },
        onRetry = archive.post::more,
        onRetryAnalysis = archive.analysis::more,
        onOpenAnalysis = onOpenAnalysis,
    )
}
