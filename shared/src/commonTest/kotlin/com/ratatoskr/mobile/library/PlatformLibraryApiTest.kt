package com.ratatoskr.mobile.library

import com.ratatoskr.mobile.api.generated.model.LibraryAnalysis
import com.ratatoskr.mobile.api.generated.model.LibraryPage
import com.ratatoskr.mobile.api.generated.model.ReadState
import com.ratatoskr.mobile.api.generated.model.ReadStateResource
import com.ratatoskr.mobile.identity.Authorization
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class PlatformLibraryApiTest {
    @Test
    fun search_sends_trimmed_query_and_exact_page_bounds() =
        runTest {
            var request: HttpRequestData? = null

            val result =
                api(HttpStatusCode.OK, SEARCH_PAGE) { request = it }
                    .search(AUTHORIZATION, "  durable queue  ", limit = 2, offset = 4)

            val page = assertIs<PlatformLibraryResult.Success<LibraryPage>>(result).value
            assertEquals(listOf(ANALYSIS_2, ANALYSIS_1), page.items.map { it.analysisId })
            assertEquals(
                "https://platform.example.test/v1/library/search?q=durable+queue&limit=2&offset=4",
                request?.url.toString(),
            )
            assertEquals("Bearer access-token", request?.headers?.get(HttpHeaders.Authorization))
            assertEquals(HttpMethod.Get, request?.method)
        }

    @Test
    fun search_rejects_blank_oversized_or_invalid_page_without_request() =
        runTest {
            var requests = 0
            val api = api(HttpStatusCode.OK, SEARCH_PAGE) { requests += 1 }

            assertEquals(
                PlatformLibraryResult.Unavailable(retryable = false),
                api.search(AUTHORIZATION, " \n "),
            )
            assertEquals(
                PlatformLibraryResult.Unavailable(retryable = false),
                api.search(AUTHORIZATION, "x".repeat(513)),
            )
            assertEquals(
                PlatformLibraryResult.Unavailable(retryable = false),
                api.search(AUTHORIZATION, "valid", limit = 0),
            )
            assertEquals(
                PlatformLibraryResult.Unavailable(retryable = false),
                api.search(AUTHORIZATION, "valid", offset = -1),
            )
            assertEquals(0, requests)
        }

    @Test
    fun search_preserves_ranked_generated_page() =
        runTest {
            val result = api(HttpStatusCode.OK, SEARCH_PAGE).search(AUTHORIZATION, "durable", limit = 2, offset = 4)

            val page = assertIs<PlatformLibraryResult.Success<LibraryPage>>(result).value
            assertEquals(listOf("Second match", "First match"), page.items.map { it.title })
            assertEquals(listOf("queue recovery", "durable state"), page.items.map { it.snippet })
            assertEquals(listOf(0.91f, 0.73f), page.items.map { it.score })
            assertEquals(2, page.limit)
            assertEquals(4, page.offset)
            assertEquals(true, page.hasMore)
        }

    @Test
    fun blank_query_uses_bounded_library_path() =
        runTest {
            var request: HttpRequestData? = null

            val result = api(HttpStatusCode.OK, PAGE) { request = it }.recent(AUTHORIZATION, limit = 25)

            val page = assertIs<PlatformLibraryResult.Success<LibraryPage>>(result).value
            assertEquals(listOf(ANALYSIS_2, ANALYSIS_1), page.items.map { it.analysisId })
            assertEquals("https://platform.example.test/v1/library/search?limit=25&offset=0", request?.url.toString())
            assertEquals("Bearer access-token", request?.headers?.get(HttpHeaders.Authorization))
            assertEquals(HttpMethod.Get, request?.method)
        }

    @Test
    fun read_state_put_uses_exact_generated_body() =
        runTest {
            var request: HttpRequestData? = null

            val result =
                api(HttpStatusCode.OK, """{"read_state":"read"}""") { request = it }
                    .replaceReadState(AUTHORIZATION, ANALYSIS_1, ReadState.READ)

            assertEquals(ReadState.READ, assertIs<PlatformLibraryResult.Success<ReadStateResource>>(result).value.readState)
            assertEquals(
                "https://platform.example.test/v1/library/items/$ANALYSIS_1/read-state",
                request?.url.toString(),
            )
            assertEquals(HttpMethod.Put, request?.method)
            assertEquals("""{"read_state":"read"}""", (request?.body as TextContent).text)
        }

    @Test
    fun authorization_and_unavailable_responses_are_distinct() =
        runTest {
            assertEquals(PlatformLibraryResult.Unauthorized, api(HttpStatusCode.Unauthorized).recent(AUTHORIZATION))
            assertEquals(
                PlatformLibraryResult.Unavailable(retryable = true),
                api(HttpStatusCode.ServiceUnavailable).recent(AUTHORIZATION),
            )
            assertEquals(
                PlatformLibraryResult.NotFoundOrNotOwned,
                api(HttpStatusCode.NotFound).replaceReadState(AUTHORIZATION, ANALYSIS_1, ReadState.READ),
            )
        }

    @Test
    fun redirect_is_refused() =
        runTest {
            var requests = 0
            val result = api(HttpStatusCode.Found) { requests += 1 }.recent(AUTHORIZATION)

            assertEquals(PlatformLibraryResult.Unavailable(retryable = false), result)
            assertEquals(1, requests)
        }

    @Test
    fun analysis_and_document_use_their_public_routes_and_keep_every_field_of_a_block() =
        runTest {
            val urls = mutableListOf<String>()
            val analysis =
                contentApi(HttpStatusCode.OK, libraryAnalysisJson(id = ANALYSIS_1)) { urls += it.url.toString() }
                    .analysis(AUTHORIZATION, ANALYSIS_1)
            val document =
                contentApi(
                    HttpStatusCode.OK,
                    """{"analysis_id":"$ANALYSIS_1","document_id":"opaque","blocks":[{"block_id":"b","kind":"heading","level":3,"text":"T","in_context":true,"continues":false}],"next_offset":9}""",
                ) { urls += it.url.toString() }.document(AUTHORIZATION, ANALYSIS_1, offset = 4)

            assertEquals("Title", assertIs<PlatformLibraryResult.Success<LibraryAnalysis>>(analysis).value.title)
            val page = assertIs<PlatformLibraryResult.Success<LibraryDocument>>(document).value
            assertEquals(9, page.nextOffset)
            assertEquals(BlockContent.Heading(3, "T"), documentBlocks(page.entries).single().content)
            assertEquals(
                listOf(
                    "https://platform.example.test/v1/library/items/$ANALYSIS_1",
                    "https://platform.example.test/v1/library/items/$ANALYSIS_1/document?offset=4",
                ),
                urls,
            )
        }

    @Test
    fun answer_for_another_analysis_or_a_page_that_does_not_advance_is_refused() =
        runTest {
            assertEquals(
                PlatformLibraryResult.Unavailable(retryable = false),
                contentApi(HttpStatusCode.OK, libraryAnalysisJson(id = ANALYSIS_2)).analysis(AUTHORIZATION, ANALYSIS_1),
            )
            assertEquals(
                PlatformLibraryResult.Unavailable(retryable = false),
                contentApi(
                    HttpStatusCode.OK,
                    """{"analysis_id":"$ANALYSIS_1","document_id":"d","blocks":[],"next_offset":4}""",
                ).document(AUTHORIZATION, ANALYSIS_1, offset = 4),
            )
        }

    @Test
    fun changes_send_the_exact_method_route_and_body() =
        runTest {
            val requests = mutableListOf<String>()

            fun api(
                status: HttpStatusCode,
                body: String = "",
            ) = contentApi(status, body) { request ->
                val sent = (request.body as? TextContent)?.text.orEmpty()
                requests += "${request.method.value} ${request.url.encodedPath} $sent".trim()
            }

            val none = api(HttpStatusCode.NoContent)
            val results =
                listOf(
                    api(HttpStatusCode.OK, """{"favorite":true}""").replaceFavorite(AUTHORIZATION, ANALYSIS_1, true),
                    api(HttpStatusCode.Created, """{"tag_id":"$LIBRARY_TAG","name":"n"}""").createTag(AUTHORIZATION, "n"),
                    none.renameTag(AUTHORIZATION, LIBRARY_TAG, "n2"),
                    none.deleteTag(AUTHORIZATION, LIBRARY_TAG),
                    none.setTag(AUTHORIZATION, ANALYSIS_1, LIBRARY_TAG, included = true),
                    none.setTag(AUTHORIZATION, ANALYSIS_1, LIBRARY_TAG, included = false),
                    api(HttpStatusCode.Created, """{"collection_id":"$LIBRARY_COLLECTION","name":"c"}""")
                        .createCollection(AUTHORIZATION, "c"),
                    none.renameCollection(AUTHORIZATION, LIBRARY_COLLECTION, "c2"),
                    none.deleteCollection(AUTHORIZATION, LIBRARY_COLLECTION),
                    none.setCollectionItem(AUTHORIZATION, LIBRARY_COLLECTION, ANALYSIS_1, included = true),
                    none.setCollectionItem(AUTHORIZATION, LIBRARY_COLLECTION, ANALYSIS_1, included = false),
                )

            results.forEach { assertIs<PlatformLibraryResult.Success<*>>(it) }
            assertEquals(
                listOf(
                    """PUT /v1/library/items/$ANALYSIS_1/favorite {"favorite":true}""",
                    """POST /v1/library/tags {"name":"n"}""",
                    """PATCH /v1/library/tags/$LIBRARY_TAG {"name":"n2"}""",
                    "DELETE /v1/library/tags/$LIBRARY_TAG",
                    "PUT /v1/library/items/$ANALYSIS_1/tags/$LIBRARY_TAG",
                    "DELETE /v1/library/items/$ANALYSIS_1/tags/$LIBRARY_TAG",
                    """POST /v1/library/collections {"name":"c"}""",
                    """PATCH /v1/library/collections/$LIBRARY_COLLECTION {"name":"c2"}""",
                    "DELETE /v1/library/collections/$LIBRARY_COLLECTION",
                    "PUT /v1/library/collections/$LIBRARY_COLLECTION/items/$ANALYSIS_1 {}",
                    "DELETE /v1/library/collections/$LIBRARY_COLLECTION/items/$ANALYSIS_1",
                ),
                requests,
            )
        }

    @Test
    fun lists_ask_for_one_bounded_page() =
        runTest {
            val urls = mutableListOf<String>()

            fun api(items: String = "") =
                contentApi(
                    HttpStatusCode.OK,
                    """{"name":"c","item_count":0,"items":[$items],"limit":100,"offset":100,"has_more":false}""",
                ) { urls += it.url.encodedPathAndQuery }

            assertIs<PlatformLibraryResult.Success<*>>(api().tags(AUTHORIZATION, offset = 100))
            assertIs<PlatformLibraryResult.Success<*>>(api().collections(AUTHORIZATION, offset = 100))
            assertIs<PlatformLibraryResult.Success<*>>(api().tagItems(AUTHORIZATION, LIBRARY_TAG, offset = 100))
            assertIs<PlatformLibraryResult.Success<*>>(
                api("""{"position":0,"document_id":"opaque","analysis_id":null,"title":null,"read_state":null}""")
                    .collectionItems(AUTHORIZATION, LIBRARY_COLLECTION, offset = 100),
            )
            assertEquals(PlatformLibraryResult.Unavailable(retryable = false), api().tags(AUTHORIZATION, offset = 0))

            assertEquals(
                listOf(
                    "/v1/library/tags?limit=100&offset=100",
                    "/v1/library/collections?limit=100&offset=100",
                    "/v1/library/search?tag_id=$LIBRARY_TAG&limit=100&offset=100",
                    "/v1/library/collections/$LIBRARY_COLLECTION?limit=100&offset=100",
                    "/v1/library/tags?limit=100&offset=0",
                ),
                urls,
            )
        }

    @Test
    fun refusals_of_a_change_are_told_apart() =
        runTest {
            suspend fun rename(
                status: HttpStatusCode,
                code: String = "x.y.z",
            ) = contentApi(status, """{"code":"$code","message":"raw","retryable":false}""")
                .renameTag(AUTHORIZATION, LIBRARY_TAG, "n")

            assertEquals(
                PlatformLibraryResult.Refused(LibraryRefusal.NameTaken),
                rename(HttpStatusCode.Conflict, "platform.library.name_taken"),
            )
            assertEquals(
                PlatformLibraryResult.Refused(LibraryRefusal.TagLimitReached),
                rename(HttpStatusCode.Conflict, "platform.library.tag_limit_reached"),
            )
            assertEquals(PlatformLibraryResult.Unavailable(retryable = false), rename(HttpStatusCode.Conflict))
            assertEquals(PlatformLibraryResult.NotFoundOrNotOwned, rename(HttpStatusCode.NotFound))
            assertEquals(PlatformLibraryResult.Unauthorized, rename(HttpStatusCode.Unauthorized))
            assertEquals(PlatformLibraryResult.Unavailable(retryable = true), rename(HttpStatusCode.GatewayTimeout))
        }

    @Test
    fun an_id_that_is_not_canonical_never_reaches_a_path() =
        runTest {
            var requests = 0
            val api = contentApi(HttpStatusCode.OK) { requests += 1 }

            assertIs<PlatformLibraryResult.Unavailable>(api.analysis(AUTHORIZATION, "../tags"))
            assertIs<PlatformLibraryResult.Unavailable>(api.deleteTag(AUTHORIZATION, "a?b=c"))
            assertIs<PlatformLibraryResult.Unavailable>(api.tagItems(AUTHORIZATION, "not-an-id", offset = 0))
            assertEquals(0, requests)
        }

    private fun contentApi(
        status: HttpStatusCode,
        body: String = "{}",
        observe: (HttpRequestData) -> Unit = {},
    ): PlatformLibraryContentApi = KtorPlatformLibraryContentApi(client(status, body, observe))

    private fun api(
        status: HttpStatusCode,
        body: String = "{}",
        observe: (HttpRequestData) -> Unit = {},
    ): PlatformLibraryApi = KtorPlatformLibraryApi(client(status, body, observe))

    private fun client(
        status: HttpStatusCode,
        body: String,
        observe: (HttpRequestData) -> Unit,
    ) = HttpClient(
        MockEngine { request ->
            observe(request)
            respond(
                content = body,
                status = status,
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        },
    ) {
        followRedirects = false
    }

    private companion object {
        const val ANALYSIS_1 = "00000000-0000-4000-8000-000000000001"
        const val ANALYSIS_2 = "00000000-0000-4000-8000-000000000002"
        val AUTHORIZATION = Authorization("https://platform.example.test", "access-token")
        const val PAGE =
            """{"items":[{"analysis_id":"$ANALYSIS_2","document_id":"00000000-0000-4000-8000-000000000012","title":"Second","read_state":"unread"},{"analysis_id":"$ANALYSIS_1","document_id":"00000000-0000-4000-8000-000000000011","title":"First","read_state":"read"}],"limit":25,"offset":0,"has_more":false}"""
        const val SEARCH_PAGE =
            """{"items":[{"analysis_id":"$ANALYSIS_2","document_id":"00000000-0000-4000-8000-000000000012","title":"Second match","read_state":"unread","snippet":"queue recovery","score":0.91},{"analysis_id":"$ANALYSIS_1","document_id":"00000000-0000-4000-8000-000000000011","title":"First match","read_state":"read","snippet":"durable state","score":0.73}],"limit":2,"offset":4,"has_more":true}"""
    }
}
