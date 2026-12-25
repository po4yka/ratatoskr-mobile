package com.ratatoskr.mobile.github

import com.ratatoskr.mobile.library.SyntheticAuthorization
import com.ratatoskr.mobile.source.SourceAccess
import com.ratatoskr.mobile.source.SourceFailure
import com.ratatoskr.mobile.source.SourceRequests
import com.ratatoskr.mobile.source.sourceAnalysisStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import com.ratatoskr.mobile.api.generated.model.GithubRepository as CatalogRepository

@OptIn(ExperimentalCoroutinesApi::class)
class GithubCatalogTest {
    private val asked = mutableListOf<String>()
    private val answers = mutableMapOf<String, String>()

    @Test
    fun the_catalog_reads_the_routes_of_the_contract() =
        test { catalog ->
            answers["/v1/gh/account"] = """{"account_ref":"github_account:octo","login":"octo","missing_permissions":[],"status":"connected",""" +
                """"syncs":{"full":null,"incremental":null,"star_lists":null},"unverified_permissions":[]}"""
            answers["/v1/gh/lists?limit=100"] =
                """{"items":[{"first_observed_at":"$TIME","id":"$LIST","name":"Own","repository_count":2}],"next_cursor":null}"""
            answers["/v1/gh/repositories?relation=starred&list_id=$LIST"] =
                """{"items":[$REPOSITORY],"next_cursor":"next"}"""
            answers["/v1/gh/repositories?relation=starred&list_id=$LIST&cursor=next"] =
                """{"items":[],"next_cursor":null}"""
            answers["/v1/gh/repositories/$ID"] = REPOSITORY
            answers["/v1/library/sources/repository/$SOURCE/analysis"] =
                """{"analysis_id":"$ANALYSIS","analyzed_at":"$TIME","title":null}"""

            catalog.account.show(Unit)
            catalog.lists.show(Unit)
            catalog.repositories.show(GithubFilter(GithubRelation.Starred, LIST))
            assertEquals(
                "octo",
                catalog.account
                    .answered()
                    .record
                    ?.login,
            )
            assertEquals(
                "Own",
                catalog.lists
                    .answered()
                    .record
                    ?.name,
            )
            assertEquals("next", catalog.repositories.answered().next)
            catalog.repositories.more()
            assertNull(catalog.repositories.answered().next)

            catalog.repository.show(ID)
            catalog.showAnalysis(checkNotNull(catalog.repository.answered().record))
            assertEquals(
                ANALYSIS,
                catalog.analysis
                    .answered()
                    .record
                    ?.analysisId,
            )
            assertEquals(answers.keys, asked.toSet())

            asked.clear()
            catalog.openRepository(ID)
            assertEquals(ID, catalog.repository.answered().key)
            catalog.analysis.answered()
            assertEquals(
                setOf("/v1/gh/repositories/$ID", "/v1/library/sources/repository/$SOURCE/analysis"),
                asked.toSet(),
            )
        }

    @Test
    fun another_record_than_the_asked_one_is_not_shown() =
        test { catalog ->
            answers["/v1/gh/repositories/$SOURCE"] = REPOSITORY

            catalog.repository.show(SOURCE)

            assertEquals(SourceFailure.Failed, catalog.repository.answered().failure)
        }

    @Test
    fun missing_values_are_not_shown_as_zero() {
        val unread = repository().copy(fullName = null, fetchedAt = null, stars = null, language = null, starred = false)

        assertEquals("Repository 42", unread.name().english)
        assertEquals("Only in a star list · No details from GitHub yet", unread.summary().english)
        assertEquals("Starred · Rust · 7 stars", repository().summary().english)
        assertEquals("Starred, tracked · 1 star", repository().copy(tracked = true, language = null, stars = 1).summary().english)
        assertEquals("Со звездой · Rust · звёзд: 7", repository().summary().russian)
    }

