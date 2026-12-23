# Mobile library and curation

The library of analyses on the phone: the recent list, full-text search, the reader, and the preview of notes,
favorites, collections and tags. A paired user sees it. Live Platform data and fixture data are always kept
apart.

## What is live and what is a fixture

- Live, from published contracts with generated types: the recent list, search and the read state.
- Fixture only, until public contracts exist: favorites, notes, collections, tags and full content. Fixture items
  are built in, fixed and held in memory. They reset when the app restarts.
- Every fixture screen says that it is a preview and is not synchronized. Changing fixture data sends no request
  to Platform, and the app makes no undeclared request for these fields.

## Recent list

- The list is `GET /v1/library/search` without a query, with a limit of 25. It needs a paired session and a
  current `library.search` capability. Without the capability the screen explains that the library is unavailable
  and sends nothing.
- Rows keep the order and the ids of Platform and show the supplied title, read state and snippet. The app does
  not invent a missing field and never shows another owner's data.
- The states are idle, loading, empty, content, unavailable, offline, re-pairing required and failed. When
  authorization cannot be recovered, the old rows disappear and the screen asks for pairing.
- A page is refused as a whole when its limit or offset differs from the request, an id is not a canonical UUID,
  a title is longer than 256 characters, a snippet is longer than 512, or a score is not a positive number.
- `429`, `503`, `504` and a missing answer count as offline.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/library/PlatformLibraryApiTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/library/LibraryListStoreTest.kt`,
`tooling/tests/platform_library_contract_test.sh`.

## Read state

- Marking an item read or unread needs a current `library.read_state` capability. The app sends the exact
  replacement with `PUT /v1/library/items/{id}/read-state`. One change runs at a time.
- The row changes only after Platform answers, and to the state that Platform returns. Nothing else changes.
- After a failure the row keeps its last confirmed state. When no answer arrived, the screen says that the
  outcome is unknown and asks the user to refresh before trying again.
- `403` and `404` both say that the analysis is no longer available.

## Search

- Search uses the same endpoint with a query and needs a current `library.search` capability. Without it the
  screen says that search is unavailable. It never shows fixture items as matches. The request names no tenant.
- The query is trimmed and has 1 to 512 Unicode characters. Any other query shows guidance and sends nothing.
- Results keep Platform's order and show the read state, snippet and score as supplied. They are labelled as live
  Platform results.
- A page has 25 items. The contract allows a limit of 1 to 100 and an offset of zero or more.
- The next page is requested only when Platform reports more, once at a time, and is added once.
- A changed query replaces the results. An answer for an earlier query or page changes nothing.
- The states are idle, invalid, loading, empty, content, unavailable, offline and re-pairing required. Offline
  keeps the query and offers a retry; the app never repeats a search by itself. When authorization cannot be
  recovered, no earlier result stays on the screen. An empty result shows no recent or fixture item instead.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/library/LibrarySearchStoreTest.kt`,
`androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/library/LibrarySearchUiTest.kt`.

## Reader

- For a fixture item the reader shows the title, summary, key points, text blocks, source, acquisition label,
  provider, completeness, warnings, tags, read state and favorite state.
- All text is shown as plain text. Markup in it never runs.
- The reader infers no provenance and no provider identity, and it leaves out a field that was not supplied.
- For a live item the reader shows its title and says that the full reader contract is integration pending. It
  never puts fixture content in its place. The read-state action stays on the list.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/library/LibraryReaderStoreTest.kt`,
`androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/library/LibraryUiTest.kt`.

## Fixture curation

- The user can switch a favorite, save a note of up to 2,000 Unicode characters, and add or remove an item in a
  collection or under a tag. Collections and tags show how many items they have, and a collection opens the list
  of its items.
- A change affects only the named field. The read state, favorite, note and other memberships stay as they were.
- Adding an item twice leaves one membership. An unknown item, collection or tag, or a note that is too long,
  changes nothing.
- A refused change leaves the last confirmed data on the screen. Known gap: the app shows no error message for a
  refused fixture change.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/library/FixtureUserContentRepositoryTest.kt`.
