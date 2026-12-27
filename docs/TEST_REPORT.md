# Test report, 1.2.0 (2026-12-27)

The checks below ran on a PC, not on a phone or emulator. Separately, the owner reports that a build of this version
runs smoothly on a Galaxy A55. That was informal use, before "Stop here" was added, with no results recorded per feature.

| Check | Result |
|---|---|
| JVM and Robolectric tests | 111 run, 111 passed, 0 skipped (1.1.0 baseline: 67) |
| Android lint | 0 errors, 18 warnings |
| Release, debug and instrumented-test builds | Compile |
| Known vulnerabilities (OSV.dev, 151 runtime packages) | None listed |
| APK signature | Valid, same certificate as 1.1.0; version code 2 to 3 |
| Permissions compared with 1.1.0 | Unchanged |
| Live requests from the PC through the app's HTTPS client | GitHub 200 and 304, routing 200 |
| Live search from the PC with the app's client name, using curl | 200 |

## Covered by automated tests (simulated Android 9 and 16; screens on 16 only)

- Start, pause, stop, quick stop and start, service killed by the system, session timer and its notification.
- Stopping a route on the spot, from the app, the notification and the timer.
- Routes, flight, area, joystick maths, GPX, long tracks, saved routes offline, schedules.
- Setup: postponed, already done, failing check, one revoked permission, tour.
- Updates: newer, older, same, malformed tag, draft, prerelease, no release, rate limit, offline, server error, bad
  JSON, cache, daily limit, untrusted links, dismissal, opening the release page.
- Data: 1.0.0 database upgrade, old and damaged settings, unchanged 1.1.0 database layout.
- Settings page in all themes; every settings page opens. Screens were also rendered to images and reviewed.

## No recorded result

- Installing over 1.1.0 on a phone, rotation, screen lock, restart, long background sessions, Samsung battery limits.
- Real mock providers and Google Play services, map drawing, floating joystick window, Quick Settings tile.
- Frame rate, memory, start-up time and battery use. The performance changes are not measured.
- Typing inside dialogs (Robolectric cannot do it).
- Instrumented tests compile but have not been run.
