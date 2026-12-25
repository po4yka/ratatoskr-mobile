package com.ratatoskr.mobile.submission

import com.ratatoskr.mobile.queue.CaptureQueue

/** For a test in which every capture is a link. */
internal fun noFiles(queue: CaptureQueue) =
    FileCaptureSubmission(
        queue = queue,
        transport = { error("no file is sent") },
        artifact = { error("no file is read") },
        deleteArtifact = { error("no file is deleted") },
    )
