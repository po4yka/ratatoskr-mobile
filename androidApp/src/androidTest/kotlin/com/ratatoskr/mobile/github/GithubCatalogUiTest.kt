package com.ratatoskr.mobile.github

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
import com.ratatoskr.mobile.api.generated.model.GithubRepository as CatalogRepository

@RunWith(AndroidJUnit4::class)
class GithubCatalogUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun a_service_that_is_away_keeps_the_repositories_and_offers_another_try() {
        var retries = 0
        var opened: String? = null
        compose.setContent {
            GithubCatalogSurface(
                account = SourceState(Unit, failure = SourceFailure.Missing),
                lists = SourceState(),
                repositories =
                    SourceState(GithubFilter(), listOf(REPOSITORY), "next", failure = SourceFailure.ServiceAway),
                actions = GithubCatalogActions({}, {}, {}, {}, {}, {}, { retries += 1 }, { opened = it }),
            )
        }

        compose
            .onNodeWithText("The GitHub catalog does not answer now. Try again in a moment.")
            .performScrollTo()
            .assertIsDisplayed()
        compose.onNodeWithText("Try again").performScrollTo().performClick()
        compose.onNodeWithText("owner/name").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(1, retries)
            assertEquals(REPOSITORY.id, opened)
        }
    }

    @Test
    fun a_repository_leads_to_its_analysis_and_offers_no_change_at_github() {
        var opened: String? = null
        compose.setContent {
            GithubRepositorySurface(
                state = SourceState(REPOSITORY.id, listOf(REPOSITORY)),
                analysis = SourceState(items = listOf(LibrarySourceAnalysis("analysis", TIME))),
                onBack = {},
                onRetry = {},
                onRetryAnalysis = {},
                onOpenAnalysis = { opened = it },
            )
        }

        compose.onNodeWithText("Stars: Not known").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("Star on GitHub").assertCountEquals(0)
        compose.onAllNodesWithText("Track in Ratatoskr").assertCountEquals(0)
        compose.onNodeWithText("Open the analysis").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("analysis", opened) }
    }

    private companion object {
        val TIME = Instant.parse("2026-08-29T10:15:30Z")
        val REPOSITORY =
            CatalogRepository(
                addedAt = TIME,
                analysis = null,
                description = "<b>Text</b>",
                fetchedAt = null,
                forks = null,
                fullName = "owner/name",
                githubRepositoryNumericId = 42,
                id = "00000000-0000-4000-8000-000000000001",
                language = null,
                lists = emptyList(),
                pushedAt = null,
                sourceId = "00000000-0000-4000-8000-000000000002",
                starred = true,
                starredAt = null,
                stars = null,
                tracked = false,
            )
    }
}
