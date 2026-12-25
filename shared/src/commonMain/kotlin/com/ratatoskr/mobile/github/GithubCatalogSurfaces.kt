package com.ratatoskr.mobile.github

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.ratatoskr.mobile.api.generated.model.GithubAccount
import com.ratatoskr.mobile.api.generated.model.GithubList
import com.ratatoskr.mobile.api.generated.model.LibrarySourceAnalysis
import com.ratatoskr.mobile.library.LibraryColumn
import com.ratatoskr.mobile.source.BACK
import com.ratatoskr.mobile.source.REFRESH
import com.ratatoskr.mobile.source.SourceAction
import com.ratatoskr.mobile.source.SourceAnalysisLink
import com.ratatoskr.mobile.source.SourceContent
import com.ratatoskr.mobile.source.SourceEntry
import com.ratatoskr.mobile.source.SourceFact
import com.ratatoskr.mobile.source.SourceHeading
import com.ratatoskr.mobile.source.SourceLine
import com.ratatoskr.mobile.source.SourceReference
import com.ratatoskr.mobile.source.SourceState
import com.ratatoskr.mobile.source.SourceText
import com.ratatoskr.mobile.source.shown
import com.ratatoskr.mobile.api.generated.model.GithubRepository as CatalogRepository

data class GithubCatalogActions(
    val onBack: () -> Unit,
    val onRefresh: () -> Unit,
    val onRetryAccount: () -> Unit,
    val onShowLists: () -> Unit,
    val onRetryLists: () -> Unit,
    val onFilter: (GithubFilter) -> Unit,
    val onMore: () -> Unit,
    val onOpen: (String) -> Unit,
)

