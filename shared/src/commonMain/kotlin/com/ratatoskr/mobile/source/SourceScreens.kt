package com.ratatoskr.mobile.source

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.navigation3.runtime.NavKey
import com.ratatoskr.mobile.github.GithubCatalog
import com.ratatoskr.mobile.github.GithubCatalogActions
import com.ratatoskr.mobile.github.GithubCatalogSurface
import com.ratatoskr.mobile.github.GithubFilter
import com.ratatoskr.mobile.github.GithubRepositorySurface
import com.ratatoskr.mobile.identity.DeviceSessionManager
import com.ratatoskr.mobile.identity.analysisAccess
import com.ratatoskr.mobile.identity.serviceAccess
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
}

sealed interface SourceRoute : NavKey

data object GithubCatalogRoute : SourceRoute

data class GithubCatalogRepositoryRoute(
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
    // The state of the record before stays until the new one is open.
    val shown = if (repository.key == id) repository else SourceState(id, loading = true)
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
