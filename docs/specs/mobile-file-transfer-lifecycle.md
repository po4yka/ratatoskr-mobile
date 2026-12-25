# Mobile file transfer lifecycle

How a shared PDF is staged on the device, how it reaches Platform, how long bytes stay, and how all local data
is erased. The user sees it on the review screen, in the list of operations and on the Local storage screen.

## What is a capture file

- One share gives at most one file. Only `application/pdf` is taken, from 1 byte to 52,428,800 bytes, with
  `%PDF-` completely inside the first 1024 bytes. The phone checks all three before the first request.
- An image and a text file are refused on the share surface, each with its own sentence. So are an empty file, a
  file that is too large, and a file whose content is not a PDF.

## Staging

- The file is copied through a temporary file into protected storage of the app, under an opaque id. The copy
  streams; the whole file is never held in memory.
- The external access ends after the copy. The app never keeps an external URI, a path made from the file
  name, or security-scoped access as its permission to upload.
- An interrupted copy is never referenced by a queue record.
- The details for each platform are in `android-share-capture.md` and `ios-share-capture.md`.

## Contracts

- The routes and their answers are in the pinned Platform contract, `contracts/platform-openapi.json`.
- The Kotlin wire types come from `contracts/blob-transfer/`, which pins six schemas of `ratatoskr-contracts`
  with their fixtures. The Platform contract describes the same bodies. Two runs give the same bytes as the
  committed files, and a changed schema, fixture, digest or generated type fails the drift check.
- A missing or malformed value is refused. An unknown extra member is ignored.

Tests: `tooling/tests/blob_transfer_contract_drift_test.sh`.

## When a file is sent

- A file is sent only while the current capability document has `content.submit_file`. A link needs
  `content.submit`. Neither one stands for the other.
- A file that waits for its capability does not hold back a link.
- The normal submission run sends files, on both platforms. There is no separate job for them.

## Upload

| Step | Request below `/v1/captures/files` |
|---|---|
| declare the size, type and SHA-256 | `POST`, with the capture's `Idempotency-Key` |
| ask what the server has | `GET /{token}/status` |
| send one chunk | `PUT /{token}/chunks/{index}` |
| finish | `POST /{token}/finalize` |

- A chunk is 1 MiB, and the last one may be shorter. Each chunk is read from disk on its own.
- The checkpoint holds the capture's local id and key, the declaration, the resumption token and the chunks that
  the server has. It is stored after the declaration, the status and each chunk. Each of these also renews the
  lease of the claim, so a long upload keeps it.
- Every later attempt asks for the status first. The server's list is the truth, and only missing chunks are sent.
- When the server does not know the stored session, the app declares the same file again with the same key. The
  phone does not judge the expiry by its own clock.
- Before anything is sent the copy must still have the declared size and digest.
- `202` with an operation id accepts the capture, and only this does. A repeated finalize gives the same
  operation, so a lost answer costs no second upload.
- There is no operation before finalize. An upload that stops sends no finalize, and the server drops its chunks
  after 24 hours.
- Nothing is sent when the session belongs to another server than the capture.

| Answer | Queue result |
|---|---|
| `202` with status `accepted` and an operation id | `Accepted` |
| `200` with `digest_mismatch`, or a copy that is missing or changed | `LocalFile`, permanent |
| `503` with `platform.capture.storage_full` | `ServerStorageFull`, retried |
| `415` | `UnsupportedFile`, permanent |
| `413` | `Size`, permanent |
| `400` for the declaration, `409` | `Validation`, permanent |
| `400` for finalize, `404` on the way | `ServerUnavailable`, retried from the status |
| `401` after one refresh | `Authentication` |
| `403` | `Policy`, permanent |
| `429` | `RateLimited`, retried; `Retry-After` counts |
| another `5xx` | `ServerUnavailable`, retried |
| no answer | `Connectivity`, retried |

- Retries follow `capture-queue.md`. No answer, and no log, holds the file name.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/transfer/FileCaptureUploadTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/transfer/KtorFileCaptureTransportTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/submission/FileCaptureSubmissionTest.kt`,
`shared/src/androidHostTest/kotlin/com/ratatoskr/mobile/transfer/FileStagedArtifactSourceTest.kt`.

## Retention

- Staging holds at most 512 MiB and 64 files. When both limits cannot be kept, a new file is refused and every
  existing file stays. Unfinished content is never removed to make room.
- The Local storage screen shows the number of files, and the total, queued, uploading and
  reclaimable bytes with both limits. No file name or content reaches diagnostics.
- A cleanup that ends late changes the numbers only. The question to erase the local data, and the outcome of the
  erasure, stay on the screen.
- The copy of an accepted file is deleted at once. Cleanup runs when the user asks for it on that screen:

| File | Removed |
|---|---|
| accepted or cancelled | when no queue record needs it |
| incomplete copy, or a file without a record | 24 hours after its creation |
| failed for good | 7 days after the failure |
| queued or uploading | never |

- A referenced file, a symbolic link and a file outside the staging folder are never deleted.
- An interrupted cleanup is safe: the next run reads the inventory again and uses only opaque ids.
- Known gaps in the shipped inventory:
  - A file without a record has no known creation time, so the first cleanup removes it without the 24-hour
    wait.
  - Leftover temporary copies are not listed and so are not removed. Android still counts their bytes toward
    the limit.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/storage/ArtifactRetentionPolicyTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/storage/ArtifactCleanupCoordinatorTest.kt`.

## Erasing all local data

- Two things start it: a proven revocation of the device, which needs no confirmation, and the user's
  confirmed choice to clear local data.
- The confirmation names the number and size of the staged files, and says that queued captures, credentials,
  caches and preferences are erased from this device. Cancel changes nothing.
- The steps are the same for both:
  1. A marker file with a new id and the reason is stored first.
  2. Native work and notifications are cancelled, and the credentials are deleted.
  3. The queue database is closed and deleted with its `-wal` and `-shm` files, and with it the
     checkpoints.
  4. The staging folders, caches, preferences and, on iOS, all App Group folders are deleted.
  5. An inventory looks for leftovers. Only when it is empty is the marker removed and the erasure reported as
     complete. Otherwise it is reported as failed and the marker stays.
- At every start the app looks for the marker before it opens any store. It repeats the same steps, and it does
  not start its queue, pairing, upload or library work until they succeed.
- After an erasure the app is unpaired and empty. It has to be restarted before a new pairing.
- Erasing local data never asks Platform to delete anything.
- The iOS inventory does not check for scheduled tasks or notifications; it only cancels them.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/storage/LocalDataErasureCoordinatorTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/storage/LocalStorageStoreTest.kt`,
`androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/storage/AndroidLocalDataErasureInstrumentedTest.kt`,
`androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/storage/LocalStorageUiTest.kt`.
