package com.ratatoskr.mobile.archive

/** One message on the way that is shown. [alternatives] are the messages with the same [parent]. */
data class ArchiveStep(
    val message: ArchiveMessage,
    val parent: String,
    val alternatives: List<String>,
)

/**
 * One way through a conversation, from its start to a last message. At each fork it takes the choice of the
 * reader, and without one the newest message.
 */
internal fun archivePath(
    messages: List<ArchiveMessage>,
    choices: Map<String, String>,
): List<ArchiveStep> {
    // An old export names no parent at all, and its messages are one line.
    if (messages.all { it.parentMessageId == null }) {
        return messages.map { ArchiveStep(it, it.messageId, listOf(it.messageId)) }
    }
    val loaded = messages.mapTo(mutableSetOf()) { it.messageId }
    val children = messages.groupBy { message -> message.parentMessageId?.takeIf { it in loaded } ?: START }
    return buildList {
        var parent = START
        // A message has one parent, so no message comes twice on a way from the start.
        while (true) {
            val next = children[parent] ?: break
            val message = next.firstOrNull { it.messageId == choices[parent] } ?: next.last()
            add(ArchiveStep(message, parent, next.map { it.messageId }))
            parent = message.messageId
        }
    }
}

/** The choices that keep this way when newer alternatives come. */
internal fun List<ArchiveStep>.choices(): Map<String, String> = associate { it.parent to it.message.messageId }

/** The parent of a message without one, or with one that is not loaded. */
private const val START = ""

/** What the reader sees of the messages that are loaded. */
internal class ArchiveBranch(
    val path: List<ArchiveStep>,
    /** The branch that the provider showed can still be on a page that is not loaded. */
    val isOpen: Boolean,
)

/** The branch of [current], and the choices of the reader before it. */
internal fun archiveBranch(
    messages: List<ArchiveMessage>,
    current: String?,
    hasMore: Boolean,
    choices: Map<String, String>,
): ArchiveBranch {
    val loaded = messages.associateBy { it.messageId }
    val shown =
        buildMap {
            var message = loaded[current]
            // A message without a loaded parent belongs to the start. Messages that name each other end the walk.
            while (message != null) {
                val parent = message.parentMessageId?.takeIf { it in loaded } ?: START
                if (parent in this) break
                put(parent, message.messageId)
                message = loaded[parent]
            }
        }
    return ArchiveBranch(
        path = archivePath(messages, shown + choices),
        isOpen = current != null && current !in loaded && hasMore,
    )
}
