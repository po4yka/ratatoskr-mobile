package com.ratatoskr.mobile.claude

import com.ratatoskr.mobile.api.generated.model.ClaudeMessage
import kotlin.test.Test
import kotlin.test.assertEquals

class ClaudeBranchesTest {
    private val tree =
        listOf(message("q", null), message("a1", "q"), message("a2", "q"), message("b1", "a1"), message("b2", "a2"))

    @Test
    fun the_way_follows_the_newest_alternative_and_never_mixes_two() {
        val path = claudePath(tree, emptyMap())

        assertEquals(listOf("q", "a2", "b2"), path.ids())
        assertEquals(listOf(listOf("q"), listOf("a1", "a2"), listOf("b2")), path.map { it.alternatives })
    }

    @Test
    fun the_choice_of_the_reader_counts() {
        assertEquals(listOf("q", "a1", "b1"), claudePath(tree, mapOf("q" to "a1")).ids())
    }

    @Test
    fun a_newer_alternative_does_not_take_the_branch_of_the_reader() {
        val choices = claudePath(tree, emptyMap()).choices()

        assertEquals(listOf("q", "a2", "b2"), claudePath(tree + message("a3", "q"), choices).ids())
    }

    @Test
    fun an_export_without_any_parent_is_one_line() {
        val path = claudePath(listOf(message("x", null), message("y", null)), emptyMap())

        assertEquals(listOf("x", "y"), path.ids())
        assertEquals(listOf(1, 1), path.map { it.alternatives.size })
    }

    @Test
    fun a_message_that_lost_its_parent_is_another_start() {
        assertEquals(listOf("q", "lost"), claudePath(tree + message("lost", null), emptyMap()).first().alternatives)
        assertEquals(listOf("b", "c"), claudePath(listOf(message("b", "later"), message("c", "b")), emptyMap()).ids())
    }

    @Test
    fun messages_that_name_each_other_do_not_hang_the_way() {
        val loop = listOf(message("q", null), message("x", "y"), message("y", "x"))

        assertEquals(listOf("q"), claudePath(loop, emptyMap()).ids())
    }

    private fun List<ClaudeStep>.ids() = map { it.message.messageId }

    private fun message(
        id: String,
        parent: String?,
    ) = ClaudeMessage(
        createdAt = null,
        messageId = id,
        parentMessageId = parent,
        partCount = 0,
        parts = emptyList(),
        role = "user",
    )
}
