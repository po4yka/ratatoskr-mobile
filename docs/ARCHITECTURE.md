# Ratatoskr Mobile Architecture

> Status: evolving architecture. Plan items 1-9 are implemented at repository level. Live file
> delivery, completion notifications and the full reader and curation contracts are still target
> architecture.

## 1. Purpose

`ratatoskr-mobile` provides native Android and iOS capture and library experiences for Ratatoskr.

It is responsible for:

- Android Share Target and iOS Share Extension intake;
- explicit article, social-post, file, text, and GitHub repository capture;
- durable offline capture queue;
- local notes, collection/tag intent, and provider-specific options;
- registered-device authentication;
- operation progress and result presentation;
- library, search, and detail views through Platform APIs;
- notifications, deep links, and background retry;
- platform-native accessibility, lifecycle, and secure storage.

It does not store provider credentials, scrape pages, execute Git backup, run LLM inference, or own authoritative archive state.

## 2. Architectural position

```mermaid
flowchart LR
    Apps[Other mobile apps]
    Share[Share Target / Share Extension]
    Mobile[Ratatoskr Mobile]
    Local[(Local queue and cache)]
    Secure[Keystore / Keychain]
    Platform[ratatoskr-platform]
    Domains[Extractor / GitHub / Social / Archive services]

    Apps --> Share
    Share --> Local
    Share --> Mobile
    Mobile --> Local
    Mobile --> Secure
    Mobile --> Platform
    Platform --> Domains
```

Mobile communicates only with Platform public APIs. Domain services are never addressed directly by the client.

## 3. Repository structure

```text
ratatoskr-mobile/
├── shared/
│   ├── domain/
│   ├── capture/
│   ├── queue/
│   ├── api/
│   ├── auth/
│   ├── persistence/
│   ├── capabilities/
│   └── test-support/
├── androidApp/
│   ├── app/
│   ├── share-target/
│   ├── notifications/
│   ├── background/
│   └── platform/
├── iosApp/
│   ├── App/
│   ├── ShareExtension/
│   ├── Notifications/
│   ├── Background/
│   └── Platform/
├── tests/
├── docs/
└── build configuration
```

This is the target decomposition. Today `shared/` is one Gradle module with packages for these areas,
and `androidApp/` and `iosApp/` are one app each; `README.md` shows the current tree. Shared business rules remain separate from native UI and operating-system integration.

## 4. Native and KMP boundaries

### 4.1. Shared KMP responsibilities

ADR-0001 selects shared Compose Multiplatform product presentation inside thin native application
shells. Shared modules include:

- Compose presentation, Navigation 3 routes/state, AndroidX ViewModel UDF state, and one-shot effects;
- capture draft and queue domain models;
- source/platform classification;
- payload validation and limits;
- idempotency and retry policy;
- Platform API contracts/client core;
- operation-state mapping;
- capability handling;
- local database schema and repositories where practical;
- deterministic date/time and freshness rules;
- test fixtures.

### 4.2. Native responsibilities

Remain native:

- Android/iOS application lifecycle and the thin Activity/SwiftUI/UIKit host shells;
- Android `ACTION_SEND`/`ACTION_SEND_MULTIPLE` handling;
- iOS Share Extension lifecycle;
- Keychain and Android Keystore integration;
- background task schedulers;
- notifications;
- file-provider/content-resolver access;
- platform navigation and deep links;
- accessibility and adaptive layouts;
- OS-specific media/file staging.

Shared Compose content does not move share extensions, file authority, secure storage, background
scheduling, notifications, or platform accessibility integration into KMP. Shared code must not hide
platform lifecycle or security differences behind an overly broad abstraction.

## 5. Application layers

```text
Presentation
  shared Compose screens/navigation/UDF, native notification and lifecycle adapters

Application
  capture orchestration, queue commands, operation tracking

Domain
  capture types, state machines, validation, retry policy

Data
  Platform API, local database, staged files, secure credentials

Platform adapters
  share intents/extensions, background tasks, Keychain/Keystore, connectivity
```

