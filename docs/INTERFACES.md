# Mobile interfaces

## Android

The Share Target exports the thin Android Activity for reviewed `ACTION_SEND` text and file MIME
types. It accepts one bounded `http`/`https` URL or one grant-bounded `content://` file, preserves
original display data for shared Compose preview, and refuses ambiguous, multiple, hostile,
oversized, unreadable, or mismatched inputs. Persistable external authority is never queued.

Confirmation persists through shared `CaptureQueue` before the native WorkManager adapter receives
a content-free unique-work request. Confirmation and worker drain fail closed unless the current
paired session has a fresh `content.submit` capability. The worker consumes authorization from
Keystore-backed storage and derives payload, idempotency, retry time, and operation binding from the
queue. The Activity is not a source of background truth.

File adapters accept one reviewed MIME type, copy and hash while external authority is valid, and
hand only an opaque staged ID to shared KMP. The shared coordinator uses the pinned digest-first
contract through `BlobReceiptTransport`; production is `IntegrationPending` and never guesses an
internal endpoint. WorkManager/BGProcessing carry wake metadata only and re-read durable queue state.

Generic notifications contain no capture content. Their immutable explicit intent contains only a
validated operation UUID and routes into shared operation detail; the authenticated Platform read
decides whether that operation is visible to the current device session.

The exported Activity accepts `ratatoskr://library/...` plus exact configured
`https://<host>/{analyses|collections|repos}/...` links matched by the shared route table. The
manifest declares the same build-configured host for `autoVerify`; native intake forwards the
original opaque route string and does not normalize, decode provider content, or carry credentials.

## iOS

The Share Extension owns bounded `NSExtensionItem` parsing and atomic App Group handoff. The main
SwiftUI shell forwards `ratatoskr` custom-scheme URLs and raw
`NSUserActivityTypeBrowsingWeb` URLs into the same shared route table. The associated-domain
entitlement uses the same build-configured host as the parser. Keychain, App Group, and associated
domain configuration remain native entitlements.

## Shared/Platform

Generated API models currently back device pair/refresh/revoke, capabilities, URL capture submit,
operation list/detail/cancel, ranked library search, the analysis, favorite, read state, tags and
collections. Full-text search calls
only the pinned `GET /v1/library/search` resource, preserves server order, and bounds/fences
pagination; it does not create a second search authority. The shared submission adapter sends the persisted idempotency key and
one generated `SubmitCapture` body, follows no redirects, permits one serialized session
refresh/recovery, and stores `202 Accepted` operation identity without declaring success.

Operation detail polls at a bounded interval only while visible, stops at terminal state, handles
duplicate/out-of-order snapshots monotonically, and exposes offline/reauth/not-owned states without
unsafe server details. The reader, favorite, tags and collections use the public
`/v1/library/items`, `/v1/library/tags` and `/v1/library/collections` resources. Note, social-reader and
AI-archive-reader endpoints are absent from the public contract, so the app has no screen for them.

No public catalog list/search resource exists for GitHub, so the app lists no repositories. The
canonical URL of a repository link is previewed only through authenticated
`POST /v1/gh/repositories/preview`; metadata/track/star use
`POST /v1/gh/repositories/actions`. The shared adapter refuses redirects, validates pinned schemas
and cross-field aggregate rules, and sends only stable target identity, opaque account reference,
confirmation evidence, and idempotency key. It never receives a provider token.

`track` and `star` confirmations are immutable and one-shot. `star` names the external provider
write and opaque acting account. Component results remain separate, and desired-backup `accepted`
means policy accepted for publication, never that Vault completed a backup.

The public contract exposes no notification subscription path. The production notification policy
therefore reports `IntegrationPending`, requests no OS permission, registers no APNs/FCM token, and
makes no Platform call. Native Android and iOS permission/settings adapters are exercised only by
the explicit available-contract policy fixture. Generic local operation notifications carry one
validated operation UUID and no user content.

## Rules

Inbound content is type/size/count/time bounded; file bytes are copied before source
permission expires. KMP owns Compose/UDF presentation, pure models, queue policy, and public API
adapters, while native adapters own lifecycle, secure storage, WorkManager, and notifications. Deep
links are allowlisted and do not carry secrets. Errors distinguish invalid input, offline,
auth/revoked, policy, throttling, server, not-owned, partial, and terminal states.
