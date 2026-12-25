package com.ratatoskr.mobile.archive

import com.ratatoskr.mobile.api.generated.model.ChatGptConversation
import com.ratatoskr.mobile.api.generated.model.ChatGptConversationDetail
import com.ratatoskr.mobile.api.generated.model.ChatGptConversationPage
import com.ratatoskr.mobile.api.generated.model.ChatGptImport
import com.ratatoskr.mobile.api.generated.model.ChatGptImportCompleteness
import com.ratatoskr.mobile.api.generated.model.ChatGptImportPage
import com.ratatoskr.mobile.api.generated.model.ChatGptMessage
import com.ratatoskr.mobile.api.generated.model.ChatGptMessagePage
import com.ratatoskr.mobile.api.generated.model.ChatGptMessagePart
import com.ratatoskr.mobile.api.generated.model.ChatGptProject
import com.ratatoskr.mobile.api.generated.model.ChatGptProjectDetail
import com.ratatoskr.mobile.api.generated.model.ChatGptProjectPage
import com.ratatoskr.mobile.source.SourcePage

internal object ChatGptAnswers : ArchiveAnswers {
    override val conversations =
        ArchiveAnswer(ChatGptConversationPage.serializer()) { page -> SourcePage(page.items.map { it.record() }, page.nextCursor) }
    override val conversation = ArchiveAnswer(ChatGptConversationDetail.serializer()) { it.record() }
    override val messages =
        ArchiveAnswer(ChatGptMessagePage.serializer()) { page -> SourcePage(page.items.map { it.record() }, page.nextCursor) }
    override val part = ArchiveAnswer(ChatGptMessagePart.serializer()) { it.record() }
    override val projects =
        ArchiveAnswer(ChatGptProjectPage.serializer()) { page -> SourcePage(page.items.map { it.record() }, page.nextCursor) }
    override val project = ArchiveAnswer(ChatGptProjectDetail.serializer()) { it.record() }
    override val imports =
        ArchiveAnswer(ChatGptImportPage.serializer()) { page -> SourcePage(page.items.map { it.record() }, page.nextCursor) }
}

private fun ChatGptConversation.record() =
    ArchiveConversation(
        sourceId = sourceId,
        projectId = projectId,
        title = title,
        createdAt = createdAt,
        updatedAt = updatedAt,
    )

private fun ChatGptConversationDetail.record() =
    ArchiveConversation(
        sourceId = sourceId,
        projectId = projectId,
        title = title,
        createdAt = createdAt,
        updatedAt = updatedAt,
        messageCount = messageCount,
        currentMessageId = currentMessageId,
    )

private fun ChatGptMessage.record() =
    ArchiveMessage(
        messageId = messageId,
        parentMessageId = parentMessageId,
        role = role,
        createdAt = createdAt,
        partCount = partCount,
        parts = parts.map { it.record() },
    )

private fun ChatGptMessagePart.record() =
    ArchivePart(index = index, kind = kind, format = format, name = name, text = text, nextCursor = nextCursor)

private fun ChatGptProject.record() =
    ArchiveProject(
        sourceId = sourceId,
        title = title,
        description = description,
        firstSeenAt = firstSeenAt,
    )

private fun ChatGptProjectDetail.record() =
    ArchiveProject(
        sourceId = sourceId,
        title = title,
        description = description,
        firstSeenAt = firstSeenAt,
        conversationCount = conversationCount,
        instructions = instructions,
        nextCursor = nextCursor,
    )

private fun ChatGptImport.record() =
    ArchiveImport(
        state = state,
        acquisition = acquisition,
        sizeBytes = sizeBytes,
        receivedAt = receivedAt,
        finishedAt = finishedAt,
        report = completeness?.report(),
    )

private fun ChatGptImportCompleteness.report() = ArchiveReport(status = status, warnings = warnings, counts = counts)
