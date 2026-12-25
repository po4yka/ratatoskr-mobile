package com.ratatoskr.mobile.archive

import com.ratatoskr.mobile.library.SyntheticAuthorization
import com.ratatoskr.mobile.source.SourceAccess
import com.ratatoskr.mobile.source.SourceReading
import com.ratatoskr.mobile.source.SourceRequests
import com.ratatoskr.mobile.source.SourceStore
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

/** A Platform with fixed answers by route. */
internal class ArchivePlatform(
    private val provider: ArchiveProvider,
) {
    val asked = mutableListOf<String>()
    val answers = mutableMapOf<String, String>()
    val refused = mutableSetOf<String>()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun test(block: suspend TestScope.(AiArchive) -> Unit) =
        runTest(UnconfinedTestDispatcher()) {
            val client =
                HttpClient(
                    MockEngine { request ->
                        val route = request.url.encodedPathAndQuery
                        asked += route
                        when (route) {
                            in refused -> respond("{}", HttpStatusCode.BadRequest)
                            in answers -> respond(answers.getValue(route))
                            else -> respond("{}", HttpStatusCode.NotFound)
                        }
                    },
                )
            val requests = SourceRequests(client, SyntheticAuthorization)
            val access = MutableStateFlow(SourceAccess.Available)
            val analysis = sourceAnalysisStore(requests, access, backgroundScope)
            block(AiArchive(provider, requests, access, analysis, backgroundScope))
        }
}

internal suspend fun <K : Any, T> SourceStore<K, T>.answered() = state.first { !it.loading }

internal suspend fun <T> SourceReading<T>.answered() = state.first { !it.loading }
