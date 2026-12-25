package com.ratatoskr.mobile.archive

import com.ratatoskr.mobile.api.generated.model.ClaudeConversation
import com.ratatoskr.mobile.api.generated.model.ClaudeConversationDetail
import com.ratatoskr.mobile.api.generated.model.ClaudeConversationPage
import com.ratatoskr.mobile.api.generated.model.ClaudeImport
import com.ratatoskr.mobile.api.generated.model.ClaudeImportCompleteness
import com.ratatoskr.mobile.api.generated.model.ClaudeImportPage
import com.ratatoskr.mobile.api.generated.model.ClaudeMessage
import com.ratatoskr.mobile.api.generated.model.ClaudeMessagePage
import com.ratatoskr.mobile.api.generated.model.ClaudeMessagePart
import com.ratatoskr.mobile.api.generated.model.ClaudeProject
import com.ratatoskr.mobile.api.generated.model.ClaudeProjectDetail
import com.ratatoskr.mobile.api.generated.model.ClaudeProjectPage
import com.ratatoskr.mobile.source.SourcePage

internal object ClaudeAnswers : ArchiveAnswers {
    override val conversations =
        ArchiveAnswer(ClaudeConversationPage.serializer()) { page -> SourcePage(page.items.map { it.record() }, page.nextCursor) }
    override val conversation = ArchiveAnswer(ClaudeConversationDetail.serializer()) { it.record() }
    override val messages =
        ArchiveAnswer(ClaudeMessagePage.serializer()) { page -> SourcePage(page.items.map { it.record() }, page.nextCursor) }
    override val part = ArchiveAnswer(ClaudeMessagePart.serializer()) { it.record() }
    override val projects =
        ArchiveAnswer(ClaudeProjectPage.serializer()) { page -> SourcePage(page.items.map { it.record() }, page.nextCursor) }
    override val project = ArchiveAnswer(ClaudeProjectDetail.serializer()) { it.record() }
    override val imports =
        ArchiveAnswer(ClaudeImportPage.serializer()) { page -> SourcePage(page.items.map { it.record() }, page.nextCursor) }
}

private fun ClaudeConversation.record() =
    ArchiveConversation(
        sourceId = sourceId,
        projectId = projectId,
        title = title,
        createdAt = createdAt,
        updatedAt = updatedAt,
        upstreamState = upstreamState,
    )

private fun ClaudeConversationDetail.record() =
    ArchiveConversation(
        sourceId = sourceId,
        projectId = projectId,
        title = title,
        createdAt = createdAt,
        updatedAt = updatedAt,
        upstreamState = upstreamState,
        messageCount = messageCount,
    )

private fun ClaudeMessage.record() =
    ArchiveMessage(
        messageId = messageId,
        parentMessageId = parentMessageId,
        role = role,
        createdAt = createdAt,
        partCount = partCount,
        parts = parts.map { it.record() },
    )

private fun ClaudeMessagePart.record() =
    ArchivePart(index = index, kind = kind, format = format, name = name, text = text, nextCursor = nextCursor)

private fun ClaudeProject.record() =
    ArchiveProject(
        sourceId = sourceId,
        title = title,
        description = description,
        firstSeenAt = firstSeenAt,
        upstreamState = upstreamState,
    )

private fun ClaudeProjectDetail.record() =
    ArchiveProject(
        sourceId = sourceId,
        title = title,
        description = description,
        firstSeenAt = firstSeenAt,
        upstreamState = upstreamState,
        conversationCount = conversationCount,
        documentCount = documentCount,
        instructions = instructions,
        nextCursor = nextCursor,
    )

private fun ClaudeImport.record() =
    ArchiveImport(
        state = state,
        acquisition = acquisition,
        sizeBytes = sizeBytes,
        receivedAt = receivedAt,
        finishedAt = finishedAt,
        report = completeness?.report(),
    )

private fun ClaudeImportCompleteness.report() =
    ArchiveReport(status = status, warnings = warnings, counts = counts, unconfirmedPartNames = unconfirmedPartNames)
