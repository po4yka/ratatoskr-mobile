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
| `504` | unavailable, can be retried; Platform wrote nothing |
| no trustworthy answer | uncertain; the user needs a new code, because this one may be spent |

- Every failed answer stores nothing.
- Known defect: a failed new pairing on a paired device drops the credentials from memory, but the stored
  ones stay and are used again after a restart.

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
  failure leads to the failed state and keeps the stored credentials.
- Known defect: when the refresh and the recovery fail for a temporary reason, the waiting request is still
  reported as unauthorized. Its screen then asks for a new pairing, and a claimed capture moves to
  `AuthRequired`.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/identity/DeviceSessionManagerTest.kt`.

## Revocation and sign-out

- The device counts as revoked only when the refresh did not succeed and Platform also refuses the
  recovery with `401`. The app then erases all local data as `mobile-file-transfer-lifecycle.md` describes, and
  only after that shows that pairing is needed. No content or credential of the earlier account can be
  recovered. The app has to be restarted before a new pairing.
- Known gap: when that erasure fails, the app still shows that pairing is needed and does not report the
  failure. The marker stays, and the next start repeats the erasure.
- Signing out on this device deletes the credential record and the capability state. It keeps the queued
  captures and does not claim that Platform revoked anything. To delete the captures too, the user has to
  confirm clearing local data.

Tests: `androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/storage/AndroidLocalDataErasureInstrumentedTest.kt`.

## States

`SignedOut`, `Restoring`, `Pairing`, `Refreshing`, `Paired`, `RePairingRequired` and `Failed`. Only `Paired`
gives other parts of the app an owner.

## Capabilities

- After pairing, on restoring a stored session and after a recovery, the app reads `GET /v1/capabilities`.
  The result lives in memory and only for the current session. A recovery discards the earlier result first.
- The capability state is empty, loading, ready or stale. Only a ready document enables a feature. A document
  that could not be refreshed may be shown as stale context, but it enables nothing.
- A missing capability means that the feature is unavailable. An unfamiliar name enables nothing.
- The app sees the sorted names, the API version, the minimum mobile version and the services that Platform
  marks as stale.
- Names the app knows: `content.submit`, `vault.snapshots`, `social.x`, `social.instagram`, `social.threads`,
  `archive.chatgpt`, `archive.claude`, `library.search`, `library.read_state`, `telegram.integration` and
  `search`.
- GitHub support comes from the `github` service entry; see `mobile-github-catalog-actions.md`.
