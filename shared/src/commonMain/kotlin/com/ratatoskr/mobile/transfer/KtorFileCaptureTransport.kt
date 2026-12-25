package com.ratatoskr.mobile.transfer

import com.ratatoskr.mobile.api.generated.model.CaptureAccepted
import com.ratatoskr.mobile.api.generated.model.ErrorEnvelope
import com.ratatoskr.mobile.identity.Authorization
import com.ratatoskr.mobile.submission.AuthorizedRequestExecutor
import com.ratatoskr.mobile.submission.AuthorizedResult
import com.ratatoskr.mobile.submission.retryAfter
import com.ratatoskr.mobile.submission.validatedOperationId
import com.ratatoskr.mobile.transfer.generated.UploadChunkReceipt
import com.ratatoskr.mobile.transfer.generated.UploadCompletionOutcome
import com.ratatoskr.mobile.transfer.generated.UploadFinalizeRequest
import com.ratatoskr.mobile.transfer.generated.UploadSessionOpened
import com.ratatoskr.mobile.transfer.generated.UploadSessionRequest
import com.ratatoskr.mobile.transfer.generated.UploadStatusResponse
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.content.TextContent
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlin.time.Instant

/**
 * Sends to [origin] only. An upload is many requests, and the device may be paired with another server
 * between two of them; the file of the first account must not go there.
 */
