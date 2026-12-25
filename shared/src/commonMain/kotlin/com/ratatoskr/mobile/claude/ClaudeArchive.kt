package com.ratatoskr.mobile.claude

import com.ratatoskr.mobile.api.generated.model.ClaudeArtifact
import com.ratatoskr.mobile.api.generated.model.ClaudeArtifactPage
import com.ratatoskr.mobile.api.generated.model.ClaudeArtifactVersion
import com.ratatoskr.mobile.api.generated.model.ClaudeArtifactVersionDetail
import com.ratatoskr.mobile.api.generated.model.ClaudeArtifactVersionPage
import com.ratatoskr.mobile.api.generated.model.ClaudeConversation
import com.ratatoskr.mobile.api.generated.model.ClaudeConversationDetail
import com.ratatoskr.mobile.api.generated.model.ClaudeConversationPage
import com.ratatoskr.mobile.api.generated.model.ClaudeImport
import com.ratatoskr.mobile.api.generated.model.ClaudeImportPage
import com.ratatoskr.mobile.api.generated.model.ClaudeMessage
import com.ratatoskr.mobile.api.generated.model.ClaudeMessagePage
import com.ratatoskr.mobile.api.generated.model.ClaudeMessagePart
import com.ratatoskr.mobile.api.generated.model.ClaudeProject
import com.ratatoskr.mobile.api.generated.model.ClaudeProjectDetail
import com.ratatoskr.mobile.api.generated.model.ClaudeProjectPage
import com.ratatoskr.mobile.library.isLibraryId
import com.ratatoskr.mobile.source.SourceAccess
import com.ratatoskr.mobile.source.SourceAnalysisStore
import com.ratatoskr.mobile.source.SourceFamily
import com.ratatoskr.mobile.source.SourcePage
import com.ratatoskr.mobile.source.SourceReading
import com.ratatoskr.mobile.source.SourceReference
import com.ratatoskr.mobile.source.SourceRequests
import com.ratatoskr.mobile.source.SourceStore
import com.ratatoskr.mobile.source.page
import com.ratatoskr.mobile.source.single
import com.ratatoskr.mobile.source.sourceReading
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

data class ClaudeConversationFilter(
    val projectId: String? = null,
)

data class ClaudeArtifactFilter(
    val conversationId: String? = null,
)

data class ClaudeVersionAt(
    val artifactId: String,
    val versionId: String,
)

/** A text that can be longer than the answer that brought its start. */
sealed interface ClaudeTextAt {
    data class Part(
        val conversationId: String,
        val messageId: String,
        val index: Int,
    ) : ClaudeTextAt

    data class Instructions(
        val projectId: String,
    ) : ClaudeTextAt

    data class Version(
        val at: ClaudeVersionAt,
    ) : ClaudeTextAt
}

/** Reads on where an answer ended. */
interface ClaudeTexts {
    fun text(
        at: ClaudeTextAt,
        first: SourcePage<String>,
    ): SourceReading<String>

    fun parts(
        conversationId: String,
        message: ClaudeMessage,
    ): SourceReading<ClaudeMessagePart>
}

