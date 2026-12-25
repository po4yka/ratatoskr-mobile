package com.ratatoskr.mobile.operation

import app.cash.turbine.test
import com.ratatoskr.mobile.ImmediateDispatcher
import com.ratatoskr.mobile.api.generated.model.ErrorEnvelope
import com.ratatoskr.mobile.api.generated.model.OperationList
import com.ratatoskr.mobile.api.generated.model.OperationResultRef
import com.ratatoskr.mobile.api.generated.model.OperationStatus
import com.ratatoskr.mobile.api.generated.model.OperationSummary
import com.ratatoskr.mobile.api.generated.model.OperationView
import com.ratatoskr.mobile.api.generated.model.WarningEnvelope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.plus
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class OperationStatusViewModelTest {
    @Test
    fun list_exposes_loading_empty_fixture_and_offline_states() =
        runTest {
            val repository =
                FakeRepository(
                    listResults =
                        mutableListOf(
                            OperationRepositoryResult.Success(OperationList(emptyList())),
                            OperationRepositoryResult.Success(OperationList(listOf(summary(OperationStatus.RUNNING)))),
                            OperationRepositoryResult.Unavailable(retryable = true),
                        ),
                )
            val store = OperationListStore(repository, this)

            store.state.test {
                assertEquals(OperationListState.Idle, awaitItem())
                store.refresh()
                assertEquals(OperationListState.Loading, awaitItem())
                assertEquals(OperationListState.Empty, awaitItem())
                store.refresh()
                assertEquals(OperationListState.Loading, awaitItem())
                assertIs<OperationListState.Content>(awaitItem())
                store.refresh()
                assertEquals(OperationListState.Loading, awaitItem())
                assertEquals(OperationListState.Offline, awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun running_detail_advances_monotonically_to_terminal() =
        runTest {
            val repository =
                FakeRepository(
                    readResults =
                        mutableListOf(
                            OperationRepositoryResult.Success(snapshot(OperationStatus.RUNNING, 1)),
                            OperationRepositoryResult.Success(snapshot(OperationStatus.SUCCEEDED, 2)),
                        ),
                )
            val store = detailStore(repository)

            store.setVisible(true)
            runCurrent()
            assertEquals(OperationStatus.RUNNING, content(store).status)
            advanceTimeBy(2.seconds)
            runCurrent()
            assertEquals(OperationStatus.SUCCEEDED, content(store).status)
            assertEquals(2, repository.readCount)
        }

    @Test
    fun older_snapshot_does_not_regress() =
        runTest {
            val repository =
                FakeRepository(
                    readResults =
                        mutableListOf(
                            OperationRepositoryResult.Success(snapshot(OperationStatus.RUNNING, 2)),
                            OperationRepositoryResult.Success(snapshot(OperationStatus.QUEUED, 1)),
                        ),
                )
            val store = detailStore(repository)

            store.setVisible(true)
            runCurrent()
            advanceTimeBy(2.seconds)
            runCurrent()

            assertEquals(OperationStatus.RUNNING, content(store).status)
            store.setVisible(false)
        }

    @Test
    fun the_newest_stage_shows_without_a_new_status() =
        runTest {
            val started = snapshot(OperationStatus.RUNNING, 1)
            val repository =
                FakeRepository(
                    readResults =
                        mutableListOf(
                            OperationRepositoryResult.Success(started),
                            OperationRepositoryResult.Success(started.copy(stage = "analysis", progressPercent = 80)),
                        ),
                )
            val store = detailStore(repository)

            store.setVisible(true)
            runCurrent()
            advanceTimeBy(2.seconds)
            runCurrent()

            assertEquals("analysis", content(store).stage)
            assertEquals(80, content(store).progressPercent)
            store.setVisible(false)
        }

    @Test
    fun a_finished_operation_never_runs_again_and_keeps_its_stage() =
        runTest {
            val finished = snapshot(OperationStatus.PARTIALLY_SUCCEEDED, 2)
            val later = snapshot(OperationStatus.RUNNING, 3).copy(stage = "analysis", progressPercent = 80)
            val withResult =
                finished.copy(
                    stage = "analysis",
                    progressPercent = 80,
                    results = listOf(OperationResultRef("content.document", "document:whatever")),
                )
            val repository =
                FakeRepository(
                    readResults = listOf(finished, later, withResult).mapTo(mutableListOf()) { OperationRepositoryResult.Success(it) },
                )
            val store = detailStore(repository)

            repeat(3) {
                store.setVisible(true)
                runCurrent()
                store.setVisible(false)
                runCurrent()
                assertEquals(OperationStatus.PARTIALLY_SUCCEEDED, content(store).status)
                assertEquals("extracting", content(store).stage)
                assertEquals(25, content(store).progressPercent)
            }

            assertEquals(3, repository.readCount)
            assertEquals(1, content(store).resultCount)
        }

    @Test
    fun polling_stops_when_hidden_or_terminal() =
        runTest {
            val hiddenRepository =
                FakeRepository(
                    readResults = mutableListOf(OperationRepositoryResult.Success(snapshot(OperationStatus.RUNNING, 1))),
                )
            val hidden = detailStore(hiddenRepository)
            hidden.setVisible(true)
            runCurrent()
            hidden.setVisible(false)
            advanceTimeBy(10.seconds)
            assertEquals(1, hiddenRepository.readCount)

            val terminalRepository =
                FakeRepository(
                    readResults = mutableListOf(OperationRepositoryResult.Success(snapshot(OperationStatus.SUCCEEDED, 1))),
                )
            val terminal = detailStore(terminalRepository)
            terminal.setVisible(true)
            advanceUntilIdle()
            assertEquals(1, terminalRepository.readCount)
        }

    @Test
    fun failure_cap_requires_manual_retry() =
        runTest {
            val repository =
                FakeRepository(
                    readResults =
                        mutableListOf(
                            OperationRepositoryResult.Unavailable(true),
                            OperationRepositoryResult.Unavailable(true),
                            OperationRepositoryResult.Unavailable(true),
                            OperationRepositoryResult.Success(snapshot(OperationStatus.RUNNING, 1)),
                        ),
                )
            val store = detailStore(repository)

            store.setVisible(true)
            advanceTimeBy(10.seconds)
            runCurrent()
            val failed = assertIs<OperationDetailState.Failed>(store.state.value)
            assertTrue(failed.requiresManualRetry)
            assertEquals(3, repository.readCount)
            store.retry()
            runCurrent()
            assertEquals(OperationStatus.RUNNING, content(store).status)
        }

    @Test
    fun terminal_detail_exposes_stable_codes_and_the_resulting_analysis() =
        runTest {
            val finished =
                snapshot(OperationStatus.PARTIALLY_SUCCEEDED, 1).copy(
                    errors = listOf(ErrorEnvelope("content.extraction.failed", "raw text", false)),
                    warnings =
                        listOf(
                            WarningEnvelope("knowledge.analysis.deferred", "raw text"),
                            WarningEnvelope("knowledge.analysis.deferred", "raw text"),
                        ),
                    results =
                        listOf(
                            OperationResultRef("content.document", "document:whatever"),
                            OperationResultRef("knowledge.analysis", "analysis:$ANALYSIS_ID"),
                        ),
                )
            val store = detailStore(FakeRepository(readResults = mutableListOf(OperationRepositoryResult.Success(finished))))

            store.setVisible(true)
            runCurrent()

            assertEquals(listOf("content.extraction.failed", "knowledge.analysis.deferred"), content(store).problemCodes)
            assertEquals(ANALYSIS_ID, content(store).analysisId)
        }

    @Test
    fun hostile_analysis_target_opens_nothing() =
        runTest {
            val finished =
                snapshot(OperationStatus.SUCCEEDED, 1).copy(
                    results = listOf(OperationResultRef("knowledge.analysis", "analysis:../../devices")),
                )
            val store = detailStore(FakeRepository(readResults = mutableListOf(OperationRepositoryResult.Success(finished))))

            store.setVisible(true)
            runCurrent()

            assertEquals(null, content(store).analysisId)
        }

    @Test
    fun work_that_becomes_cancellable_without_a_new_status_offers_cancel() =
        runTest {
            val repository =
                FakeRepository(
                    readResults =
                        mutableListOf(
                            OperationRepositoryResult.Success(snapshot(OperationStatus.RUNNING, 1)),
                            OperationRepositoryResult.Success(snapshot(OperationStatus.RUNNING, 1).copy(cancellable = true)),
                        ),
                )
            val store = detailStore(repository)

            store.setVisible(true)
            runCurrent()
            assertEquals(false, content(store).cancellable)
            advanceTimeBy(2.seconds)
            runCurrent()

            assertEquals(true, content(store).cancellable)
            store.setVisible(false)
        }

    @Test
    fun cancel_is_sent_once_and_the_status_stays_until_platform_reports_it() =
        runTest {
            val running = snapshot(OperationStatus.RUNNING, 1).copy(cancellable = true)
            val repository =
                FakeRepository(
                    readResults =
                        mutableListOf(
                            OperationRepositoryResult.Success(running),
                            OperationRepositoryResult.Success(running),
                            OperationRepositoryResult.Success(snapshot(OperationStatus.CANCELLED, 3)),
                        ),
                    cancelResults = mutableListOf(OperationRepositoryResult.Success(OperationCancelOutcome.Requested)),
                )
            val store = detailStore(repository)
            store.setVisible(true)
            runCurrent()

            store.cancel()
            store.cancel()
            runCurrent()

            assertEquals(1, repository.cancelCount)
            assertEquals(OperationStatus.RUNNING, content(store).status)
            assertEquals(OperationCancellation.Requested, cancellation(store))
            advanceTimeBy(2.seconds)
            runCurrent()
            assertEquals(OperationCancellation.Requested, cancellation(store))
            advanceTimeBy(2.seconds)
            runCurrent()
            assertEquals(OperationStatus.CANCELLED, content(store).status)
            assertEquals(OperationCancellation.None, cancellation(store))
        }

    @Test
    fun cancel_that_no_service_obeys_or_that_gets_no_answer_is_shown() =
        runTest {
            val running = snapshot(OperationStatus.RUNNING, 1).copy(cancellable = true)
            val repository =
                FakeRepository(
                    readResults = mutableListOf(OperationRepositoryResult.Success(running)),
                    cancelResults =
                        mutableListOf(
                            OperationRepositoryResult.Unavailable(retryable = true),
                            OperationRepositoryResult.Success(OperationCancelOutcome.NotCancellable),
                        ),
                )
            val store = detailStore(repository)
            store.setVisible(true)
            runCurrent()

            store.cancel()
            runCurrent()
            assertEquals(OperationCancellation.Failed, cancellation(store))
            store.cancel()
            runCurrent()
            assertEquals(OperationCancellation.NotPossible, cancellation(store))
            store.setVisible(false)
        }

    @Test
    fun operation_that_is_not_cancellable_sends_no_cancel() =
        runTest {
            val repository =
                FakeRepository(
                    readResults = mutableListOf(OperationRepositoryResult.Success(snapshot(OperationStatus.RUNNING, 1))),
                )
            val store = detailStore(repository)
            store.setVisible(true)
            runCurrent()

            store.cancel()
            runCurrent()

            assertEquals(0, repository.cancelCount)
            store.setVisible(false)
        }

    @Test
    fun a_status_does_not_come_back_after_the_session_ends_meanwhile() =
        runTest {
            val running = snapshot(OperationStatus.RUNNING, 1).copy(cancellable = true)
            val refusal = CompletableDeferred<OperationRepositoryResult<OperationCancelOutcome>>()
            val nextRead = CompletableDeferred<Unit>()
            val delays = mutableListOf(nextRead, CompletableDeferred())
            // The refused request to stop answers while the store reads the next status.
            val warnings =
                object : AbstractList<WarningEnvelope>() {
                    override val size: Int
                        get() {
                            refusal.complete(OperationRepositoryResult.Unauthorized)
                            return 0
                        }

                    override fun get(index: Int) = error("empty")
                }
            val reads = mutableListOf(running, running.copy(warnings = warnings))
            val repository =
                object : OperationStatusRepository {
                    override suspend fun list(cursor: String?) = error("not used")

                    override suspend fun read(operationId: String) = OperationRepositoryResult.Success(reads.removeAt(0))

                    override suspend fun cancel(operationId: String) = refusal.await()
                }
            val store =
                OperationDetailStore(OPERATION_ID, repository, backgroundScope + ImmediateDispatcher, { delays.removeAt(0).await() })
            store.setVisible(true)
            store.cancel()

            nextRead.complete(Unit)

            assertTrue(refusal.isCompleted)
            assertEquals(OperationDetailState.RePairingRequired, store.state.value)
        }

    private fun cancellation(store: OperationDetailStore) = assertIs<OperationDetailState.Content>(store.state.value).cancellation

    private fun kotlinx.coroutines.test.TestScope.detailStore(repository: FakeRepository) =
        OperationDetailStore(
            operationId = OPERATION_ID,
            repository = repository,
            scope = this,
            pollingDelay = OperationPollingDelay { delay(it) },
        )

    private fun content(store: OperationDetailStore) = assertIs<OperationDetailState.Content>(store.state.value).operation

    private class FakeRepository(
        private val listResults: MutableList<OperationRepositoryResult<OperationList>> = mutableListOf(),
        private val readResults: MutableList<OperationRepositoryResult<OperationView>> = mutableListOf(),
        private val cancelResults: MutableList<OperationRepositoryResult<OperationCancelOutcome>> = mutableListOf(),
    ) : OperationStatusRepository {
        var readCount = 0
        var cancelCount = 0

        override suspend fun cancel(operationId: String): OperationRepositoryResult<OperationCancelOutcome> {
            cancelCount += 1
            return cancelResults.removeAt(0)
        }

        override suspend fun list(cursor: String?): OperationRepositoryResult<OperationList> = listResults.removeAt(0)

        override suspend fun read(operationId: String): OperationRepositoryResult<OperationView> {
            readCount += 1
            return readResults.removeAt(0)
        }
    }

    private fun summary(status: OperationStatus) =
        OperationSummary(
            cancellable = false,
            acceptedAt = BASE,
            correlationId = "operation:$OPERATION_ID",
            kind = "capture",
            operationId = OPERATION_ID,
            retryable = false,
            status = status,
            statusChangedAt = BASE,
            progressPercent = 25,
            stage = "extracting",
        )

    private fun snapshot(
        status: OperationStatus,
        minute: Int,
    ) = OperationView(
        cancellable = false,
        acceptedAt = BASE,
        correlationId = "operation:$OPERATION_ID",
        kind = "capture",
        operationId = OPERATION_ID,
        retryable = false,
        status = status,
        statusChangedAt = BASE + minute.seconds,
        progressPercent = if (status == OperationStatus.SUCCEEDED) 100 else 25,
        stage = if (status == OperationStatus.SUCCEEDED) "done" else "extracting",
        terminatedAt = if (status != OperationStatus.RUNNING && status != OperationStatus.QUEUED) BASE + minute.seconds else null,
    )

    private companion object {
        const val OPERATION_ID = "0198f4b0-8f9a-7000-8000-000000000001"
        const val ANALYSIS_ID = "0198f4b0-8f9a-7000-8000-00000000000a"
        val BASE = Instant.parse("2026-08-29T00:00:00Z")
    }
}
