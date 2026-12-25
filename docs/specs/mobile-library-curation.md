# Mobile library and curation

The library of analyses on the phone: the recent list, full-text search, the reader with the document, the
favorite, the read state, tags and collections. A paired user sees it.

Everything on these screens comes from Platform through published contracts with generated types. The app holds
no built-in content. Notes on an analysis, social posts and AI archives have no public route, so the app has no
screen for them. Every request under `/v1/library` needs a paired session and a current `library.search`
capability; without them the screen says so and nothing is sent.

An answer counts only for the question that is still open. When the pairing ends, when the query changes or when
another analysis opens, an answer to an earlier question shows nothing, also when it comes at that same moment.

Test: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/library/LibraryLateAnswerTest.kt`.

## Recent list

- The list is `GET /v1/library/search` without a query, with a limit of 25. It needs a paired session and a
  current `library.search` capability. Without the capability the screen explains that the library is unavailable
  and sends nothing.
- Rows keep the order and the ids of Platform and show the supplied title, read state and snippet. The app does
  not invent a missing field and never shows another owner's data. In a snippet the matched words, which Platform
  marks with `<b>`, are bold. Any other markup is shown as text.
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
- The list and the reader both offer the change. The row changes only after Platform answers, and to the state that Platform returns. Nothing else changes.
- After a failure the row keeps its last confirmed state. When no answer arrived, the screen says that the
  outcome is unknown and asks the user to refresh before trying again.
- `403` and `404` both say that the analysis is no longer available.

## Search

- Search uses the same endpoint with a query and needs a current `library.search` capability. Without it the
  screen says that search is unavailable. The request names no tenant.
- The query is trimmed and has 1 to 512 Unicode characters. Any other query shows guidance and sends nothing.
- Results keep Platform's order and show the read state, snippet and score as supplied. They are labelled as live
  Platform results.
- A page has 25 items. The contract allows a limit of 1 to 100 and an offset of zero or more.
- The next page is requested only when Platform reports more, once at a time, and is added once.
- A changed query replaces the results. An answer for an earlier query or page changes nothing.
- The states are idle, invalid, loading, empty, content, unavailable, offline and re-pairing required. Offline
  keeps the query and offers a retry; the app never repeats a search by itself. When authorization cannot be
  recovered, no earlier result stays on the screen. An empty result shows no recent item instead.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/library/LibrarySearchStoreTest.kt`,
`androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/library/LibrarySearchUiTest.kt`.

## Reader

- Opening an analysis reads `GET /v1/library/items/{id}`, then the first page of
  `GET /v1/library/items/{id}/document`. When the document cannot be read, the analysis stays on the screen.
- The analysis shows the title, the source address as text, the provider, the model and the time, the summary,
  and what its version has: key points, decisions, topics and the text that the analysis stands on. A version of
  the result that the app does not know is named as such, and the document is still shown.
- The screen says when a post had little text of its own, and when a repository had no README.
- The citations of an analysis are not shown.
- The document continues page by page when the user asks. A page starts at the `next_offset` of the page before.
  A block that Platform split across entries or pages is shown as one block.
- The blocks are heading, paragraph, quote, list, code, table, message and Markdown. A Markdown block shows its
  source text. A block of an unknown kind shows its text, or says that this version of the app cannot show it.
- All text is inert. Markup never runs, and an address in the text is neither a link nor opened.
- The source address is shown in full. When it is an `http` or `https` address, a button gives it to the system,
  which opens it outside the app, normally in the browser. Nothing opens without that tap. Every other scheme
  stays text, and so does an address with a user part, white space, a control character or a backslash.
- When Android has no app for the address, the screen says so.
- The document says from where the analysis did not see the text, and from where it saw the text again.
- An answer for another analysis, a page that does not advance, or an id that is not a canonical UUID is refused.
- The states are loading, content, not found, offline, unavailable, re-pairing required and failed. Offline
  offers a retry.
- Going back returns to the screen that opened the analysis.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/library/AnalysisContentTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/library/SourceAddressTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/library/LibraryReaderStoreTest.kt`,
`androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/library/LibraryUiTest.kt`.

## Favorite, tags and collections

- In the reader the user can set or remove the favorite, add and remove a tag, create a tag and add it at once,
  and add the analysis to a collection. The reader makes one change to the analysis at a time.
- The tag list and the collection list show the names and the number of items. The user can create, rename and
  delete there, and open the items. A collection also offers to remove an item. The lists make one change at a
  time.
- Lists are read in pages of 100, and the next page only when the user asks.
- The screen changes only after Platform confirmed the change. A failed change keeps the confirmed data and shows
  a sentence. When no answer arrived, the sentence says that the outcome is unknown.
- Deleting a tag or a collection needs a confirmation, which says that the analyses stay.
- A tag name has 1 to 128 Unicode characters and a collection name 1 to 256, after spaces at both ends are
  removed, and no U+0000. Another name is refused on the phone.
- Platform refuses a name that is already used and more than 100 tags on one analysis. The screen names both.
- When a tag, a collection or an item is gone, the screen says so and reads the lists again.
- When creating a tag succeeds and adding it fails, the tag exists and the screen shows the failure.
- When the pairing ends, the app removes the recent list, the tags, the collections, their items, the open
  analysis and the last search, also from a screen that is open. That screen asks for pairing.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/library/LibraryOrganizeStoreTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/library/LibraryReaderStoreTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/library/PlatformLibraryApiTest.kt`.
