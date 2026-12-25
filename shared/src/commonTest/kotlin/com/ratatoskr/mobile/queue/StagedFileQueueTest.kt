package com.ratatoskr.mobile.queue

import com.ratatoskr.mobile.capture.CapturePayload
import com.ratatoskr.mobile.storage.ArtifactInventoryItem
import com.ratatoskr.mobile.storage.ArtifactRetentionPolicy
import com.ratatoskr.mobile.storage.artifactRetentionState
import com.ratatoskr.mobile.transfer.UploadCheckpoint
import com.ratatoskr.mobile.transfer.generated.TransferContentDigest
import com.ratatoskr.mobile.transfer.generated.UploadSessionRequest
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes

class StagedFileQueueTest {
    @Test
    fun transfer_checkpoint_preserves_capture_identity() =
        runTest {
            val queue = testQueue()
            val stored = queue.enqueue(fileRequest(), "capture-idempotency").success()
            val claim = checkNotNull(queue.claimReady(OWNER_A, 1.minutes))

            val updated =
                queue.recordUploadCheckpoint(stored.localId, claim.token, checkpoint(stored), 2.minutes).success()

            assertEquals(stored.localId, updated.uploadCheckpoint?.captureLocalId)
            assertEquals(stored.idempotencyKey, updated.uploadCheckpoint?.captureIdempotencyKey)
            assertEquals("artifact-1", (updated.request.payload as CapturePayload.FileReference).stagedFileId)
            assertEquals(stored.sourceSequence, updated.sourceSequence)
            assertEquals(NOW + 2.minutes, updated.leaseExpiresAt)
        }

    @Test
    fun a_run_that_lost_its_claim_cannot_write_a_checkpoint() =
        runTest {
            val clock = MutableQueueClock()
            val queue = testQueue(clock = clock)
            val stored = queue.enqueue(fileRequest()).success()
            val first = checkNotNull(queue.claimReady(OWNER_A, 1.minutes))
            clock.current += 2.minutes
            checkNotNull(queue.claimReady(OWNER_A, 1.minutes))

            assertEquals(
                QueueRejection.StaleClaim,
                queue.recordUploadCheckpoint(stored.localId, first.token, checkpoint(stored), 1.minutes).failure(),
            )
        }

    @Test
    fun a_file_that_failed_for_good_is_kept_for_seven_days() =
        runTest {
            val queue = testQueue()
            val stored = queue.enqueue(fileRequest()).success()
            val claim = checkNotNull(queue.claimReady(OWNER_A, 1.minutes))

            val failed = queue.recordFailure(stored.localId, claim.token, QueueFailure.Size).success()

            fun deletedAt(now: kotlin.time.Instant) =
                ArtifactRetentionPolicy()
                    .cleanup(
                        listOf(
                            ArtifactInventoryItem(
                                artifactId = "artifact-1",
                                sizeBytes = 3,
                                state = failed.artifactRetentionState(),
                                createdAt = NOW,
                                terminalAt = failed.failedAt,
                                referenced = !failed.stagedArtifactReclaimable,
                            ),
                        ),
                        now,
                    ).deleteArtifactIds
            assertEquals(emptySet(), deletedAt(NOW + 6.days))
            assertEquals(setOf("artifact-1"), deletedAt(NOW + 7.days))
        }

    @Test
    fun an_accepted_operation_releases_the_staged_file() =
        runTest {
            val queue = testQueue()
            val stored = queue.enqueue(fileRequest(), "capture-idempotency").success()
            assertFalse(stored.stagedArtifactReclaimable)

            val accepted = queue.recordAccepted(stored.localId, OPERATION_ID).success()

            assertTrue(accepted.stagedArtifactReclaimable)
        }

    private fun fileRequest() =
        captureRequest(
            payload =
                CapturePayload.FileReference(
                    stagedFileId = "artifact-1",
                    displayName = "synthetic.pdf",
                    mediaType = "application/pdf",
                    byteSize = 3,
                ),
        )

    private fun checkpoint(record: QueueRecord) =
        UploadCheckpoint(
            captureLocalId = record.localId,
            captureIdempotencyKey = record.idempotencyKey,
            declaration =
                UploadSessionRequest(
                    declaredSizeBytes = 3,
                    chunkSizeBytes = 65_536,
                    digest = DIGEST,
                    mediaType = "application/pdf",
                ),
            resumptionToken = "resume-token",
            receivedChunks = setOf(0),
        )

    private companion object {
        val DIGEST = TransferContentDigest("sha256", "a".repeat(64))
        const val OPERATION_ID = "018f0000-0000-7000-8000-000000000001"
    }
}
