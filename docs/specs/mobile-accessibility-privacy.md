# Mobile accessibility and privacy

Rules for every screen of the app, for its English and Russian text, and for its diagnostics. They protect users
of assistive technology and keep private content out of logs.

## Accessibility

- Every control has a unique accessible name, a role and an enabled or disabled state, and a selected or checked
  state where it has one. This covers search, navigation, notification settings, read state, favorites,
  collections, tags, retries, confirmations and destructive actions.
- A change of state is announced. Headings, progress, errors and partial results can be found in a logical focus
  order.
- Color or motion is never the only carrier of a meaning. The notification state, for example, is always given as
  text.
- A search result names its title and its read state. The search field, the retry and the next-page action have
  names. The search field comes before the actions.
- Text scales with the Android font scale and iOS Dynamic Type without cutting off an essential action.
- A shared control is at least 48 dp high. A native iOS control is at least 44 pt.
- Contrast is at least 4.5:1 for normal text, and 3:1 for large text and for controls.
- An important state change stays understandable with reduced motion.
- Known gaps: the text fields on the pairing screen, in the GitHub search and for a fixture note have a visible
  label but no accessible name. Operation rows, GitHub repository rows and the buttons of the share review have no
  button role.

Tests: `androidApp/src/androidTest/kotlin/com/ratatoskr/mobile/accessibility/AccessibilityUiTest.kt`,
`shared/src/commonTest/kotlin/com/ratatoskr/mobile/presentation/AccessiblePaletteTest.kt`.

## English and Russian

- The text for search, link routes and notifications comes from one catalog in which every entry has an English
  and a Russian value. The app uses Russian when the first system language is Russian, and English otherwise.
- Both languages keep the difference between unavailable, offline, permission denied, integration pending,
  completed, partial, failed and destructive actions. Neither is cut in the tested phone layout.
- The pairing, share review, library list and reader, operations, GitHub and local storage screens are in English
  only.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/presentation/MobileStringsTest.kt`.

## Diagnostics

- A diagnostic record holds one event and one outcome from closed lists, and nothing else.
  - Events: `SearchRequested`, `SearchCompleted`, `LinkAccepted`, `LinkRejected`, `NotificationStateChanged`,
    `OperationRefreshFailed`.
  - Outcomes: `Started`, `Succeeded`, `Rejected`, `Unavailable`.
- Diagnostics, logs, metric labels, breadcrumbs and crash data never contain a search query, URL, title, note, file
  name, collection or tag name, provider user name, document, analysis or operation id, device or subscription
  token, authorization, response body or raw backend error.
- The app contains no crash-reporting SDK.
- A source gate refuses direct platform logging, standard output, raw exception reports and free-form breadcrumbs
  in production code. Only `MobileDiagnostics.kt` may write to the logger, and its record may not gain a content
  field.

Tests: `shared/src/commonTest/kotlin/com/ratatoskr/mobile/diagnostics/MobileDiagnosticsTest.kt`,
`tooling/tests/privacy_source_gate_test.sh`.

## Evidence

- `docs/ACCESSIBILITY_PRIVACY_CHECKLIST.md` records the inspected screens, the automated checks, the emulator and
  simulator used, the findings and what is still open.
- Repository, emulator and simulator checks do not prove VoiceOver or TalkBack on a physical device, a deployed
  domain association, push delivery, a live Platform subscription, signing or store review. The checklist lists
  these as not verified.
