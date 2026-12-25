# Mobile GitHub repository and actions

The detail of one GitHub repository, and the actions metadata, track and star. A paired user sees it when Platform
offers GitHub support. A repository link opens it. The list of the repositories is another view that only reads, see
`mobile-source-views.md`.

## Availability

- GitHub is available only while the device is paired and the current capability document has exactly one
  `github` service entry that is not stale and has an observation time.
- That entry holds exactly the keys `repository_preview`, which must be `true`, and `repository_actions`, a list
  of known actions without repeats. Any other shape means unavailable.
- While the session is renewed or the capabilities are read again, the last availability stays.
- Otherwise the screen shows that pairing is needed or that GitHub is unavailable, and offers no action.

## Repository detail

- Opening a repository sends `POST /v1/gh/repositories/preview` to Platform with its canonical
  `https://github.com/<owner>/<name>` address. The app never calls GitHub directly and follows no redirect.
- A `401` causes one session refresh and one more request. Proven revocation erases the local session and leads
  to re-pairing.
- `429`, `503`, `504` and a missing answer count as temporary, other failures do not. The screen has no retry
  button for either: the user opens the repository again.
- When another repository opens, a late answer for the one before is dropped, and so is an answer that comes after the
  access ended.
- The detail shows the name, the canonical address, the star count, and the description, language and connected
  account when present. The account is an opaque reference.
- The answer must fit the pinned contract, or the screen says that Platform returned an invalid response and
  offers no action. This covers:
  - an answer over 65,536 characters, or an unknown or missing member
  - a repository id that is not positive, an invalid name or address, or an address other than the requested one
  - a negative star count, or an unsafe description, language or account reference
  - an unknown or repeated action, or an action that the current capability does not list
  - the star action without a connected account

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/github/GithubContractCodecTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/github/PlatformGithubApiTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/github/GithubLateAnswerTest.kt`,
`androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/github/GithubDetailUiTest.kt`,
`tooling/tests/github_contract_fixture_test.sh`.

## Confirmation

- `metadata` refreshes catalog metadata and is sent at once.
- `track` and `star` first open a confirmation. Nothing is sent before the user confirms.
- The track text names the repository. It says that Ratatoskr requests desired backup tracking, that this is
  not a completed backup, and that nothing is written to GitHub.
- The star text names the repository and the connected account. It says that a star is written on GitHub, that
  metadata is updated, and that desired backup tracking is requested.
- A confirmation is used once, and only while the repository, the account, the offered actions and the current
  capability are unchanged. Cancelling, confirming twice, an older confirmation and a changed context send
  nothing.
- While an action runs or a confirmation is open, no other action can start.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/github/GithubConfirmationStoreTest.kt`.

## Sending an action

- The request is `POST /v1/gh/repositories/actions`. It holds the mode, the exact target from the preview, one
  opaque confirmation reference (`mobile-confirmation:<uuid>`) and one idempotency key
  (`mobile-github-action.<uuid>`). The account reference is included for `star` only.
- It never holds a GitHub token, a provider error text, a policy or hidden content.
- When no answer arrives, the outcome is unknown. The user can retry, and the retry sends the same request with
  the same key. When the context has changed, the retry is no longer offered.
- The answer of an action that was sent is shown also after a session refresh, and when GitHub is not available any more
  when it comes. The screen then offers no action. The end of the pairing drops the answer, and
  so does a newer action: an earlier answer never ends the action that runs now.

## Outcome

An answer has an overall result and three parts, each shown on its own.

| Part | Good result |
|---|---|
| `metadata` | `succeeded` or `already_applied` |
| `provider_star` | `succeeded` or `already_applied` |
| `desired_backup` | `accepted` or `already_applied` |

| Other result | Allowed reasons |
|---|---|
| `refused` | `not_authorized`, `account_required`, `account_selection_required`, `scope_missing`, `target_changed` |
| `failed` | `dependency_unavailable`, `provider_unavailable`, `outcome_unknown`, `catalog_persistence_failed`, `policy_publication_failed` |
| `skipped` | `not_applicable`, `prerequisite_failed` |

- The overall result must follow from the parts: `partial` when something succeeded and something was refused or
  failed, `succeeded` when something succeeded and nothing was refused or failed, and `failed` otherwise. An
  answer that contradicts its parts is refused as invalid and is not replaced by a guess.
- An accepted desired backup is shown as "Desired backup policy accepted for publication". It is never shown as a
  completed backup.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/github/GithubActionOutcomeStoreTest.kt`.

## Platform shells

Android and iOS show the same shared screens for every state. This feature adds no GitHub credential store, no
direct provider request, no Android permission, no iOS entitlement and no screen of its own per platform.