@Composable
@Suppress("ktlint:standard:function-naming")
fun GithubCatalogSurface(
    account: SourceState<Unit, GithubAccount>,
    lists: SourceState<Unit, GithubList>,
    repositories: SourceState<GithubFilter, CatalogRepository>,
    actions: GithubCatalogActions,
) {
    val filter = repositories.key ?: GithubFilter()
    LibraryColumn {
        SourceAction(BACK, onClick = actions.onBack)
        SourceHeading(SourceText("GitHub", "GitHub"))
        SourceAction(REFRESH, enabled = !repositories.loading, onClick = actions.onRefresh)
        SourceHeading(SourceText("Account", "Аккаунт"))
        SourceContent(account, SERVICE, NO_ACCOUNT, actions.onRetryAccount) { AccountDetails(it) }
        SourceHeading(SourceText("Repositories", "Репозитории"))
        RepositoryFilters(filter, lists, actions)
        SourceContent(
            state = repositories,
            service = SERVICE,
            missing = if (filter.listId == null) NO_CATALOG else NO_LIST,
            onMore = actions.onMore,
            empty = if (filter == GithubFilter()) NO_REPOSITORY else NO_MATCH,
        ) { repository ->
            SourceEntry {
                SourceAction(repository.name()) { actions.onOpen(repository.id) }
                repository.description?.let { SourceLine(SourceText(it, it)) }
                SourceLine(repository.summary())
                if (repository.lists.isNotEmpty()) SourceFact(STAR_LISTS, repository.listNames())
            }
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
private fun AccountDetails(account: GithubAccount) {
    account.lines().forEach { SourceLine(it) }
    listOf(
        SourceText("All stars", "Все звёзды") to account.syncs.full,
        SourceText("New stars", "Новые звёзды") to account.syncs.incremental,
        STAR_LISTS to account.syncs.starLists,
    ).forEach { (name, sync) ->
        SourceEntry {
            SourceLine(name)
            sync.lines().forEach { SourceLine(it) }
        }
    }
}

/** Each choice is one action, and the one that holds now cannot be chosen again. */
@Composable
@Suppress("ktlint:standard:function-naming")
private fun RepositoryFilters(
    filter: GithubFilter,
    lists: SourceState<Unit, GithubList>,
    actions: GithubCatalogActions,
) {
    var open by remember { mutableStateOf(false) }
    val list = lists.items?.firstOrNull { it.id == filter.listId }?.name
    SourceFact(SourceText("Shown", "Показаны"), relationText(filter.relation))
    if (filter.listId != null) {
        SourceFact(STAR_LIST, list?.let { SourceText(it, it) } ?: SourceText("Chosen", "Выбран"))
    }
    SourceAction(if (open) SourceText("Hide the filters", "Скрыть фильтры") else SourceText("Filter", "Фильтр")) {
        open = !open
        if (open) actions.onShowLists()
    }
    if (!open) return
    (listOf(null) + GithubRelation.entries).forEach { relation ->
        SourceAction(relationText(relation), enabled = relation != filter.relation) {
            actions.onFilter(filter.copy(relation = relation))
        }
    }
    SourceLine(STAR_LISTS)
    SourceAction(SourceText("In any list or in none", "В любом списке или вне списков"), enabled = filter.listId != null) {
        actions.onFilter(filter.copy(listId = null))
    }
    SourceContent(lists, SERVICE, NO_CATALOG, actions.onRetryLists) { choice ->
        SourceAction(SourceText(choice.name, choice.name), enabled = choice.id != filter.listId) {
            actions.onFilter(filter.copy(listId = choice.id))
        }
    }
}

@Composable
@Suppress("ktlint:standard:function-naming")
fun GithubRepositorySurface(
    state: SourceState<String, CatalogRepository>,
    analysis: SourceState<SourceReference, LibrarySourceAnalysis>,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onRetryAnalysis: () -> Unit,
    onOpenAnalysis: (String) -> Unit,
) {
    LibraryColumn {
        SourceAction(SourceText("All repositories", "Все репозитории"), onClick = onBack)
        SourceContent(state, SERVICE, NO_SUCH_REPOSITORY, onRetry) { repository ->
            SourceHeading(repository.name())
            repository.description?.let { SourceLine(SourceText(it, it)) }
            SourceHeading(SourceText("In your catalog", "В вашем каталоге"))
            SourceFact(SourceText("Relation", "Связь"), repository.relation())
            SourceFact(STAR_LISTS, repository.listNames())
            SourceFact(SourceText("Added", "Добавлен"), repository.addedAt.shown())
            SourceFact(SourceText("Starred at", "Звезда поставлена"), repository.starredAt.shown())
            SourceHeading(SourceText("At GitHub", "На GitHub"))
            SourceFact(SourceText("Language", "Язык"), repository.languageText())
            SourceFact(SourceText("Last push", "Последний push"), repository.pushedAt.shown())
            SourceFact(SourceText("Stars", "Звёзды"), repository.stars.shown())
            SourceFact(SourceText("Forks", "Форки"), repository.forks.shown())
            SourceFact(SourceText("Read from GitHub", "Прочитано с GitHub"), repository.fetchedAt.shown(NO_DETAILS))
            SourceHeading(SourceText("Analysis", "Анализ"))
            SourceLine(repository.requestText())
            SourceAnalysisLink(analysis, onRetryAnalysis, onOpenAnalysis)
        }
    }
}

private fun relationText(relation: GithubRelation?): SourceText =
    when (relation) {
        null -> SourceText("Starred, tracked or in a list", "Со звездой, отслеживаемые или в списке")
        GithubRelation.Starred -> SourceText("Starred", "Со звездой")
        GithubRelation.Tracked -> SourceText("Tracked", "Отслеживаемые")
    }

private val SERVICE = SourceText("The GitHub catalog", "Каталог GitHub")
private val STAR_LIST = SourceText("Star list", "Список звёзд")
private val STAR_LISTS = SourceText("Star lists", "Списки звёзд")
private val NO_DETAILS = SourceText("GitHub has given no details yet", "Данных от GitHub ещё нет")
private val NO_ACCOUNT =
    SourceText(
        "No GitHub account is connected. The operator of your server connects one with the command connect-pat.",
        "Аккаунт GitHub не подключён. Администратор сервера подключает его командой connect-pat.",
    )
private val NO_CATALOG =
    SourceText("Your Ratatoskr does not offer this list", "Ваш Ratatoskr не предлагает этот список")
private val NO_LIST =
    SourceText("There is no such star list any more. Choose another one.", "Такого списка звёзд больше нет. Выберите другой.")
private val NO_REPOSITORY =
    SourceText("Your catalog has no repository yet.", "В вашем каталоге пока нет репозиториев.")
private val NO_MATCH =
    SourceText("No repository matches these filters.", "Под эти фильтры не подходит ни один репозиторий.")
private val NO_SUCH_REPOSITORY =
    SourceText(
        "Your catalog has no such repository. You may have removed its star.",
        "В вашем каталоге нет такого репозитория. Возможно, вы сняли с него звезду.",
    )
