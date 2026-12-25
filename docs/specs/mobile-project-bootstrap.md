# Mobile project foundation

What the repository builds, which part of the code owns what, how contracts are pinned, and what CI checks.
Developers of this repository see it.

## Shared module and shells

- `shared` holds the Compose screens, the entry point `RatatoskrApp`, the generated public Platform types, the
  session and capability state, and the queue. Both shells use the same entry point and the same state. Neither
  has its own copy of pairing or session logic.
- `androidApp` builds a debug app and gives the shared code a credential store based on the Android Keystore.
- `iosApp` builds an app for the iOS Simulator without signing, with the Share Extension embedded. It links the
  shared framework and gives the shared code a Keychain store that is bound to the device and not synchronized.
- Both stores implement the same interface and pass the same round trip with credentials bound to an origin.
- The shared tests run on Android and on the iOS Simulator. A synthetic Platform response decodes to the same
  values on both.
- Each build works from a clean checkout with the pinned tools and the commands in `DEVELOPMENT.md`.

Tests: `tooling/tests/bootstrap_structure_test.sh`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/api/GeneratedContractSmokeTest.kt`.

## Ownership

`docs/adr/0001-kmp-boundary.md` is the accepted decision.

- Shared code owns the Compose presentation, navigation and state, the public API models and client, and the queue
  rules.
- Native code owns the operating-system lifecycle, share integration, secure storage, background scheduling, file
  access, notifications and platform accessibility.

Tests: `tooling/tests/architecture_boundary_test.sh`.

## Pinned contracts

- `contracts/platform-openapi.lock.json` records the exact Platform revision and the SHA-256 digest of the
  committed public OpenAPI document. The GitHub and blob-transfer contracts have their own lock files.
- The Kotlin types are generated from the pinned document. Two runs give the same bytes as the committed files.
- `tooling/contracts/check.sh` fails when the document does not match its recorded digest, or when a generated file
  differs from the generator's output, and names the mismatch.

Tests: `tooling/tests/contract_drift_test.sh`, `tooling/tests/blob_transfer_contract_drift_test.sh`,
`tooling/tests/github_contract_fixture_test.sh`.

## CI gate

The workflow is `.github/workflows/ci.yml`. It needs no signing secret and no private capture. Release builds have
their own workflows; see `mobile-release-builds.md`.

| Area | What runs |
|---|---|
| Lint | Kotlin and Swift |
| Contracts | drift checks with mutations for the Platform and blob-transfer contracts, and the fixtures of GitHub |
| Shared tests on Android and iOS | identity, generated contracts, capture model, queue, retry, projection, share staging, submission, operation status, library, search, curation, reader, routing, notifications, text, contrast, diagnostics, GitHub, resumable transfer, retention, scheduling and erasure |
| Local database | the current schema is created and opened again on Android and iOS |
| Android emulator | share target, deep links, WorkManager jobs, file staging, Keystore, erasure, notifications, screens and a smoke run |
| iOS Simulator | share parsing, App Group handoff, entitlements, Keychain, scheduling, erasure, status, routing and a smoke run |
| Builds | the Android debug app and the unsigned iOS Simulator app with its extension |

- `tooling/tests/gate_parity_test.sh` compares `DEVELOPMENT.md` with the workflow. It fails and names the missing
  command or test when one of them leaves out a required part. No required suite can be dropped from one side.
- Every CI run restores the dependencies from the cache of `main`, and only a run on `main` saves one. The key covers
  the files that name a version. After a change of a version the last cache of `main` is used, and only what is
  missing is downloaded.
- CI keeps the Android and iOS test reports. When an instrumentation test fails, the log names the class, the test
  and the first lines of the message.

## Limits of the evidence

- An emulator, a simulator and the test receiver are named as such. Their reports are never described as proof for
  the live Platform, a physical device, guaranteed background execution, a provider, signing or a store.
