# Mobile file transfer lifecycle

How a shared file is staged on the device, how a resumable upload works, how long bytes stay, and how all
local data is erased. The user sees it on the review screen and on the Local storage screen.

**Live upload is integration pending.** The pinned Platform contract has no public route for a file receipt.
In production a confirmed file stays on the device, is labelled as pending and is not uploaded, and the app
never guesses an internal endpoint. The upload rules below are shared code that runs only against the test
receiver. A result from that receiver is never shown as a live upload.

## Staging

- One share gives at most one file: PDF, JPEG, PNG or plain text, from 1 byte to 100 MiB.
- The file is copied through a temporary file into protected storage of the app, under an opaque id. The copy
  streams; the whole file is never held in memory.
- The staged file has a cleaned display name, its exact size, its media type and a SHA-256 digest. The type is
  checked against the first bytes.
- The external access ends after the copy. The app never keeps an external URI, a path made from the file
  name, or security-scoped access as its permission to upload.
- An interrupted copy is never referenced by a queue record.
- A file that is too large, of a wrong type, not completely readable, or over the staging capacity is refused
  with a safe message. The share is not queued without it.
- The details for each platform are in `android-share-capture.md` and `ios-share-capture.md`.

## Contracts

- `contracts/blob-transfer/` pins the exact revision of `ratatoskr-contracts` and the digests of six schemas
  and their valid fixtures: upload declaration, session opened, chunk receipt, status, finalize and
  completion.
- The Kotlin wire types are generated from that pin. Two runs give the same bytes as the committed files. A
  changed schema, fixture, digest or generated type fails the drift check, which names the file.
- A missing or malformed value is refused. An unknown extra member is ignored.
- There is no public schema for a transfer failure, so the app uses its own closed list: `Unsupported`,
  `InvalidDeclaration`, `InvalidResponse`, `SessionExpired`, `SessionUnknown`, `ChunkConflict`, `Integrity`,
  `Connectivity`, `LocalPersistence` and `Policy`.

Tests: `tooling/tests/blob_transfer_contract_drift_test.sh`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/transfer/BlobTransferContractTest.kt`.

## Resumable upload

- A chunk is 65,536 to 16,777,216 bytes, and a file has at most 10,000 chunks. Chunks are numbered from zero,
  and only the last one may be shorter.
- The checkpoint stores the capture's local id and idempotency key, the declaration (digest, size, media type
  and chunk size), the resumption token, its expiry and the chunks the receiver has.
- Before anything is sent, the staged file must still have the declared size, type and digest. Otherwise the
  upload stops with `Integrity`, and no changed bytes are sent.
- Each attempt asks the receiver for its status first. The receiver's list of chunks is the truth, even when
  the local checkpoint missed one. Only missing chunks are sent, in order, and each is read from disk on its
  own.
- When the stored session has expired, or the receiver says that it is expired or unknown, the app opens a new
  one for the same declaration and the same capture. The receiver's refusal is answered this way once per
  attempt. A new session never creates a new capture.
- A new session must have the declared chunk size and an expiry in the future.
- The checkpoint is stored after the status and after each chunk. If that fails, the attempt stops with
  `LocalPersistence`.
- When the answer to finalize is lost, the next attempt starts again from the receiver's status with the same
  session and declaration.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/transfer/ResumableUploadCoordinatorTest.kt`.

## Completion

- Finalize is sent only when the receiver has every chunk.
- The receipt must have the outcome `stored` and match the declared digest, media type and length. The outcome
  `digest_mismatch` is `Integrity`; any other mismatch is `InvalidResponse`.
- An uploaded file is not a completed Ratatoskr operation. The receipt is kept, and the capture stays pending
  until Platform accepts it for an operation.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/transfer/ProductionFileTransferAvailabilityTest.kt`.

## Background scheduling

The decision uses the first rule that applies:

| Condition | Decision |
|---|---|
| no public receipt route | integration pending |
| the upload is not eligible yet | `NotEligible` |
| no network | `Offline` |
| storage is low | `LowStorage` |
| battery is low | `LowBattery` |
| iOS Low Power Mode | `LowPowerMode` |
| iOS, file over 32 MiB, no external power | `ExternalPowerRequired` |
| another lease is active | `LeaseHeld` |
| otherwise | run now |

- A deferral does not count as an attempt and does not change the upload's identity.
- A native task carries only an opaque work id and, on Android, the id of the last erasure. It stops on
  cancellation, expiry and revocation, and a lost or repeated task is repaired from the stored state.
- At most one lease works on an upload, so a foreground and a background wake-up never send the chunks twice.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/transfer/TransferSchedulingPolicyTest.kt`,
`androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/transfer/FileUploadWorkerTest.kt`,
`iosApp/RatatoskrTests/IosSubmissionSchedulerTests.swift`.

## Retention

- Staging holds at most 512 MiB and 64 files. When both limits cannot be kept, a new file is refused and every
  existing file stays. Unfinished content is never removed to make room.
- The Local storage screen shows the number of files, and the total, queued, uploading, receipt-pending and
  reclaimable bytes with both limits. No file name or content reaches diagnostics.
- Cleanup runs when the user asks for it on that screen:

| File | Removed |
|---|---|
| accepted or cancelled | when no queue record needs it |
| incomplete copy, or a file without a record | 24 hours after its creation |
| failed for good | 7 days after the failure |
| queued, uploading or waiting for its receipt | never |

- A referenced file, a symbolic link and a file outside the staging folder are never deleted.
- An interrupted cleanup is safe: the next run reads the inventory again and uses only opaque ids.
- Known gaps in the shipped inventory:
  - A record needs its file until it has both a receipt and an operation, so the file of a permanently failed
    capture is never removed by cleanup.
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
  3. The queue database is closed and deleted with its `-wal` and `-shm` files, and with it the checkpoints and
     receipts.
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
