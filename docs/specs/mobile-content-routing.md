# Mobile content routing

Which links open which screen in the app. It covers custom-scheme links, HTTPS app links and the screens they
reach. The user meets it when a Ratatoskr link opens the app.

## Accepted links

One shared parser handles every link on both platforms. A link matches one of these forms exactly, or it is
refused.

| Link | Screen |
|---|---|
| `ratatoskr://library/analyses/<uuid>` | article reader |
| `ratatoskr://library/social/<provider>/<uuid>` | social reader; `x`, `instagram` or `threads` |
| `ratatoskr://library/ai-archives/<provider>/<uuid>` | AI-archive reader; `chatgpt` or `claude` |
| `https://<host>/analyses/<uuid>` | article reader |
| `https://<host>/collections/<slug>` | collection |
| `https://<host>/repos/<owner>/<name>` | GitHub repository |

- A UUID is lowercase and canonical.
- A collection slug has 1 to 64 lowercase letters, digits or inner hyphens.
- A repository owner has 1 to 39 characters of the same kind. A repository name has 1 to 100, and may also
  contain inner `.` and `_`.
- The host is one that the build configuration names, compared exactly.

## Refused links

- Refused: another scheme or host, upper case in the scheme or host, user information, a port, a query, a
  fragment, percent encoding, dot segments, an empty or extra segment, a Unicode lookalike host, an unknown
  provider or source family, and an invalid id, slug, owner or name.
- Every refusal gives the same invalid-link result. It causes no repository read and no network request, and the
  current screen does not change.
- A link carries only the identity of a destination. It never carries a title, query, note, token, result text
  or provider credential.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/library/ContentRouteTableTest.kt`.

## What a valid link opens

- The source family, the provider and the id are passed on unchanged. Content of one family is never shown as
  content of another.
- An accepted link does not prove that the content exists or belongs to the user. The destination decides that:
  - The social and AI-archive readers show only the built-in fixture items, because Platform has no public read
    contract for them. They show the provider, the source, how the item was acquired or imported, its
    completeness and its blocks in order. They never infer a native Saved state, the provider's authority or a
    complete archive.
  - A valid id without a matching item shows "This content is unavailable". The app makes no request, guesses
    no endpoint and does not open the external source as if it were archived.
  - An article link opens a fixture article, or an item that the list or the search has already loaded; the reader
    then says that the full content is integration pending. Any other id shows the same unavailable text.
  - A collection shows a fixture collection, or says that it is integration pending or unavailable.
  - A repository opens the GitHub detail of `mobile-github-catalog-actions.md`.
- A link that starts the app and a link that reaches a running app open the same screen, without a second read
  when the screen is redrawn.

Tests: `androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/library/LibraryDeepLinkIntentTest.kt`,
`iosApp/RatatoskrTests/IosLibraryRoutingTests.swift`.

## Native declarations

- Android and iOS pass the original link text to the shared parser. They do not decode it or guess a provider.
- The host comes from the build: the Gradle property `ratatoskr.linkHost` on Android and `RATATOSKR_LINK_HOST`
  on iOS. The default `links.ratatoskr.test` is synthetic.
- Android declares verified app links for `/analyses/`, `/collections/` and `/repos/`. iOS declares the host as
  an associated domain.
- The app must not be described as domain-verified until the deployed Android and Apple association files were
  observed for the signed app ids. Tests with the synthetic host do not prove it.

Tests: `androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/library/AndroidAppLinkIntentTest.kt`,
`tooling/tests/app_link_shell_test.sh`, `tooling/tests/ios_share_entitlements_test.sh`.

## Operation notifications

A notification about an operation does not use these links. It carries only a validated operation id; see
`mobile-operation-status.md`. The authenticated read decides whether anything is shown.
