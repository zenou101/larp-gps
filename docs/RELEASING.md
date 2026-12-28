# Releasing

1. Raise `versionCode` by one and set `versionName` in `app/build.gradle.kts`. The tag must be `v` plus `versionName`,
   for example `v1.3.0`; the app ignores tags that are not plain versions.
2. Update `CHANGELOG.md`, then run `./gradlew testDebugUnitTest lintDebug assembleRelease`.
3. Name the APK `LarpGPS-vVERSION.apk` and write its SHA-256 in the release notes.
4. Sign with the same key every time. Android refuses an update signed with another key. Back the key up somewhere
   private and never commit it.
5. Merge to `main`, push, then create the release:

       gh release create vVERSION dist/LarpGPS-vVERSION.apk --target main --title "Larp GPS VERSION" --notes-file dist/release-notes-vVERSION.md

The iPhone app counts a release as its own update only if an `.ipa` file is attached.

Drafts and prereleases are not offered to users. The app finds a new release within a day, or at once with
Settings > Updates > Check for updates. Version 1.1.0 and older have no update checker.