UI observes durable state. Long-running capture work is never held only in a ViewModel or extension process.

## 6. Capture types

### 6.1. Article or page URL

```text
URL
optional title from share source
optional selected text
optional note
local collection/tag intents
capture timestamp
```

Platform routes the URL to Extractor or the appropriate provider service.

### 6.2. Social publication

For X, Instagram, or Threads:

- preserve canonical/original URL;
- set acquisition source to Android Share Target or iOS Share Extension;
- capture explicit timestamp and optional note;
- do not claim native Saved authority;
- do not read provider app credentials or private session data.

### 6.3. GitHub repository

The capture form offers:

```text
metadata
track
star
```

`star` requires a clear confirmation of the external provider mutation. Mobile never receives the GitHub token.

The app has no repository list, because Platform publishes no list/search contract. A repository link
requests live detail through Platform. `track` confirms desired backup policy,
not completed backup bytes.

### 6.4. File/document

Supported files are copied into app-controlled staging before the source permission expires.

Captured metadata:

```text
original display name
declared and detected MIME
byte size
content hash when available
staged local reference
source app metadata when safe
```

Provider/file parsing happens server-side.

### 6.5. Plain text or note

Text is size-limited, stored as explicit user content, and can include source-app/URL provenance when provided. It is not treated as an extracted article.

## 7. Share intake architecture

### 7.1. Android Share Target

ADR-0002 implements the Android URL slice, and ADR-0006 adds the file slice. The Android entrypoint
handles:

- `ACTION_SEND` for `text/plain` and `application/pdf`;
- exactly one bounded `http` or `https` URL found anywhere in the shared text, or one granted
  `content://` file that is copied into protected staging;
- hostile scheme, multiple-URL, oversized, missing, and unsupported-text refusal;
- shared Compose preview and explicit confirmation;
- fail-closed, reactive capability gating, `content.submit` for a link and `content.submit_file` for a PDF;
  a link can also be queued while the server was not reached;
- durable queue creation before content-free WorkManager scheduling;
- operation list/detail, generic notification, and validated operation-UUID routing.

`ACTION_SEND_MULTIPLE`, notes, and tags are not supported yet.

### 7.2. iOS Share Extension

The extension:

- reads `NSExtensionItem` providers under strict time/memory limits;
- accepts supported URL, text, and file types;
- copies required bytes into an App Group staging area;
- writes a minimal durable draft accessible to the main app;
- completes promptly without waiting for network or server processing.

The main app asks for confirmation and submits queued work later. The extension offers no note,
collection or mode selection.

### 7.3. Common principle

```text
share extension lifetime != capture operation lifetime
```

The share entrypoint succeeds when the draft and required bytes are durable locally, not when server extraction/analysis finishes.

## 8. Capture flow

```mermaid
sequenceDiagram
    participant S as Source app
    participant X as Share entrypoint
    participant L as Local queue
    participant A as Main/background app
    participant P as Platform

    S->>X: Share URL/text/file
    X->>X: Validate and stage required data
    X->>L: Persist capture draft and idempotency key
    X-->>S: Complete share flow
    A->>L: Read queued item
    A->>P: Submit capture or repository command
    P-->>A: operation_id
    A->>L: Persist operation reference
    A->>P: Track terminal result
    A->>L: Persist result and cleanup eligibility
```

## 9. Local queue architecture

ADR-0004 implements one Room KMP `capture_queue` aggregate as the current schema. It stores the
immutable capture identity and bounded URL/text-note/opaque staged-file reference together with
delivery state, attempt timing, finite lease, safe failure class, Platform operation binding, and a
minimized monotonic operation projection. DAO and SQL details remain behind `CaptureQueue`.

### 9.1. Queue item state

```text
queued
-> in_flight
-> accepted
-> tracking
-> completed
```

Alternative states:

```text
retry_wait
auth_required
permanent_failure
resolution_conflict
cancelled
```

Every transition is durable. The queue stores only an opaque app-owned reference to a staged file;
ADR-0006 defines the ownership and the cleanup of the file.

