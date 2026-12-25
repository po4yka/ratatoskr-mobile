# ADR-0006: Resumable file transfer and replay-safe local erasure

- Status: Accepted
- Date: 2026-08-30

## Context

Ratatoskr must retain an explicitly shared file across process death, upload it without loading the
whole file, obey mobile background limits, and remove every account-scoped local copy after proven
device revocation or confirmed clear-data. The pinned Platform OpenAPI publishes
the file capture routes. Their bodies are the canonical `ratatoskr-contracts` transfer schemas, which
describe the digest-first receiver protocol.

## Decision

Shared KMP owns generated transfer DTOs, declaration/chunk arithmetic, resumable state, queue
transactions, the upload itself, retention decisions, erasure coordination, usage UDF, and shared
Compose presentation. A stored chunk is not Platform acceptance: staged bytes remain referenced
until the capture operation is durably bound.

Native code owns external file authority, protected staging, streamed hashing/copying, filesystem
inventory/deletion, schedulers, notifications, Keystore/Keychain, App Group coordination, and
startup erase barriers. Android copies one grant-bounded `content://` item to `noBackupFilesDir`.
The iOS extension only parses, publishes to its protected App Group, and completes; the main app
imports into private Application Support before queue commit.

Only a PDF is taken. Limits are 52,428,800 bytes per file, as in the Platform contract, and 512 MiB/64 artifacts. Temporary/orphan files become eligible after
24 hours and terminal failures after seven days. Referenced, queued, uploading, or uncertain
bytes are never capacity eviction candidates; admission fails instead.

A file is sent by the same background work as a link, WorkManager on Android and the refresh task on
iOS, and in the foreground. A separate job with battery, storage or power constraints would only delay
a file of at most 50 MiB, and the stored checkpoint already lets a run that the system stops continue.
Durable Room state remains authoritative.

Proven revocation and confirmed clear-data atomically write an erase marker/generation, cancel work
and notifications, clear secure credentials, close and remove Room/WAL/SHM, remove only registered
app-owned staging/App Group/cache/preference roots, inventory residue, and delete the marker last.
Startup resumes a marker before opening queue or identity stores. Local sign-out stays
credential-only. A completed wipe leaves the current process fail-closed with its queue handle
closed and a restart-required message; only a fresh process may open empty stores and pair again.

A file is offered and sent only while the capability document has `content.submit_file`. Tests with a
synthetic server prove the protocol, not a live service.

## Consequences

- Shared behavior and UI stay aligned while OS authority and lifecycle failures remain explicit.
- Interrupted copy, upload, cleanup, and erasure converge from durable truth.
- Rollback cannot restore intentionally erased local data.
- Emulator/simulator evidence does not establish physical-device background delivery,
  data-protection-at-rest, live Platform integration, signing, or store publication.
