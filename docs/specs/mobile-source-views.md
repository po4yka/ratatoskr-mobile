# Mobile source views

What the phone shows of the services behind Platform: the GitHub catalog, the saved posts of Threads, Instagram and X,
the archives of the exports of Claude and ChatGPT, and the way from a record to its analysis. The views only read.
They show live data or say why there is none, and never a fixture.

## Availability

- A view needs the section of its service in `services` of the capability document. The names are `github`,
  `threads`, `instagram`, `x`, `claude` and `chatgpt`. Without it the start screen has no entry.
- A stale section counts as there, because the read itself tells whether the service answers now. After a failed read of
  the capabilities the last document of this process still counts for these views, unlike for every other feature.
- When no document was read, the view says that Ratatoskr has not said what it offers, and sends no request.
- A view that was opened before its access is there reads as soon as the access comes.
- The end of the pairing removes everything that was read. An answer that comes after it is dropped.

## Reading

- A list grows by the `next_cursor` of the server. "Load more" adds the next page behind the ones that are there.
- A failed page leaves the pages before it and can be tried again. After a `400` the next try starts from the
  beginning.
- A new question, for example another filter, starts from nothing. A late answer to the question before is dropped.
- Opening a view from the start screen, or a record from its list, reads it again. What is there stays visible until
  the answer comes. Going back to a list shows it as it was.
- An id forms a path only when it has the canonical form of a UUID, of any version. An answer that breaks the pinned
  contract, or that is another record than the asked one, is a failure.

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

- A record looks up its analysis with `GET /v1/library/sources/{family}/{source_id}/analysis` and opens the reader of
  the library. The family of a repository is `repository`, of a post `social`, of a conversation
  `ai_archive_conversation` and of a project `ai_archive_project`.
- `404` means that the library has no analysis of the source.
- The lookup needs the capability `library.search`. Without it the app says that the library is not offered, and sends
  no request.

## GitHub catalog

- `GET /v1/gh/account` gives the login, the state, the permissions that the token lacks or that could not be checked,
  and the last run of three synchronizations. For each run the app shows its end, the reason of a failure and what it
  left out. When the run did not complete, it also shows the last one that did.
- With `reauthorization_required` the app names the command `reconnect-pat` of the operator. A `404` means that no
  account is connected, and the app names `connect-pat`. There is no form for a token.
- `GET /v1/gh/repositories` gives the repositories. The filters are the relation (`starred` or `tracked`) and one star
  list. The choice holds the first 100 star lists.
- An empty catalog, a filter without a match and a star list that is gone have different texts.
- One repository shows the relation, the star lists, the times, what GitHub said with the time of that state, and the
  newest analysis request.
- The view has no control for a star or for tracking and does not lead to one. The actions belong to the detail that a
  repository link opens, see `mobile-github-catalog-actions.md`.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/github/GithubCatalogTest.kt`,
`androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/github/GithubCatalogUiTest.kt`.

## Threads, Instagram and X

- The services have the same two reads, `GET /v1/{service}/posts` and `GET /v1/{service}/posts/{source_id}`. Threads
  and Instagram also have `GET /v1/{service}/data-exports`. The view of X does not ask for exports.
- A post has no title. Its author and the time when it was collected stand in, and a post without an author says so.
- An entry shows the start of the text, how the post was saved and the last known availability at the service. Without
  a text it says "Saved without its text."
- The page of a post without a text also says how to add it: open the post in a browser with the extension and click
  the extension. When only the link was saved and nobody has read the post, the page says that too.
- One post shows the whole text, its address, the author as not confirmed, how and why the post is in the archive, and
  what the last check at the service found and when. Instagram also gives the media and whether the archive has the
  file. Threads also gives the posts that a post refers to.
- The address can be opened in the browser only when it is one of the web. Another one is shown and leads nowhere.
- No text says that a post is in the Saved list of the service now, because no read knows it.
- The posts of X are bookmarks and captures in one list. A bookmark is a post with the member `bookmark`, and its
  entry says "Your bookmark at X". A post that is both is two entries, because the service keeps two records.
- The title of a bookmark says what its time is: "published" with the time of the post, or "found" with the start of
  the scan when the time of the post is not known. The page calls the time of collection "Start of the scan", says
  that X does not tell when the bookmark was saved, and gives the times when a scan saw it first, last and as removed.
  No text calls one of these times the time of saving.
- A bookmark that a scan saw as removed stays in the list and says that it is gone from the bookmarks.
- The author of a bookmark comes from X, so the page does not call it unconfirmed. The page of a post of X shows when
  it was published, or that this is not known.
- The data exports show only when there is one or their read failed. An export shows its state, its arrival, its size,
  a failure, what the import found and the comparison with the saved posts. The disclaimer of the service always
  stands with the counts of the comparison. There is no upload for them.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/social/SocialArchiveTest.kt`,
`androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/social/SocialArchiveUiTest.kt`.

## Claude and ChatGPT

- `GET /v1/{service}/conversations`, `projects` and `imports` give the lists of both services. A project narrows the
  conversations. The choice of a project holds the first 100. Both services have the same screens.
- Only Claude has Artifacts, `GET /v1/claude/artifacts`, which a conversation narrows. The app has no way to them from
  ChatGPT and asks for none.
- Only Claude says whether a record is in its latest export, and the app shows it. A record without a title is called
  untitled.
- An export of ChatGPT can come without projects. The empty list says so and is no failure.
- Every text comes from other people or from a model. It is shown as text, also when an Artifact is HTML or SVG: the app
  runs none of them.
- The user uploads an export in the web client, or the Export Agent on the Mac of the user sends it. The empty list of
  conversations and the list of imports say so.
- This app has no upload: Platform refuses its session with `404` and never gives it the capabilities `ai_archives.*`.
  No view needs them. The section of the service alone offers its archive.

One conversation shows its times, the number of messages in all branches, the way to its project, and its messages.
One of Claude also shows its state there and the way to its Artifacts.

- Messages with the same parent are alternatives. The app shows one branch, and at each fork first the newest message.
  "Previous alternative" and "Next alternative" choose another one. The app says how many loaded messages are in other
  branches.
- "Load more" keeps the branch that is shown, also when a newer alternative comes.
- A conversation of ChatGPT names the last message of the branch that ChatGPT showed, and opens on that branch. The
  branch can be on a later page than an older alternative, so the app loads page after page, 100 messages each, until
  that message is there. Meanwhile it shows only how many messages are loaded. After a failed page it shows what is
  there, says that this can be another branch, and offers another try. A choice of the reader comes before the branch
  of ChatGPT. When the service names no message, or one that the archive does not have, the newest message counts as
  for Claude.
- Only the messages near the screen are drawn, so a long branch scrolls to its end without a stop. What the reader
  unfolded and the texts that were loaded stay until the conversation is left.
- A place in the messages that the service does not know any more is a `400`, and the next try starts from the first
  page.
- An export without any parent is one line. A message whose parent is not loaded is an alternative for the start.
- Parts of the kinds `text` and `markdown` are open. Every other part is folded under its kind and its name, for
  example the standing instructions (`context`) and the attached files (`attachment`) of ChatGPT.
- A part that did not fit the answer of its message is loaded alone.

One project shows its description, its instructions, and how many conversations it has. One of Claude also shows the
number of its knowledge documents. No read gives their text, and the app says so. One Artifact shows its facts, where
it was made, its versions with the newest first, and the text of one version. Without a text the app says whether the
archive has none or the stored bytes are no text.

A long text loads page by page. After a `400` the text has changed, and the next try reads it from its start.

An import shows its state, its size, when it arrived and ended, how much was read, the warnings, for Claude the files
that are not proven to have arrived, and every count that is not zero. Without a report the app says so.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/archive/AiArchiveTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/archive/ChatGptArchiveTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/archive/ArchiveBranchTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/archive/ArchiveReadingsTest.kt`,
`androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/archive/AiArchiveUiTest.kt`.
