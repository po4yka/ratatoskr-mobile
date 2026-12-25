package com.ratatoskr.mobile.github

import com.ratatoskr.mobile.api.generated.model.GithubAccount
import com.ratatoskr.mobile.api.generated.model.GithubList
import com.ratatoskr.mobile.api.generated.model.GithubListPage
import com.ratatoskr.mobile.api.generated.model.GithubRepositoryPage
import com.ratatoskr.mobile.library.isLibraryId
import com.ratatoskr.mobile.source.SourceAccess
import com.ratatoskr.mobile.source.SourceAnalysisStore
import com.ratatoskr.mobile.source.SourceFamily
import com.ratatoskr.mobile.source.SourcePage
import com.ratatoskr.mobile.source.SourceReference
import com.ratatoskr.mobile.source.SourceRequests
import com.ratatoskr.mobile.source.SourceResult
import com.ratatoskr.mobile.source.SourceStore
import com.ratatoskr.mobile.source.single
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import com.ratatoskr.mobile.api.generated.model.GithubRepository as CatalogRepository

enum class GithubRelation(
    val wireName: String,
) {
    Starred("starred"),
    Tracked("tracked"),
}

data class GithubFilter(
    val relation: GithubRelation? = null,
    val listId: String? = null,
)

/** The GitHub catalog of the user: the account, the repositories and one of them. It only reads. */
class GithubCatalog(
    private val requests: SourceRequests,
    val access: StateFlow<SourceAccess>,
    val analysis: SourceAnalysisStore,
    scope: CoroutineScope,
) {
    val account =
        SourceStore<Unit, GithubAccount>(access, scope) { _, _ ->
            requests.read("/v1/gh/account", GithubAccount.serializer()).single()
        }

    /** As many star lists as one page can have, for the filter. */
    val lists =
        SourceStore<Unit, GithubList>(access, scope) { _, _ ->
            requests
                .read("/v1/gh/lists", GithubListPage.serializer(), parameters = mapOf("limit" to "100")) { page ->
                    page.items.all { isLibraryId(it.id) }
                }.page({ it.items }, { null })
        }
    val repositories =
        SourceStore<GithubFilter, CatalogRepository>(access, scope) { filter, cursor ->
            requests
                .read(
                    "/v1/gh/repositories",
                    GithubRepositoryPage.serializer(),
                    parameters =
                        mapOf(
                            "relation" to filter.relation?.wireName,
                            "list_id" to filter.listId,
                            "cursor" to cursor,
                        ),
                ) { page -> page.items.all { it.hasValidIds() } }
                .page({ it.items }, { it.nextCursor })
        }
    val repository =
        SourceStore<String, CatalogRepository>(access, scope) { id, _ ->
            requests
                .read(
                    "/v1/gh/repositories/{id}",
                    CatalogRepository.serializer(),
                    ids = mapOf("id" to id),
                ) { it.id == id && it.hasValidIds() }
                .single()
        }

    fun refresh() {
        account.refresh()
        lists.refresh()
        repositories.refresh()
    }

    fun openRepository(id: String) {
        if (repository.state.value.key == id) analysis.refresh()
        repository.open(id)
    }

    fun showAnalysis(repository: CatalogRepository) = analysis.show(SourceReference(SourceFamily.Repository, repository.sourceId))
}

private fun CatalogRepository.hasValidIds() = isLibraryId(id) && isLibraryId(sourceId)

private fun <P, T> SourceResult<P>.page(
    items: (P) -> List<T>,
    next: (P) -> String?,
): SourceResult<SourcePage<T>> =
    when (this) {
        is SourceResult.Success -> SourceResult.Success(SourcePage(items(value), next(value)))
        is SourceResult.Failed -> this
    }
