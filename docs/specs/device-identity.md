# Device identity

How the app pairs one installation with Platform, keeps its credentials, renews the session, and learns what
the session may do. The user sees it on the pairing screen; every other part of the app depends on it.

## Pairing

- The user enters the HTTPS origin of Platform, a pairing code and an optional device name. The app sends
  `POST /v1/devices/pair` with the kind `mobile`.
- The origin must be a plain HTTPS origin, without a path, query, fragment or user information. Any other
  origin is refused before the code or a credential is sent.
- The device root secret and the first access and refresh credentials are stored together, bound to the
  origin, before the app reports that it is paired.
- No credential value appears in diagnostics.

| Answer | Result |
|---|---|
| `201` | paired |
| `400` | validation failure |
| `401` | pairing refused; an unknown, expired, used, replaced or wrong-kind code all look the same |
| `429`, `504` or another `5xx` | unavailable, can be retried |
| no trustworthy answer | uncertain; the user needs a new code, because this one may be spent |

- Every failed answer stores nothing.
- After a successful pairing the captures of this account that waited for an authorization are sent; see
  `capture-queue.md`.
- A failed new pairing on a paired device changes nothing: the device stays paired with its credentials and
  capabilities, and the session screen shows why the new pairing failed. The same holds when the new
  credentials cannot be stored.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/identity/PlatformIdentityApiTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/identity/DeviceIdentityStoreTest.kt`.

## Credential storage

- The whole credential set is one record. It is replaced or deleted as a whole.
- Android stores only ciphertext in app preferences, encrypted with AES-256-GCM. The key stays in the Android
  Keystore, and the app is excluded from backup.
- iOS stores the record in the Keychain. It is readable after the first unlock, bound to the device and not
  synchronized.
- When the record is damaged or cannot be read, the app enters a safe failed state. It has no
  authorization, and it neither shows nor uses any part of the record.

Tests: `shared/src/androidDeviceTest/kotlin/com/ratatoskr/mobile/identity/AndroidKeystoreCredentialStorageTest.kt`,
`iosApp/RatatoskrTests/IosKeychainCredentialStorageTests.swift`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/identity/CredentialRecordCodecTest.kt`.

## Session refresh and recovery

- Refresh (`POST /v1/sessions/refresh`) and recovery (`POST /v1/sessions/device`) run one at a time. Several
  callers that need a new session cause one refresh, and all get the same result.
- A refresh credential is sent at most once. Before sending it, the app marks it as unusable in storage, so a
  crash cannot cause a second use.
- On success the new access and refresh credentials are stored together before anyone can use them. The
  origin, user, device and root secret stay the same.
- After any failed refresh, including an uncertain one, the app makes one recovery with the stored device id
  and root secret. The recovered session must belong to the same user and device.
- When recovery succeeds, the device stays paired. A refused recovery proves revocation. Any other recovery
  failure keeps the stored credentials.
- No answer, `429`, `504` and another `5xx` are temporary. After such a recovery failure the device stays
  paired, and the next request makes a new recovery. Any other failure, such as an unreadable answer, leads to
  the failed state.
- The waiting request counts as unauthorized only when the revocation is proven. After every other failure it
  ends as unavailable and can be retried: a screen offers a retry, and a claimed capture moves to `RetryWait`.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/identity/DeviceSessionManagerTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/submission/CaptureSubmissionCoordinatorTest.kt`.

## Revocation and sign-out

- The device counts as revoked only when the refresh did not succeed and Platform also refuses the
  recovery with `401`. The app then erases all local data as `mobile-file-transfer-lifecycle.md` describes, and
  only after that shows that pairing is needed. No content or credential of the earlier account can be
  recovered. The app has to be restarted before a new pairing.
- When that erasure fails, the app shows that some local data could not be erased and that the next start
  repeats the erasure. It has no authorization in this state. The erasure marker stays; when the marker itself
  could not be written, the credential record stays, so the next start proves the revocation again.
- Known gap: when the repeated erasure at the start of the app fails too, the app stops there without a
  message, because no store may open on data that has to go.
- Signing out on this device deletes the credential record and the capability state. It keeps the queued
  captures and does not claim that Platform revoked anything. To delete the captures too, the user has to
  confirm clearing local data.

Tests: `androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/storage/AndroidLocalDataErasureInstrumentedTest.kt`.

## States

`SignedOut`, `Restoring`, `Pairing`, `Refreshing`, `Paired`, `RePairingRequired`, `ErasureIncomplete` and
`Failed`. Only `Paired` gives other parts of the app an owner.

## Capabilities

- After pairing, on restoring a stored session and after a recovery, the app reads `GET /v1/capabilities`. A submission
  run that has work reads it too when no document is ready; see `capture-queue.md`.
  The result lives in memory and only for the current session. A recovery discards the earlier result first.
- The capability state is empty, loading, ready or stale. Only a ready document enables a feature. A document
  that could not be refreshed may be shown as stale context, but it enables nothing except the reads of
  `mobile-source-views.md`.
- A missing capability means that the feature is unavailable. An unfamiliar name enables nothing.
- The app sees the sorted names, the API version, the minimum mobile version and the services that Platform
  marks as stale.
- Names the app knows: `content.submit`, `content.submit_file`, `vault.snapshots`, `social.x`, `social.instagram`, `social.threads`,
  `archive.chatgpt`, `archive.claude`, `library.search`, `library.read_state`, `telegram.integration` and
  `search`.
- The GitHub catalog needs only a `github` service entry; see `mobile-source-views.md`. The GitHub actions also need the
  document of that entry; see `mobile-github-catalog-actions.md`.
