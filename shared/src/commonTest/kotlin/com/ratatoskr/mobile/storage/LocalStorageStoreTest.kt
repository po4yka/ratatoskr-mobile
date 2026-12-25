package com.ratatoskr.mobile.storage

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class LocalStorageStoreTest {
    @Test
    fun usage_projection_is_truthful_and_content_free() =
        runTest {
            val store = store()

            val ready = assertIs<LocalStorageState.Ready>(store.state.value)
            assertEquals(USAGE, ready.usage)
            assertEquals(8, ready.usage.artifactCount)
        }

    @Test
    fun clear_requires_one_shot_confirmation() =
        runTest {
            var eraseCalls = 0
            val store =
                store {
                    eraseCalls += 1
                    ClearDataResult.Completed("erase-1")
                }

            store.dispatch(LocalStorageAction.RequestClear)
            assertIs<LocalStorageState.ConfirmClear>(store.state.value)
            assertEquals(0, eraseCalls)

            store.dispatch(LocalStorageAction.ConfirmClear)
            runCurrent()

            assertEquals(1, eraseCalls)
            assertEquals(LocalStorageState.Empty, store.state.value)
        }

    @Test
    fun cancel_changes_nothing() =
        runTest {
            var eraseCalls = 0
            val store =
                store {
                    eraseCalls += 1
                    ClearDataResult.Completed("erase-1")
                }
            store.dispatch(LocalStorageAction.RequestClear)

            store.dispatch(LocalStorageAction.CancelClear)

            assertIs<LocalStorageState.Ready>(store.state.value)
            assertEquals(0, eraseCalls)
        }

    @Test
    fun erase_failure_stays_visible() =
        runTest {
            val store = store { ClearDataResult.Failed("erase-1") }
            store.dispatch(LocalStorageAction.RequestClear)
            store.dispatch(LocalStorageAction.ConfirmClear)
            runCurrent()

            assertIs<LocalStorageState.Error>(store.state.value)
        }

    @Test
    fun a_cleanup_that_ends_late_does_not_take_away_the_question_to_erase() =
        runTest {
            val cleaned = CompletableDeferred<StorageUsage>()
            val store = store(cleanup = { cleaned.await() })
            store.dispatch(LocalStorageAction.Cleanup)
            runCurrent()
            store.dispatch(LocalStorageAction.RequestClear)

            cleaned.complete(CLEANED)
            runCurrent()

            assertIs<LocalStorageState.ConfirmClear>(store.state.value)
            store.dispatch(LocalStorageAction.CancelClear)
            assertEquals(LocalStorageState.Ready(CLEANED), store.state.value)
        }

    @Test
    fun a_cleanup_that_ends_after_the_erasure_does_not_bring_back_the_old_usage() =
        runTest {
            val cleaned = CompletableDeferred<StorageUsage>()
            val store = store(cleanup = { cleaned.await() })
            store.dispatch(LocalStorageAction.Cleanup)
            runCurrent()
            store.dispatch(LocalStorageAction.RequestClear)
            store.dispatch(LocalStorageAction.ConfirmClear)
            runCurrent()

            cleaned.complete(CLEANED)
            runCurrent()

            assertEquals(LocalStorageState.Empty, store.state.value)
        }

    private fun kotlinx.coroutines.test.TestScope.store(
        cleanup: suspend () -> StorageUsage = { USAGE },
        erase: suspend (Boolean) -> ClearDataResult = { ClearDataResult.Completed("erase-1") },
    ) = LocalStorageStore(
        initialUsage = USAGE,
        cleanup = cleanup,
        erasure = erase,
        scope = this,
    )

    private companion object {
        val USAGE = StorageUsage(360, 8, 60, 0, 150, 512L * 1024L * 1024L, 64)
        val CLEANED = StorageUsage(300, 8, 0, 0, 150, 512L * 1024L * 1024L, 64)
    }
}
