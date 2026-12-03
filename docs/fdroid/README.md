# Publishing survix on F-Droid

survix fits F-Droid's inclusion policy: GPL-3.0, built from source with Gradle, only free
dependencies (AndroidX, Jetpack Compose, kotlinx), no Internet permission, no tracking.
The store listing (title, descriptions, changelogs, icon, screenshots) is already in
[`fastlane/metadata/android`](../../fastlane/metadata/android), in English and French: F-Droid
reads it from the tagged commit.

## Submitting (once)

1. Publish the release first (a `v*` tag, see the README), so the tag in the recipe exists.
2. Fork [fdroiddata](https://gitlab.com/fdroid/fdroiddata), copy
   [`org.helix.survix.yml`](org.helix.survix.yml) to `metadata/org.helix.survix.yml`, and check it
   with `fdroid lint org.helix.survix` and `fdroid build -v -l org.helix.survix`.
3. Open a merge request titled "New app: survix". The F-Droid team reviews it.

After that, F-Droid picks up each new `vX.Y.Z` tag by itself (`UpdateCheckMode: Tags`), as long
as `versionCode` and `versionName` in `app/build.gradle.kts` are raised for every release.

## Signing

F-Droid builds survix itself and signs it with its own key. An installation from F-Droid and an
installation from the APK on GitHub therefore cannot update each other: to switch, export
everything, uninstall, install from the other source and import back.
