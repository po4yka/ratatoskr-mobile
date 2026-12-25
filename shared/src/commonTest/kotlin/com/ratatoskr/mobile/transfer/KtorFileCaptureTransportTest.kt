package com.ratatoskr.mobile.transfer

import com.ratatoskr.mobile.identity.Authorization
import com.ratatoskr.mobile.submission.AuthorizedRequestExecutor
import com.ratatoskr.mobile.submission.AuthorizedResult
import com.ratatoskr.mobile.transfer.generated.TransferContentDigest
import com.ratatoskr.mobile.transfer.generated.UploadSessionRequest
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class KtorFileCaptureTransportTest {
    private val requests = mutableListOf<HttpRequestData>()

    @Test
    fun open_declares_the_file_under_the_key_of_the_capture() =
        runTest {
            val opened =
                assertIs<TransferResult.Success<*>>(
                    transport(
                        HttpStatusCode.Created,
                        """{"resumption_token":"$TOKEN","chunk_size_bytes":1048576,"expires_at":"2026-08-29T00:00:00Z"}""",
                    ).open(DECLARATION, "key-1"),
                )

            val request = requests.single()
            assertEquals("POST https://platform.example/v1/captures/files", request.line())
            assertEquals("key-1", request.headers["Idempotency-Key"])
            assertEquals("Bearer access-token", request.headers[HttpHeaders.Authorization])
            assertEquals(
                """{"chunk_size_bytes":1048576,"declared_size_bytes":5,"digest":{"algorithm":"sha256","hex":"$HEX"},""" +
                    """"media_type":"application/pdf"}""",
                request.body.toByteArray().decodeToString(),
            )
            assertTrue(opened.toString().contains(TOKEN))
        }

    @Test
    fun a_token_that_could_change_the_path_is_refused() =
        runTest {
            val body = """{"resumption_token":"../x","chunk_size_bytes":1048576,"expires_at":"2026-08-29T00:00:00Z"}"""

            assertEquals(
                TransferResult.Failure(TransferFailure.InvalidResponse),
                transport(HttpStatusCode.Created, body).open(DECLARATION, "key-1"),
            )
        }

    @Test
    fun a_chunk_is_its_raw_bytes() =
        runTest {
            val body = """{"resumption_token":"$TOKEN","chunk_index":2,"received_chunks_count":3,"idempotent_replay":false}"""

            val receipt = transport(HttpStatusCode.OK, body).putChunk(TOKEN, 2, byteArrayOf(1, 2, 3))

            assertEquals(
                2,
                assertIs<TransferResult.Success<com.ratatoskr.mobile.transfer.generated.UploadChunkReceipt>>(receipt).value.chunkIndex,
            )
            val request = requests.single()
            assertEquals("PUT https://platform.example/v1/captures/files/$TOKEN/chunks/2", request.line())
            assertEquals("application/octet-stream", request.body.contentType.toString())
            assertContentEquals(byteArrayOf(1, 2, 3), request.body.toByteArray())
        }

    @Test
    fun status_reports_what_the_server_has() =
        runTest {
            val body =
                """{"resumption_token":"$TOKEN","session_state":"open","received_chunks":[0,2],""" +
                    """"received_chunks_count":2,"missing_chunks_count":1}"""

            val status = transport(HttpStatusCode.OK, body).status(TOKEN)

            assertEquals(
                listOf(0, 2),
                assertIs<TransferResult.Success<com.ratatoskr.mobile.transfer.generated.UploadStatusResponse>>(status).value.receivedChunks,
            )
            assertEquals("GET https://platform.example/v1/captures/files/$TOKEN/status", requests.single().line())
        }

    @Test
    fun finalize_answers_with_the_operation_or_with_a_mismatch() =
        runTest {
            assertEquals(
                TransferResult.Success(FILE_OPERATION_ID),
                transport(HttpStatusCode.Accepted, """{"operation_id":"$FILE_OPERATION_ID","status":"accepted"}""")
                    .finalize(TOKEN),
            )
            assertEquals("POST https://platform.example/v1/captures/files/$TOKEN/finalize", requests.single().line())
            assertEquals(
                """{"resumption_token":"$TOKEN"}""",
                requests
                    .single()
                    .body
                    .toByteArray()
                    .decodeToString(),
            )
            assertEquals(
                TransferResult.Failure(TransferFailure.DigestMismatch),
                transport(
                    HttpStatusCode.OK,
                    """{"outcome":"digest_mismatch","declared_sha256_hex":"$HEX","computed_sha256_hex":"${"2".repeat(64)}"}""",
                ).finalize(TOKEN),
            )
            // Not a success that this route has, so it must not look like one.
            assertEquals(
                TransferResult.Failure(TransferFailure.InvalidResponse),
                transport(HttpStatusCode.OK, """{"outcome":"stored"}""").finalize(TOKEN),
            )
            assertEquals(
                TransferResult.Failure(TransferFailure.InvalidResponse),
                transport(HttpStatusCode.Accepted, """{"operation_id":"$FILE_OPERATION_ID","status":"done"}""")
                    .finalize(TOKEN),
            )
            assertEquals(
                TransferResult.Failure(TransferFailure.MissingChunk),
                transport(HttpStatusCode.BadRequest).finalize(TOKEN),
            )
        }

    @Test
    fun refusals_are_told_apart() =
        runTest {
            val full = """{"code":"platform.capture.storage_full","message":"x","retryable":true}"""
            val other = """{"code":"platform.upstream.unavailable","message":"x","retryable":true}"""
            listOf(
                (HttpStatusCode.BadRequest to "") to TransferFailure.InvalidDeclaration,
                (HttpStatusCode.Unauthorized to "") to TransferFailure.Unauthorized,
                (HttpStatusCode.Forbidden to "") to TransferFailure.Policy,
                (HttpStatusCode.NotFound to "") to TransferFailure.SessionUnknown,
                (HttpStatusCode.Conflict to "") to TransferFailure.Conflict,
                (HttpStatusCode.PayloadTooLarge to "") to TransferFailure.TooLarge,
                (HttpStatusCode.UnsupportedMediaType to "") to TransferFailure.UnsupportedFile,
                (HttpStatusCode.ServiceUnavailable to full) to TransferFailure.StorageFull,
                (HttpStatusCode.ServiceUnavailable to other) to TransferFailure.ServerUnavailable,
                (HttpStatusCode.BadGateway to "<html>") to TransferFailure.ServerUnavailable,
                (HttpStatusCode.Found to "") to TransferFailure.InvalidResponse,
            ).forEach { (answer, expected) ->
                assertEquals(
                    TransferResult.Failure(expected),
                    transport(answer.first, answer.second).open(DECLARATION, "key-1"),
                    answer.first.toString(),
                )
            }
        }

    @Test
    fun a_rate_limit_keeps_the_time_that_the_server_names() =
        runTest {
            assertEquals(
                TransferResult.Failure(TransferFailure.RateLimited, NOW + 90.seconds),
                transport(HttpStatusCode.TooManyRequests, retryAfter = "90").status(TOKEN),
            )
        }

    @Test
    fun a_lost_connection_can_be_repeated() =
        runTest {
            val client = HttpClient(MockEngine { throw IOException("synthetic loss") })

            assertEquals(
                TransferResult.Failure(TransferFailure.Connectivity),
                KtorFileCaptureTransport(client, ORIGIN, executor(ORIGIN)) { NOW }.status(TOKEN),
            )
        }

    @Test
    fun nothing_goes_to_a_server_that_the_file_was_not_shared_to() =
        runTest {
            val result = transport(HttpStatusCode.OK, origin = "https://other.example").putChunk(TOKEN, 0, byteArrayOf(1))

            assertEquals(TransferResult.Failure(TransferFailure.Connectivity), result)
            assertTrue(requests.isEmpty())
        }

    private fun transport(
        status: HttpStatusCode,
        body: String = "",
        retryAfter: String? = null,
        origin: String = ORIGIN,
    ): KtorFileCaptureTransport {
        requests.clear()
        val client =
            HttpClient(
                MockEngine { request ->
                    requests += request
                    respond(body, status, retryAfter?.let { headersOf(HttpHeaders.RetryAfter, it) } ?: headersOf())
                },
            ) { followRedirects = false }
        return KtorFileCaptureTransport(client, ORIGIN, executor(origin)) { NOW }
    }

    private fun executor(origin: String) =
        object : AuthorizedRequestExecutor {
            override suspend fun <T> execute(request: suspend (Authorization) -> AuthorizedResult<T>): AuthorizedResult<T> =
                request(Authorization(origin, "access-token"))
        }

    private fun HttpRequestData.line() = "${method.value} $url"

    private companion object {
        const val ORIGIN = "https://platform.example"
        const val TOKEN = "rst_0v8k4a2j9pm1d7n5tp3es6uabfhij1cm4nop5qrs"
        val HEX = "1".repeat(64)
        val NOW = Instant.parse("2026-08-28T12:00:00Z")
        val DECLARATION = UploadSessionRequest(1_048_576, 5, TransferContentDigest("sha256", HEX), "application/pdf")
    }
}