### 9.2. Idempotency

Each intentional capture receives a stable idempotency key before enqueue commits. Retries reuse the
same key and request fingerprint. Matching repeats converge; a reused key with different content or
different Platform operations fails closed without overwriting the first observation.

### 9.3. Concurrency

Captures do not wait for each other. An owner has one open claim at a time, and the ready item that is
eligible longest goes first. A finite lease and claim token recover abandoned work after
process death and reject stale attempt outcomes. Retryable failures use bounded equal-jitter
exponential backoff and later bounded server hints.

## 10. Staged-file lifecycle

```text
external file/URI
-> validate metadata and policy
-> copy to app-controlled temporary/staging location
-> record size and optional streaming hash
-> upload with resumable/retry-safe protocol
-> wait for server byte verification
-> retain until terminal operation and retention window
-> delete through explicit cleanup state
```

Rules:

- internal filenames derive from IDs/hashes, not display names;
- symlinks and unsupported file types are rejected;
- free space is checked;
- cleanup never removes a file still referenced by a queue item;
- user cancellation and permanent failure have explicit retention behavior;
- local sensitive files use platform data-protection options.

## 11. Device authentication

### 11.1. Pairing

The shared pairing surface accepts a code that the user approved through an existing primary
Platform session. It posts generated `PairDevice(kind = "mobile")` data to the explicitly entered
canonical HTTPS Platform origin, disables redirects, stores the complete returned credential set,
and only then exposes paired state. An uncertain pairing response requires a fresh code because the
presented code may already be spent.

### 11.2. Credential rules

- common code reads, atomically replaces, or clears one opaque origin-bound credential record
  through `SecureCredentialStorage`;
- Android stores only AES-GCM IV/ciphertext in private, backup-disabled preferences while the
  non-exportable key remains in Android Keystore;
- iOS stores the record as an `AfterFirstUnlockThisDeviceOnly`, non-synchronizing generic-password
  Keychain item;
- no provider credentials are stored;
- tokens are bound to server origin and device ID;
- a mutex serializes refresh/recovery and coalesces callers that observed one refresh link;
- an unusable-refresh marker is persisted before exchange, so a restarted process goes directly to
  device-root recovery instead of replaying the link;
- an uncertain or refused refresh is never replayed and receives at most one device-root recovery;
- refusal of refresh and device-root recovery clears credentials and capabilities and exposes
  re-pairing required;
- local sign-out clears only local authorization and does not claim server revocation;
- debug logs, backups, screenshots, and analytics exclude tokens;
- server-origin change requires explicit confirmation and re-pairing.

## 12. Platform API architecture

Representative public calls:

```text
POST /v1/devices/pair
GET  /v1/capabilities
POST /v1/captures
POST /v1/gh/repositories/preview
POST /v1/gh/repositories/actions
POST /v1/ai-archives/imports, when mobile upload is supported
GET  /v1/operations/{id}
GET  /v1/operations/{id}/events
GET  /v1/library/search
PUT  /v1/library/items/{analysis_id}/read-state
```

The client uses generated/strongly typed models from `ratatoskr-contracts` and handles compatible unknown fields/statuses.

## 13. Capabilities

An in-memory current-session capabilities snapshot drives feature visibility:

```text
content.submit
content.submit_file
github service: its section offers the catalog; repository_preview + repository_actions offer the actions
vault.snapshots
social.x
social.instagram_capture
social.threads_capture
archive.chatgpt
archive.claude
library.search
library.read_state
```

The coordinator fetches capabilities after restoration, pairing, and device-root recovery. Unknown
top-level names remain visible as data but cannot enable local behavior because feature checks
accept only closed projections. The live views of a source service need only its section in `services`,
and the last document counts after a failed read, because these views only read. The GitHub action surface additionally requires exactly one current,
non-stale `github` service document with `repository_preview == true` and a duplicate-free closed
`repository_actions` set. Missing or stale capability state returns false for every other feature;
stale data may remain display-only context. A `401` receives one serialized session refresh/recovery
and one capability retry. The client does not infer a backend service from an endpoint error alone.

