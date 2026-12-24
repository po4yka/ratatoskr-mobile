# Release builds

What the owner prepares once, and how the owner starts a release. The rules that the workflows follow are in
`docs/specs/mobile-release-builds.md`.

Never put a value from this page in the repository, an issue, a chat or a pull request. Save it only as a secret of
the GitHub environment that is named here.

## Before the first run: the GitHub environments

Create the environments first. GitHub creates a missing environment by itself on the first run, and that one has
no protection.

1. Open **Settings → Environments** and create `android-release` and `ios-release`.
2. In each, under **Deployment branches and tags**, allow only `main`.
3. In each, add yourself as a required reviewer. A run then waits for your approval before it can read a secret.
4. Under **Settings → Secrets and variables → Actions → Variables**, add `RATATOSKR_LINK_HOST` with the host that
   serves Ratatoskr links, without `https://`. Leave it out while there is no such host.

## Android

### Prepare

1. Create the key. Do it on your own computer:

   ```bash
   keytool -genkeypair -keystore ratatoskr-release.p12 -storetype PKCS12 -alias ratatoskr \
     -keyalg RSA -keysize 4096 -validity 10000 -dname 'CN=Ratatoskr'
   ```

2. Store the file and its password in your password manager. Android accepts an update only with the same key: when
   the key is lost, every user has to remove the app, with its queue, and install it again.
3. Note the SHA-256 digest of the certificate, to compare it later:

   ```bash
   keytool -list -v -keystore ratatoskr-release.p12
   ```

4. Add these secrets to `android-release`:

   | Secret | Value |
   |---|---|
   | `ANDROID_RELEASE_KEYSTORE_BASE64` | the output of `base64 < ratatoskr-release.p12` |
   | `ANDROID_RELEASE_KEYSTORE_PASSWORD` | the password of the file |
   | `ANDROID_RELEASE_KEY_ALIAS` | `ratatoskr` |

### Release

1. Open **Actions → release-android → Run workflow**, choose `main` and enter the version.
2. Approve the job **Sign the APK**. Its log shows `certificate SHA-256 digest`; compare it with your note.
3. Open **Releases**. Install the APK of the draft on a phone and try it.
4. Edit the notes and publish the draft, or delete it. Publishing creates the tag.

## iOS

### Prepare

1. Join the Apple Developer Program. It is a paid account.
2. Under **Certificates, Identifiers & Profiles**, create:
   - the app group `group.com.ratatoskr.mobile`
   - the App ID `com.ratatoskr.mobile` with **App Groups** (that group) and **Associated Domains**
   - the App ID `com.ratatoskr.mobile.share` with **App Groups** (that group)
   - an **Apple Distribution** certificate; export it with its private key from Keychain Access as a `.p12` file
     with a password
   - two **App Store Connect** distribution profiles with that certificate, one for each App ID
3. In App Store Connect, create the app with the bundle ID `com.ratatoskr.mobile`.
4. In App Store Connect, under **Users and Access → Integrations**, create a team API key with the role
   **App Manager**. The `.p8` file can be downloaded once.
5. Add these secrets to `ios-release`:

   | Secret | Value |
   |---|---|
   | `IOS_DISTRIBUTION_CERTIFICATE_BASE64` | the output of `base64 < distribution.p12` |
   | `IOS_DISTRIBUTION_CERTIFICATE_PASSWORD` | the password of the `.p12` file |
   | `IOS_APP_PROFILE_BASE64` | the profile of `com.ratatoskr.mobile`, in Base64 |
   | `IOS_SHARE_PROFILE_BASE64` | the profile of `com.ratatoskr.mobile.share`, in Base64 |
   | `APP_STORE_CONNECT_KEY_ID` | the ID of the API key |
   | `APP_STORE_CONNECT_ISSUER_ID` | the issuer ID on the same page |
   | `APP_STORE_CONNECT_KEY_BASE64` | the `.p8` file, in Base64 |

The certificate and the profiles expire after one year. Create new ones and replace the secrets. When a capability
of an App ID changes, create its profile again.

### Release

1. Open **Actions → release-ios → Run workflow**, choose `main` and enter the version.
2. Approve the job.
3. Wait until App Store Connect has processed the build, answer its question about encryption, and add testers in
   TestFlight.

### Known gaps before the first upload

- The app has no icon. App Store Connect refuses an app without one, so an icon has to be added first.
- The app has no privacy manifest. Apple can ask for one after the upload.
- Nobody has run this workflow with an Apple account yet. Expect to correct something on the first run.

## When a secret leaks

- API key: revoke it in App Store Connect and create a new one.
- Distribution certificate: revoke it, create a new certificate and new profiles.
- Android key: it cannot be revoked. Delete the secret, stop publishing with it, and tell the users to install the
  app again from a build with a new key.
