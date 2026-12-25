package com.ratatoskr.mobile.storage

import com.ratatoskr.mobile.capture.CapturePayload
import com.ratatoskr.mobile.queue.CaptureQueue
import com.ratatoskr.mobile.share.AndroidStagedArtifactStore
import java.nio.file.Files

class AndroidArtifactLedger(
    private val queue: CaptureQueue,
    private val artifacts: AndroidStagedArtifactStore,
) : StagedArtifactStore {
    override suspend fun inventory(): List<ArtifactInventoryItem> {
        val records =
            queue
                .snapshot()
                .mapNotNull { record ->
                    (record.request.payload as? CapturePayload.FileReference)?.let { it.stagedFileId to record }
                }.toMap()
        return artifacts.publishedFiles().map { file ->
            val record = records[file.name]
            ArtifactInventoryItem(
                artifactId = file.name,
                sizeBytes = file.length().coerceAtLeast(0L),
                state = record.artifactRetentionState(),
                createdAt = record?.request?.createdAt ?: kotlin.time.Instant.DISTANT_PAST,
                terminalAt = record?.failedAt,
                referenced = record != null && !record.stagedArtifactReclaimable,
                withinOwnedRoot = true,
                symbolicLink = Files.isSymbolicLink(file.toPath()),
            )
        }
    }

    override suspend fun delete(artifactId: String): ArtifactDeleteResult =
        if (artifacts.deleteUnreferenced(artifactId)) ArtifactDeleteResult.Deleted else ArtifactDeleteResult.Refused
}
