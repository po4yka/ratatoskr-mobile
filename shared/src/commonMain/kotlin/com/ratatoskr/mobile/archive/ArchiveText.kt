package com.ratatoskr.mobile.archive

import com.ratatoskr.mobile.source.SourceText
import com.ratatoskr.mobile.source.shown
import com.ratatoskr.mobile.source.wordsFor

internal fun ArchiveProvider.name() = SourceText(label, label)

internal val ArchiveProvider.archive get() = SourceText("The $label archive", "Архив $label")

internal fun conversationTitle(title: String?): SourceText = title.orWords("Untitled conversation", "Разговор без названия")

internal fun projectTitle(title: String?): SourceText = title.orWords("Untitled project", "Проект без названия")

internal fun artifactTitle(title: String?): SourceText = title.orWords("Untitled Artifact", "Артефакт без названия")

internal fun String?.orWords(
    english: String,
    russian: String,
): SourceText = this?.let { SourceText(it, it) } ?: SourceText(english, russian)

/** What the archive knows about a record at its service. */
internal fun upstreamText(state: String): SourceText = UPSTREAM.wordsFor(state)

/** The same for a listing, where the usual state needs no words. */
internal fun upstreamNote(state: String?): SourceText? = state?.takeUnless { it == "present" }?.let(::upstreamText)

internal fun ArchiveMessage.heading(provider: ArchiveProvider): SourceText {
    val who = if (role == "assistant") provider.name() else ROLES.wordsFor(role)
    val time = createdAt.shown(UNKNOWN_TIME)
    return SourceText("${who.english} · ${time.english}", "${who.russian} · ${time.russian}")
}

/** The name of a folded part, or null for what was said to the reader. */
internal fun ArchivePart.foldedName(): SourceText? {
    if (kind in SAID && format != "json") return null
    val what = KINDS.wordsFor(kind)
    return name?.let { SourceText("${what.english}: $it", "${what.russian}: $it") } ?: what
}

internal fun ArchiveImport.lines(provider: ArchiveProvider): List<SourceText> =
    buildList {
        add(IMPORT_STATES.wordsFor(state))
        val way =
            if (acquisition == "consumer_export") {
                SourceText("Export of ${provider.label}", "Выгрузка ${provider.label}")
            } else {
                SourceText(acquisition, acquisition)
            }
        val arrived = receivedAt.shown(UNKNOWN_TIME)
        val ended = finishedAt?.shown()
        add(
            SourceText(
                "${way.english} · $sizeBytes bytes · Arrived ${arrived.english}" +
                    ended?.let { " · Ended ${it.english}" }.orEmpty(),
                "${way.russian} · размер в байтах: $sizeBytes · Получена: ${arrived.russian}" +
                    ended?.let { " · Завершено: ${it.russian}" }.orEmpty(),
            ),
        )
        addAll(report?.lines() ?: listOf(SourceText("There is no report yet.", "Отчёта ещё нет.")))
    }

private fun ArchiveReport.lines(): List<SourceText> =
    buildList {
        add(COVERAGE.wordsFor(status))
        if (warnings.isNotEmpty()) {
            val codes = warnings.joinToString { it.spaced() }
            add(SourceText("Warnings: $codes.", "Предупреждения: $codes."))
        }
        if (unconfirmedPartNames.isNotEmpty()) {
            val names = unconfirmedPartNames.joinToString()
            add(
                SourceText(
                    "Files of the export that are not proven to have arrived: $names.",
                    "Файлы выгрузки, получение которых не подтверждено: $names.",
                ),
            )
        }
        val found = counts.filterValues { it > 0 }
        if (found.isNotEmpty()) {
            val shown = found.entries.joinToString { (name, count) -> "${name.spaced()}: $count" }
            add(SourceText("The import found: $shown", "Импорт нашёл: $shown"))
        }
    }

private fun String.spaced() = replace('_', ' ')

internal val UNKNOWN_TIME = SourceText("at an unknown time", "время неизвестно")

/** What was said to the reader. Everything else is folded. */
private val SAID = setOf("text", "markdown")
private val UPSTREAM =
    mapOf(
        "present" to SourceText("There in the latest export", "Есть в последней выгрузке"),
        "missing_from_latest_snapshot" to SourceText("Not in the latest export", "Нет в последней выгрузке"),
        "explicitly_deleted" to SourceText("Deleted at Claude", "Удалено в Claude"),
        "access_lost" to SourceText("No access at Claude any more", "Доступа в Claude больше нет"),
        "unknown" to SourceText("Not known", "Неизвестно"),
    )
private val ROLES =
    mapOf(
        "user" to SourceText("User", "Пользователь"),
        "system" to SourceText("System", "Система"),
        "tool" to SourceText("Tool", "Инструмент"),
        "internal" to SourceText("Internal", "Служебное"),
        "unknown" to SourceText("Unknown role", "Неизвестная роль"),
    )
private val KINDS =
    mapOf(
        "thinking" to SourceText("Thinking", "Размышления"),
        "tool_call" to SourceText("Tool call", "Вызов инструмента"),
        "tool_result" to SourceText("Tool result", "Результат инструмента"),
        "context" to SourceText("Standing instructions", "Постоянные инструкции"),
        "image" to SourceText("Image", "Изображение"),
        "document" to SourceText("Document", "Документ"),
        "attachment" to SourceText("Attachment", "Вложение"),
        "file" to SourceText("File", "Файл"),
        "citation" to SourceText("Citation", "Цитата"),
        "injected_prompt" to SourceText("Inserted prompt", "Вставленная инструкция"),
        "code" to SourceText("Code", "Код"),
        "artifact" to SourceText("Artifact", "Артефакт"),
        "unknown" to SourceText("Unknown block", "Неизвестный блок"),
    )
private val IMPORT_STATES =
    mapOf(
        "pending" to SourceText("The import runs", "Импорт идёт"),
        "completed" to SourceText("Imported", "Импортирована"),
        "partial" to SourceText("Partly imported", "Импортирована частично"),
        "failed" to SourceText("The import failed", "Импорт не удался"),
        "quarantined" to SourceText("Quarantined", "В карантине"),
        "cancelled" to SourceText("Cancelled", "Отменена"),
    )
private val COVERAGE =
    mapOf(
        "complete" to SourceText("The export was read completely.", "Выгрузка прочитана полностью."),
        "structurally_partial" to
            SourceText("Not everything of the export was understood.", "Не всё в выгрузке удалось разобрать."),
        "assets_partial" to
            SourceText("Files that the export names are missing.", "Не хватает файлов, которые названы в выгрузке."),
        "unknown" to
            SourceText(
                "It is not known how much of the export was read.",
                "Неизвестно, какая часть выгрузки прочитана.",
            ),
    )
