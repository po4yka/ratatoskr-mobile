# Mobile release builds

How a signed Android app and a TestFlight build are made. The owner starts both by hand. The steps for the owner
are in `docs/RELEASE.md`.

## Rules for both

- `.github/workflows/release-android.yml` and `.github/workflows/release-ios.yml` have one trigger,
  `workflow_dispatch`. A pull request, a push, a tag and a schedule start neither.
- A release comes from `main` only. The version has the form `1.2.3`; anything else is refused before the build.
- Signing values are secrets of the GitHub environments `android-release` and `ios-release`. Only a job that names
  the environment can read them. `ci.yml` reads no secret.
- When a value is missing, the job stops and names what is missing. It never prints a value.
- The build does not use a cache that another workflow run wrote.
- The link host comes from the repository variable `RATATOSKR_LINK_HOST`. Without it the build has the synthetic
  host `links.ratatoskr.test`, and HTTPS links do not open the app.

## Android

- The first job builds the APK and has no secret, because Gradle runs plugins from others. The second job signs the
  APK with `apksigner`, verifies it and prints the digest of the certificate. The third job creates the draft.
- The missing-value check runs in the second job, after the build.
- The version code is the run number of the workflow, so a later run has a higher code.
- The result is a draft GitHub release `v<version>` with `Ratatoskr-<version>.apk` and its SHA-256. GitHub creates
  the tag when the owner publishes the draft.
- When a release or a draft of that version exists, the workflow stops and changes nothing.

## iOS

- One job archives the app with its extension and uploads the archive to App Store Connect. It checks the values
  first.
- The distribution certificate and the two profiles sign the build. A profile is refused when it is for another
  bundle, has no app group `group.com.ratatoskr.mobile`, or is a development profile.
- Gradle runs while the signing key is in a temporary keychain. The App Store Connect key is written only after the
  archive exists, and is deleted after the upload.
- The build number is `<run number>.<attempt>`, so a repeated run can upload again.
- The workflow gives the build to no tester and submits nothing for review.

## Limits of the evidence

- `tooling/tests/release_build_test.sh` checks the version rule, the missing-value message, the triggers, where
  secrets are read, the draft, and the signing with a key that the test creates.
- The iOS scripts need an Apple account. No test runs them.

Tests: `tooling/tests/release_build_test.sh`.
