package com.ratatoskr.mobile.social

import com.ratatoskr.mobile.library.SyntheticAuthorization
import com.ratatoskr.mobile.source.SourceAccess
import com.ratatoskr.mobile.source.SourceFailure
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
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class SocialArchiveTest {
    private val asked = mutableListOf<String>()
    private val answers = mutableMapOf<String, String>()

    @Test
    fun both_services_are_read_by_the_routes_of_the_contract() {
        listOf(SocialProvider.Threads, SocialProvider.Instagram).forEach { provider ->
            asked.clear()
            answers.clear()
            test(provider) { archive ->
                val root = "/v1/${provider.service}"
                answers["$root/posts"] = """{"items":[${listed(provider)}],"next_cursor":"next"}"""
                answers["$root/posts?cursor=next"] = """{"items":[],"next_cursor":null}"""
                answers["$root/posts/$ID"] = full(provider)
                answers["$root/data-exports"] = """{"items":[],"next_cursor":null}"""
                answers["/v1/library/sources/social/$ID/analysis"] =
                    """{"analysis_id":"$ANALYSIS","analyzed_at":"$TIME","title":null}"""

                archive.posts.show(Unit)
                assertEquals(
                    "The start",
                    archive.posts
                        .answered()
                        .record
                        ?.text,
                )
                archive.posts.more()
                archive.posts.answered()
                archive.exports.show(Unit)
                assertEquals(emptyList(), archive.exports.answered().items)
                archive.post.show(ID)
                val post = checkNotNull(archive.post.answered().record)
                assertEquals("The whole text", post.text)
                archive.showAnalysis(post)
                archive.analysis.answered()

                assertEquals(answers.keys, asked.toSet())
            }
        }
    }

    @Test
    fun another_post_than_the_asked_one_is_not_shown() =
        test(SocialProvider.Threads) { archive ->
            answers["/v1/threads/posts/$ANALYSIS"] = full(SocialProvider.Threads)

            archive.post.show(ANALYSIS)

            assertEquals(SourceFailure.Failed, archive.post.answered().failure)
        }

    @Test
    fun a_post_has_a_title_and_an_origin_without_a_claim_about_the_saved_list() =
        test(SocialProvider.Instagram) { archive ->
            answers["/v1/instagram/posts/$ID"] = full(SocialProvider.Instagram)
            archive.post.show(ID)
            val post = checkNotNull(archive.post.answered().record)

            assertEquals("Post without an author, 2026-08-17 06:30 UTC", post.title().english)
            assertEquals("author, 2026-08-17 06:30 UTC", post.copy(author = "author").title().english)
            assertEquals(
                "Saved with the browser extension · At Instagram: available",
                post.origin(SocialProvider.Instagram).english,
            )
            assertEquals("Available, seen 2026-08-17 06:31 UTC", post.atProvider().english)
            assertEquals("Never checked", post.copy(availability = "unknown", observedAt = null).atProvider().english)
            assertEquals("Доступна, проверено 2026-08-17 06:31 UTC", post.atProvider().russian)
            assertEquals("new_state", post.copy(availability = "new_state", observedAt = null).atProvider().english)
        }

    @Test
    fun an_export_of_threads_shows_its_counts_with_the_disclaimer() =
        test(SocialProvider.Threads) { archive ->
            answers["/v1/threads/data-exports"] =
                """{"items":[{"completeness":{"capture_only":1,"disclaimer":"Not complete.","export_only":2,"matched":3,""" +
                """"not_comparable":4,"warnings":["unknown_sections"]},"data_export_id":"$ID","failure":null,""" +
                """"received_at":"$TIME","records":{"posts":5,"processed":6},"size_bytes":395,""" +
                """"state":"completed_with_warnings"}],"next_cursor":null}"""
            archive.exports.show(Unit)

            assertEquals(
                listOf(
                    "Imported with warnings",
                    "Arrived 2026-08-17 06:30 UTC · 395 bytes",
                    "The import found: posts: 5, all records: 6",
                    "Comparison: in the export and saved here: 3, only in the export: 2, only saved here: 1, not comparable: 4",
                    "Not complete.",
                    "Warnings: unknown sections.",
                ),
                archive.exports
                    .answered()
                    .record
                    ?.lines()
                    ?.map { it.english },
            )
        }

    @Test
    fun a_failed_export_of_instagram_shows_its_reason_and_no_invented_counts() =
        test(SocialProvider.Instagram) { archive ->
            answers["/v1/instagram/data-exports"] =
                """{"items":[{"completeness":null,"data_export_id":"$ID","failure":"too_large","received_at":"$TIME",""" +
                """"records":null,"size_bytes":435,"state":"failed"},{"completeness":null,"data_export_id":"$ANALYSIS",""" +
                """"failure":null,"received_at":"$TIME","records":{"posts":1,"unknown_records":0,"unknown_sections":2},""" +
                """"size_bytes":1,"state":"parsed"}],"next_cursor":null}"""
            archive.exports.show(Unit)
            val exports =
                archive.exports
                    .answered()
                    .items
                    .orEmpty()
                    .map { export -> export.lines().map { it.english } }

            assertEquals(
                listOf(
                    listOf("The import failed", "Arrived 2026-08-17 06:30 UTC · 435 bytes", "Reason: too_large"),
                    listOf(
                        "Read, not compared yet",
                        "Arrived 2026-08-17 06:30 UTC · 1 bytes",
                        "The import found: posts: 1, unknown records: 0, unknown files: 2",
                    ),
                ),
                exports,
            )
        }

    @Test
    fun the_posts_of_x_are_bookmarks_and_captures_of_one_list() =
        test(SocialProvider.X) { archive ->
            answers["/v1/x/posts"] = X_POSTS

            archive.posts.show(Unit)
            archive.refresh()
            val posts =
                archive.posts
                    .answered()
                    .items
                    .orEmpty()

            assertEquals(
                listOf(
                    "fixture_author, 2026-08-17 06:45 UTC",
                    "fixture_author, published 2026-08-15 09:30 UTC",
                    "fixture_author, 2026-08-17 06:10 UTC",
                ),
                posts.map { it.title().english },
            )
            assertEquals(
                listOf(
                    "Saved with the browser extension · At X: available",
                    "Your bookmark at X · At X: available",
                    "Saved by its link · At X: never checked",
                ),
                posts.map { it.origin(SocialProvider.X).english },
            )
            assertEquals(listOf("A captured post.", "A bookmarked post.", null), posts.map { it.text })
            assertEquals(setOf("/v1/x/posts"), asked.toSet())
        }

    @Test
    fun a_bookmark_of_x_says_what_its_times_are_and_that_it_is_gone() =
        test(SocialProvider.X) { archive ->
            answers["/v1/x/posts/$X_ID"] = X_POST
            archive.post.show(X_ID)
            val post = checkNotNull(archive.post.answered().record)

            assertEquals("A bookmarked post.", post.text)
            assertEquals("The provider said that you bookmarked it", post.authorityText().english)
            val unpublished = post.copy(publishedAt = null)
            assertEquals("fixture_author, found 2026-08-17 06:30 UTC", unpublished.title().english)
            assertEquals("fixture_author, найдена 2026-08-17 06:30 UTC", unpublished.title().russian)
            assertEquals(null, post.goneText(SocialProvider.X))
            val gone = post.copy(bookmark = post.bookmark?.copy(removedAt = post.collectedAt))
            assertEquals(
                "No longer in your bookmarks at X. The archive keeps the post.",
                gone.goneText(SocialProvider.X)?.english,
            )
        }

    @Test
    fun a_post_without_its_text_says_why_and_how_to_add_it() =
        test(SocialProvider.X) { archive ->
            answers["/v1/x/posts"] = X_POSTS
            archive.posts.show(Unit)
            val posts =
                archive.posts
                    .answered()
                    .items
                    .orEmpty()

            assertEquals(emptyList(), posts.first().missingText())
            assertEquals(
                listOf(
                    "Saved without its text.",
                    "Only its link was saved, and nobody has read the post yet.",
                    "To add the text, open the post in a browser with the extension and click the extension.",
                ),
                posts.last().missingText().map { it.english },
            )
            val read = posts.last().copy(availability = "available")
            assertEquals(2, read.missingText().size)
        }

    @Test
    fun new_words_of_x_do_not_break_the_list() =
        test(SocialProvider.X) { archive ->
            answers["/v1/x/posts"] = X_POSTS.replace("sent_link", "new_way").replace("\"unknown\"", "\"new_state\"")
            archive.posts.show(Unit)

            assertEquals(
                "new_way · At X: new_state",
                archive.posts
                    .answered()
                    .items
                    ?.last()
                    ?.origin(SocialProvider.X)
                    ?.english,
            )
        }

    private suspend fun <K : Any, T> SourceStore<K, T>.answered() = state.first { !it.loading }

    private fun test(
        provider: SocialProvider,
        block: suspend TestScope.(SocialArchive) -> Unit,
    ) = runTest(UnconfinedTestDispatcher()) {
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
        val analysis = sourceAnalysisStore(requests, access, backgroundScope)
        block(SocialArchive(provider, requests, access, analysis, backgroundScope))
    }

    private fun listed(provider: SocialProvider) = """{${common(provider)},"excerpt":"The start"}"""

    private fun full(provider: SocialProvider) =
        when (provider) {
            SocialProvider.Threads ->
                """{${common(provider)},"relations":[{"relation_kind":"reply","target_post_id":"Other"}],"text":"The whole text"}"""
            else -> """{${common(provider)},"text":"The whole text"}"""
        }

    private fun common(provider: SocialProvider): String {
        val media = if (provider == SocialProvider.Instagram) """{"archived":false,"type":"reel"}""" else ""
        return """"acquisition":{"data_export_id":null,"method":"browser_extension","saved_authority":"explicit_user_capture"},""" +
            """"author":null,"availability":{"observed_at":"2026-08-17T06:31:00Z","state":"available"},""" +
            """"collected_at":"$TIME","media":[$media],"permalink":"https://example.com/post","source_id":"$ID""""
    }

    private companion object {
        const val ID = "00000000-0000-4000-8000-000000000001"
        const val ANALYSIS = "00000000-0000-4000-8000-000000000004"
        const val TIME = "2026-08-17T06:30:00Z"
        const val X_ID = "01991000-0000-7000-8000-0000000000b1"

        /** `docs/examples/read-routes/post.json` of ratatoskr-x. */
        const val X_POST = """
            {
              "acquisition": {
                "method": "official_api",
                "saved_authority": "authoritative_platform_state"
              },
              "author": "fixture_author",
              "availability": {
                "observed_at": "2026-08-18T06:30:05Z",
                "state": "available"
              },
              "bookmark": {
                "first_observed_saved_at": "2026-08-17T06:30:05Z",
                "last_observed_saved_at": "2026-08-18T06:30:05Z",
                "observed_removed_at": null
              },
              "collected_at": "2026-08-17T06:30:00Z",
              "media": [],
              "permalink": "https://x.com/fixture_author/status/1957000000000000101",
              "published_at": "2026-08-15T09:30:00Z",
              "source_id": "01991000-0000-7000-8000-0000000000b1",
              "text": "A bookmarked post."
            }
"""

        /** `docs/examples/read-routes/posts.json` of ratatoskr-x. */
        const val X_POSTS = """
            {
              "items": [
                {
                  "acquisition": {
                    "method": "browser_extension",
                    "saved_authority": "explicit_user_capture"
                  },
                  "author": "fixture_author",
                  "availability": {
                    "observed_at": "2026-08-17T06:45:00Z",
                    "state": "available"
                  },
                  "bookmark": null,
                  "collected_at": "2026-08-17T06:45:00Z",
                  "excerpt": "A captured post.",
                  "media": [],
                  "permalink": "https://x.com/fixture_author/status/1957000000000000102",
                  "published_at": null,
                  "source_id": "01991000-0000-7000-8000-0000000000c1"
                },
                {
                  "acquisition": {
                    "method": "official_api",
                    "saved_authority": "authoritative_platform_state"
                  },
                  "author": "fixture_author",
                  "availability": {
                    "observed_at": "2026-08-18T06:30:05Z",
                    "state": "available"
                  },
                  "bookmark": {
                    "first_observed_saved_at": "2026-08-17T06:30:05Z",
                    "last_observed_saved_at": "2026-08-18T06:30:05Z",
                    "observed_removed_at": null
                  },
                  "collected_at": "2026-08-17T06:30:00Z",
                  "excerpt": "A bookmarked post.",
                  "media": [],
                  "permalink": "https://x.com/fixture_author/status/1957000000000000101",
                  "published_at": "2026-08-15T09:30:00Z",
                  "source_id": "01991000-0000-7000-8000-0000000000b1"
                },
                {
                  "acquisition": {
                    "method": "sent_link",
                    "saved_authority": "explicit_user_capture"
                  },
                  "author": "fixture_author",
                  "availability": {
                    "observed_at": null,
                    "state": "unknown"
                  },
                  "bookmark": null,
                  "collected_at": "2026-08-17T06:10:00Z",
                  "excerpt": null,
                  "media": [],
                  "permalink": "https://x.com/fixture_author/status/1957000000000000103",
                  "published_at": null,
                  "source_id": "00000000-0000-0000-0000-0000000000c2"
                }
              ],
              "next_cursor": null
            }
"""
    }
}
