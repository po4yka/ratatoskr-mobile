# Mobile store assets

The app icon on both platforms and the iOS privacy manifests.

## Icon

- The icon is the mark of the project, a white R on a dark square, as in the favicon of `ratatoskr-web`. The source
  is `tooling/icon/mark.svg`.
- iOS has one image of 1024 px in `iosApp/Ratatoskr/Assets.xcassets`. It has no transparency and no rounded corners,
  and Xcode makes the other sizes. The share extension has no icon of its own.
- Android has an adaptive icon with a background colour, the mark as a vector, and the same vector as the monochrome
  layer for themed icons. The mark is 48 dp high and centred, so that no mask cuts it.
- When the mark changes, change the SVG, export it again as `AppIcon.png` with 1024 px and without an alpha channel,
  and copy the path into `ic_launcher_foreground.xml`.

## Privacy manifests

The app and the extension each have a `PrivacyInfo.xcprivacy`, because Apple asks for one in every bundle whose
executable uses a listed API, and the extension has its own executable.

- Neither tracks. No domain is listed.
- No collected data is listed. The app sends captures only to the Ratatoskr server that the user paired, and it has
  no analytics, advertising or crash service.
- The extension lists no API: its three source files use none, and it does not link the shared framework.

The app lists these APIs:

| Category | Reason | Where it comes from |
|---|---|---|
| File timestamp | `C617.1`, files in the app or its group | `AppGroupInbox.swift` sorts refused captures by date. The bundled SQLite calls `stat`, `fstat` and `lstat`, and Skia calls `stat` and `fstat` |
| System boot time | `35F9.1`, time between events in the app | Skia calls `mach_absolute_time` in its DNG code |
| User defaults | `CA92.1`, values of the app itself | `IosSubmissionScheduler.swift` keeps the next wake and the upload state. The erasure in `AppGroupInbox.swift` clears them |

How the entries were found: the Swift and Kotlin sources were searched for every API in Apple's list, and the
undefined symbols of the static libraries inside the `iosArm64` packages of Skiko 0.156.1 and `sqlite-bundled` 2.7.1
were read with `llvm-nm`. The other linked packages and the bitcode of the Kotlin/Native 2.5.0 runtime for
`ios_arm64` were searched for the names and call none of these APIs. Repeat this when a version of these libraries
changes.

**Not declared: disk space.** The bundled SQLite also calls `statfs` and `fstatfs`, which Apple lists under disk
space. No reason of Apple describes that use: each one is about free space that the user sees or that changes what the
app does. App Store Connect can refuse the build for the missing entry.

Tests: `tooling/tests/store_assets_test.sh` checks the files, their targets and the sources of the extension. It does
not build the iOS app.