    @Test
    fun the_request_for_an_analysis_keeps_values_that_the_app_does_not_know() {
        fun text(
            status: String,
            code: String? = null,
        ) = repository(
            """"analysis":{"failure_code":${code?.let { "\"$it\"" }},"finished_at":null,"requested_at":"$TIME","status":"$status"}""",
        ).requestText()
            .english

        assertEquals("No analysis was requested.", repository().requestText().english)
        assertEquals("The request waits.", text("queued"))
        assertEquals("The newest request failed: too_large.", text("failed", "too_large"))
        assertEquals("The newest request failed: no reason was given.", text("failed"))
        assertEquals("paused", text("paused"))
    }

    @Test
    fun the_account_tells_what_is_wrong_and_who_can_change_it() {
        val account =
            Json.decodeFromString<com.ratatoskr.mobile.api.generated.model.GithubAccount>(
                """{"account_ref":null,"login":null,"missing_permissions":["starring"],"status":"reauthorization_required",""" +
                    """"syncs":{"full":null,"incremental":null,"star_lists":null},"unverified_permissions":["metadata"]}""",
            )

        assertEquals(
            listOf(
                "Login: GitHub did not name it",
                "State: Needs a new token",
                "GitHub refused the token, so nothing is synchronized. The operator of your server replaces it with " +
                    "the command reconnect-pat.",
                "The token lacks these permissions: starring.",
                "These permissions of the token could not be checked: metadata.",
            ),
            account.lines().map { it.english },
        )
    }

    @Test
    fun a_run_tells_its_end_its_reason_and_what_it_left_out() {
        fun sync(json: String) = Json.decodeFromString<com.ratatoskr.mobile.api.generated.model.GithubSync>(json).lines().map { it.english }

        assertEquals(listOf("No run has ended yet."), null.lines().map { it.english })
        assertEquals(
            listOf("Completed 2026-08-29 10:15 UTC."),
            sync(
                """{"ended_at":"$TIME","failed_list_name":null,"failure_code":null,"last_completed_at":"$TIME",""" +
                    """"left_out":[],"status":"completed"}""",
            ),
        )
        assertEquals(
            listOf(
                "Failed 2026-08-29 10:15 UTC.",
                "Reason: the star list “Big” is too large.",
                "Not brought up to date: removed stars, new_part.",
                "No run has completed yet.",
            ),
            sync(
                """{"ended_at":"$TIME","failed_list_name":"Big","failure_code":"list_too_large","last_completed_at":null,""" +
                    """"left_out":["removed_stars","new_part"],"status":"failed"}""",
            ),
        )
    }

    private suspend fun <K : Any, T> com.ratatoskr.mobile.source.SourceStore<K, T>.answered() = state.first { !it.loading }

    private fun test(block: suspend TestScope.(GithubCatalog) -> Unit) =
        runTest(UnconfinedTestDispatcher()) {
            val client =
                HttpClient(
                    MockEngine { request ->
                        val route = request.url.encodedPathAndQuery
                        asked += route
                        answers[route]?.let { respond(it) } ?: respond("{}", HttpStatusCode.NotFound)
                    },
                )
            val requests = SourceRequests(client, SyntheticAuthorization)
            val access = MutableStateFlow(SourceAccess.Available)
            block(GithubCatalog(requests, access, sourceAnalysisStore(requests, access, backgroundScope), backgroundScope))
        }

    private fun repository(analysis: String = """"analysis":null"""): CatalogRepository =
        Json.decodeFromString(REPOSITORY.replace(""""analysis":null""", analysis))

    private companion object {
        const val ID = "00000000-0000-4000-8000-000000000001"
        const val SOURCE = "00000000-0000-4000-8000-000000000002"
        const val LIST = "00000000-0000-4000-8000-000000000003"
        const val ANALYSIS = "00000000-0000-4000-8000-000000000004"
        const val TIME = "2026-08-29T10:15:30Z"
        const val REPOSITORY =
            """{"added_at":"$TIME","analysis":null,"description":"Text","fetched_at":"$TIME","forks":0,""" +
                """"full_name":"owner/name","github_repository_numeric_id":42,"id":"$ID","language":"Rust","lists":[],""" +
                """"pushed_at":null,"source_id":"$SOURCE","starred":true,"starred_at":null,"stars":7,"tracked":false}"""
    }
}
