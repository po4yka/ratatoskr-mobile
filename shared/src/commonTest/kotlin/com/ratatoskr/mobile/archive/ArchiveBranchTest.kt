package com.ratatoskr.mobile.archive

import kotlin.test.Test
import kotlin.test.assertEquals

class ArchiveBranchTest {
    private val tree =
        listOf(message("q", null), message("a1", "q"), message("a2", "q"), message("b1", "a1"), message("b2", "a2"))

    @Test
    fun the_way_follows_the_newest_alternative_and_never_mixes_two() {
        val path = archivePath(tree, emptyMap())

        assertEquals(listOf("q", "a2", "b2"), path.ids())
        assertEquals(listOf(listOf("q"), listOf("a1", "a2"), listOf("b2")), path.map { it.alternatives })
    }

    @Test
    fun the_choice_of_the_reader_counts() {
        assertEquals(listOf("q", "a1", "b1"), archivePath(tree, mapOf("q" to "a1")).ids())
    }

    @Test
    fun a_newer_alternative_does_not_take_the_branch_of_the_reader() {
        val choices = archivePath(tree, emptyMap()).choices()

        assertEquals(listOf("q", "a2", "b2"), archivePath(tree + message("a3", "q"), choices).ids())
    }

    @Test
    fun an_export_without_any_parent_is_one_line() {
        val path = archivePath(listOf(message("x", null), message("y", null)), emptyMap())

        assertEquals(listOf("x", "y"), path.ids())
        assertEquals(listOf(1, 1), path.map { it.alternatives.size })
    }

    @Test
    fun a_message_that_lost_its_parent_is_another_start() {
        assertEquals(listOf("q", "lost"), archivePath(tree + message("lost", null), emptyMap()).first().alternatives)
        assertEquals(listOf("b", "c"), archivePath(listOf(message("b", "later"), message("c", "b")), emptyMap()).ids())
    }

    @Test
    fun messages_that_name_each_other_do_not_hang_the_way() {
        val loop = listOf(message("q", null), message("x", "y"), message("y", "x"))

        assertEquals(listOf("q"), archivePath(loop, emptyMap()).ids())
    }

    @Test
    fun the_branch_that_the_provider_showed_comes_before_a_newer_one() {
        assertEquals(listOf("q", "a1", "b1"), archiveBranch(tree, "b1", hasMore = false, emptyMap()).path.ids())
        assertEquals(listOf("q", "a2", "b2"), archiveBranch(tree, null, hasMore = false, emptyMap()).path.ids())
        val chosen = archiveBranch(tree, "b1", hasMore = false, mapOf("q" to "a2"))
        assertEquals(listOf("q", "a2", "b2"), chosen.path.ids())
    }

    @Test
    fun the_branch_is_open_until_its_last_message_is_loaded() {
        val first = tree.take(2)

        assertEquals(true, archiveBranch(first, "b2", hasMore = true, emptyMap()).isOpen)
        assertEquals(false, archiveBranch(tree, "b2", hasMore = true, emptyMap()).isOpen)
        assertEquals(false, archiveBranch(first, null, hasMore = true, emptyMap()).isOpen)
        // The archive can lack the message that the export names.
        val missing = archiveBranch(tree, "gone", hasMore = false, emptyMap())
        assertEquals(false, missing.isOpen)
        assertEquals(listOf("q", "a2", "b2"), missing.path.ids())
    }

    @Test
    fun a_loop_above_the_shown_message_does_not_hang_the_way() {
        val loop = listOf(message("q", null), message("x", "y"), message("y", "x"))

        assertEquals(listOf("q"), archiveBranch(loop, "x", hasMore = false, emptyMap()).path.ids())
    }

    private fun List<ArchiveStep>.ids() = map { it.message.messageId }

    private fun message(
        id: String,
        parent: String?,
    ) = ArchiveMessage(
        createdAt = null,
        messageId = id,
        parentMessageId = parent,
        partCount = 0,
        parts = emptyList(),
        role = "user",
    )
}
