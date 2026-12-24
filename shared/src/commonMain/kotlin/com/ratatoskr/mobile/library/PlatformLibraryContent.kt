package com.ratatoskr.mobile.library

import com.ratatoskr.mobile.api.generated.model.ErrorEnvelope
import com.ratatoskr.mobile.api.generated.model.LibraryAnalysis
import com.ratatoskr.mobile.api.generated.model.LibraryCollection
import com.ratatoskr.mobile.api.generated.model.LibraryCollectionItemPage
import com.ratatoskr.mobile.api.generated.model.LibraryCollectionPage
import com.ratatoskr.mobile.api.generated.model.LibraryFavorite
import com.ratatoskr.mobile.api.generated.model.LibraryName
import com.ratatoskr.mobile.api.generated.model.LibraryPage
import com.ratatoskr.mobile.api.generated.model.LibraryTag
import com.ratatoskr.mobile.api.generated.model.LibraryTagPage
import com.ratatoskr.mobile.identity.Authorization
import com.ratatoskr.mobile.submission.AuthorizedRequestExecutor
import com.ratatoskr.mobile.submission.AuthorizedResult
import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.parameter
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** Why Platform refused a change that it understood. */
enum class LibraryRefusal {
    NameTaken,
    TagLimitReached,
}

/** One page of a document. An entry keeps every field, because the fields depend on the kind of the block. */
@Serializable
data class LibraryDocument(
    @SerialName("analysis_id") val analysisId: String,
    @SerialName("blocks") val entries: List<JsonObject>,
    @SerialName("next_offset") val nextOffset: Long? = null,
)

/** The analysis with its document, and what the user keeps about it: favorite, tags and collections. */
interface PlatformLibraryContentApi {
    suspend fun analysis(
        authorization: Authorization,
        analysisId: String,
    ): PlatformLibraryResult<LibraryAnalysis>

    suspend fun document(
        authorization: Authorization,
        analysisId: String,
        offset: Long,
    ): PlatformLibraryResult<LibraryDocument>

    suspend fun replaceFavorite(
        authorization: Authorization,
        analysisId: String,
        favorite: Boolean,
    ): PlatformLibraryResult<LibraryFavorite>

    suspend fun tags(
        authorization: Authorization,
        offset: Int,
    ): PlatformLibraryResult<LibraryTagPage>

    suspend fun createTag(
        authorization: Authorization,
        name: String,
    ): PlatformLibraryResult<LibraryTag>

    suspend fun renameTag(
        authorization: Authorization,
        tagId: String,
        name: String,
    ): PlatformLibraryResult<Unit>

    suspend fun deleteTag(
        authorization: Authorization,
        tagId: String,
    ): PlatformLibraryResult<Unit>

    suspend fun tagItems(
        authorization: Authorization,
        tagId: String,
        offset: Int,
    ): PlatformLibraryResult<LibraryPage>

    suspend fun setTag(
        authorization: Authorization,
        analysisId: String,
        tagId: String,
        included: Boolean,
    ): PlatformLibraryResult<Unit>

    suspend fun collections(
        authorization: Authorization,
        offset: Int,
    ): PlatformLibraryResult<LibraryCollectionPage>

    suspend fun createCollection(
        authorization: Authorization,
        name: String,
    ): PlatformLibraryResult<LibraryCollection>

    suspend fun renameCollection(
        authorization: Authorization,
        collectionId: String,
        name: String,
    ): PlatformLibraryResult<Unit>

    suspend fun deleteCollection(
        authorization: Authorization,
        collectionId: String,
    ): PlatformLibraryResult<Unit>

    suspend fun collectionItems(
        authorization: Authorization,
        collectionId: String,
        offset: Int,
    ): PlatformLibraryResult<LibraryCollectionItemPage>

    suspend fun setCollectionItem(
        authorization: Authorization,
        collectionId: String,
        analysisId: String,
        included: Boolean,
    ): PlatformLibraryResult<Unit>
}

