# Test report, 1.3.0 (2026-12-28)

The checks below ran on a PC. Version 1.3.0 has not been run on a phone or emulator. The owner reported that a 1.2.0
build ran smoothly on a Galaxy A55; that says nothing yet about the new route planning.

| Check | Result |
|---|---|
| JVM and Robolectric tests | 121 run, 121 passed, 0 skipped (1.2.0: 111) |
| Android lint | 0 errors, 19 warnings |
| Release, debug and instrumented-test builds | Compile |
| APK signature | Valid, same certificate as 1.2.0; version code 3 to 4 |
| Permissions compared with 1.2.0 | Unchanged |
| Dependencies compared with 1.2.0 | Unchanged |

## New automated tests
- The whole guided flow from the first button to a running route, with no simulation or pin change before Start.
- Back, cancel, restoring the previous route, duplicate points, adding, moving and removing stops, areas.
- Clear route on the route card and on the map, only once the journey has ended, and undoing it.
- Satellite photos hand over to the street map up close. The result was also drawn with MapLibre in a desktop browser.
- Search and coordinates fill the route marker, not the map pin.
- The Routes screen shows no zeros, dead buttons or empty panels before a route exists.

Screens were rendered to images in three themes, at normal and 1.5x text, and reviewed.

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

- Dragging markers, the drawn route line and camera framing: the map engine cannot run in these tests.
- Installing over 1.2.0 on a phone, rotation, screen lock, restart, long background sessions, Samsung battery limits.
- Real mock providers and Google Play services, map drawing, floating joystick window, Quick Settings tile.
- Frame rate, memory, start-up time and battery use. The performance changes are not measured.
- Typing inside dialogs (Robolectric cannot do it).
- Instrumented tests compile but have not been run.
