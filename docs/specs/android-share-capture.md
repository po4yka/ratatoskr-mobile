# Android share capture

How the Android app takes an explicit share from another app, shows it for review, and queues it. The user
sees it as the Ratatoskr entry in the Android share sheet.

## What is accepted

- The app registers `ACTION_SEND` for `text/plain` and `application/pdf`. It reads only the intent that was just delivered.
- One share holds at most one HTTP(S) URL or one file.
- Shared text comes from `EXTRA_TEXT` and is at most 100,000 bytes. It must contain exactly one absolute
  HTTP(S) URL to be submittable. Trailing punctuation is not part of the URL.
- The original text, with any title in it, is kept separately from the detected URL. It is shown as text and is
  never treated as content from the server. A title that the source app sends in its own field is not read.
- Text without a URL is shown with "Platform does not currently accept plain text captures." It cannot be
  submitted, and no queue record is created.
- A file arrives as a `content://` URI with a read grant. Only a PDF is accepted. Another app can still start
  this one by name with an image or a text file; each is refused with its own sentence.
- These are refused with a safe message and no queue record: an unsupported action or type, missing
  content, text or a file over its limit, a scheme other than HTTP(S), several URLs or files, a URL
  together with a file, a missing or unreadable grant, and a file whose bytes do not match its type.

Tests: `androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/share/AndroidShareIntentParserTest.kt`,
`tooling/tests/android_share_manifest_test.sh`.

## File staging

- The file is copied into the app's private no-backup storage before the review screen opens. After the
  copy, successful or not, the app gives the read grant back.
- The copy goes to a `.partial` file and is renamed only when it is complete.
- The type that the provider reports must equal the declared type, and `%PDF-` must lie
  in the first 1024 bytes.
- A file is 1 byte to 52,428,800 bytes. An empty file and one that is too large get different sentences. Staging holds at most 512 MiB and 64 files. Beyond that the share is refused.
- Symbolic links in the staging folder are refused.
- The staged file gets an opaque id, its exact size and a SHA-256 digest. The display name loses its path
  and control characters, is cut to 255 characters, and falls back to `shared-file`.

Tests: `androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/share/AndroidStagedArtifactStoreTest.kt`.

## Review and confirmation

- The review screen shows the URL or the file with its name, type and size, the original text, the current
  state and its reason, and the actions to confirm and to cancel. Notes, tags and collections are not
  offered, because the pinned Platform contract has no field for them.
- Confirmation needs a paired device and, once the server was reached, a capability: `content.submit` for a URL,
  `content.submit_file` for a file. Otherwise the screen offers no confirmation and gives the reason: "Pair this
  device before submitting.", "URL capture is unavailable for this Platform session.", or "This Ratatoskr server
  does not take files, so this PDF cannot be saved."
- While the capabilities are not known, the screen says that the server was not reached. A link can still be confirmed,
  and the queue sends it when the server answers. A file cannot, because the server may take none.
- Confirmation commits one queue record with the source `android_share_target`, the current owner and a
  stable idempotency key. Only after the commit does the screen report it as queued and ask for background
  work.
- A URL or a file then shows "Safely queued. Ratatoskr sends it while it is open, or in the background when the system
  lets it." The record survives the end of the activity or the process.
- If the commit fails, the screen says "The capture could not be queued safely." and nothing is scheduled.
- Cancel creates no record and deletes only the staged file of this share.

Tests: `androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/share/ShareStagingUiTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/share/ShareStagingViewModelTest.kt`,
`androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/smoke/AndroidShareSmokeTest.kt`.

## Background submission

- WorkManager runs one unique job, `ratatoskr-capture-submission`. It needs a connected network and starts
  no earlier than the stored eligible time. A new schedule replaces the old one.
- The worker always reports success to WorkManager. Retries come from the queue state and not from
  WorkManager, so a failure waits for its stored next eligible time.
- Claims, retries, failure classes and idempotency follow `capture-queue.md`. A permanent failure is never
  retried by the worker or by the shared code.
- When refresh and device recovery prove that the device was revoked, the app cancels its work and erases
  all local data. It does not retry authorization in a loop. See `device-identity.md`.
- The same job sends links and files. When WorkManager stops it, the next run continues the upload from the
  stored checkpoint. See `mobile-file-transfer-lifecycle.md`.

Tests: `androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/submission/CaptureSubmissionWorkerTest.kt`.

## Notifications

- The channel is `ratatoskr_capture_status`. The app posts one notification when a capture is accepted and
  one when its operation ends:

| Title | Text |
|---|---|
| Ratatoskr capture accepted | Processing will continue in Ratatoskr. |
| Ratatoskr capture finished | Open Ratatoskr to review the result. |

- A notification contains no URL, note, title, token or provider identity. Its intent is explicit and
  immutable, and carries only a validated operation id.
- A tap opens the operation detail, which reads the current status from Platform.
- An intent with a missing or malformed operation id opens nothing. It sends no request and shows no cached
  data.
- Without the `POST_NOTIFICATIONS` permission nothing is posted. Submission and status continue, and the
  app does not claim that a notification was delivered. The app does not ask for this permission today.

Tests: `androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/notification/CaptureStatusNotificationTest.kt`.