class KtorPlatformLibraryContentApi(
    private val client: HttpClient,
) : PlatformLibraryContentApi {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun analysis(
        authorization: Authorization,
        analysisId: String,
    ): PlatformLibraryResult<LibraryAnalysis> =
        read(authorization, listOf("items", analysisId)) { it: LibraryAnalysis -> it.analysisId == analysisId }

    override suspend fun document(
        authorization: Authorization,
        analysisId: String,
        offset: Long,
    ): PlatformLibraryResult<LibraryDocument> =
        read(authorization, listOf("items", analysisId, "document"), mapOf("offset" to offset)) { it: LibraryDocument ->
            it.analysisId == analysisId && it.nextOffset?.let { next -> next > offset } != false
        }

    override suspend fun replaceFavorite(
        authorization: Authorization,
        analysisId: String,
        favorite: Boolean,
    ): PlatformLibraryResult<LibraryFavorite> =
        write(
            authorization,
            HttpMethod.Put,
            listOf("items", analysisId, "favorite"),
            json.encodeToString(LibraryFavorite(favorite)),
        ) { decode(it) }

    override suspend fun tags(
        authorization: Authorization,
        offset: Int,
    ): PlatformLibraryResult<LibraryTagPage> =
        read(authorization, listOf("tags"), page(offset)) { it: LibraryTagPage ->
            isRequestedPage(it.limit, it.offset, offset) && it.items.all { tag -> isLibraryId(tag.tagId) }
        }

    override suspend fun createTag(
        authorization: Authorization,
        name: String,
    ): PlatformLibraryResult<LibraryTag> =
        write(authorization, HttpMethod.Post, listOf("tags"), nameBody(name)) { response ->
            decode<LibraryTag>(response)?.takeIf { isLibraryId(it.tagId) }
        }

    override suspend fun renameTag(
        authorization: Authorization,
        tagId: String,
        name: String,
    ): PlatformLibraryResult<Unit> = change(authorization, HttpMethod.Patch, listOf("tags", tagId), nameBody(name))

    override suspend fun deleteTag(
        authorization: Authorization,
        tagId: String,
    ): PlatformLibraryResult<Unit> = change(authorization, HttpMethod.Delete, listOf("tags", tagId))

    override suspend fun tagItems(
        authorization: Authorization,
        tagId: String,
        offset: Int,
    ): PlatformLibraryResult<LibraryPage> {
        if (!isLibraryId(tagId)) return PlatformLibraryResult.Unavailable(retryable = false)
        return read(authorization, listOf("search"), mapOf("tag_id" to tagId) + page(offset)) { it: LibraryPage ->
            it.isValid(PAGE_SIZE, offset)
        }
    }

    override suspend fun setTag(
        authorization: Authorization,
        analysisId: String,
        tagId: String,
        included: Boolean,
    ): PlatformLibraryResult<Unit> =
        change(
            authorization,
            if (included) HttpMethod.Put else HttpMethod.Delete,
            listOf("items", analysisId, "tags", tagId),
        )

    override suspend fun collections(
        authorization: Authorization,
        offset: Int,
    ): PlatformLibraryResult<LibraryCollectionPage> =
        read(authorization, listOf("collections"), page(offset)) { it: LibraryCollectionPage ->
            isRequestedPage(it.limit, it.offset, offset) && it.items.all { item -> isLibraryId(item.collectionId) }
        }

    override suspend fun createCollection(
        authorization: Authorization,
        name: String,
    ): PlatformLibraryResult<LibraryCollection> =
        write(authorization, HttpMethod.Post, listOf("collections"), nameBody(name)) { response ->
            decode<LibraryCollection>(response)?.takeIf { isLibraryId(it.collectionId) }
        }

    override suspend fun renameCollection(
        authorization: Authorization,
        collectionId: String,
        name: String,
    ): PlatformLibraryResult<Unit> = change(authorization, HttpMethod.Patch, listOf("collections", collectionId), nameBody(name))

    override suspend fun deleteCollection(
        authorization: Authorization,
        collectionId: String,
    ): PlatformLibraryResult<Unit> = change(authorization, HttpMethod.Delete, listOf("collections", collectionId))

    override suspend fun collectionItems(
        authorization: Authorization,
        collectionId: String,
        offset: Int,
    ): PlatformLibraryResult<LibraryCollectionItemPage> =
        read(authorization, listOf("collections", collectionId), page(offset)) { it: LibraryCollectionItemPage ->
            isRequestedPage(it.limit, it.offset, offset) &&
                it.items.all { item -> item.analysisId?.let(::isLibraryId) != false }
        }

    override suspend fun setCollectionItem(
        authorization: Authorization,
        collectionId: String,
        analysisId: String,
        included: Boolean,
    ): PlatformLibraryResult<Unit> =
        change(
            authorization,
            if (included) HttpMethod.Put else HttpMethod.Delete,
            listOf("collections", collectionId, "items", analysisId),
            if (included) "{}" else null,
        )

    private suspend inline fun <reified T> read(
        authorization: Authorization,
        path: List<String>,
        parameters: Map<String, Any> = emptyMap(),
        isValid: (T) -> Boolean,
    ): PlatformLibraryResult<T> {
        if (!hasValidIds(path)) return PlatformLibraryResult.Unavailable(retryable = false)
        val response =
            send(authorization, HttpMethod.Get, path, parameters)
                ?: return PlatformLibraryResult.Unavailable(retryable = true)
        if (response.status != HttpStatusCode.OK) return failure(response)
        val value = decode<T>(response)?.takeIf(isValid)
        return if (value == null) {
            PlatformLibraryResult.Unavailable(retryable = false)
        } else {
            PlatformLibraryResult.Success(value)
        }
    }

    private suspend fun change(
        authorization: Authorization,
        method: HttpMethod,
        path: List<String>,
        body: String? = null,
    ): PlatformLibraryResult<Unit> = write(authorization, method, path, body) { }

    /** Without an answer the change can have happened, so the outcome is unknown. */
    private suspend fun <T : Any> write(
        authorization: Authorization,
        method: HttpMethod,
        path: List<String>,
        body: String?,
        decode: suspend (HttpResponse) -> T?,
    ): PlatformLibraryResult<T> {
        if (!hasValidIds(path)) return PlatformLibraryResult.Unavailable(retryable = false)
        val response =
            send(authorization, method, path, body = body)
                ?: return PlatformLibraryResult.Unavailable(retryable = true, outcomeUnknown = true)
        if (response.status !in WRITE_SUCCESS) return failure(response)
        val value = decode(response)
        return if (value == null) {
            PlatformLibraryResult.Unavailable(retryable = false, outcomeUnknown = true)
        } else {
            PlatformLibraryResult.Success(value)
        }
    }

    private suspend fun send(
        authorization: Authorization,
        method: HttpMethod,
        path: List<String>,
        parameters: Map<String, Any> = emptyMap(),
        body: String? = null,
    ): HttpResponse? =
        try {
            client.request("${authorization.origin}/v1/library/${path.joinToString("/")}") {
                this.method = method
                bearerAuth(authorization.accessToken)
                parameters.forEach { (name, value) -> parameter(name, value) }
                body?.let { setBody(TextContent(it, ContentType.Application.Json)) }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            null
        }

    private suspend inline fun <reified T> decode(response: HttpResponse): T? =
        try {
            json.decodeFromString<T>(response.bodyAsText())
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            null
        }

    private suspend fun failure(response: HttpResponse): PlatformLibraryResult<Nothing> =
        when (response.status.value) {
            401 -> PlatformLibraryResult.Unauthorized
            403, 404 -> PlatformLibraryResult.NotFoundOrNotOwned
            409 ->
                when (decode<ErrorEnvelope>(response)?.code) {
                    "platform.library.name_taken" -> PlatformLibraryResult.Refused(LibraryRefusal.NameTaken)
                    "platform.library.tag_limit_reached" -> PlatformLibraryResult.Refused(LibraryRefusal.TagLimitReached)
                    else -> PlatformLibraryResult.Unavailable(retryable = false)
                }
            429, 503, 504 -> PlatformLibraryResult.Unavailable(retryable = true)
            else -> PlatformLibraryResult.Unavailable(retryable = false)
        }

    private fun nameBody(name: String) = json.encodeToString(LibraryName(name))

    private fun page(offset: Int) = mapOf("limit" to PAGE_SIZE, "offset" to offset)

    private fun isRequestedPage(
        limit: Int,
        offset: Int,
        requestedOffset: Int,
    ) = limit == PAGE_SIZE && offset == requestedOffset

    /** Every segment is a fixed word or an id, so a value from outside never forms a path. */
    private fun hasValidIds(path: List<String>) = path.all { it in WORDS || isLibraryId(it) }

    private companion object {
        const val PAGE_SIZE = 100
        val WORDS = setOf("items", "document", "favorite", "tags", "collections", "search")
        val WRITE_SUCCESS = setOf(HttpStatusCode.OK, HttpStatusCode.Created, HttpStatusCode.NoContent)
    }
}

/** Runs the calls of [PlatformLibraryContentApi] with the current authorization of the device. */
class LibraryContentRequests(
    private val api: PlatformLibraryContentApi,
    private val authorizedRequests: AuthorizedRequestExecutor,
) {
    suspend fun <T> call(
        request: suspend PlatformLibraryContentApi.(Authorization) -> PlatformLibraryResult<T>,
    ): LibraryRepositoryResult<T> = authorizedRequests.executeLibrary { authorization -> api.request(authorization) }
}

internal suspend fun <T> AuthorizedRequestExecutor.executeLibrary(
    request: suspend (Authorization) -> PlatformLibraryResult<T>,
): LibraryRepositoryResult<T> =
    when (
        val authorized =
            execute { authorization ->
                when (val result = request(authorization)) {
                    PlatformLibraryResult.Unauthorized -> AuthorizedResult.Unauthorized
                    else -> AuthorizedResult.Success(result)
                }
            }
    ) {
        AuthorizedResult.Unauthorized -> LibraryRepositoryResult.Unauthorized
        is AuthorizedResult.Failure -> LibraryRepositoryResult.Unavailable(authorized.retryable)
        is AuthorizedResult.Success ->
            when (val result = authorized.value) {
                is PlatformLibraryResult.Success -> LibraryRepositoryResult.Success(result.value)
                PlatformLibraryResult.Unauthorized -> LibraryRepositoryResult.Unauthorized
                PlatformLibraryResult.NotFoundOrNotOwned -> LibraryRepositoryResult.NotFoundOrNotOwned
                is PlatformLibraryResult.Refused -> LibraryRepositoryResult.Refused(result.reason)
                is PlatformLibraryResult.Unavailable ->
                    LibraryRepositoryResult.Unavailable(result.retryable, result.outcomeUnknown)
            }
    }
