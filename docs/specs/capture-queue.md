# Capture queue

The shared, durable store of every capture the user confirmed on this device. Android and iOS share
surfaces write to it, and the submission and status workers read from it. Only this app sees it.

## What a capture holds

- A capture is immutable. It has one payload, the original input, a source, a creation time, an owner,
  a local id and an idempotency key.
- The payload is a URL, a text note, or a reference to a file the app already staged.
- The source is `main_app`, `android_share_target` or `ios_share_extension`.
- The owner is a canonical HTTPS origin plus an account id. Work for one owner is never returned for
  another.
- Invalid input is refused with `InvalidCapture`. No partial record is stored and no record is displaced.

| Input | Limit |
|---|---|
| URL | HTTP or HTTPS, a host, no surrounding space, at most 2,048 characters |
| Text note | not empty, at most 102,400 bytes |
| Staged file id | 1 to 128 letters, digits, `-`, `_` or `.`; starts with a letter or digit; no `..` |
| File display name | not blank, at most 255 characters |
| File media type | `application/pdf` |
| File size | 1 byte to 52,428,800 bytes |

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/capture/CaptureModelsTest.kt`.

## Enqueue

- One transaction assigns and stores the local id, the request fingerprint and the idempotency key. Enqueue succeeds only after that commit. Reopening the store returns the same values.
- Enqueue with a key that is already stored returns the existing record when the fingerprint matches.
  With a different fingerprint it returns `IdempotencyConflict` and changes nothing.
- The queue holds at most 500 unfinished records and 10 MiB of unfinished inline payload. Beyond that,
  enqueue fails with `CapacityExceeded`. Nothing the user queued is deleted to make room.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/queue/CaptureQueueIdempotencyTest.kt`,
`shared/src/androidDeviceTest/kotlin/com/ratatoskr/mobile/queue/AndroidCaptureQueuePersistenceTest.kt`,
`shared/src/iosTest/kotlin/com/ratatoskr/mobile/queue/IosCaptureQueuePersistenceTest.kt`.

## States

| State | Meaning | Ends the record |
|---|---|---|
| `Queued` | waiting for its first attempt | no |
| `InFlight` | claimed under a lease | no |
| `RetryWait` | waiting for the next eligible time | no |
| `AuthRequired` | Platform refused the authorization | no |
| `Accepted` | bound to a Platform operation | no |
| `Tracking` | a non-terminal operation snapshot is stored | no |
| `Completed` | a terminal operation snapshot is stored | yes |
| `PermanentFailure` | not retried automatically | yes |
| `ResolutionConflict` | one key resolved to two operations | yes |
| `Cancelled` | reserved; no code path sets it | yes |

## Order and claims

- Captures do not depend on each other. A record in `RetryWait` or `AuthRequired` holds back only itself, and
  a record in `Accepted` or `Tracking` holds back nothing.
- A record is ready when it is `Queued` or in `RetryWait` and its next eligible time has come. The queue takes
  the ready record with the earliest next eligible time, then the earliest creation time, then the lowest local id.
  The next eligible time of a new record is its creation time, so the oldest capture goes first.
- A claim names the kinds of capture that Platform takes now. A record of another kind is passed over.
- A claim is atomic and carries a token and a lease of 2 minutes. An owner has at most one unexpired claim
  at a time.
- When the lease expires, the same record becomes claimable again with its original idempotency key.
- A failure recorded with another token, or for a record that is not in flight, is refused with
  `StaleClaim`. Recording an acceptance checks the operation id, not the token.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/queue/CaptureQueueOrderingTest.kt`.

## Failures and retries

- `Connectivity`, `ServerUnavailable`, `ServerStorageFull` and `RateLimited` are retried.
- `Authentication` moves the record to `AuthRequired` and does not count as an attempt.
- `Validation`, `Policy`, `Size`, `UnsupportedFile`, `LocalFile` and `InvalidResponse` are permanent.
- The attempt count and the next eligible time are stored in the same transaction as the failure.
- The delay ceiling starts at 30 seconds and doubles up to 6 hours. The delay is a random point between
  half the ceiling and the ceiling.
- A server retry time counts when it is later than the local delay. It is capped at 24 hours from now.
- No number of retried failures ends a record, because they say nothing about the capture. The first such failure 30 days
  or more after the creation time makes it a `PermanentFailure`. The attempt count only sets the delay.
- An accepted capture shows that the server answers. The records of the same owner in `RetryWait` are then ready at
  once, or at the server retry time when that has not come yet. A record that waits because the server has no room keeps
  its time.
- A permanent failure is never claimed again. Only a new user action can create new work.
- A new session of the same origin and account moves its `AuthRequired` records back to `Queued`, with their old
  keys. Records of another owner stay as they are.
  - After a pairing they are ready at once, and a run starts when the server has a capture capability.
  - After a refresh or a recovery they are ready 15 minutes later. Platform refused these records with a session that
    was just renewed, so a server that refuses every session is not asked in a loop.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/submission/SessionGrantsTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/queue/BackoffPolicyTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/queue/CaptureQueueRetryTest.kt`.

