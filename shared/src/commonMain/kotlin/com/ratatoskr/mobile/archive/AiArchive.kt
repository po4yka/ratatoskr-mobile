package com.ratatoskr.mobile.archive

import com.ratatoskr.mobile.api.generated.model.ClaudeArtifact
import com.ratatoskr.mobile.api.generated.model.ClaudeArtifactPage
import com.ratatoskr.mobile.api.generated.model.ClaudeArtifactVersion
import com.ratatoskr.mobile.api.generated.model.ClaudeArtifactVersionDetail
import com.ratatoskr.mobile.api.generated.model.ClaudeArtifactVersionPage
import com.ratatoskr.mobile.source.SourceAccess
import com.ratatoskr.mobile.source.SourceAnalysisStore
import com.ratatoskr.mobile.source.SourceFamily
import com.ratatoskr.mobile.source.SourcePage
import com.ratatoskr.mobile.source.SourceReading
import com.ratatoskr.mobile.source.SourceReference
import com.ratatoskr.mobile.source.SourceRequests
import com.ratatoskr.mobile.source.SourceStore
import com.ratatoskr.mobile.source.isSourceId
import com.ratatoskr.mobile.source.page
import com.ratatoskr.mobile.source.single
import com.ratatoskr.mobile.source.sourceReading
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