/** The archive of the exports of Claude. It only reads. */
class ClaudeArchive(
    private val requests: SourceRequests,
    val access: StateFlow<SourceAccess>,
    val analysis: SourceAnalysisStore,
    private val scope: CoroutineScope,
) : ClaudeTexts {
    val conversations =
        SourceStore<ClaudeConversationFilter, ClaudeConversation>(access, scope) { filter, cursor ->
            requests
                .read(
                    "$API/conversations",
                    ClaudeConversationPage.serializer(),
                    parameters = mapOf("project_id" to filter.projectId, "cursor" to cursor),
                ) { page -> page.items.all { isLibraryId(it.sourceId) } }
                .page { SourcePage(it.items, it.nextCursor) }
        }

    /** As many projects as one page can have, for the filter. */
    val projectChoices =
        SourceStore<Unit, ClaudeProject>(access, scope) { _, _ ->
            requests
                .read("$API/projects", ClaudeProjectPage.serializer(), parameters = mapOf("limit" to "100")) { page ->
                    page.items.all { isLibraryId(it.sourceId) }
                }.page { SourcePage(it.items) }
        }
    val conversation =
        SourceStore<String, ClaudeConversationDetail>(access, scope) { id, _ ->
            requests
                .read("$API/conversations/{id}", ClaudeConversationDetail.serializer(), mapOf("id" to id)) { it.sourceId == id }
                .single()
        }
    val messages =
        SourceStore<String, ClaudeMessage>(access, scope) { id, cursor ->
            requests
                .read(
                    "$API/conversations/{id}/messages",
                    ClaudeMessagePage.serializer(),
                    mapOf("id" to id),
                    mapOf("cursor" to cursor),
                ) { page -> page.items.all { isLibraryId(it.messageId) } }
                .page { SourcePage(it.items, it.nextCursor) }
        }
    val projects =
        SourceStore<Unit, ClaudeProject>(access, scope) { _, cursor ->
            requests
                .read("$API/projects", ClaudeProjectPage.serializer(), parameters = mapOf("cursor" to cursor)) { page ->
                    page.items.all { isLibraryId(it.sourceId) }
                }.page { SourcePage(it.items, it.nextCursor) }
        }
    val project = SourceStore<String, ClaudeProjectDetail>(access, scope) { id, _ -> readProject(id, null).single() }
    val artifacts =
        SourceStore<ClaudeArtifactFilter, ClaudeArtifact>(access, scope) { filter, cursor ->
            requests
                .read(
                    "$API/artifacts",
                    ClaudeArtifactPage.serializer(),
                    parameters = mapOf("conversation_id" to filter.conversationId, "cursor" to cursor),
                ) { page -> page.items.all { isLibraryId(it.artifactId) } }
                .page { SourcePage(it.items, it.nextCursor) }
        }
    val artifact =
        SourceStore<String, ClaudeArtifact>(access, scope) { id, _ ->
            requests
                .read("$API/artifacts/{id}", ClaudeArtifact.serializer(), mapOf("id" to id)) { it.artifactId == id }
                .single()
        }
    val versions =
        SourceStore<String, ClaudeArtifactVersion>(access, scope) { id, cursor ->
            requests
                .read(
                    "$API/artifacts/{id}/versions",
                    ClaudeArtifactVersionPage.serializer(),
                    mapOf("id" to id),
                    mapOf("cursor" to cursor),
                ) { page -> page.items.all { isLibraryId(it.versionId) } }
                .page { SourcePage(it.items, it.nextCursor) }
        }
    val version =
        SourceStore<ClaudeVersionAt, ClaudeArtifactVersionDetail>(access, scope) { at, _ -> readVersion(at, null).single() }
    val imports =
        SourceStore<Unit, ClaudeImport>(access, scope) { _, cursor ->
            requests
                .read("$API/imports", ClaudeImportPage.serializer(), parameters = mapOf("cursor" to cursor))
                .page { SourcePage(it.items, it.nextCursor) }
        }

    fun refresh() {
        conversations.refresh()
        projectChoices.refresh()
        projects.refresh()
        artifacts.refresh()
        imports.refresh()
    }

    fun openConversation(id: String) {
        if (conversation.state.value.key == id) analysis.refresh()
        conversation.open(id)
        messages.open(id)
    }

    fun openProject(id: String) {
        if (project.state.value.key == id) analysis.refresh()
        project.open(id)
    }

    fun openArtifact(id: String) {
        artifact.open(id)
        versions.open(id)
    }

    fun showAnalysis(conversation: ClaudeConversationDetail) =
        analysis.show(SourceReference(SourceFamily.Conversation, conversation.sourceId))

    fun showAnalysis(project: ClaudeProjectDetail) = analysis.show(SourceReference(SourceFamily.Project, project.sourceId))

    override fun text(
        at: ClaudeTextAt,
        first: SourcePage<String>,
    ): SourceReading<String> =
        sourceReading(access, scope, first) { cursor ->
            when (at) {
                is ClaudeTextAt.Part ->
                    readPart(at.conversationId, at.messageId, at.index, cursor)
                        .page { SourcePage(listOf(it.text.orEmpty()), it.nextCursor) }
                is ClaudeTextAt.Instructions ->
                    readProject(at.projectId, cursor).page { SourcePage(listOf(it.instructions.orEmpty()), it.nextCursor) }
                is ClaudeTextAt.Version ->
                    readVersion(at.at, cursor).page { SourcePage(listOf(it.text.orEmpty()), it.nextCursor) }
            }
        }

    override fun parts(
        conversationId: String,
        message: ClaudeMessage,
    ): SourceReading<ClaudeMessagePart> =
        sourceReading(access, scope, SourcePage(message.parts, message.partAfter(message.parts.size))) { place ->
            val index = place?.toInt() ?: 0
            readPart(conversationId, message.messageId, index, cursor = null)
                .page { SourcePage(listOf(it), message.partAfter(index + 1)) }
        }

    private suspend fun readPart(
        conversationId: String,
        messageId: String,
        index: Int,
        cursor: String?,
    ) = requests.read(
        "$API/conversations/{id}/messages/{message}/parts/$index",
        ClaudeMessagePart.serializer(),
        mapOf("id" to conversationId, "message" to messageId),
        mapOf("cursor" to cursor),
    ) { it.index == index }

    private suspend fun readProject(
        id: String,
        cursor: String?,
    ) = requests.read(
        "$API/projects/{id}",
        ClaudeProjectDetail.serializer(),
        mapOf("id" to id),
        mapOf("cursor" to cursor),
    ) { it.sourceId == id }

    private suspend fun readVersion(
        at: ClaudeVersionAt,
        cursor: String?,
    ) = requests.read(
        "$API/artifacts/{id}/versions/{version}",
        ClaudeArtifactVersionDetail.serializer(),
        mapOf("id" to at.artifactId, "version" to at.versionId),
        mapOf("cursor" to cursor),
    ) { it.versionId == at.versionId }

    private companion object {
        const val API = "/v1/claude"
    }
}

/** The place of the next part, in the form of a cursor. */
internal fun ClaudeMessage.partAfter(count: Int): String? = count.takeIf { it < partCount }?.toString()
