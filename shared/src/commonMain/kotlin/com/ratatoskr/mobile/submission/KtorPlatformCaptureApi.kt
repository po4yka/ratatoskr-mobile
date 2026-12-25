package com.ratatoskr.mobile.submission

import com.ratatoskr.mobile.api.generated.model.CaptureAccepted
import com.ratatoskr.mobile.api.generated.model.ErrorEnvelope
import com.ratatoskr.mobile.api.generated.model.SubmitCapture
import com.ratatoskr.mobile.identity.Authorization
import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class KtorPlatformCaptureApi(
    private val client: HttpClient,
    private val now: () -> Instant,
    private val json: Json = captureJson,
) : PlatformCaptureApi {
    override suspend fun submit(
        authorization: Authorization,
        url: String,
        idempotencyKey: String,
    ): PlatformCaptureResult {
        val response =
            try {
                client.post("${authorization.origin}/v1/captures") {
                    bearerAuth(authorization.accessToken)
                    header(IDEMPOTENCY_HEADER, idempotencyKey)
                    setBody(TextContent(json.encodeToString(SubmitCapture(url)), ContentType.Application.Json))
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                return PlatformCaptureResult.Retryable(CaptureTransportFailure.Connectivity)
            }
        return when (response.status) {
            HttpStatusCode.Accepted -> decodeAccepted(response.bodyAsText())
            HttpStatusCode.BadRequest -> permanent(CaptureTransportFailure.Validation)
            HttpStatusCode.Unauthorized -> PlatformCaptureResult.Unauthorized
            HttpStatusCode.Forbidden -> permanent(CaptureTransportFailure.Policy)
            HttpStatusCode.TooManyRequests ->
                PlatformCaptureResult.Retryable(
                    CaptureTransportFailure.RateLimited,
                    response.retryAfter(now()),
                )
            HttpStatusCode.Conflict ->
                if (saysFinal(response.bodyAsText())) {
                    permanent(CaptureTransportFailure.Validation)
                } else {
                    PlatformCaptureResult.Retryable(CaptureTransportFailure.ServerUnavailable)
                }
            HttpStatusCode.GatewayTimeout -> PlatformCaptureResult.Retryable(CaptureTransportFailure.ServerUnavailable)
            else ->
                if (response.status.value >= 500) {
                    PlatformCaptureResult.Retryable(CaptureTransportFailure.ServerUnavailable)
                } else {
                    permanent(CaptureTransportFailure.InvalidResponse)
                }
        }
    }

    private fun decodeAccepted(body: String): PlatformCaptureResult {
        val accepted =
            try {
                json.decodeFromString<CaptureAccepted>(body)
            } catch (_: SerializationException) {
                return permanent(CaptureTransportFailure.InvalidResponse)
            }
        return accepted.validatedOperationId()?.let { PlatformCaptureResult.Accepted(it) }
            ?: permanent(CaptureTransportFailure.InvalidResponse)
    }

    /** An answer that the app cannot read says nothing, so the capture is not given up for it. */
    private fun saysFinal(body: String): Boolean =
        try {
            !json.decodeFromString<ErrorEnvelope>(body).retryable
        } catch (_: SerializationException) {
            false
        }

    private fun permanent(failure: CaptureTransportFailure) = PlatformCaptureResult.Permanent(failure)

    private companion object {
        const val IDEMPOTENCY_HEADER = "Idempotency-Key"
        val captureJson = Json { ignoreUnknownKeys = true }
    }
}

/** The operation of an answer that says only that the capture was accepted. */
internal fun CaptureAccepted.validatedOperationId(): String? = operationId.takeIf { status == ACCEPTED_MARKER && UUID_REGEX.matches(it) }

internal fun HttpResponse.retryAfter(now: Instant): Instant? =
    headers[HttpHeaders.RetryAfter]
        ?.toLongOrNull()
        ?.coerceIn(0, MAX_RETRY_SECONDS)
        ?.let { now + it.seconds }

private const val ACCEPTED_MARKER = "accepted"
private const val MAX_RETRY_SECONDS = 86_400L
private val UUID_REGEX =
    Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
