# Mobile engineering rules

> Last reviewed: 2026-12-23

This file holds the detailed rules that `AGENTS.md` points to. `ARCHITECTURE.md` describes the
mechanisms, `THREAT_MODEL.md` the controls and `TESTING.md` the suites. Where a rule names a feature
that does not exist yet, it applies from the day the feature is built.

## Capture

The supported inputs are one or more `http`/`https` URLs, selected or shared text, PDFs and other
supported files, social permalinks, GitHub repository URLs, and an optional note with a collection
and tag selection. Android and iOS accept less than this list today; see `INTERFACES.md`.

### Shared input

- Accept only documented MIME types and URL schemes. Bound text length, file count, file size and
  total payload size.
- Resolve an Android `content://` URI or an iOS item-provider or security-scoped resource only for as
  long as the copy needs it. Do not keep access to an external location.
- Copy bytes that must persist into a protected staging area of the app. Check the MIME type against
  the content where practical.
- Sanitize a filename for display, and never use it as a storage path.
- Do not execute a shared file, render its active HTML, or open its macros or scripts.
- Show a file that cannot be read as a partial or error state.

### Draft and confirmation

Before submission, the user may review the detected source type, the items, a note, collection and tag
choices, the processing mode, and the privacy impact of an attachment.

- Keep the original shared data separate from the text that the app normalizes for display.
- Show when selected text or a file will be uploaded. Do not include metadata that the contract does
  not have.
- Do not claim a canonical provider identity before the backend resolves it.
- Offer only the modes that the backend capabilities list.

### Articles and files

- Send the URL or the file through Platform. Extractor owns the fetch, the parse and Document IR, and
  Knowledge owns summaries and indexing. The app does not run a competing article scraper.
- An offline URL capture may enter the queue without a local fetch. Local preview metadata is
  advisory only.
- Store the operation ID and show progress.

### X, Instagram and Threads

- Send the explicit permalink with its provenance: Android Share Target or iOS Share Extension.
- Do not read provider cookies or call a hidden session API.
- Keep the user's note and collection choices separate from provider content.
- Show an unavailable or private result truthfully.

### GitHub repositories

`metadata` asks for local catalogue metadata. `track` asks for the desired backup without a star on
GitHub. `star` writes to GitHub, so it needs a connected account, the scope, an explicit confirmation,
idempotency and an audit record in the backend services.

- Do not run Git on the device as part of a capture.
- Show list filing, backup enrollment and analysis as separate partial outcomes.
- Retry only the incomplete backend steps, as the operation contract allows.

### Share surfaces

On iOS, the extension has little time and memory:

- Persist the capture atomically in the App Group container, and coordinate access to the shared files
  with the main app.
- Leave a long upload or extraction to the main app or to a background transfer.
- Use `NSItemProvider` and security-scoped resources asynchronously and defensively.
- Complete or cancel the extension request accurately.

On Android:

- Parse `ACTION_SEND`, and `ACTION_SEND_MULTIPLE` if the app ever registers it, defensively.
- Respect URI grants, and persist or copy content only when the grant allows it.
- Keep long work off the UI thread, and enqueue durable work before the share surface finishes. The
  share Activity may not stay alive.
- Use WorkManager or another reviewed platform scheduler for retriable delivery.

## Queue and staged files

- The queue survives process death, reboot, an app update, extension termination and background
  suspension.
- Its states are explicit: the `QueueState` enum in `shared/` is the list.
- Store only the payload that delivery needs, protected according to its sensitivity.
- Bound item count, bytes, age, retries and concurrency.
- Use backoff with jitter, and respect the retry hint of the server.
- Keep authentication, connectivity, size, policy, validation and server failures distinct. Do not
  retry a permanent failure automatically.
- Let the user retry, cancel or delete an item, and keep the backend truth when they do.
- Remove only files that the app owns, after a durable upload or result, as the retention policy in
  ADR-0006 says.
