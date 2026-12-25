package com.ratatoskr.mobile.source

import com.ratatoskr.mobile.identity.Authorization
import com.ratatoskr.mobile.submission.AuthorizedRequestExecutor
import com.ratatoskr.mobile.submission.AuthorizedResult
import io.ktor.client.HttpClient
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/** Why a read of a source service gave nothing. */
enum class SourceFailure {
    PairingRequired,
    NotOffered,

    /** Platform has not said what it offers. */
    CapabilitiesUnknown,
    Missing,

    /** Platform refused a parameter or the place in a list. */
    Refused,
    ServiceAway,
    TimedOut,
    Busy,
    Offline,
    Failed,
}

sealed interface SourceResult<out T> {
    data class Success<T>(
        val value: T,
    ) : SourceResult<T>

    data class Failed(
        val failure: SourceFailure,
    ) : SourceResult<Nothing>
}

/** Reads the public routes of the source services through Platform. It has no way to change anything. */
class SourceRequests(
    private val client: HttpClient,
    private val authorizedRequests: AuthorizedRequestExecutor,
) {
    /** [path] is a fixed route, and [ids] fill its places in braces. */
    suspend fun <T> read(
        path: String,
        answer: KSerializer<T>,
        ids: Map<String, String> = emptyMap(),
        parameters: Map<String, String?> = emptyMap(),
        isValid: (T) -> Boolean = { true },
    ): SourceResult<T> {
        if (!ids.values.all(::isSourceId)) return SourceResult.Failed(SourceFailure.Missing)
        val route = ids.entries.fold(path) { route, (name, id) -> route.replace("{$name}", id) }
        val authorized =
            authorizedRequests.execute { authorization ->
                val response = send(authorization, route, parameters)
                if (response?.status == HttpStatusCode.Unauthorized) {
                    AuthorizedResult.Unauthorized
                } else {
                    AuthorizedResult.Success(response.toResult(answer, isValid))
                }
            }
        return when (authorized) {
            is AuthorizedResult.Success -> authorized.value
            AuthorizedResult.Unauthorized -> SourceResult.Failed(SourceFailure.PairingRequired)
            is AuthorizedResult.Failure ->
                SourceResult.Failed(if (authorized.retryable) SourceFailure.Offline else SourceFailure.Failed)
        }
    }

    private suspend fun send(
        authorization: Authorization,
        route: String,
        parameters: Map<String, String?>,
    ): HttpResponse? =
        try {
            client.get(authorization.origin + route) {
                bearerAuth(authorization.accessToken)
                parameters.forEach { (name, value) -> parameter(name, value) }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            null
        }

    private suspend fun <T> HttpResponse?.toResult(
        answer: KSerializer<T>,
        isValid: (T) -> Boolean,
    ): SourceResult<T> =
        when (this?.status?.value) {
            null -> SourceResult.Failed(SourceFailure.Offline)
            200 -> decode(answer)?.takeIf(isValid)?.let { SourceResult.Success(it) } ?: SourceResult.Failed(SourceFailure.Failed)
            400 -> SourceResult.Failed(SourceFailure.Refused)
            404 -> SourceResult.Failed(SourceFailure.Missing)
            429 -> SourceResult.Failed(SourceFailure.Busy)
            502, 503 -> SourceResult.Failed(SourceFailure.ServiceAway)
            504 -> SourceResult.Failed(SourceFailure.TimedOut)
            else -> SourceResult.Failed(SourceFailure.Failed)
        }

    private suspend fun <T> HttpResponse.decode(answer: KSerializer<T>): T? =
        try {
            json.decodeFromString(answer, bodyAsText())
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            null
        }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}

/** The contract promises a UUID and no version of it. The form keeps an id inside its place of a path. */
internal fun isSourceId(value: String) = SOURCE_ID.matches(value)

private val SOURCE_ID = Regex("^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$")