## 14. External-write confirmation

GitHub star or future provider writes require:

- explicit mode selection;
- provider account indication;
- clear description of external and local effects;
- confirmation near submission;
- operation result separated by sub-action.

A remembered default may choose `metadata` or `track`, but must not silently choose an external write.

## 15. Operation tracking

The app stores operation references and monotonic terminal results through the durable queue.

Active tracking:

- bounded foreground polling while a detail screen is visible;
- explicit cancellation whenever the Android host leaves `RESUMED`;
- immediate stop at terminal state and a three-failure cap with explicit retry;
- coalesced background refresh through WorkManager;
- generic local notification on accepted/terminal transitions when permission permits.

SSE is not present in the pinned Platform contract and is not claimed. The list uses the public
cursor contract, and detail fetches are authenticated and owner-scoped by Platform.

The local queue does not mark an item complete on `202 Accepted`.

Partial result presentation is explicit:

```text
Article stored, analysis failed and can be retried
Repository added, GitHub star succeeded, backup enrollment failed
Archive uploaded, import completed with missing attachments
```

## 16. Library and search architecture

The implemented live boundary is capability-gated recent and full-text search plus pessimistic
read-state replacement through generated Platform types. Search trims and validates a 1..512
Unicode-scalar query, preserves Platform rank, bounds pages, and fences responses by query,
generation, and offset so an older response cannot replace newer intent. It does not add a local
index/cache or synthesize timestamps.

The reader, the favorite, tags and collections use the public `/v1/library` routes under the same
capability. Each store keeps the last data that Platform confirmed and fences late answers by
generation. A document is a list of typed blocks drawn as inert text; no HTML or WebView is used.
Notes, social posts and AI archives have no public route, so there is no screen for them. When the
pairing ends, the stores of one account are cleared.

## 17. Navigation and deep links

Implemented library destinations include:

```text
ratatoskr://library/analyses/<canonical-uuid>
https://<configured-host>/analyses/<canonical-uuid>
https://<configured-host>/collections/<canonical-uuid>
https://<configured-host>/repos/<owner>/<repository>
Settings
```

Android `ACTION_VIEW`, iOS `onOpenURL`, and iOS browsing `NSUserActivity` forward the raw string into
one shared exact parser. The Android manifest and iOS associated-domain entitlement receive the
same build-configured ASCII-lowercase host. The parser rejects noncanonical case/UUIDs, foreign
hosts, ports, query, fragment, credentials, percent encoding, traversal, unknown providers, and
extra segments. Deep links carry opaque identifiers, not sensitive content or provider tokens;
live reads remain authenticated and owner-scoped. Repository configuration proves shell wiring,
not deployment of `assetlinks.json`, AASA, DNS, or TLS for that host.

## 18. Background execution

### Android

The implemented URL flow uses unique WorkManager work with connected-network constraints and a
content-free request. The worker drains bounded durable queue work, schedules the next persisted
eligibility time, and returns OS success on auth-required state to avoid a retry storm. The same
work sends a staged PDF in chunks and continues it from the stored checkpoint. A request that comes
during a run waits for its end, because replacing the unique work would cancel an upload.

### iOS

The refresh task, each activation and a capture that is confirmed in the app run the same queue drain. Share Extension does not own ongoing network work.

### Common rules

- background work derives from durable queue state;
- retries respect network/battery policy and server `Retry-After`;
- workers are idempotent;
- process death is expected;
- no busy polling;
- user pause/cancellation is respected;
- staged-file cleanup is a separate recoverable job.

## 19. Notifications

Notifications may report:

- capture/import completed;
- partial result;
- action required for authentication or missing input;
- overdue export backup when the feature is enabled.

Notification content is privacy-sensitive and configurable. Lock-screen previews avoid private titles/text by default.
The current Android adapter uses a generic Ratatoskr title/outcome only and an immutable explicit
intent containing one operation UUID. Capture content is never embedded.

