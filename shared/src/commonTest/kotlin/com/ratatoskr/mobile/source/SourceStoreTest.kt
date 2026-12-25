package com.ratatoskr.mobile.source

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class SourceStoreTest {
    private val access = MutableStateFlow(SourceAccess.Available)
    private val asked = mutableListOf<Pair<String, String?>>()
    private val answers = ArrayDeque<CompletableDeferred<SourceResult<SourcePage<Int>>>>()

    @Test
    fun a_list_grows_and_a_failed_part_leaves_what_is_there() =
        test { store ->
            page(listOf(1, 2), "second")
            store.show("a")
            fail(SourceFailure.ServiceAway)
            store.more()
            assertEquals(
                SourceState("a", listOf(1, 2), "second", failure = SourceFailure.ServiceAway),
                store.state.value,
            )

            page(listOf(3))
            store.more()
            store.more()

            assertEquals(SourceState("a", listOf(1, 2, 3)), store.state.value)
            assertEquals(listOf("a" to null, "a" to "second", "a" to "second"), asked)
        }

    @Test
    fun a_refused_place_starts_the_list_again() =
        test { store ->
            page(listOf(1), "old")
            store.show("a")
            fail(SourceFailure.Refused)
            store.more()

            page(listOf(5, 6))
            store.more()

            assertEquals(SourceState("a", listOf(5, 6)), store.state.value)
            assertEquals(null, asked.last().second)
        }

    @Test
    fun another_key_starts_from_nothing_and_drops_the_late_answer() =
        test { store ->
            val late = pending()
            store.show("a")
            page(listOf(2))
            store.show("b")

            late.complete(SourceResult.Success(SourcePage(listOf(1))))

            assertEquals(SourceState("b", listOf(2)), store.state.value)
        }

    @Test
    fun a_key_that_is_there_is_not_read_again_until_it_is_refreshed() =
        test { store ->
            page(listOf(1), "second")
            store.show("a")
            store.show("a")
            assertEquals(1, asked.size)

            val answer = pending()
            store.refresh()
            assertEquals(SourceState("a", listOf(1), "second", loading = true), store.state.value)
            answer.complete(SourceResult.Success(SourcePage(listOf(9))))
            assertEquals(SourceState("a", listOf(9)), store.state.value)
        }

    @Test
    fun an_opened_key_is_always_read_and_keeps_what_is_there_meanwhile() =
        test { store ->
            page(listOf(1))
            store.open("a")
            val answer = pending()
            store.open("a")
            assertEquals(SourceState("a", listOf(1), loading = true), store.state.value)
            answer.complete(SourceResult.Success(SourcePage(listOf(2))))
            assertEquals(SourceState("a", listOf(2)), store.state.value)
        }

    @Test
    fun a_record_that_is_gone_does_not_stay_after_a_refresh() =
        test { store ->
            page(listOf(1))
            store.show("a")
            fail(SourceFailure.Missing)
            store.refresh()

            assertEquals(SourceState<String, Int>("a", failure = SourceFailure.Missing), store.state.value)
        }

    @Test
    fun without_access_nothing_is_asked_and_the_read_follows_when_it_comes() =
        test { store ->
            mapOf(
                SourceAccess.PairingRequired to SourceFailure.PairingRequired,
                SourceAccess.CapabilitiesUnknown to SourceFailure.CapabilitiesUnknown,
                SourceAccess.NotOffered to SourceFailure.NotOffered,
            ).forEach { (without, failure) ->
                access.value = without
                store.show("a")
                assertEquals(failure, store.state.value.failure)
            }
            assertEquals(emptyList(), asked)

            page(listOf(1))
            access.value = SourceAccess.Available

            assertEquals(SourceState("a", listOf(1)), store.state.value)
        }

    @Test
    fun the_end_of_the_pairing_removes_what_was_read_and_drops_an_open_answer() =
        test { store ->
            page(listOf(1), "second")
            store.show("a")
            val late = pending()
            store.more()

            access.value = SourceAccess.PairingRequired
            late.complete(SourceResult.Success(SourcePage(listOf(2))))

            assertEquals(SourceState<String, Int>("a", failure = SourceFailure.PairingRequired), store.state.value)
        }

    private fun test(block: suspend TestScope.(SourceStore<String, Int>) -> Unit) =
        runTest(UnconfinedTestDispatcher()) {
            block(
                SourceStore(access, backgroundScope) { key, cursor ->
                    asked += key to cursor
                    answers.removeFirst().await()
                },
            )
        }

    private fun pending() = CompletableDeferred<SourceResult<SourcePage<Int>>>().also { answers += it }

    private fun page(
        items: List<Int>,
        next: String? = null,
    ) = pending().complete(SourceResult.Success(SourcePage(items, next)))

    private fun fail(failure: SourceFailure) = pending().complete(SourceResult.Failed(failure))
}
