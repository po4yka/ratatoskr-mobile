package com.ratatoskr.mobile.source

import com.ratatoskr.mobile.api.generated.model.LibrarySourceAnalysis
import com.ratatoskr.mobile.library.SyntheticAuthorization
import com.ratatoskr.mobile.submission.AuthorizedRequestExecutor
import com.ratatoskr.mobile.submission.AuthorizedResult
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class SourceRequestsTest {
    @Test
    fun a_read_fills_the_route_and_leaves_out_empty_parameters() =
        runTest {
            var seen: String? = null
            val requests =
                requests {
                    seen = "${it.method.value} ${it.url} ${it.headers[HttpHeaders.Authorization]}"
                    respond(ANALYSIS)
                }

            val result = requests.analysis(parameters = mapOf("limit" to "100", "cursor" to null, "q" to "a&b=c"))

            assertEquals(ID, (result as SourceResult.Success).value.analysisId)
            assertEquals(
                "GET https://platform.example.test/v1/library/sources/social/$ID/analysis?limit=100&q=a%26b%3Dc " +
                    "Bearer access-token",
                seen,
            )
        }

    @Test
    fun an_id_that_is_not_canonical_never_forms_a_path() =
        runTest {
            val requests = requests { error("no request expected") }

            listOf("", "..", "$ID/../x", ID.dropLast(1) + "A").forEach { id ->
                assertEquals(SourceResult.Failed(SourceFailure.Missing), requests.analysis(id))
            }
        }

    @Test
    fun each_answer_has_its_own_meaning() =
        runTest {
            mapOf(
                400 to SourceFailure.Refused,
                404 to SourceFailure.Missing,
                429 to SourceFailure.Busy,
                500 to SourceFailure.Failed,
                502 to SourceFailure.ServiceAway,
                503 to SourceFailure.ServiceAway,
                504 to SourceFailure.TimedOut,
                302 to SourceFailure.Failed,
            ).forEach { (status, failure) ->
                val requests = requests { respond("{}", HttpStatusCode.fromValue(status)) }
                assertEquals(SourceResult.Failed(failure), requests.analysis(), "$status")
            }
        }

    @Test
    fun an_answer_that_breaks_the_contract_is_a_failure() =
        runTest {
            listOf("", "[]", "{}", ANALYSIS.replace(ID, "other")).forEach { body ->
                assertEquals(SourceResult.Failed(SourceFailure.Failed), requests { respond(body) }.analysis(), body)
            }
        }

    @Test
    fun no_answer_and_no_session_are_told_apart() =
        runTest {
            assertEquals(SourceResult.Failed(SourceFailure.Offline), requests { error("no network") }.analysis())
            assertEquals(
                SourceResult.Failed(SourceFailure.PairingRequired),
                requests { respond("{}", HttpStatusCode.Unauthorized) }.analysis(),
            )
            val withoutRenewal =
                object : AuthorizedRequestExecutor {
                    override suspend fun <T> execute(
                        request: suspend (com.ratatoskr.mobile.identity.Authorization) -> AuthorizedResult<T>,
                    ): AuthorizedResult<T> = AuthorizedResult.Failure(retryable = true)
                }
            assertEquals(
                SourceResult.Failed(SourceFailure.Offline),
                SourceRequests(HttpClient(MockEngine { respond("{}") }), withoutRenewal).analysis(),
            )
        }

    private suspend fun SourceRequests.analysis(
        id: String = ID,
        parameters: Map<String, String?> = emptyMap(),
    ) = read(
        "/v1/library/sources/social/{source_id}/analysis",
        LibrarySourceAnalysis.serializer(),
        ids = mapOf("source_id" to id),
        parameters = parameters,
    ) { it.analysisId == ID }

    private fun requests(
        answer: suspend io.ktor.client.engine.mock.MockRequestHandleScope.(
            io.ktor.client.request.HttpRequestData,
        ) -> io.ktor.client.request.HttpResponseData,
    ) = SourceRequests(HttpClient(MockEngine { answer(it) }) { followRedirects = false }, SyntheticAuthorization)

    private companion object {
        const val ID = "00000000-0000-4000-8000-000000000001"
        const val ANALYSIS = """{"analysis_id":"$ID","analyzed_at":"2026-08-29T00:00:00Z","title":"Title"}"""
    }
}
