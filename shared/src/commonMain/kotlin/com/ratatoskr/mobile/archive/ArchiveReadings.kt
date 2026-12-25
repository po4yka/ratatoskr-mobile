package com.ratatoskr.mobile.archive

import androidx.compose.runtime.mutableStateMapOf
import com.ratatoskr.mobile.source.SourcePage
import com.ratatoskr.mobile.source.SourceReading

/**
 * What the reader opened in one conversation. A message that is scrolled away leaves the screen, so its folds and its
 * loaded texts live here until the conversation itself is left.
 */
internal class ArchiveReadings(
    private val texts: ArchiveTexts,
) : ArchiveTexts {
    private val folds = mutableStateMapOf<ArchiveTextAt.Part, Boolean>()
    private val textReadings = mutableMapOf<Pair<ArchiveTextAt, SourcePage<String>>, SourceReading<String>>()
    private val partReadings = mutableMapOf<ArchiveMessage, SourceReading<ArchivePart>>()

    fun isOpen(part: ArchiveTextAt.Part): Boolean = folds[part] == true

    fun fold(part: ArchiveTextAt.Part) {
        folds[part] = !isOpen(part)
    }

    override fun text(
        at: ArchiveTextAt,
        first: SourcePage<String>,
    ): SourceReading<String> = textReadings.getOrPut(at to first) { texts.text(at, first) }.kept()

    override fun parts(
        conversationId: String,
        message: ArchiveMessage,
    ): SourceReading<ArchivePart> = partReadings.getOrPut(message) { texts.parts(conversationId, message) }.kept()

    fun closeAll() {
        textReadings.values.forEach { it.close() }
        partReadings.values.forEach { it.close() }
    }

    /** The entry on the screen closes its reading when it is scrolled away, and that must not end the real one. */
    private fun <T> SourceReading<T>.kept() = SourceReading(state, more, close = {})
}
