package com.ratatoskr.mobile.social

import com.ratatoskr.mobile.source.SourceText
import com.ratatoskr.mobile.source.shown
import com.ratatoskr.mobile.source.wordsFor

/**
 * A post has no title, so its author and a time stand in. A bookmark was collected when a scan began, which nobody may
 * read as the time of saving, so its title says what the time is.
 */
internal fun SocialPost.title(): SourceText {
    val collected = collectedAt.shown()
    val published = publishedAt?.shown()
    val time =
        when {
            bookmark == null -> collected
            published != null -> SourceText("published ${published.english}", "опубликована ${published.russian}")
            else -> SourceText("found ${collected.english}", "найдена ${collected.russian}")
        }
    return SourceText(
        "${author ?: "Post without an author"}, ${time.english}",
        "${author ?: "Публикация без автора"}, ${time.russian}",
    )
}

/** One line for a listing: how the post came here, and what was last seen at the service. */
internal fun SocialPost.origin(provider: SocialProvider): SourceText {
    val way = methodText()
    val state = AVAILABILITY.wordsFor(availability)
    return SourceText(
        "${way.english} · At ${provider.label}: ${state.english.lowercase()}",
        "${way.russian} · В ${provider.label}: ${state.russian.lowercase()}",
    )
}

internal fun SocialPost.methodText(): SourceText = METHODS.wordsFor(method)

internal fun SocialPost.authorityText(): SourceText = AUTHORITIES.wordsFor(authority)

internal fun SocialPost.atProvider(): SourceText {
    val state = AVAILABILITY.wordsFor(availability)
    val seen = observedAt?.shown() ?: return state
    return SourceText("${state.english}, seen ${seen.english}", "${state.russian}, проверено ${seen.russian}")
}

/** A bookmark that a scan saw as removed. */
internal fun SocialPost.goneText(provider: SocialProvider): SourceText? =
    bookmark?.removedAt?.let {
        SourceText(
            "No longer in your bookmarks at ${provider.label}. The archive keeps the post.",
            "Её больше нет в ваших закладках в ${provider.label}. Архив хранит публикацию.",
        )
    }

/** Why a post has no text and what the person can do, or nothing for a post with one. */
internal fun SocialPost.missingText(): List<SourceText> =
    if (text != null) {
        emptyList()
    } else {
        listOfNotNull(NO_TEXT, ONLY_LINK.takeIf { method == "sent_link" && availability == "unknown" }, HOW_TO_ADD_TEXT)
    }

/** The state first. The disclaimer of the service always stands with the counts of the comparison. */
internal fun SocialExport.lines(): List<SourceText> =
    buildList {
        val arrived = receivedAt.shown()
        add(EXPORT_STATES.wordsFor(state))
        add(
            SourceText(
                "Arrived ${arrived.english} · $sizeBytes bytes",
                "Получена ${arrived.russian} · размер в байтах: $sizeBytes",
            ),
        )
        failure?.let { add(SourceText("Reason: $it", "Причина: $it")) }
        found?.let {
            add(
                counts(
                    SourceText("The import found", "Импорт нашёл"),
                    SourceText("posts", "публикаций") to it.posts,
                    SourceText("all records", "всего записей") to it.processed,
                    SourceText("unknown records", "неизвестных записей") to it.unknownRecords,
                    SourceText("unknown files", "неизвестных файлов") to it.unknownSections,
                ),
            )
        }
        comparison?.let {
            add(
                counts(
                    SourceText("Comparison", "Сравнение"),
                    SourceText("in the export and saved here", "в выгрузке и сохранено здесь") to it.matched,
                    SourceText("only in the export", "только в выгрузке") to it.exportOnly,
                    SourceText("only saved here", "только сохранено здесь") to it.captureOnly,
                    SourceText("not comparable", "нельзя сравнить") to it.notComparable,
                ),
            )
            add(SourceText(it.disclaimer, it.disclaimer))
            if (it.warnings.isNotEmpty()) {
                val warnings = it.warnings.joinToString { code -> code.replace('_', ' ') }
                add(SourceText("Warnings: $warnings.", "Предупреждения: $warnings."))
            }
        }
    }

private fun counts(
    name: SourceText,
    vararg counts: Pair<SourceText, Long?>,
): SourceText {
    val known = counts.filter { (_, count) -> count != null }
    return SourceText(
        "${name.english}: ${known.joinToString { (what, count) -> "${what.english}: $count" }}",
        "${name.russian}: ${known.joinToString { (what, count) -> "${what.russian}: $count" }}",
    )
}

internal val NO_TEXT = SourceText("Saved without its text.", "Сохранено без текста.")

private val ONLY_LINK =
    SourceText(
        "Only its link was saved, and nobody has read the post yet.",
        "Сохранена только ссылка, саму публикацию ещё никто не прочитал.",
    )
private val HOW_TO_ADD_TEXT =
    SourceText(
        "To add the text, open the post in a browser with the extension and click the extension.",
        "Чтобы добавить текст, откройте публикацию в браузере с расширением и нажмите на расширение.",
    )

private val METHODS =
    mapOf(
        "official_api" to SourceText("Your bookmark at X", "Ваша закладка в X"),
        "browser_extension" to SourceText("Saved with the browser extension", "Сохранено расширением браузера"),
        "sent_link" to SourceText("Saved by its link", "Сохранено по ссылке"),
        "data_export" to SourceText("From a data export", "Из выгрузки данных"),
    )
private val AUTHORITIES =
    mapOf(
        "explicit_user_capture" to SourceText("You saved it here", "Вы сохранили её здесь"),
        "authoritative_platform_state" to
            SourceText("The provider said that you bookmarked it", "Сервис сообщил, что она у вас в закладках"),
        "export_observation" to SourceText("A data export named it", "Она есть в выгрузке данных"),
    )
private val AVAILABILITY =
    mapOf(
        "available" to SourceText("Available", "Доступна"),
        "deleted" to SourceText("Deleted", "Удалена"),
        "private_or_inaccessible" to SourceText("Private or not reachable", "Закрыта или недоступна"),
        "unknown" to SourceText("Never checked", "Не проверялась"),
    )
private val EXPORT_STATES =
    mapOf(
        "received" to SourceText("Received", "Получена"),
        "inspected" to SourceText("Checked, not read yet", "Проверена, ещё не прочитана"),
        "parsed" to SourceText("Read, not compared yet", "Прочитана, ещё не сравнена"),
        "reconciled" to SourceText("Imported and compared", "Импортирована и сравнена"),
        "running" to SourceText("The import runs", "Импорт идёт"),
        "completed" to SourceText("Imported", "Импортирована"),
        "completed_with_warnings" to SourceText("Imported with warnings", "Импортирована с предупреждениями"),
        "failed" to SourceText("The import failed", "Импорт не удался"),
    )
