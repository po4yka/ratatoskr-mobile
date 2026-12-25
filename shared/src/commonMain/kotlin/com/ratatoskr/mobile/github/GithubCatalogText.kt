package com.ratatoskr.mobile.github

import com.ratatoskr.mobile.api.generated.model.GithubAccount
import com.ratatoskr.mobile.api.generated.model.GithubSync
import com.ratatoskr.mobile.source.NOT_KNOWN
import com.ratatoskr.mobile.source.SourceText
import com.ratatoskr.mobile.source.shown
import com.ratatoskr.mobile.source.wordsFor
import com.ratatoskr.mobile.api.generated.model.GithubRepository as CatalogRepository

/** GitHub gives no name for some repositories, and the number stays. */
internal fun CatalogRepository.name(): SourceText =
    fullName?.let { SourceText(it, it) }
        ?: SourceText("Repository $githubRepositoryNumericId", "Репозиторий $githubRepositoryNumericId")

/** The relations of the user, and nothing about what GitHub says. */
internal fun CatalogRepository.relation(): SourceText =
    when {
        starred && tracked -> SourceText("Starred, tracked", "В избранном, отслеживается")
        starred -> SourceText("Starred", "В избранном")
        tracked -> SourceText("Tracked", "Отслеживается")
        else -> SourceText("Only in a star list", "Только в списке звёзд")
    }

/** One line for a listing. */
internal fun CatalogRepository.summary(): SourceText {
    val details =
        if (fetchedAt == null) {
            listOf(SourceText("No details from GitHub yet", "Данных от GitHub ещё нет"))
        } else {
            listOfNotNull(
                language?.let { SourceText(it, it) },
                stars?.let { SourceText(if (it == 1L) "1 star" else "$it stars", "звёзд: $it") },
            )
        }
    return (listOf(relation()) + details).joined(" · ")
}

internal fun CatalogRepository.listNames(): SourceText =
    if (lists.isEmpty()) SourceText("None", "Нет") else lists.map { SourceText(it.name, it.name) }.joined(", ")

internal fun CatalogRepository.languageText(): SourceText = language?.let { SourceText(it, it) } ?: NOT_KNOWN

internal fun CatalogRepository.requestText(): SourceText {
    val request = analysis ?: return SourceText("No analysis was requested.", "Анализ не запрашивали.")
    if (request.status != "failed") return REQUESTS.wordsFor(request.status)
    val reason = request.failureCode?.let { SourceText(it, it) } ?: SourceText("no reason was given", "причина не указана")
    return SourceText(
        "The newest request failed: ${reason.english}.",
        "Последний запрос завершился ошибкой: ${reason.russian}.",
    )
}

internal fun GithubAccount.lines(): List<SourceText> =
    buildList {
        val name = login?.let { SourceText(it, it) } ?: SourceText("GitHub did not name it", "GitHub его не назвал")
        val state = ACCOUNT_STATES.wordsFor(status)
        add(SourceText("Login: ${name.english}", "Логин: ${name.russian}"))
        add(SourceText("State: ${state.english}", "Состояние: ${state.russian}"))
        if (status == "reauthorization_required") {
            add(
                SourceText(
                    "GitHub refused the token, so nothing is synchronized. The operator of your server replaces it " +
                        "with the command reconnect-pat.",
                    "GitHub отклонил токен, поэтому синхронизация не идёт. Администратор сервера заменяет его " +
                        "командой reconnect-pat.",
                ),
            )
        }
        if (missingPermissions.isNotEmpty()) {
            val names = missingPermissions.joinToString()
            add(SourceText("The token lacks these permissions: $names.", "Токену не хватает разрешений: $names."))
        }
        if (unverifiedPermissions.isNotEmpty()) {
            val names = unverifiedPermissions.joinToString()
            add(
                SourceText(
                    "These permissions of the token could not be checked: $names.",
                    "Эти разрешения токена не удалось проверить: $names.",
                ),
            )
        }
    }

/** How the last run of one synchronization ended. */
internal fun GithubSync?.lines(): List<SourceText> {
    if (this == null) return listOf(SourceText("No run has ended yet.", "Ни один запуск ещё не завершился."))
    return buildList {
        val state = RUN_STATES.wordsFor(status)
        val ended = endedAt.shown()
        add(SourceText("${state.english} ${ended.english}.", "${state.russian} ${ended.russian}."))
        reason()?.let { add(SourceText("Reason: ${it.english}.", "Причина: ${it.russian}.")) }
        if (leftOut.isNotEmpty()) {
            val parts = leftOut.map { LEFT_OUT.wordsFor(it) }.joined(", ")
            add(SourceText("Not brought up to date: ${parts.english}.", "Не обновлено: ${parts.russian}."))
        }
        if (status != "completed") {
            val last = lastCompletedAt
            add(
                if (last == null) {
                    SourceText("No run has completed yet.", "Ни один запуск ещё не прошёл полностью.")
                } else {
                    SourceText("Last completed ${last.shown().english}.", "Последний полный запуск: ${last.shown().russian}.")
                },
            )
        }
    }
}

private fun GithubSync.reason(): SourceText? {
    val list = failedListName
    return when {
        failureCode == null -> null
        failureCode == "list_too_large" && list != null ->
            SourceText("the star list “$list” is too large", "список звёзд «$list» слишком большой")
        else -> RUN_FAILURES.wordsFor(failureCode)
    }
}

private fun List<SourceText>.joined(separator: String) =
    SourceText(joinToString(separator) { it.english }, joinToString(separator) { it.russian })

private val REQUESTS =
    mapOf(
        "queued" to SourceText("The request waits.", "Запрос ждёт."),
        "pending" to SourceText("The request runs.", "Запрос выполняется."),
        "completed" to SourceText("The newest request is completed.", "Последний запрос выполнен."),
    )
private val ACCOUNT_STATES =
    mapOf(
        "connected" to SourceText("Connected", "Подключён"),
        "reauthorization_required" to SourceText("Needs a new token", "Нужен новый токен"),
    )
private val RUN_STATES =
    mapOf(
        "completed" to SourceText("Completed", "Завершено"),
        "failed" to SourceText("Failed", "Ошибка"),
        "cancelled" to SourceText("Cancelled", "Отменено"),
    )
private val RUN_FAILURES =
    mapOf(
        "token_refused" to SourceText("GitHub refused the token", "GitHub отклонил токен"),
        "access_refused" to
            SourceText(
                "GitHub refused the access, or a permission is missing",
                "GitHub отказал в доступе или не хватает разрешения",
            ),
        "provider_unavailable" to SourceText("the request to GitHub failed", "запрос к GitHub не удался"),
        "ordering_gap" to
            SourceText("the stars did not come in the expected order", "звёзды пришли не в ожидаемом порядке"),
        "list_too_large" to SourceText("a star list is too large", "список звёзд слишком большой"),
    )
private val LEFT_OUT =
    mapOf(
        "stars" to SourceText("stars", "звёзды"),
        "removed_stars" to SourceText("removed stars", "снятые звёзды"),
        "star_lists" to SourceText("star lists", "списки звёзд"),
        "empty_star_lists" to SourceText("star lists without repositories", "списки звёзд без репозиториев"),
    )
