# Changelog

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

**Fixed**
- Text without an explicit colour was drawn black on dark backgrounds (present in 1.0.0).

**Changed permissions:** `SCHEDULE_EXACT_ALARM` and `RECEIVE_BOOT_COMPLETED`, used only for schedules.
