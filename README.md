# Larp GPS 1.1.0

Native Android app (Kotlin, Jetpack Compose) that simulates the device location with Android's mock location APIs.
Free: no root, account, ads, purchases, analytics or usage limits. See `CHANGELOG.md`. Package `com.larpgps.app`, Android 9 (API 28) and newer, targets API 36.

## Install

1. Copy `dist/LarpGPS-v1.1.0.apk` to the phone and open it (allow installs from that file manager).
2. Follow the in-app wizard: enable Developer options, choose Larp GPS as the mock location app, allow precise location.
3. Pick a place, press **Start simulation**.

| APK | For |
|---|---|
| `dist/LarpGPS-v1.1.0.apk` | Phones (arm64, armv7). Release build, **signed with the local Android debug key**. |
| `dist/LarpGPS-v1.1.0-debug.apk` | Debug build, all CPU types including emulators. |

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
      net/    search and routing
      ui/     Compose screens, design system, map
    app/src/test/         unit and Robolectric behaviour tests
    app/src/androidTest/  instrumented tests

## Providers (no keys or configuration needed)

Maps: OpenFreeMap. Satellite: EOX Sentinel-2 cloudless 2016 (about 10 m per pixel), or your own HTTPS XYZ URL in
Settings. Search: Photon. Road routing: FOSSGIS OSRM. These are free community services without uptime guarantees.
See `docs/THIRD_PARTY.md` and `docs/PRIVACY.md`.

## Verification status

- 67 JVM tests pass: geography, movement, timer, area and flight modes, GPX, schedules (API 28 and 36), the 1.0.0
  database upgrade, and Robolectric tests of the service and screens. Lint: 0 errors, 20 warnings.
- **Not run on any phone or emulator.** Samsung and Galaxy A55 compatibility is unverified, as are map rendering, the
  real mock providers, the floating joystick, the Quick Settings tile and performance.
- Instrumented tests compile but have not been run. Use `docs/A55_TEST_CHECKLIST.md`.
- Robolectric cannot emulate Android's test providers or type into dialogs, so those paths are untested.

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
- Uses the system font. Icons are adaptive only, which covers every supported Android version.
- A running session does not restart after a reboot or process kill (schedules are re-armed). Aggressive battery settings can stop long sessions.
- Samsung menu names vary by One UI version. The Developer options path was not checked against Samsung documentation.
