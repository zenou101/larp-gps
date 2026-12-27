# Changelog

## 1.2.0

Installs over 1.1.0 and 1.0.0 and keeps saved places, routes, history and settings.

**Setup**
- New eight-step guide with one task per page, drawings of the settings to tap, and Samsung-specific steps.
- Steps notice on their own when they are done. The final check runs a real short simulation and shows each result separately.
- A missing permission later shows one line on the map that opens only the step that fixes it.
- Optional three-step tour: choose, start, stop.

**Updates**
- Checks this repository's GitHub releases at most once a day, or when you ask. It only opens the release page; it never downloads or installs.
- Settings > Updates shows the installed and latest version, the last successful check and a switch for automatic checks.

**Interface**
- Refined glass, softer light, a sliding navigation highlight and tinted icons for the selected section.
- Settings are grouped into short pages. Secondary route actions moved into one row and a More sheet.
- Date and time pickers, sheets and map previews follow the theme. Controls are more solid over bright maps.
- Older and low-memory phones get a flatter, cheaper look.

**Stopping a route**
- "Stop here" ends a route, area or "Move here" journey on the spot. The phone stays at that place and the pin moves there, so starting again no longer jumps back to the starting point. Press Stop again for your real GPS. "Reset to normal GPS" and the Quick Settings tile still end everything at once.

**Diagnostics**
- Pass, warning and failure states, live engine, service, map and update status, recent errors, and a report you can save. The report leaves out coordinates, place names and history.

**Fixed**
- Stopping and quickly starting again could end the new session.
- The "Session timer finished" notification could be missed.
- One failing secondary location provider ended the whole session.
- Very long imported tracks could make saved routes unreadable; they are now simplified before saving.
- A damaged settings file blocked all later saves. Database errors could close the app.
- Schedules were lost after Android force-stopped the app; they are re-armed when you open it.
- Tapping the map beyond the date line gave an invalid location.
- Floating joystick could be off screen after rotation and did not retry after a failure.
- Busy map services are given a pause, repeated searches are answered from memory, and error messages are in plain words.

**Less battery and work**
- Fixed and paused locations update once a second. Marker and pulse animation are limited and stop when the map is hidden.
- Dragging a slider no longer writes settings on every frame.

No new permissions.

**Correction:** the 1.1.0 notes said 1.0.0 drew some text black on dark backgrounds. That was wrong, and the line has been removed.

## 1.1.0

Installs over 1.0.0 and keeps saved places, routes, history and settings.

**Interface**
- The map screen now shows only the wordmark and status, search bar, layer and recentre buttons, and a bottom bar with details and start/stop.
- Coordinates, speed, accuracy, timer and joystick controls moved into a details sheet.
- Four sections: Map, Routes, Library (places, routes, history), Settings.
- Undo for an accidentally dropped pin. The map reopens where you left it.

**Themes**
- Amethyst, Obsidian, Glacier, Emerald, Crimson, Midnight, Pearl and a custom accent, with live previews.
- Themes reach the map, markers, route lines, joysticks and notification.
- Glow, glass, animation intensity, compact mode.

**Routes**
- Modes: Walking, Running, Cycling, Driving, Highway, Straight line, Flight, Custom, Area.
- Road modes follow real roads and never fall back to straight lines on their own.
- Area movement, flight altitude profile, time remaining, saved routes play offline.
- Scheduled routes (once or daily) with a manager and notifications when one cannot start.

**Also**
- Joystick is now off by default.
- Session timer, confirm before starting, reset to normal GPS.
- Copy, share and paste coordinates; `geo:` links parse.
- Diagnostics rows have Fix buttons.

**Changed permissions:** `SCHEDULE_EXACT_ALARM` and `RECEIVE_BOOT_COMPLETED`, used only for schedules.