The shared policy models Platform subscription availability, user preference, and native OS
permission separately. Production is `IntegrationPending` because the pinned public contract has
no subscribe path: it does not request notification permission, register APNs/FCM, or invent an
endpoint/token exchange. An explicit available-state enable requests native permission once;
denial routes to system settings without repeated prompts. Revocation removes the local handle and
preference and asks the native adapter to cancel pending and delivered notifications.

## 20. Local persistence

A Room 3.0.3 KMP database stores the capture queue. While Ratatoskr remains in development, it has
one current schema definition that is created fresh and tested on both platforms; schema migrations
do not exist.

Transactions group:

- queue identity, ordering, leases, retry state, and opaque staged-file references;
- Platform operation binding and minimized projection updates;
- capability snapshot changes;
- cache replacement and cursors.

Secrets are never stored in the ordinary database.

Android uses application-private storage with backup disabled. iOS accepts an explicit future App
Group-compatible path and applies CompleteUntilFirstUserAuthentication protection to the database
and existing SQLite sidecars. The persistence abstraction keeps those native choices outside common
queue rules.

## 21. Privacy architecture

- explicit capture only;
- no passive clipboard or app activity collection;
- no provider cookies/passwords/tokens;
- notes, selections, file names, and content excluded from logs/analytics;
- staged files protected and cleaned deterministically;
- screenshots/app switcher privacy for sensitive views when configured;
- local cache purge and device revocation controls;
- minimal push-notification payloads;
- closed diagnostics whose records contain only event/outcome enums, never identifiers, errors,
  URLs, queries, titles, notes, filenames, payloads, or throwables;
- no cross-user data on shared device sessions;
- platform backup inclusion/exclusion policy documented per local store.

## 22. Accessibility and adaptive UI

Native UI must support:

- Dynamic Type/font scaling;
- VoiceOver/TalkBack semantics;
- keyboard and switch access where applicable;
- sufficient target sizes and contrast;
- reduced motion;
- screen-reader-safe progress and partial-result descriptions;
- phones, tablets, foldables, and multi-window layouts;
- localization without truncating critical action meanings.

Capture and external-write confirmations must remain accessible under extension time constraints.

Touched shared Compose routes use reusable heading, live-status, named input, and button primitives
with explicit semantics and a minimum 48 dp target. The EN/RU typed catalog covers every new
search, route, notification, loading, error, and action label with English fallback. Palette
contrast is verified against WCAG ratios; Compose instrumentation verifies roles, names, state
descriptions/live regions, traversal order, and 2x font-scale semantics. Physical-device
TalkBack/VoiceOver, switch control, and visual clipping remain release evidence, not simulator
proof.

## 23. Performance and battery

- avoid starting network work from composition/view rendering;
- use paging for library/search;
- bound local cache and image memory;
- stream file hashing/uploads;
- coalesce operation refresh;
- use WorkManager/background URL sessions rather than timers;
- avoid duplicate observers between main app and share components;
- track cold start, share-to-durable-draft latency, queue submission latency, and battery/network cost.

## 24. Failure model

### Transient

- offline or expensive network;
- process/extension termination;
- Platform timeout/throttling;
- background scheduling delay;
- temporary file-provider access issue before staging completes.

### Action-required

- device credential revoked;
- server origin changed;
- source file permission lost before copy;
- unsupported capture type;
- external write consent/account missing;
- storage full.

### Permanent for one item

- malformed/blocked URL;
- file violates size/MIME policy;
- source data disappeared before durable staging;
- server rejects request definitively.

The UI shows recoverable state and never reports acceptance as final success.

## 25. Security boundaries

- Mobile talks only to Platform public APIs.
- Provider credentials never enter the client.
- URLs, shared text, content URIs, files, deep links, and notifications are untrusted.
- Keychain/Keystore stores only Ratatoskr device credentials.
- Share components expose minimal app-group/shared storage.
- Inter-component intents/messages use explicit schemas and permissions.
- TLS and server-origin validation are mandatory.
- Redirects do not leak credentials to another origin.
- External provider writes require confirmation.
- Debug builds and diagnostics do not log capture content or tokens.
- Root/jailbreak detection, if used, is advisory and never substitutes for server authorization.

