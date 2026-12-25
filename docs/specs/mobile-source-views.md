# Mobile source views

What the phone shows of the services behind Platform: the GitHub catalog, its account, its repositories and the way
from a repository to its analysis. The views only read. They show live data or say why there is none, and never a
fixture.

## Availability

- A view needs the section of its service in `services` of the capability document. For GitHub the name is `github`.
  Without it the start screen has no entry.
- A stale section counts as there, because the read itself tells whether the service answers now. After a failed read of
  the capabilities the last document of this process still counts for these views, unlike for every other feature.
- When no document was read, the view says that Ratatoskr has not said what it offers, and sends no request.
- A view that was opened before its access is there reads as soon as the access comes.
- The end of the pairing removes everything that was read. An answer that comes after it is dropped.

## Reading

- A list grows by the `next_cursor` of the server. "Load more" adds the next page behind the ones that are there.
- A failed page leaves the pages before it and can be tried again. After a `400` the next try starts from the beginning.
- A new question, for example another filter, starts from nothing. A late answer to the question before is dropped.
- Opening a view from the start screen, or a record from its list, reads it again. What is there stays visible until the
  answer comes. Going back to a list shows it as it was.
- An id forms a path only when it is a canonical UUID. An answer that breaks the pinned contract, or that is another
  record than the asked one, is a failure.

| Answer | The app says | Another try |
|---|---|---|
| `401` after one session refresh | pair this device again | no |
| `404` | the text of the view for a missing record | no |
| `429` | too many requests | yes |
| `502`, `503` | the service does not answer now | yes |
| `504` | the service did not answer in time | yes |
| no answer | Ratatoskr could not be reached | yes |
| any other | this could not be loaded | yes |

- Names, descriptions and list names are text of other people. They are shown as plain text.
- A value that the app does not know, for example of `status` or `failure_code`, is shown as it is.
- A missing value is shown as not known, never as zero. Times are in UTC, to the minute.
- The texts are in English and Russian.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/source/SourceStoreTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/source/SourceRequestsTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/identity/SessionAccessTest.kt`.

## The way to the analysis

- A record looks up its analysis with `GET /v1/library/sources/{family}/{source_id}/analysis` and opens the reader of the
  library. The family of a repository is `repository`.
- `404` means that the library has no analysis of the source.
- The lookup needs the capability `library.search`. Without it the app says that the library is not offered, and sends no
  request.

## GitHub catalog

- `GET /v1/gh/account` gives the login, the state, the permissions that the token lacks or that could not be checked, and
  the last run of three synchronizations. For each run the app shows its end, the reason of a failure and what it left
  out. When the run did not complete, it also shows the last one that did.
- With `reauthorization_required` the app names the command `reconnect-pat` of the operator. A `404` means that no account
  is connected, and the app names `connect-pat`. There is no form for a token.
- `GET /v1/gh/repositories` gives the repositories. The filters are the relation (`starred` or `tracked`) and one star
  list. The choice holds the first 100 star lists.
- An empty catalog, a filter without a match and a star list that is gone have different texts.
- One repository shows the relation, the star lists, the times, what GitHub said with the time of that state, and the
  newest analysis request.
- The view has no control for a star or for tracking and does not lead to one. The actions belong to the detail that a
  repository link opens, see `mobile-github-catalog-actions.md`.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/github/GithubCatalogTest.kt`,
`androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/github/GithubCatalogUiTest.kt`.