- Validate all data that crosses the App Group, an intent or another IPC boundary.

## Device identity and API client

### Credentials

- Scope a credential to one Ratatoskr instance and to the smallest set of client permissions.
- Support revocation, logout, rotation and re-registration.
- Never put a token in plain preferences, a log, analytics, a crash report, a URL or a screenshot.
- When Platform starts a provider OAuth flow from the app, the provider token goes to the backend
  service that owns it and is not stored on the device. Do not use a WebView for a provider login.
- Biometric access is an optional local gate. It does not replace server authorization.

### Contracts

- Prefer generated typed clients from the public contracts. Validate a response at the trust boundary
  when the generated type is not enough.
- Keep a transport error separate from a domain or operation failure.
- Send request, correlation, device and idempotency metadata as the contract says.
- Handle an unknown enum value safely: keep it or reject it explicitly, and never guess its meaning.
- Use capability discovery and the minimum client version.
- Do not commit a relative path dependency on another repository, or the address of an internal
  service.

## Operations and library

### Operation progress

- Store `operation_id` after acceptance, and apply updates idempotently. Handle a duplicate and an
  out-of-order update with the sequence, version or timestamp rule of the contract.
- Keep completed, partial, failed, cancelled and reauthentication-required states distinct, and show
  the outcome of each step in a GitHub or provider workflow.
- Do not store a full sensitive result body when a reference and an API read are enough.
- Let a notification open its operation or result.

### Library and search

- Read authorized projections only through Platform.
- Give cached data an explicit staleness and invalidation rule.
- Sanitize rich content, and open links safely.
- Do not build a local semantic index without its own product decision or ADR.
- Show source type, provenance, completeness and availability.

## Privacy and security

### Local data

- Keep as few message bodies, article bodies and attachments as possible.
- Encrypt a sensitive cache or queue, or use the data protection of the platform.
- Exclude sensitive data from cloud backup where the product policy says that it stays local.
- Define what logout, cache clearing and queue clearing delete.
- Protect the screenshot and app-switcher preview of a highly sensitive screen where the setting asks
  for it.

### Links, components and external writes

- Validate every deep, universal and app link, and never run a command from one. Use an opaque
  server-side intent ID instead of a sensitive payload.
- Protect exported Android components and iOS URL handlers.
- Do not render untrusted HTML without a reviewed sandbox.
- Protect an external-write confirmation against tapjacking and overlays where the platform allows it.
- Redact backend and provider errors.
- Keep dependencies and SDKs few and pinned.

### Diagnostics

Local diagnostics may cover the type, count and size of a share; queue state, age, retries and staged
bytes; authentication and connection state; upload and operation latency with a failure class; the
handoff between extension, worker and app; capability or client-version mismatches; notification and
link delivery; and the app version, build and configured instance in a non-sensitive form. None of
them carries content or a token. The implemented boundary is stricter: `MobileDiagnostics` accepts
only closed enums. Remote telemetry must be explicit and must preserve privacy.

## UI and performance

### State and accessibility

- Model durable domain state apart from transient view state, with unidirectional data flow and
  explicit one-shot effects. A recomposition or a view refresh must not submit again.
- Give loading, empty, error, partial and offline states their own presentation.
- Support font scaling, screen readers, touch targets, contrast, reduced motion and layouts that
  survive translation. `ACCESSIBILITY_PRIVACY_CHECKLIST.md` records the evidence.
- Follow the platform for destructive confirmation, permission rationale, background state and
  navigation.

### Battery and memory

- Do not poll aggressively. Use a server progress stream or bounded adaptive polling that follows the
  platform lifecycle.
- Batch queue work without starving an item that the user started.
- Stream files instead of loading them whole. Bound image and media decoding and the cache size.
- Do not wake the device for a stale operation that is not urgent.
- Measure startup, share-to-queued latency, upload memory and background retry when you change them.