## Submission

- Every automatic submission starts with a claim. It ends with a recorded acceptance or a classified
  failure before the next one starts.
- The request for a link is `POST /v1/captures` with the stored URL and the stored key in the `Idempotency-Key`
  header. After an uncertain result the next attempt sends the same body and the same key. The app never
  creates a replacement capture.
- A `401` causes one session refresh and one more request.

| Answer | Queue result |
|---|---|
| `202` with status `accepted` and a lowercase UUID | `Accepted` |
| `400` | `Validation` |
| `401` after the refresh | `Authentication` |
| `403` | `Policy` |
| `429` | `RateLimited`; `Retry-After` counts in seconds, up to 86,400 |
| `409` with `retryable: false`: the key came with another body | `Validation` |
| any other `409`, `504` or another `5xx` | `ServerUnavailable` |
| no answer | `Connectivity` |
| anything else | `InvalidResponse` |

- A file goes through the upload in `mobile-file-transfer-lifecycle.md`, which has its own table of answers.
- A drain runs only for a paired session, and only for the kinds that have a current capability. When there is work and
  the capabilities are not ready, the run reads them once and goes on with what it got. A run without work reads nothing.
- A drain makes at most 8
  submissions and 8 operation refreshes, and stops submitting after the first retryable failure or a refused
  authorization. The captures behind it go in the next run, which starts 15 seconds later at the earliest.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/submission/CaptureSubmissionCoordinatorTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/submission/CaptureRunTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/submission/PlatformCaptureApiTest.kt`.

## Operation binding

- Acceptance binds the record to the operation id that Platform returned for its key. The same id again
  changes nothing and never moves the state back.
- A different id for the same key sets `ResolutionConflict`. Both ids are kept, and no automatic claim
  returns the record.
- Accepted and tracking records are listed for status refresh separately from records that wait for
  submission. A refresh never resubmits a capture, and it continues after a restart from the stored
  operation id.
- Snapshots are ordered by Platform's status-change time:
  - A duplicate or older snapshot changes nothing.
  - The same time with a different status is refused with `ProjectionConflict`, and the stored one stays.
  - A terminal status is never replaced. Succeeded, partially succeeded, failed and cancelled are
    terminal. A snapshot carries `terminatedAt` exactly when it is terminal, and its change time is not
    before its acceptance time; otherwise it is refused with `ProjectionConflict`.
  - A snapshot for another operation is refused with `OperationMismatch`.
  - Unknown or invalid status data is refused, never guessed.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/queue/CaptureQueueResolutionTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/operation/OperationProjectionTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/queue/CaptureQueueWorkQueryTest.kt`.

## Schedulers

- Foreground work and native background work on both platforms use the same queue. They respect the stored
  eligible time.
- Task metadata carries no capture content and no credential.
- The next wake is the earliest eligible time or lease expiry of the owner's records, but not before an open
  claim ends. An unfinished operation asks for a wake 15 minutes later. iOS takes the earlier of the two. Android uses the
  operation wake only when no submission waits.
- A run starts when Platform begins to take captures: after a pairing, when it takes another kind, and when it
  answers again. A renewed session or capabilities that are read again start none.
- iOS starts a run as soon as the person confirms a capture while the app is in front. The background request stays, in
  case that run does not finish.
- On Android a new request does not stop the run that is active. It waits for the end of the run, and the earliest
  time that was asked for counts.
- A run that finds the session being read or renewed asks for another one 15 minutes later, on either platform.
- When the capabilities could not be read, or Platform takes no capture, a run on either platform asks for another one 15
  minutes later, if there is work for it.
- A lost or duplicated native schedule is harmless: the next app activation reads the queue again.

## iOS handoff identity

- A handoff from the iOS Share Extension gives the queue the key `ios-share-<handoff id>` and its own
  capture time. A repeated import, a repeated confirmation or a restart finds the same record.
- Different content under the same handoff id is refused as `IdempotencyConflict`.

## Staged files

- A file record binds at most one upload checkpoint to its existing identity. An interruption, a new upload
  session or a restart never creates a replacement capture.
- Only the holder of the claim can store a checkpoint, and storing it renews the lease. The checkpoint must match
  the record's local id, key, size and media type. Otherwise the result is `TransferIdentityMismatch`.
- The local bytes become reclaimable when the record has an operation id or has failed for good.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/queue/StagedFileQueueTest.kt`.

## Storage and erasure

- The store is one Room database, schema version 1, with the tables `capture_queue`, `staged_artifacts`
  and `upload_transfers`.
- On iOS the database file and its `-wal` and `-shm` files are readable only after the first unlock. On
  Android the app is excluded from backup.
- Local erasure closes the database and deletes it with both side files. A late callback cannot create a
  record again. An interrupted erasure finishes before the queue opens, so the new queue is empty. See
  `mobile-file-transfer-lifecycle.md`.
