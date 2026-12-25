package com.ratatoskr.mobile.archive

import com.ratatoskr.mobile.source.SourcePage
import com.ratatoskr.mobile.source.SourceReading
import com.ratatoskr.mobile.source.SourceState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.Test
import kotlin.test.assertEquals

class ArchiveReadingsTest {
    private val opened = mutableListOf<Any>()
    private var closed = 0
    private val readings =
        ArchiveReadings(
            object : ArchiveTexts {
                override fun text(
                    at: ArchiveTextAt,
                    first: SourcePage<String>,
                ) = reading(at, first)

                override fun parts(
                    conversationId: String,
                    message: ArchiveMessage,
                ) = reading(message.messageId, SourcePage(message.parts, "1"))
            },
        )

    @Test
    fun a_text_that_leaves_the_screen_and_comes_back_keeps_what_was_loaded() {
        readings.text(AT, FIRST).run {
            more()
            close()
        }

        assertEquals(
            listOf("one", "one"),
            readings
                .text(AT, FIRST)
                .state.value.items,
        )
        assertEquals(listOf<Any>(AT), opened)
        assertEquals(0, closed)
    }

    @Test
    fun every_message_and_every_text_has_its_own_reading() {
        readings.text(AT, FIRST)
        readings.text(AT.copy(index = 1), FIRST)
        readings.parts("c", message("a"))
        readings.parts("c", message("b"))
        readings.parts("c", message("a"))

        assertEquals(listOf(AT, AT.copy(index = 1), "a", "b"), opened)
    }

    @Test
    fun the_end_of_the_screen_closes_every_reading() {
        readings.text(AT, FIRST)
        readings.parts("c", message("a"))

        readings.closeAll()

        assertEquals(2, closed)
    }

    private fun <T> reading(
        key: Any,
        first: SourcePage<T>,
    ): SourceReading<T> {
        opened += key
        val state = MutableStateFlow(SourceState(Unit, first.items, first.next))
        return SourceReading(state, more = { state.value = SourceState(Unit, first.items + first.items) }, close = { closed += 1 })
    }

    private fun message(id: String) =
        ArchiveMessage(
            createdAt = null,
            messageId = id,
            parentMessageId = null,
            partCount = 2,
            parts = emptyList(),
            role = "user",
        )

    private companion object {
        val AT = ArchiveTextAt.Part("c", "a", 0)
        val FIRST = SourcePage(listOf("one"), "next")
    }
}