class KtorFileCaptureTransport(
    private val client: HttpClient,
    private val origin: String,
    private val authorizedRequests: AuthorizedRequestExecutor,
    private val now: () -> Instant,
) : FileCaptureTransport {
    override suspend fun open(
        request: UploadSessionRequest,
        idempotencyKey: String,
    ): TransferResult<UploadSessionOpened> =
        call(HttpMethod.Post, "", {
            header("Idempotency-Key", idempotencyKey)
            setBody(TextContent(wire.encodeToString(request), ContentType.Application.Json))
        }) { status, body ->
            if (status == HttpStatusCode.Created) {
                decode<UploadSessionOpened>(body) { TOKEN.matches(it.resumptionToken) }
            } else {
                refusal(status, body)
            }
        }

    override suspend fun status(resumptionToken: String): TransferResult<UploadStatusResponse> =
        call(HttpMethod.Get, "/$resumptionToken/status") { status, body ->
            if (status == HttpStatusCode.OK) decode<UploadStatusResponse>(body) else refusal(status, body)
        }

    override suspend fun putChunk(
        resumptionToken: String,
        chunkIndex: Int,
        bytes: ByteArray,
    ): TransferResult<UploadChunkReceipt> =
        call(HttpMethod.Put, "/$resumptionToken/chunks/$chunkIndex", {
            setBody(ByteArrayContent(bytes, ContentType.Application.OctetStream))
        }) { status, body ->
            if (status == HttpStatusCode.OK) decode<UploadChunkReceipt>(body) else refusal(status, body)
        }

    override suspend fun finalize(resumptionToken: String): TransferResult<String> =
        call(HttpMethod.Post, "/$resumptionToken/finalize", {
            setBody(
                TextContent(
                    wire.encodeToString(UploadFinalizeRequest(resumptionToken)),
                    ContentType.Application.Json,
                ),
            )
        }) { status, body ->
            when (status) {
                HttpStatusCode.Accepted -> accepted(body)
                // The only answer of 200: a stored file is answered with its operation.
                HttpStatusCode.OK ->
                    when (val outcome = decode<UploadCompletionOutcome>(body) { it.outcome == "digest_mismatch" }) {
                        is TransferResult.Success -> TransferResult.Failure(TransferFailure.DigestMismatch)
                        is TransferResult.Failure -> outcome
                    }
                HttpStatusCode.BadRequest -> TransferResult.Failure(TransferFailure.MissingChunk)
                else -> refusal(status, body)
            }
        }

    private suspend fun <T> call(
        method: HttpMethod,
        path: String,
        configure: HttpRequestBuilder.() -> Unit = {},
        read: (HttpStatusCode, String) -> TransferResult<T>,
    ): TransferResult<T> {
        val result =
            authorizedRequests.execute { authorization ->
                if (authorization.origin != origin) {
                    AuthorizedResult.Success(TransferResult.Failure(TransferFailure.Connectivity))
                } else {
                    send(authorization, method, path, configure, read)
                }
            }
        return when (result) {
            is AuthorizedResult.Success -> result.value
            AuthorizedResult.Unauthorized -> TransferResult.Failure(TransferFailure.Unauthorized)
            is AuthorizedResult.Failure ->
                TransferResult.Failure(
                    if (result.retryable) TransferFailure.Connectivity else TransferFailure.InvalidResponse,
                )
        }
    }

    private suspend fun <T> send(
        authorization: Authorization,
        verb: HttpMethod,
        path: String,
        configure: HttpRequestBuilder.() -> Unit,
        read: (HttpStatusCode, String) -> TransferResult<T>,
    ): AuthorizedResult<TransferResult<T>> {
        val answer =
            try {
                val response =
                    client.request("${authorization.origin}$ROUTE$path") {
                        method = verb
                        bearerAuth(authorization.accessToken)
                        configure()
                    }
                if (response.status == HttpStatusCode.Unauthorized) return AuthorizedResult.Unauthorized
                if (response.status == HttpStatusCode.TooManyRequests) {
                    TransferResult.Failure(TransferFailure.RateLimited, response.retryAfter(now()))
                } else {
                    read(response.status, response.bodyAsText())
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                TransferResult.Failure(TransferFailure.Connectivity)
            }
        return AuthorizedResult.Success(answer)
    }

    private fun accepted(body: String): TransferResult<String> {
        val operationId =
            runCatching { wire.decodeFromString<CaptureAccepted>(body) }.getOrNull()?.validatedOperationId()
        return operationId?.let { TransferResult.Success(it) }
            ?: TransferResult.Failure(TransferFailure.InvalidResponse)
    }

    private fun refusal(
        status: HttpStatusCode,
        body: String,
    ): TransferResult.Failure =
        TransferResult.Failure(
            when (status) {
                HttpStatusCode.BadRequest -> TransferFailure.InvalidDeclaration
                HttpStatusCode.Forbidden -> TransferFailure.Policy
                HttpStatusCode.NotFound -> TransferFailure.SessionUnknown
                HttpStatusCode.Conflict -> TransferFailure.Conflict
                HttpStatusCode.PayloadTooLarge -> TransferFailure.TooLarge
                HttpStatusCode.UnsupportedMediaType -> TransferFailure.UnsupportedFile
                HttpStatusCode.RequestTimeout -> TransferFailure.ServerUnavailable
                else ->
                    when {
                        status.value < 500 -> TransferFailure.InvalidResponse
                        errorCode(body) == STORAGE_FULL -> TransferFailure.StorageFull
                        else -> TransferFailure.ServerUnavailable
                    }
            },
        )

    private fun errorCode(body: String): String? = runCatching { wire.decodeFromString<ErrorEnvelope>(body) }.getOrNull()?.code

    private inline fun <reified T> decode(
        body: String,
        valid: (T) -> Boolean = { true },
    ): TransferResult<T> {
        val value = runCatching { wire.decodeFromString<T>(body) }.getOrNull()
        return if (value != null && valid(value)) {
            TransferResult.Success(value)
        } else {
            TransferResult.Failure(TransferFailure.InvalidResponse)
        }
    }

    private companion object {
        const val ROUTE = "/v1/captures/files"
        const val STORAGE_FULL = "platform.capture.storage_full"
        val TOKEN = Regex("^rst_[0-9a-v]{24,64}$")
        val wire = Json { ignoreUnknownKeys = true }
    }
}
