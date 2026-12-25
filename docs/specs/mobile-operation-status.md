# Mobile operation status

What the app shows about the user's Platform operations: the list, one operation in detail, and
notifications about completion. The screens are shared by Android and iOS.

## Operation list

- Both screens use the generated Platform types, `OperationList` and `OperationView`.
- The list comes from `GET /v1/operations` and keeps the order that Platform returns, newest first. It shows
  one page and refreshes when the user opens or refreshes it.
- A row shows the kind, the status, the time of the last status change, and the stage and progress when
  Platform gives them. The stage is a name that the service chose, shown with spaces for its underscores. The app
  does not branch on it. The row never shows a request payload, a credential or raw error text.
- The states are idle, loading, empty, content, offline, re-pairing required and failed. Offline offers a
  retry.
- When a refresh finds no connection, the screen shows "Offline" and keeps the rows of the last good answer
  under "Last known status". They are never presented as current.

## Captures that are not sent yet

- Above the list, "Not sent yet" shows the captures of the paired account that have no operation: the URL or the
  file name, and one sentence about their state, in English or Russian.
- The sentences tell apart: waiting, being sent, retrying, no room on the server, pairing required, too large,
  not a PDF, a missing or changed local copy, refused, an answer that the app
  cannot read, and given up after 30 days.
- "Refused" says that the capture was not saved and can be shared again. An answer that cannot be read may be an
  acceptance, so its sentence sends the person to the operations first.
- A capture that failed for good leaves this section 7 days after the failure.
- The section is read from the queue on this device, so it is also there without a connection.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/operation/UnsentCapturesTest.kt`,
`androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/operation/OperationStatusUiTest.kt`.

## Operation detail

- The detail comes from `GET /v1/operations/{id}`. It shows the status, the stage, the progress, and the
  number of results, warnings and errors.
- Each error and warning has a stable code. The detail shows one sentence for each code, in English or Russian,
  and never the text that Platform sent with it. An unknown code gets a general sentence without the code. Only
  the sentence for `knowledge.analysis.deferred` promises a later analysis. The known codes are those of
  Knowledge (`knowledge.analysis.*`), of the extractor (`content.extraction.*`, `content.document.not_ingested`)
  and `platform.operation.stale`.
- When a result names an analysis as `analysis:<uuid>`, the detail opens it in the reader. Another form of the
  target opens nothing.
- Succeeded, partially succeeded, failed and cancelled are shown as different outcomes. Re-pairing required
  is a separate state. An upload or an acceptance is never shown as completion.
- `403` and `404` give one result, "Operation is unavailable." It does not say which of the two happened,
  and no earlier snapshot stays on the screen.
- An answer to a read or to a request to stop never brings back a status after re-pairing required, and never replaces
  a newer status with an older one.
- `429`, a `5xx` and a missing answer can be retried. A `401` causes one session refresh and one more
  request, and then re-pairing required.

## Stopping an operation

- The detail offers to stop an operation only while Platform says that it is `cancellable` and it is not
  terminal. The first press asks for a confirmation. The second sends `POST /v1/operations/{id}/cancel`, once.
- The status stays as it is until Platform reports a new one. Until then the screen says that the user asked to
  stop it, and offers no second request.
- `409` means that the operation cannot be stopped any more. A missing answer, `429` and a `5xx` say that the
  request was not confirmed, and the user can try again. A repeated request is safe.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/operation/OperationStatusViewModelTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/operation/OperationProblemTextTest.kt`.

## Checks on a response

- The operation id is a lowercase UUID and equals the requested one.
- Progress is 0 to 100 when present.
- The status change is not before the acceptance. `terminatedAt` is present exactly when the status is
  terminal, and it is not before the acceptance.
- A failed operation has at least one error. A succeeded one has none. A partially succeeded one has an
  error or a warning.
- A response that breaks a rule is refused as a whole.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/operation/PlatformOperationsApiTest.kt`.

## Polling

- The detail is read every 2 seconds, but only while the screen is visible and the app is active.
- Polling stops when the user leaves, the app goes to the background, the status is terminal, or the answer
  is re-pairing required or unavailable. It also stops after 3 failures in a row or after one failure that
  cannot be retried. The user then has to retry by hand, and a retry makes one read.
- Returning to the app makes a new read and continues the polling. Nothing polls the detail in the
  background.
- A snapshot replaces the visible one unless its status-change time is earlier. An older snapshot changes
  nothing. So a new stage or percentage shows also when the status and its time stay the same.
- After a terminal status only the counts, the problems and the analysis of the same status can still change. The status,
  the stage and the percentage stay.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/operation/OperationStatusViewModelTest.kt`,
`androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/operation/OperationStatusUiTest.kt`.

## Completion notifications from the server

The pinned Platform contract has no way to subscribe to completion. In production the state is therefore
always integration pending for a paired device: the app asks for no permission, registers no token and sends
no guessed request. The notification screen says so. The rules below hold for the day a contract exists.

| State | Meaning |
|---|---|
| `Unpaired` | no paired session |
| `IntegrationPending` | the contract has no subscription |
| `Disabled` | the user has not enabled notifications |
| `PermissionRequired` | the native permission was not requested yet |
| `PermissionDenied` | the system refuses notifications |
| `Enabling` | a permission request or a subscription is running |
| `Enabled` | a subscription handle exists |

- The preference of the user, the native permission and the Platform subscription are separate facts.
- The native permission is requested only after the user selects Enable, only when a subscription is
  available, and only once. The screen then shows the answer of the system.
- When the permission is denied, the app opens the system settings once and does not ask again. Operation
  status keeps working, and the app does not claim that anything was delivered.
- A subscription needs a paired session, the user's choice, an available contract and the granted permission.
  The app never invents an endpoint, never sends a device token to an internal service, and never treats
  local polling as a subscription.
- Disabling, losing the capability, signing out, revocation and clearing local data remove the stored
  subscription handle. A result that arrives later is unsubscribed and never reused. Unpairing also clears
  the native notifications, so none of them can reopen a private status.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/notification/CompletionNotificationStoreTest.kt`,
`iosApp/RatatoskrTests/IosNotificationPermissionTests.swift`.

## Notifications about a capture

Android tells about the captures of this device. iOS posts no notification about them.

- The first is the acceptance. The run that sends the queue reads the open operations, every 15 minutes at the latest
  while the system lets it run. A new stage or percentage changes the same notification, without a sound and also
  when the status stays the same. A notification that the user removed does not come back for a stage.
- The end of the operation replaces it once and alerts again. Nothing changes it afterwards.
- The queue keeps the newest stage and percentage of each operation. A terminal status is final there too.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/operation/OperationProjectionTest.kt`,
`androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/notification/CaptureStatusNotificationTest.kt`.

## Content of a notification

- A local or remote notification contains only a generic Ratatoskr outcome, the stage and the percentage of the
  operation, and an immutable route with a validated operation id. A stage that is not a name of the contract
  (`[a-z][a-z0-9_]*`, at most 64 characters) is left out. The notification never contains a search query, URL, title, note, file name, provider identity,
  part of a result, credential or raw error.
- Opening it reads the operation with the current session. A missing operation and one that belongs to
  someone else look the same.

Tests: `androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/notification/CaptureStatusNotificationTest.kt`.
