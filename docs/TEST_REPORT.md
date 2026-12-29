# Test report, 1.4.0 (2026-12-29)

The checks below ran on a PC. This version has not been tried on a phone yet. The owner tried 1.3.0 on a Galaxy A55 and
reported that it "works perfectly"; that was a hands-on try, not a step-by-step run of the list at the end.

| Check | Result |
|---|---|
| JVM and Robolectric tests | 124 run, 124 passed, 0 skipped (1.3.0: 121) |
| Android lint | 0 errors, 19 warnings |
| Release and debug builds | Compile |
| APK signature | Valid, same certificate as 1.3.0; version code 4 to 5 |
| Permissions compared with 1.3.0 | Unchanged |
| Dependencies, stored data and database compared with 1.3.0 | Unchanged |

## New automated tests
- The tutorial moves on when each thing is really done, ends on Routes, notices an early start, and can be skipped.
- The open source links lead to the project, every licence text opens, and the app's own licence matches the project's.

## Covered by automated tests (simulated Android 9 and 16; screens on 16 only)

- Start, pause, stop, quick stop and start, service killed by the system, session timer and its notification.
- Stopping a route on the spot, from the app, the notification and the timer.
- Routes, flight, area, joystick maths, GPX, long tracks, saved routes offline, schedules.
- Setup: postponed, already done, failing check, one revoked permission, tutorial.
- Updates: newer, older, same, malformed tag, draft, prerelease, no release, rate limit, offline, server error, bad
  JSON, cache, daily limit, untrusted links, dismissal, opening the release page.
- Data: 1.0.0 database upgrade, old and damaged settings, unchanged 1.1.0 database layout.
- Settings page in all themes; every settings page opens. Screens were also rendered to images and reviewed.

## No recorded result

- Dragging markers, the drawn route line and camera framing: the map engine cannot run in these tests.
- Installing over 1.3.0 on a phone, rotation, screen lock, restart, long background sessions, Samsung battery limits.
- Real mock providers and Google Play services, map drawing, floating joystick window, Quick Settings tile.
- Frame rate, memory, start-up time and battery use. The performance changes are not measured.
- Typing inside dialogs (Robolectric cannot do it).
- Instrumented tests compile but have not been run.
