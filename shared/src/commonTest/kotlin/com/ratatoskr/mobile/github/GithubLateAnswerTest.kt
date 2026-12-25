package com.ratatoskr.mobile.github

import com.ratatoskr.mobile.ImmediateDispatcher
import com.ratatoskr.mobile.InterruptingSet
import com.ratatoskr.mobile.identity.GithubServiceCapability
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Answers come on other threads than the questions, so a question can come while a store reads an answer. */
@OptIn(ExperimentalCoroutinesApi::class)
class GithubLateAnswerTest {
    private val url = githubPreview.target.canonicalUrl

    @Test
    fun a_repository_does_not_show_when_another_one_opens_meanwhile() =
        runTest {
            val actions = InterruptingSet(githubCapability.actions)
            val access = MutableStateFlow<GithubAccess>(GithubAccess.Available(GithubServiceCapability(true, actions)))
            val repository =
                ScriptedRepository(preview = { if (it == url) githubPreview else CompletableDeferred<Nothing>().await() })
            val store = store(repository, backgroundScope, access)
            actions.question = { store.load("https://github.com/owner/other") }

            store.load(url)
            runCurrent()

            assertIs<GithubDetailState.Loading>(store.state.value)
        }

    @Test
    fun the_answer_of_an_action_does_not_bring_back_a_repository_whose_session_ends_meanwhile() =
        runTest {
            val access = MutableStateFlow<GithubAccess>(GithubAccess.Available(githubCapability))
            val reopened = InterruptingSet(githubPreview.availableActions)
            val previews = mutableListOf(githubPreview, githubPreview.copy(availableActions = reopened))
            val answer = CompletableDeferred<GithubActionResult>()
            val repository = ScriptedRepository(preview = { previews.removeAt(0) }, action = { answer.await() })
            val store = store(repository, backgroundScope + ImmediateDispatcher, access)
            store.load(url)
            store.select(GithubActionMode.Metadata)
            store.load(url)

            reopened.question = { access.value = GithubAccess.PairingRequired }
            answer.complete(METADATA_DONE)

            assertNull(reopened.question)
            assertEquals(GithubDetailState.RePairingRequired, store.state.value)
        }

    @Test
    fun the_answer_of_an_earlier_action_does_not_end_the_action_that_runs_now() =
        runTest {
            val answers = List(2) { CompletableDeferred<GithubActionResult>() }
            val waiting = answers.toMutableList()
            val repository = ScriptedRepository(preview = { githubPreview }, action = { waiting.removeAt(0).await() })
            val store = store(repository, backgroundScope)
            store.load(url)
            runCurrent()
            store.select(GithubActionMode.Metadata)
            runCurrent()
            store.load(url)
            runCurrent()
            store.select(GithubActionMode.Track)
            store.confirm(assertNotNull(content(store).pending))
            runCurrent()

            answers[0].complete(METADATA_DONE)
            runCurrent()

            assertEquals(true, content(store).submitting)
            assertNull(content(store).result)
            answers[1].complete(METADATA_DONE)
            runCurrent()
            assertEquals(false, content(store).submitting)
            assertNotNull(content(store).result)
        }

    private fun store(
        repository: GithubRepository,
        scope: CoroutineScope,
        access: MutableStateFlow<GithubAccess> = MutableStateFlow(GithubAccess.Available(githubCapability)),
    ) = GithubDetailStore(repository, access, identityFactory, scope)

    private fun content(store: GithubDetailStore): GithubDetailState.Content = assertIs(store.state.value)

    private class ScriptedRepository(
        private val preview: suspend (url: String) -> GithubRepositoryPreview,
        private val action: suspend () -> GithubActionResult = { error("not used") },
    ) : GithubRepository {
        override suspend fun preview(canonicalUrl: String) = GithubRepositoryResult.Success(preview.invoke(canonicalUrl))

        override suspend fun action(request: GithubActionRequest) = GithubRepositoryResult.Success(action.invoke())
    }

    private companion object {
        val METADATA_DONE =
            GithubActionResult(
                aggregate = GithubActionAggregate.Succeeded,
                metadata = GithubComponentOutcome(GithubComponentStatus.Succeeded),
                providerStar = GithubComponentOutcome(GithubComponentStatus.Skipped, GithubActionReason.NotApplicable),
                desiredBackup = GithubComponentOutcome(GithubComponentStatus.Skipped, GithubActionReason.NotApplicable),
            )
    }
}
