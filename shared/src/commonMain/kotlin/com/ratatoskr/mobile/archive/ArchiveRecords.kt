package com.ratatoskr.mobile.archive

import kotlin.time.Instant

/** [service] is the name in the routes and in the capability document. */
enum class ArchiveProvider(
    val service: String,
    val label: String,
    /** The lists that the service has. */
    val views: List<ArchiveView>,
    internal val answers: ArchiveAnswers,
    /** How many messages a page can have, or null for the usual number. */
    internal val messageLimit: String? = null,
) {
    Claude("claude", "Claude", ArchiveView.entries, ClaudeAnswers),

    // A conversation is read up to the message that ChatGPT showed last, so its pages are as long as they can be.
    ChatGpt("chatgpt", "ChatGPT", ArchiveView.entries - ArchiveView.Artifacts, ChatGptAnswers, messageLimit = "100"),
}

/** A conversation, the same for every service. A listing and a service leave out what is null. */
data class ArchiveConversation(
    val sourceId: String,
    val projectId: String?,
    val title: String?,
    val createdAt: Instant?,
    val updatedAt: Instant?,
    val upstreamState: String? = null,
    val messageCount: Long? = null,
    /** The last message of the branch that the provider showed. */
    val currentMessageId: String? = null,
)

data class ArchiveProject(
    val sourceId: String,
    val title: String?,
    val description: String?,
    val firstSeenAt: Instant?,
    val upstreamState: String? = null,
    val conversationCount: Long? = null,
    val documentCount: Long? = null,
    val instructions: String? = null,
    val nextCursor: String? = null,
)

data class ArchiveMessage(
    val messageId: String,
    val parentMessageId: String?,
    val role: String,
    val createdAt: Instant?,
    val partCount: Long,
    val parts: List<ArchivePart>,
)

data class ArchivePart(
    val index: Int,
    val kind: String,
    val format: String,
    val name: String?,
    val text: String?,
    val nextCursor: String?,
)

data class ArchiveImport(
    val state: String,
    val acquisition: String,
    val sizeBytes: Long,
    val receivedAt: Instant?,
    val finishedAt: Instant?,
    val report: ArchiveReport?,
)

data class ArchiveReport(
    val status: String,
    val warnings: List<String>,
    val counts: Map<String, Int>,
    val unconfirmedPartNames: List<String> = emptyList(),
)
