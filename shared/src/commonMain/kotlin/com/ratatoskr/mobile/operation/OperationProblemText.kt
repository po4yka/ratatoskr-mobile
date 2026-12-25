package com.ratatoskr.mobile.operation

import com.ratatoskr.mobile.presentation.MobileLocale

/**
 * The sentence for a stable code of an operation. The message that came with the code is not shown, and
 * an unknown code gets a general sentence without the code itself.
 */
internal fun operationProblemText(
    code: String,
    locale: MobileLocale,
): String =
    when (locale) {
        MobileLocale.English -> ENGLISH[code] ?: "A part of the work did not finish."
        MobileLocale.Russian -> RUSSIAN[code] ?: "Часть работы не завершилась."
    }

private val ENGLISH =
    mapOf(
        "knowledge.analysis.deferred" to "The document is saved. Its analysis waits and will come later.",
        "knowledge.analysis.document_empty" to "There is no analysis, because the document has no text.",
        "knowledge.analysis.document_too_large" to "There is no analysis, because the document is too large for it.",
        "knowledge.analysis.post_without_text" to "There is no analysis, because the post has no text.",
        "knowledge.analysis.source_removed" to "There is no analysis, because the post was removed.",
        "knowledge.analysis.provider_refused" to "There is no analysis, because the analysis provider refused the document.",
        "knowledge.analysis.answer_invalid" to "There is no analysis, because the provider gave an answer that cannot be used.",
        "knowledge.analysis.failed" to "The analysis failed.",
        "content.extraction.no_text_layer" to "The PDF holds only images of pages, so there is no text to read.",
        "content.extraction.encrypted" to "The PDF is protected with a password.",
        "content.extraction.unsupported_media" to "Ratatoskr cannot read this type of content.",
        "content.extraction.source_unavailable" to "The shared file is not available to Ratatoskr any more.",
        "content.extraction.failed" to "Ratatoskr could not read the content of the source.",
        "content.document.not_ingested" to "The document was read, but it is too large for the library.",
        "platform.operation.stale" to "The operation showed no progress for a day and was ended.",
    )

private val RUSSIAN =
    mapOf(
        "knowledge.analysis.deferred" to "Документ сохранён. Анализ ждёт своей очереди и появится позже.",
        "knowledge.analysis.document_empty" to "Анализа нет: в документе нет текста.",
        "knowledge.analysis.document_too_large" to "Анализа нет: документ для него слишком большой.",
        "knowledge.analysis.post_without_text" to "Анализа нет: в публикации нет текста.",
        "knowledge.analysis.source_removed" to "Анализа нет: публикация удалена.",
        "knowledge.analysis.provider_refused" to "Анализа нет: провайдер анализа отказался обрабатывать документ.",
        "knowledge.analysis.answer_invalid" to "Анализа нет: ответ провайдера нельзя использовать.",
        "knowledge.analysis.failed" to "Анализ не удался.",
        "content.extraction.no_text_layer" to "В PDF только изображения страниц, текста для чтения нет.",
        "content.extraction.encrypted" to "PDF защищён паролем.",
        "content.extraction.unsupported_media" to "Ratatoskr не умеет читать содержимое этого типа.",
        "content.extraction.source_unavailable" to "Отправленный файл больше не доступен Ratatoskr.",
        "content.extraction.failed" to "Ratatoskr не смог прочитать содержимое источника.",
        "content.document.not_ingested" to "Документ прочитан, но он слишком большой для библиотеки.",
        "platform.operation.stale" to "Операция сутки не подавала признаков работы и была завершена.",
    )
