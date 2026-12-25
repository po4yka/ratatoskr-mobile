package com.ratatoskr.mobile.source

import com.ratatoskr.mobile.presentation.MobileLocale
import kotlin.time.Instant

/** One sentence of the source screens in the languages of the app. */
internal data class SourceText(
    val english: String,
    val russian: String,
) {
    fun of(locale: MobileLocale): String =
        when (locale) {
            MobileLocale.English -> english
            MobileLocale.Russian -> russian
        }
}

/** The words for a value of the server. A value that the app does not know stays as it is. */
internal fun Map<String, SourceText>.wordsFor(value: String): SourceText = this[value] ?: SourceText(value, value)

/** A time of the server, to the minute and in UTC, or the words for a missing one. */
internal fun Instant?.shown(missing: SourceText = NOT_KNOWN): SourceText {
    val text = this?.toString()?.take(MINUTES)?.replace('T', ' ') ?: return missing
    return SourceText("$text UTC", "$text UTC")
}

internal fun Long?.shown(): SourceText = this?.let { SourceText("$it", "$it") } ?: NOT_KNOWN

internal val NOT_KNOWN = SourceText("Not known", "Неизвестно")

private const val MINUTES = 16

/** Why a read gave nothing. [service] is the part of Ratatoskr that was asked. */
internal fun SourceFailure.text(
    service: SourceText,
    missing: SourceText,
): SourceText =
    when (this) {
        SourceFailure.PairingRequired -> SourceText("Pair this device again", "Подключите это устройство заново")
        SourceFailure.NotOffered ->
            SourceText(
                "${service.english} is not offered by your Ratatoskr.",
                "${service.russian}: на вашем Ratatoskr этого нет.",
            )
        SourceFailure.CapabilitiesUnknown ->
            SourceText(
                "Ratatoskr has not said what it offers. Refresh the capabilities on the start screen.",
                "Ratatoskr не сообщил, что доступно. Обновите возможности на начальном экране.",
            )
        SourceFailure.Missing -> missing
        SourceFailure.ServiceAway ->
            SourceText(
                "${service.english} does not answer now. Try again in a moment.",
                "${service.russian}: сейчас нет ответа. Попробуйте чуть позже.",
            )
        SourceFailure.TimedOut ->
            SourceText(
                "${service.english} did not answer in time. Try again in a moment.",
                "${service.russian}: ответ не пришёл вовремя. Попробуйте чуть позже.",
            )
        SourceFailure.Busy ->
            SourceText("Too many requests. Try again in a moment.", "Слишком много запросов. Попробуйте чуть позже.")
        SourceFailure.Offline ->
            SourceText("Ratatoskr could not be reached. Try again.", "Нет связи с Ratatoskr. Попробуйте ещё раз.")
        SourceFailure.Refused, SourceFailure.Failed ->
            SourceText("This could not be loaded. Try again.", "Не удалось загрузить. Попробуйте ещё раз.")
    }

/** Whether another try can help. */
internal val SourceFailure.canRetry: Boolean
    get() =
        when (this) {
            SourceFailure.PairingRequired, SourceFailure.NotOffered, SourceFailure.CapabilitiesUnknown, SourceFailure.Missing -> false
            else -> true
        }