data class ArchiveConversationFilter(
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
sealed interface ArchiveTextAt {
    data class Part(
        val conversationId: String,
        val messageId: String,
        val index: Int,
    ) : ArchiveTextAt

    data class Instructions(
        val projectId: String,
    ) : ArchiveTextAt

    data class Version(
        val at: ClaudeVersionAt,
    ) : ArchiveTextAt
}

/** Reads on where an answer ended. */
interface ArchiveTexts {
    fun text(
        at: ArchiveTextAt,
        first: SourcePage<String>,
    ): SourceReading<String>

    fun parts(
        conversationId: String,
        message: ArchiveMessage,
    ): SourceReading<ArchivePart>
}

/** The archive of the exports of one service. It only reads. */
class AiArchive(
    val provider: ArchiveProvider,
    private val requests: SourceRequests,
    val access: StateFlow<SourceAccess>,
    val analysis: SourceAnalysisStore,
    private val scope: CoroutineScope,
) : ArchiveTexts {
    private val api = "/v1/${provider.service}"
    private val answers = provider.answers

    val conversations =
        SourceStore<ArchiveConversationFilter, ArchiveConversation>(access, scope) { filter, cursor ->
            read(
                answers.conversations,
                "conversations",
                parameters = mapOf("project_id" to filter.projectId, "cursor" to cursor),
            ) { page -> page.items.all { isSourceId(it.sourceId) } }
        }

    /** As many projects as one page can have, for the filter. */
    val projectChoices =
        SourceStore<Unit, ArchiveProject>(access, scope) { _, _ -> readProjects("limit" to "100").page { SourcePage(it.items) } }
    val conversation =
        SourceStore<String, ArchiveConversation>(access, scope) { id, _ ->
            read(answers.conversation, "conversations/{id}", mapOf("id" to id)) { it.sourceId == id }.single()
        }
    val messages =
        SourceStore<String, ArchiveMessage>(access, scope) { id, cursor ->
            read(
                answers.messages,
                "conversations/{id}/messages",
                mapOf("id" to id),
                mapOf("limit" to provider.messageLimit, "cursor" to cursor),
            ) { page -> page.items.all { isSourceId(it.messageId) } }
        }
    val projects = SourceStore<Unit, ArchiveProject>(access, scope) { _, cursor -> readProjects("cursor" to cursor) }
    val project = SourceStore<String, ArchiveProject>(access, scope) { id, _ -> readProject(id, null).single() }

    // Only Claude has Artifacts. The screens of another service never open these.
    val artifacts =
        SourceStore<ClaudeArtifactFilter, ClaudeArtifact>(access, scope) { filter, cursor ->
            requests
                .read(
                    "$api/artifacts",
                    ClaudeArtifactPage.serializer(),
                    parameters = mapOf("conversation_id" to filter.conversationId, "cursor" to cursor),
                ) { page -> page.items.all { isSourceId(it.artifactId) } }
                .page { SourcePage(it.items, it.nextCursor) }
        }
    val artifact =
        SourceStore<String, ClaudeArtifact>(access, scope) { id, _ ->
            requests
                .read("$api/artifacts/{id}", ClaudeArtifact.serializer(), mapOf("id" to id)) { it.artifactId == id }
                .single()
        }
    val versions =
        SourceStore<String, ClaudeArtifactVersion>(access, scope) { id, cursor ->
            requests
                .read(
                    "$api/artifacts/{id}/versions",
                    ClaudeArtifactVersionPage.serializer(),
                    mapOf("id" to id),
                    mapOf("cursor" to cursor),
                ) { page -> page.items.all { isSourceId(it.versionId) } }
                .page { SourcePage(it.items, it.nextCursor) }
        }
    val version =
        SourceStore<ClaudeVersionAt, ClaudeArtifactVersionDetail>(access, scope) { at, _ -> readVersion(at, null).single() }

    val imports =
        SourceStore<Unit, ArchiveImport>(access, scope) { _, cursor ->
            read(answers.imports, "imports", parameters = mapOf("cursor" to cursor))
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

    fun showAnalysis(conversation: ArchiveConversation) = analysis.show(SourceReference(SourceFamily.Conversation, conversation.sourceId))

    fun showAnalysis(project: ArchiveProject) = analysis.show(SourceReference(SourceFamily.Project, project.sourceId))

    override fun text(
        at: ArchiveTextAt,
        first: SourcePage<String>,
    ): SourceReading<String> =
        sourceReading(access, scope, first) { cursor ->
            when (at) {
                is ArchiveTextAt.Part ->
                    readPart(at.conversationId, at.messageId, at.index, cursor)
                        .page { SourcePage(listOf(it.text.orEmpty()), it.nextCursor) }
                is ArchiveTextAt.Instructions ->
                    readProject(at.projectId, cursor).page { SourcePage(listOf(it.instructions.orEmpty()), it.nextCursor) }
                is ArchiveTextAt.Version ->
                    readVersion(at.at, cursor).page { SourcePage(listOf(it.text.orEmpty()), it.nextCursor) }
            }
        }

    override fun parts(
        conversationId: String,
        message: ArchiveMessage,
    ): SourceReading<ArchivePart> =
        sourceReading(access, scope, SourcePage(message.parts, message.partAfter(message.parts.size))) { place ->
            val index = place?.toInt() ?: 0
            readPart(conversationId, message.messageId, index, cursor = null)
                .page { SourcePage(listOf(it), message.partAfter(index + 1)) }
        }

    private suspend fun <T> read(
        answer: ArchiveAnswer<*, T>,
        path: String,
        ids: Map<String, String> = emptyMap(),
        parameters: Map<String, String?> = emptyMap(),
        isValid: (T) -> Boolean = { true },
    ) = answer.read(requests, "$api/$path", ids, parameters, isValid)

    private suspend fun readPart(
        conversationId: String,
        messageId: String,
        index: Int,
        cursor: String?,
    ) = read(
        answers.part,
        "conversations/{id}/messages/{message}/parts/$index",
        mapOf("id" to conversationId, "message" to messageId),
        mapOf("cursor" to cursor),
    ) { it.index == index }

    private suspend fun readProjects(parameter: Pair<String, String?>) =
        read(answers.projects, "projects", parameters = mapOf(parameter)) { page -> page.items.all { isSourceId(it.sourceId) } }

    private suspend fun readProject(
        id: String,
        cursor: String?,
    ) = read(answers.project, "projects/{id}", mapOf("id" to id), mapOf("cursor" to cursor)) { it.sourceId == id }

    private suspend fun readVersion(
        at: ClaudeVersionAt,
        cursor: String?,
    ) = requests.read(
        "$api/artifacts/{id}/versions/{version}",
        ClaudeArtifactVersionDetail.serializer(),
        mapOf("id" to at.artifactId, "version" to at.versionId),
        mapOf("cursor" to cursor),
    ) { it.versionId == at.versionId }
}

/** The place of the next part, in the form of a cursor. */
internal fun ArchiveMessage.partAfter(count: Int): String? = count.takeIf { it < partCount }?.toString()
