package com.ratatoskr.mobile.submission

import com.ratatoskr.mobile.capture.CapturePayload
import com.ratatoskr.mobile.identity.Authorization
import com.ratatoskr.mobile.queue.CaptureKind
import com.ratatoskr.mobile.queue.MutableQueueClock
import com.ratatoskr.mobile.queue.OWNER_A
import com.ratatoskr.mobile.queue.QueueFailure
import com.ratatoskr.mobile.queue.QueueState
import com.ratatoskr.mobile.queue.captureRequest
import com.ratatoskr.mobile.queue.success
import com.ratatoskr.mobile.queue.testQueue
import com.ratatoskr.mobile.transfer.FILE_OPERATION_ID
import com.ratatoskr.mobile.transfer.FILE_SIZE
import com.ratatoskr.mobile.transfer.FakeFileServer
import com.ratatoskr.mobile.transfer.MemoryArtifactSource
import com.ratatoskr.mobile.transfer.TransferFailure
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class FileCaptureSubmissionTest {
    private val clock = MutableQueueClock()
    private val queue = testQueue(clock = clock)
    private val server = FakeFileServer()
    private val deleted = mutableListOf<String>()
    private val links = mutableListOf<String>()
    private val coordinator =
        CaptureSubmissionCoordinator(
            queue = queue,
            api =
                object : PlatformCaptureApi {
                    override suspend fun submit(
                        authorization: Authorization,
                        url: String,
                        idempotencyKey: String,
                    ): PlatformCaptureResult {
                        links += url
                        return PlatformCaptureResult.Accepted("0198f4b0-8f9a-7000-8000-000000000002")
                    }
                },
            authorizedRequests =
                object : AuthorizedRequestExecutor {
                    override suspend fun <T> execute(request: suspend (Authorization) -> AuthorizedResult<T>): AuthorizedResult<T> =
                        request(Authorization(OWNER_A.origin, "access-token"))
                },
            files =
                FileCaptureSubmission(
                    queue = queue,
                    transport = { server },
                    artifact = { MemoryArtifactSource() },
                    deleteArtifact = { deleted += it },
                ),
        )

    @Test
    fun a_pdf_becomes_an_operation_and_its_private_copy_goes() =
        runTest {
            val stored = enqueuePdf()

            assertEquals(SubmissionDrainResult.Accepted, coordinator.drainOne(OWNER_A, ALL))

            val accepted = assertNotNull(queue.inspect(stored))
            assertEquals(QueueState.Accepted, accepted.state)
            assertEquals(FILE_OPERATION_ID, accepted.operationId)
            assertEquals(KEY, server.opened.single().second)
            assertEquals(listOf("artifact-1"), deleted)
        }

    @Test
    fun a_lost_connection_keeps_the_copy_and_the_next_run_continues() =
        runTest {
            val stored = enqueuePdf()
            server.failChunk = 1 to TransferFailure.Connectivity
            assertEquals(SubmissionDrainResult.RetryScheduled, coordinator.drainOne(OWNER_A, ALL))
            assertTrue(deleted.isEmpty())
            assertEquals(setOf(0), queue.inspect(stored)?.uploadCheckpoint?.receivedChunks)
            server.failChunk = null
            clock.current += 1.minutes

            assertEquals(SubmissionDrainResult.Accepted, coordinator.drainOne(OWNER_A, ALL))

            assertEquals(listOf(0, 1, 2), server.sentChunks)
            assertEquals(1, server.opened.size)
        }

    @Test
    fun an_upload_longer_than_the_lease_keeps_its_claim() =
        runTest {
            enqueuePdf()
            server.beforeChunk = {
                clock.current += 90.seconds
                assertNull(queue.claimReady(OWNER_A, 1.minutes))
            }

            assertEquals(SubmissionDrainResult.Accepted, coordinator.drainOne(OWNER_A, ALL))
        }

    @Test
    fun a_stopped_run_leaves_the_capture_for_the_next_one() =
        runTest {
            val stored = enqueuePdf()
            val reached = CompletableDeferred<Unit>()
            server.beforeChunk = {
                if (it == 1) {
                    reached.complete(Unit)
                    awaitCancellation()
                }
            }
            val run = launch { coordinator.drainOne(OWNER_A, ALL) }
            reached.await()
            run.cancelAndJoin()
            assertEquals(0, server.finalizeCalls)
            server.beforeChunk = {}
            clock.current += 3.minutes

            assertEquals(SubmissionDrainResult.Accepted, coordinator.drainOne(OWNER_A, ALL))
            assertEquals(FILE_OPERATION_ID, queue.inspect(stored)?.operationId)
            assertEquals(listOf(0, 1, 2), server.sentChunks)
        }

    @Test
    fun a_file_waits_without_the_capability_and_does_not_hold_back_a_link() =
        runTest {
            val pdf = enqueuePdf()
            queue.enqueue(captureRequest()).success()
            val linksOnly = setOf(CaptureKind.Link)

            assertEquals(SubmissionDrainResult.Accepted, coordinator.drainOne(OWNER_A, linksOnly))
            assertEquals(SubmissionDrainResult.NoWork, coordinator.drainOne(OWNER_A, linksOnly))

            assertEquals(1, links.size)
            assertEquals(QueueState.Queued, queue.inspect(pdf)?.state)
            assertNull(queue.nextWakeAt(OWNER_A, linksOnly))
            assertNotNull(queue.nextWakeAt(OWNER_A, ALL))
            assertTrue(server.opened.isEmpty())
        }

    @Test
    fun refusals_of_the_server_stay_apart() =
        runTest {
            mapOf(
                TransferFailure.StorageFull to (QueueState.RetryWait to QueueFailure.ServerStorageFull),
                TransferFailure.ServerUnavailable to (QueueState.RetryWait to QueueFailure.ServerUnavailable),
                TransferFailure.UnsupportedFile to (QueueState.PermanentFailure to QueueFailure.UnsupportedFile),
                TransferFailure.TooLarge to (QueueState.PermanentFailure to QueueFailure.Size),
                TransferFailure.Policy to (QueueState.PermanentFailure to QueueFailure.Policy),
                TransferFailure.Conflict to (QueueState.PermanentFailure to QueueFailure.Validation),
                TransferFailure.Unauthorized to (QueueState.AuthRequired to QueueFailure.Authentication),
            ).forEach { (refusal, expected) ->
                FileCaptureSubmissionTest().run {
                    val stored = enqueuePdf()
                    server.failOpen = refusal

                    coordinator.drainOne(OWNER_A, ALL)

                    val record = assertNotNull(queue.inspect(stored))
                    assertEquals(expected, record.state to record.failure, refusal.name)
                    assertTrue(deleted.isEmpty())
                }
            }
        }

    @Test
    fun a_file_that_arrived_damaged_is_not_retried_and_not_a_success() =
        runTest {
            val stored = enqueuePdf()
            server.failFinalize = TransferFailure.DigestMismatch

            assertEquals(SubmissionDrainResult.PermanentFailure, coordinator.drainOne(OWNER_A, ALL))
            assertEquals(QueueFailure.LocalFile, queue.inspect(stored)?.failure)
            assertNull(queue.inspect(stored)?.operationId)
        }

    private suspend fun enqueuePdf(): String =
        queue
            .enqueue(
                captureRequest(payload = CapturePayload.FileReference("artifact-1", "paper.pdf", "application/pdf", FILE_SIZE)),
                KEY,
            ).success()
            .localId

    private companion object {
        const val KEY = "persisted-key"
        val ALL = CaptureKind.entries.toSet()
    }
}
