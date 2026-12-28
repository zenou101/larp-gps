# Larp GPS 1.3.0

Native Android app (Kotlin, Jetpack Compose) that simulates the device location with Android's mock location APIs.
Free: no root, account, ads, purchases, analytics or usage limits. See `CHANGELOG.md`. Package `com.larpgps.app`, Android 9 (API 28) and newer, targets API 36.

## Install

1. Copy `dist/LarpGPS-v1.3.0.apk` to the phone and open it (allow installs from that file manager).
2. Follow the in-app wizard: enable Developer options, choose Larp GPS as the mock location app, allow precise location.
3. Pick a place, press **Start simulation**.

| APK | For |
|---|---|
| `dist/LarpGPS-v1.3.0.apk` | Phones (arm64, armv7). Release build, **signed with the local Android debug key**. |
| `dist/LarpGPS-v1.3.0-debug.apk` | Debug build, all CPU types including emulators. |

Both use the same debug key. A build signed with another key cannot update these; you would uninstall first.

## Build

Needs JDK 17+ (built with 21) and Android SDK platform 37.2 with build tools 37.0.0.

    ./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease

On Windows, keep the project on a short path or add `-PlarpBuildRoot=C:/larp-build`.

For your own release signature, create an untracked `keystore.properties` with `storeFile`, `storePassword`,
`keyAlias` and `keyPassword`, then run `./gradlew assembleRelease`. Keep the key out of the repository.

## Layout

    app/src/main/java/com/larpgps/app/
      core/   geography, movement, GPX (pure Kotlin)
      sim/    simulation state, mock providers, foreground service, overlay, tile
      data/   Room, DataStore, backup
      net/    search, routing and update check
      ui/     Compose screens, design system, map
    app/src/test/         unit and Robolectric behaviour tests
    app/src/androidTest/  instrumented tests

## Providers (no keys or configuration needed)

Maps: OpenFreeMap. Satellite: EOX Sentinel-2 cloudless 2016 (about 10 m per pixel, with the street map taking over up close), or your own HTTPS XYZ URL in
Settings. Search: Photon. Road routing: FOSSGIS OSRM. These are free community services without uptime guarantees.
Updates: the GitHub releases of this repository.
See `docs/THIRD_PARTY.md` and `docs/PRIVACY.md`.

## iPhone

A separate native app is in `ios/`. It builds in GitHub Actions and has not run on a real iPhone. By itself it simulates location only
inside the app, because iOS allows nothing more. See `ios/README.md`.

`bridge/` contains Larp GPS Bridge, a Windows program that moves the location of the whole iPhone through Apple's developer services.
It is a separate program under the GPL and is not part of either app. See `bridge/README.md`.

## Verification status

See `docs/TEST_REPORT.md`. Version 1.3.0 has not been run on a phone yet. To do that, use `docs/A55_TEST_CHECKLIST.md`.

## Known limitations

- Android marks locations as mock. Some apps detect and reject them; the app does not try to hide this.
- No real-time background blur; panels use translucent surfaces.
- No offline map download. Only previously viewed tiles are cached.
- Road routing takes up to 25 points and needs a connection, except for saved routes. The free service allows about
  one request a second.
- Schedules: on Android 14 and newer (including the A55) Android does not let the app start from the background, so a
  notification appears and you tap it. On Android 9 to 13 the app tries to start by itself. Without the exact-alarm
  permission, timing can drift by several minutes.
- Highway mode uses the car network at 100 km/h; it does not force motorways.
- Moving the joystick during a route or "Move here" ends that automatic movement.
- Accuracy is 4 m. Altitude is 0 m except in Flight mode, which climbs to 10,600 m in a straight great-circle path.
- A daily schedule keeps the moment it was set for: after you change time zone it runs at the old local time.
- The splash screen and launcher icon stay purple in every theme.
- Uses the system font. Icons are adaptive only, which covers every supported Android version.
- A running session does not restart after a reboot or process kill (schedules are re-armed). Aggressive battery settings can stop long sessions.
- Samsung menu names vary by One UI version. The Developer options path was not checked against Samsung documentation.
