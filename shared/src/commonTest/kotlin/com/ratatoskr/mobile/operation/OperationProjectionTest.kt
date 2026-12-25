package com.ratatoskr.mobile.operation

import com.ratatoskr.mobile.api.generated.model.OperationStatus
import com.ratatoskr.mobile.api.generated.model.OperationView
import com.ratatoskr.mobile.queue.OperationNotice
import com.ratatoskr.mobile.queue.OperationProjector
import com.ratatoskr.mobile.queue.QueueRejection
import com.ratatoskr.mobile.queue.QueueResult
import com.ratatoskr.mobile.queue.noticeAfter
import com.ratatoskr.mobile.queue.progressText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class OperationProjectionTest {
    private val acceptedAt = Instant.parse("2026-08-28T12:00:00Z")

    @Test
    fun newer_snapshots_advance_to_terminal() {
        var projection = success(OperationProjector.apply(null, OPERATION_ID, snapshot(OperationStatus.ACCEPTED, 0)))
        projection = success(OperationProjector.apply(projection, OPERATION_ID, snapshot(OperationStatus.QUEUED, 1)))
        projection = success(OperationProjector.apply(projection, OPERATION_ID, snapshot(OperationStatus.RUNNING, 2)))
        projection = success(OperationProjector.apply(projection, OPERATION_ID, snapshot(OperationStatus.SUCCEEDED, 3)))

        assertEquals(OperationStatus.SUCCEEDED, projection.status)
        assertEquals(acceptedAt + 3.seconds, projection.statusChangedAt)
        assertEquals(acceptedAt + 3.seconds, projection.terminatedAt)
    }

    @Test
    fun duplicate_and_older_snapshots_do_not_regress_terminal() {
        val terminal = success(OperationProjector.apply(null, OPERATION_ID, snapshot(OperationStatus.SUCCEEDED, 3)))

        val duplicate = success(OperationProjector.apply(terminal, OPERATION_ID, snapshot(OperationStatus.SUCCEEDED, 3)))
        val older = success(OperationProjector.apply(terminal, OPERATION_ID, snapshot(OperationStatus.RUNNING, 2)))
        val laterNonTerminal = success(OperationProjector.apply(terminal, OPERATION_ID, snapshot(OperationStatus.RUNNING, 4)))

        assertEquals(terminal, duplicate)
        assertEquals(terminal, older)
        assertEquals(terminal, laterNonTerminal)
    }

    @Test
    fun equal_time_conflict_is_refused() {
        val current = success(OperationProjector.apply(null, OPERATION_ID, snapshot(OperationStatus.QUEUED, 1)))

        val result = OperationProjector.apply(current, OPERATION_ID, snapshot(OperationStatus.RUNNING, 1))

        assertEquals(QueueResult.Failure(QueueRejection.ProjectionConflict), result)
    }

    @Test
    fun a_new_stage_without_a_new_status_is_kept() {
        val started = success(OperationProjector.apply(null, OPERATION_ID, snapshot(OperationStatus.RUNNING, 1)))

        val next =
            success(OperationProjector.apply(started, OPERATION_ID, running(stage = "analysis", percent = 80)))

        assertEquals("analysis", next.stage)
        assertEquals(80, next.progressPercent)
        assertEquals(started.statusChangedAt, next.statusChangedAt)
    }

    @Test
    fun no_stage_changes_after_a_terminal_status() {
        val finished = snapshot(OperationStatus.SUCCEEDED, 3)
        val terminal = success(OperationProjector.apply(null, OPERATION_ID, finished))

        val same = success(OperationProjector.apply(terminal, OPERATION_ID, finished.copy(stage = "analysis", progressPercent = 80)))

        assertEquals(terminal, same)
    }

    @Test
    fun a_notification_follows_the_newest_stage_until_the_end() {
        val started = success(OperationProjector.apply(null, OPERATION_ID, snapshot(OperationStatus.RUNNING, 1)))
        val next = success(OperationProjector.apply(started, OPERATION_ID, running(stage = "capture_queued", percent = 80)))
        val terminal = success(OperationProjector.apply(next, OPERATION_ID, snapshot(OperationStatus.SUCCEEDED, 3)))

        assertEquals(OperationNotice.Progress, started.noticeAfter(null))
        assertEquals(OperationNotice.None, started.noticeAfter(started))
        assertEquals(OperationNotice.Progress, next.noticeAfter(started))
        assertEquals(OperationNotice.Terminal, terminal.noticeAfter(next))
        assertEquals(OperationNotice.Terminal, terminal.noticeAfter(null))
        assertEquals(OperationNotice.None, terminal.noticeAfter(terminal))
        assertEquals("50%", started.progressText())
        assertEquals("capture queued · 80%", next.progressText())
    }

    @Test
    fun an_operation_without_a_stage_has_nothing_to_add_to_its_acceptance() {
        val queued = success(OperationProjector.apply(null, OPERATION_ID, snapshot(OperationStatus.QUEUED, 1)))

        assertEquals(OperationNotice.None, queued.noticeAfter(null))
        assertEquals(null, queued.progressText())
    }

    @Test
    fun a_notification_shows_no_stage_that_is_not_a_name_of_the_contract() {
        val hostile =
            success(OperationProjector.apply(null, OPERATION_ID, running(stage = "https://private.example.test", percent = 0)))

        assertEquals("0%", hostile.progressText())
    }

    private fun running(
        stage: String,
        percent: Int,
    ) = snapshot(OperationStatus.RUNNING, 1).copy(stage = stage, progressPercent = percent)

    private fun snapshot(
        status: OperationStatus,
        offsetSeconds: Int,
    ) = OperationView(
        cancellable = false,
        acceptedAt = acceptedAt,
        correlationId = "operation:$OPERATION_ID",
        kind = "capture",
        operationId = OPERATION_ID,
        retryable = false,
        status = status,
        statusChangedAt = acceptedAt + offsetSeconds.seconds,
        progressPercent = if (status == OperationStatus.RUNNING) 50 else null,
        terminatedAt = if (status.isTerminal()) acceptedAt + offsetSeconds.seconds else null,
    )

    private fun OperationStatus.isTerminal() =
        this == OperationStatus.SUCCEEDED ||
            this == OperationStatus.PARTIALLY_SUCCEEDED ||
            this == OperationStatus.FAILED ||
            this == OperationStatus.CANCELLED

    private fun success(result: QueueResult<com.ratatoskr.mobile.queue.OperationProjection>) =
        assertIs<QueueResult.Success<com.ratatoskr.mobile.queue.OperationProjection>>(result).value

    private companion object {
        const val OPERATION_ID = "018f0000-0000-7000-8000-000000000001"
    }
}
