# iOS share capture

How the iOS Share Extension takes an explicit share, hands it to the main app, and how the main app queues
and submits it. The user sees it as Ratatoskr in the iOS share sheet.

## What the extension accepts

- One share holds one public HTTP(S) URL, one plain text, or one PDF file.
- Text and URL input together is at most 100,000 bytes and must load within 5 seconds.
- A file has 1 byte to 52,428,800 bytes, with `%PDF-` in the first 1024 bytes. Staging holds at most 512 MiB and 64 files.
- The original value is kept separately from the detected URL. Text with exactly one absolute URL becomes a
  URL capture. Text without a URL is kept for preview and is not reported as submittable.
- These are refused as a whole, with nothing published: several items, a URL together with a file, another
  scheme, an oversized or unsupported item, a file whose bytes do not match its type, a symbolic link, and a
  load or copy failure. A part of a share is never dropped silently.
- The extension completes the request on success. On a refusal it shows a sentence that says why, and cancels the
  request when the user closes it. An image, a text file, an empty file, a file that is too large and a file that
  is not a PDF have different sentences. No sentence names the item.
- The activation rule offers the extension for a link, for text and for one file. iOS can restrict that rule to
  PDF only with a predicate, so another file is refused by the extension itself.
- The extension cannot know the capabilities of the server. Without `content.submit_file` the main app refuses
  the file on the review screen.
- The extension reads only the shared item. It never looks at the clipboard, provider accounts or other
  attachments.
- The extension makes no network request, does not open the queue database and reads no Keychain item.

Tests: `iosApp/RatatoskrShareTests/ShareExtensionParserTests.swift`.

## Handoff through the App Group

- The container is `group.com.ratatoskr.mobile`. Every folder is readable only after the first unlock.

| Folder | Content |
|---|---|
| `ShareInbox` | published envelopes |
| `ShareArtifacts` | published files |
| `ShareProcessing` | the envelope the main app has claimed |
| `ShareProcessingArtifacts` | the file that belongs to the claim |
| `ShareRejected` | refused envelopes, at most the 32 newest |

- An envelope is one JSON file, `<handoff id>.json`, of at most 128 KiB, with a lowercase UUID as the id. It
  has schema 1 and the keys `schema`, `id`, `capturedAt`, `kind` and `originalText`, plus `url` or `file`
  when present. An unknown key is refused.
- The envelope and the file appear under their final names only when they are complete. The main app ignores
  temporary files.
- A file record holds only an opaque id, a cleaned display name, the size, the type and the SHA-256 digest.
- An envelope never contains an origin, an account id, a token, a device secret or a capability.

Tests: `iosApp/RatatoskrShareTests/AppGroupEnvelopeTests.swift`.

## Import in the main app

- The app takes the next handoff each time it becomes active. One handoff is claimed at a time, and the
  claim moves the envelope and its file together.
- After a restart an unfinished claim is taken up again with the same id and capture time, so a repeated
  confirmation finds the same queue record.
- A malformed envelope, an unknown kind or schema, an oversized envelope, a wrong path, and a file that is
  missing, a symbolic link or of another size make a handoff unreadable.
- The app copies a claimed file into its private storage and checks type, size and digest again. A file that is not
  the described one makes the handoff unreadable too. A wrong copy from an earlier attempt is replaced.
- An unreadable handoff is set aside: its envelope moves to `ShareRejected`, its bytes are deleted from the App
  Group and from the private storage, and the next handoff is imported. The app shows one sentence that something
  shared could not be read, before the next review. The sentence does not name the item, and it stands for all
  handoffs that were set aside in the same import.
- When the file cannot be copied now, such as with a full private storage, the handoff stays claimed for a later
  attempt.

Tests: `iosApp/RatatoskrTests/AppGroupInboxImporterTests.swift`.

## Review and confirmation

- The review screen and its messages are the shared ones of `android-share-capture.md`. Nothing is queued
  before the user confirms.
- Confirmation commits a record with the source `ios_share_extension`, the key `ios-share-<handoff id>` and
  the capture time of the handoff. The handoff is removed only after that commit. Background work is
  requested after it too.
- The file record stores the staged id, name, type and size. It does not store the digest.
- Cancel creates no record and removes only this handoff and its file.
- If the commit fails, nothing is scheduled, the handoff stays recoverable, and the user sees a safe error.

Tests: `iosApp/RatatoskrTests/IosShareSmokeTests.swift`,
`shared/src/iosTest/kotlin/com/ratatoskr/mobile/IosApplicationGraphTest.kt`.

## Background work

- Background execution only wakes the app. The queue decides what runs, and a cancelled, expired or repeated
  task never changes a capture's identity or order.
- While the app is on the screen, one timer waits for the time that the queue names and then starts a run. That is
  the next retry, or 15 minutes later while an operation is open. The app does not poll. The timer stops when the app
  leaves the screen, and no two runs go on side by side. A run that fails is not repeated before the next activation
  or the next capture.
- `com.ratatoskr.mobile.submission.refresh` is an app refresh task, and `fetch` is the only background mode of the app.
  iOS decides when it starts, and the user can turn it off. If iOS starts it before the stored wake time, it sends no
  request and schedules itself again.
- An earlier wake time that is still to come stays. One that has passed gives way to the new time.
- After a task that failed or that iOS ended early, the next one is requested for 15 minutes later.
- A request that iOS refuses leaves the diagnostic event `BackgroundRunRefused` without any content: `Rejected` when the
  build lacks the permission, else `Unavailable`. The queue and the stored time stay, and the next activation asks again.
- When iOS ends the task early, the work is cancelled, and the record becomes claimable after its lease.
- Each activation of the app also reconciles the queue and repairs a lost schedule.
- The stored wake state holds only a time.
- The same task sends links and files. When iOS ends it early, the next run continues the upload from the stored
  checkpoint.
- Not verified: no run in the background was seen on a real iPhone. The Simulator refuses such requests, and the tests
  use a fake of the system.
- Proven revocation cancels background tasks and notifications, erases the Keychain item and all app and App
  Group data, and leaves the app unpaired. It does not retry authorization in a loop.

Tests: `iosApp/RatatoskrTests/IosSubmissionSchedulerTests.swift`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/submission/ForegroundSubmissionRunsTest.kt`,
`tooling/tests/ios_share_entitlements_test.sh`.

## Status in the app

- The iOS app uses the shared operation list and detail of `mobile-operation-status.md`. Polling stops when
  the scene is no longer active, and one bounded refresh runs on the next activation.
- Finishing the extension, or sending bytes, is never shown as success of the Platform operation.
- The iOS app posts no local notification for captures.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/operation/OperationStatusViewModelTest.kt`.

## Entitlements

- The app and the extension carry the same App Group and the same Keychain access group,
  `$(AppIdentifierPrefix)com.ratatoskr.mobile.shared`. There is no wildcard and no unrelated group.
- Credentials are bound to the device, are never synchronized and are never written to the App Group.

Tests: `tooling/tests/ios_share_entitlements_test.sh`,
`iosApp/RatatoskrTests/IosKeychainCredentialStorageTests.swift`.
