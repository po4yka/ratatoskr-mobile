package com.ratatoskr.mobile.social

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ratatoskr.mobile.api.generated.model.LibrarySourceAnalysis
import com.ratatoskr.mobile.source.SourceFailure
import com.ratatoskr.mobile.source.SourceState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Instant

@RunWith(AndroidJUnit4::class)
class SocialArchiveUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun an_archive_without_exports_offers_no_upload_and_says_nothing_about_them() {
        var opened: String? = null
        compose.setContent {
            SocialArchiveSurface(
                provider = SocialProvider.Threads,
                posts = SourceState(Unit, listOf(POST), failure = SourceFailure.TimedOut),
                exports = SourceState(Unit, emptyList()),
                actions = SocialArchiveActions({}, {}, {}, {}, { opened = it }),
            )
        }

        compose.onNodeWithText("Saved without its text.").performScrollTo().assertIsDisplayed()
        compose
            .onNodeWithText("The archive of Threads did not answer in time. Try again in a moment.")
            .performScrollTo()
            .assertIsDisplayed()
        compose.onAllNodesWithText("Data exports").assertCountEquals(0)
        compose.onNodeWithText("author, 2026-08-17 06:30 UTC").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(POST.sourceId, opened) }
    }

    @Test
    fun an_address_that_is_not_of_the_web_is_shown_and_leads_nowhere() {
        var opened: String? = null
        compose.setContent {
            SocialPostSurface(
                provider = SocialProvider.Threads,
                state = SourceState(POST.sourceId, listOf(POST.copy(permalink = "javascript:alert(1)"))),
                analysis = SourceState(items = listOf(LibrarySourceAnalysis("analysis", TIME))),
                onBack = {},
                onRetry = {},
                onRetryAnalysis = {},
                onOpenAnalysis = { opened = it },
            )
        }

        compose.onNodeWithText("Source: javascript:alert(1)").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("Open source in browser").assertCountEquals(0)
        compose.onNodeWithText("Author, not confirmed: author").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Open the analysis").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("analysis", opened) }
    }

    @Test
    fun a_bookmark_of_x_calls_no_time_the_time_of_saving() {
        val seen = Instant.parse("2026-08-18T06:30:00Z")
        val post =
            POST.copy(
                method = "official_api",
                authority = "authoritative_platform_state",
                availability = "available",
                text = "<b>A</b> bookmarked post.",
                bookmark = SocialBookmark(firstSeenAt = TIME, lastSeenAt = seen, removedAt = seen),
            )
        compose.setContent {
            SocialPostSurface(
                provider = SocialProvider.X,
                state = SourceState(post.sourceId, listOf(post)),
                analysis = SourceState(),
                onBack = {},
                onRetry = {},
                onRetryAnalysis = {},
                onOpenAnalysis = {},
            )
        }

        listOf(
            "<b>A</b> bookmarked post.",
            "Author: author",
            "Published: Not known",
            "Start of the scan: 2026-08-17 06:30 UTC",
            "How it was saved: Your bookmark at X",
            "X does not say when you saved it. These are the times of the scans that saw it.",
            "No longer in your bookmarks at X. The archive keeps the post.",
            "Seen as removed: 2026-08-18 06:30 UTC",
        ).forEach { compose.onNodeWithText(it).performScrollTo().assertIsDisplayed() }
        compose.onAllNodesWithText("Saved without its text.").assertCountEquals(0)
    }

    @Test
    fun a_capture_of_x_without_its_text_says_how_to_add_it() {
        compose.setContent {
            SocialPostSurface(
                provider = SocialProvider.X,
                state = SourceState(POST.sourceId, listOf(POST)),
                analysis = SourceState(),
                onBack = {},
                onRetry = {},
                onRetryAnalysis = {},
                onOpenAnalysis = {},
            )
        }

        listOf(
            "Saved without its text.",
            "Only its link was saved, and nobody has read the post yet.",
            "To add the text, open the post in a browser with the extension and click the extension.",
            "Author, not confirmed: author",
            "Collected: 2026-08-17 06:30 UTC",
        ).forEach { compose.onNodeWithText(it).performScrollTo().assertIsDisplayed() }
        compose.onAllNodesWithText("Bookmark").assertCountEquals(0)
    }

    private companion object {
        val TIME = Instant.parse("2026-08-17T06:30:00Z")
        val POST =
            SocialPost(
                sourceId = "00000000-0000-4000-8000-000000000001",
                author = "author",
                collectedAt = TIME,
                text = null,
                method = "sent_link",
                authority = "explicit_user_capture",
                availability = "unknown",
                observedAt = null,
                permalink = "https://example.com/post",
            )
    }
}
