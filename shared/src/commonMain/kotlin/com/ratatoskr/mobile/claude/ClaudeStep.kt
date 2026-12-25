package com.ratatoskr.mobile.claude

import com.ratatoskr.mobile.api.generated.model.ClaudeMessage

/** One message on the way that is shown. [alternatives] are the messages with the same [parent]. */
data class ClaudeStep(
    val message: ClaudeMessage,
    val parent: String,
    val alternatives: List<String>,
)

/**
 * One way through a conversation, from its start to a last message. At each fork it takes the choice of the
 * reader, and without one the newest message.
 */
internal fun claudePath(
    messages: List<ClaudeMessage>,
    choices: Map<String, String>,
): List<ClaudeStep> {
    // An old export names no parent at all, and its messages are one line.
    if (messages.all { it.parentMessageId == null }) {
        return messages.map { ClaudeStep(it, it.messageId, listOf(it.messageId)) }
    }
    val loaded = messages.mapTo(mutableSetOf()) { it.messageId }
    val children = messages.groupBy { message -> message.parentMessageId?.takeIf { it in loaded } ?: START }
    return buildList {
        var parent = START
        // A message has one parent, so no message comes twice on a way from the start.
        while (true) {
            val next = children[parent] ?: break
            val message = next.firstOrNull { it.messageId == choices[parent] } ?: next.last()
            add(ClaudeStep(message, parent, next.map { it.messageId }))
            parent = message.messageId
        }
    }
}

/** The choices that keep this way when newer alternatives come. */
internal fun List<ClaudeStep>.choices(): Map<String, String> = associate { it.parent to it.message.messageId }

/** The parent of a message without one, or with one that is not loaded. */
private const val START = ""