## 26. Observability and diagnostics

Local/server-safe metrics:

```text
share_intakes_total by coarse type
share_to_durable_draft_latency
queue_depth
submission_duration
submission_retries
upload_bytes
operation_age
completed/partial/failed results
auth_required events
staged_file_cleanup_failures
cache_schema_failures
background_job_delay
```

No URLs, titles, notes, filenames, provider IDs, or content are unbounded labels.
The implemented `MobileDiagnostics` boundary is stricter: callers can provide only closed event and
outcome enums. Kermit receives constant enum names and no free-form message, throwable, metadata,
identifier, query, or content.

## 27. Testing architecture

### Shared/KMP unit tests

- source classification;
- capture validation and payload limits;
- queue state machine;
- idempotency and retry policy;
- monotonic operation projection and conflict handling;
- operation/partial result mapping;
- capability behavior;
- freshness and cache rules.
- ranked search validation/pagination and stale-response fencing;
- notification availability/permission/revocation policy;
- EN/RU catalog, contrast, and content-free diagnostic records.

### Android tests

- `ACTION_SEND`/content URI handling;
- process death and WorkManager resume;
- Keystore auth;
- notification/deep-link routing;
- Compose UI/accessibility;
- exact configured HTTPS App Links and privacy-safe shell smoke;
- tablet/foldable behavior.

### iOS tests

- `NSItemProvider` URL/text/file handling;
- Share Extension time/memory boundaries;
- App Group staging;
- background URL session resume;
- Keychain auth;
- SwiftUI navigation/accessibility.
- browsing-activity Universal Link routing and native notification permission policy.

### Integration

- Platform pairing and revocation;
- offline capture and retry;
- resumable file upload;
- operation SSE/polling;
- fresh creation and validation of the current local database schema;
- close/reopen persistence on Android Emulator and iOS Simulator;
- cache authorization/logout purge.

### Workspace end-to-end

- share article and receive analysis result;
- capture Instagram/Threads source with explicit provenance;
- add GitHub repository in all modes;
- terminate process after share and complete later;
- revoke device and recover;
- upload supported AI export/file and display completeness.

## 28. Build and release architecture

CI stages:

```text
shared format/lint/tests
Android compile/lint/unit/instrumentation
Android baseline/profile and performance checks when applicable
iOS build/unit/UI tests
Share Target/Extension tests
contract/client drift check
security/dependency checks
signed release artifacts through protected workflows
```

Release configuration, signing keys, provisioning profiles, and store credentials remain outside the repository and logs.

## 29. Architectural invariants

1. Capture is explicit and becomes durable before a share component exits.
2. KMP shares domain/data logic and Compose presentation; native code owns OS integration (ADR-0001).
3. Mobile communicates only with Platform.
4. Provider credentials never enter the client.
5. Queue state survives process death and network loss.
6. Staged-file lifecycle is explicit and reference-safe.
7. Retries reuse idempotency keys.
8. `202 Accepted` is not final success.
9. External writes require confirmation.
10. Instagram/Threads captures remain non-authoritative local saves.
11. GitHub `metadata`, `track`, and `star` remain distinct.
12. Secrets live in Keychain/Keystore, not local database/preferences.
13. Logs and analytics exclude user content.
14. Background work uses supported OS schedulers and bounded resources.
15. Local cache is a projection, not archive authority.

## 30. Evolution

Initial milestones:

1. Shared capture/queue domain and native application shells.
2. Android Share Target and iOS Share Extension durable drafts.
3. Device pairing and typed Platform client.
4. URL/text capture and offline retry.
5. Operation tracking and result UI.
6. GitHub modes and social provenance.
7. File staging and resumable upload.
8. Library/search cache and detail screens.
9. Notifications, deep links, accessibility, and adaptive layouts.
10. Release automation, performance baselines, and privacy/security audit.

Changes to KMP/native ownership, provider credential policy, share-file retention, external-write defaults, or background execution require ADRs and coordinated workspace changesets.
