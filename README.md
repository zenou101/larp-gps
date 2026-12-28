# Larp GPS

Simulates your location for testing: fixed places, routes along real roads, areas and a joystick.
Free, with no account, ads, purchases, analytics, tracking or usage limits.

| Part | What it does | Status |
|---|---|---|
| **Android app** (`app/`) | Changes the location of the whole phone through Android's mock location setting. No root | [Version 1.3.0 released](https://github.com/zenou101/larp-gps/releases/latest) |
| **iPhone app** (`ios/`) | Simulates inside the app, or controls the whole iPhone through Bridge | In development. Not tried on a real iPhone |
| **Larp GPS Bridge** (`bridge/`) | Windows program that changes the location of the whole iPhone with Apple's developer services | In development. Not tried with a real iPhone |

Do not use it while you navigate, drive or rely on your location, for example for emergency calls.

## Install on Android

Needs Android 9 or newer.

1. Download `LarpGPS-v1.3.0.apk` from the [latest release](https://github.com/zenou101/larp-gps/releases/latest) and open it on
   the phone. Allow installs from your browser or file manager if Android asks.
2. Follow the setup in the app: turn on Developer options, choose Larp GPS as the mock location app, allow precise location.
3. Pick a place and press **Start simulation**, or open **Routes** and press **Choose starting location**.

It installs over older versions and keeps your places, routes, history and settings. The app tells you about new releases and never
installs anything by itself. The APK is signed with an Android debug key; a build signed with another key cannot update it.

## Features

- Guided routes: start, destination, stops, draggable markers, and a line along real roads
- Driving, cycling, walking, running, highway, straight line, flight, custom speed, and random movement inside an area
- Pause, resume, stop on the spot, session timer, schedules and a joystick
- Search, coordinates, saved places and routes, folders, history, GPX import and export
- Eight themes, including one with your own colour

On Android the joystick can also float over other apps, and there is a Quick Settings tile. What iPhones do not allow is listed in
[ios/README.md](ios/README.md).

## iPhone and Bridge

There is no iPhone or Bridge release yet. The iPhone app is built and tested in a simulator by GitHub Actions; see
[ios/README.md](ios/README.md), and [Testing from Windows](ios/docs/TESTING_ON_WINDOWS.md) if you have no Mac.

Bridge is a separate program with its own licence, GPL-3.0-or-later. See [bridge/README.md](bridge/README.md), the
[research behind it](bridge/docs/RESEARCH.md) and the [real iPhone test steps](bridge/docs/REAL_DEVICE_TEST.md).

## Build the Android app

Needs JDK 17+ (built with 21) and Android SDK platform 37.2 with build tools 37.0.0.

    ./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease

The debug build runs on every CPU type, including emulators. The release build is for phones (arm64, armv7).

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
    ios/                  the iPhone app (Swift, SwiftUI) and its documents
    bridge/               the Windows program (Python) and its documents
    docs/                 privacy, third-party notices, tests, releasing

## Online services (no keys or configuration needed)

On Android: OpenFreeMap for maps, EOX Sentinel-2 cloudless 2016 for satellite photos (about 10 m per pixel, with the street map taking
over up close) or your own HTTPS XYZ URL, and Photon for search. The iPhone app uses Apple Maps for these. Both use FOSSGIS OSRM for road
routes and this repository's releases for update notices. The free services give no uptime guarantee.

See [docs/THIRD_PARTY.md](docs/THIRD_PARTY.md) and [docs/PRIVACY.md](docs/PRIVACY.md).

## Tests

- Android: 121 automated tests pass. The owner tried 1.3.0 on a Galaxy A55 and reports that it works; the
  [step-by-step list](docs/A55_TEST_CHECKLIST.md) has no recorded results. [Report](docs/TEST_REPORT.md)
- iPhone: 31 unit tests pass, including pairing with Bridge. [Report](ios/docs/TEST_REPORT.md)
- Bridge: 36 automated tests and a test of its real window pass, all with a pretend iPhone. [Report](bridge/docs/TEST_REPORT.md)

Changes: [Android](CHANGELOG.md), [iPhone](ios/CHANGELOG.md).

## Known limitations on Android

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
