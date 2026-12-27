# Testing on your Galaxy A55

No results are recorded for these yet. Tick them off; note anything that differs.

## Install and set up
- [ ] Copy `LarpGPS-v1.2.0.apk` to the phone, open it in My Files, allow "Install unknown apps" for My Files.
- [ ] Splash screen shows, then the setup wizard. The app does not close.
- [ ] Developer options: Settings > About phone > Software information > tap Build number 7 times.
- [ ] Developer options > Select mock location app > Larp GPS.
- [ ] Setup step 7 "Run check" passes.

## Core
- [ ] Dark, Standard and Satellite maps all load, with attribution visible.
- [ ] Search "Sydney Opera House"; enter `35.6762, 139.6503`.
- [ ] Start simulation, then open Google Maps: it shows the chosen place.
- [ ] Jump to a second place; "Move here" at Driving speed moves smoothly.
- [ ] Pause, resume, stop. After Stop, Google Maps returns to your real location.

## Joystick, overlay, routes
- [ ] In-app joystick moves the marker the way you push, also with the map rotated.
- [ ] Settings > Joystick > Floating: allow permission, leave the app, drag it, collapse it, use Stop.
- [ ] Build a 3-point route in Driving mode (it should follow roads), start it, watch progress, reverse, save, export GPX, import it again.

## Background and system
- [ ] Lock the screen for 15 minutes during a route; unlock and check it kept moving.
- [ ] Notification Pause and Stop work.
- [ ] Add the Quick Settings tile; start and stop from it with the app closed.
- [ ] Turn Location off while running: an error appears, not a false "Active".
- [ ] Deselect Larp GPS as mock app while running: same.
- [ ] Force stop the app while running, reopen: a notice appears and nothing restarts.
- [ ] Power saving on: check updates still arrive.

## Offline
- [ ] Flight mode: coordinates entry and a saved route still work.
- [ ] Favourites, history and settings survive an app restart and a reboot.

## New in 1.1.0
- [ ] Installing over 1.0.0 keeps your saved places and routes.
- [ ] All text is readable in every theme, including Pearl; the map recolours with the theme.
- [ ] Joystick is off until enabled; the X hides it and the session continues.
- [ ] Walking, Cycling and Driving draw different road paths; Flight draws a curve.
- [ ] Area mode stays inside the circle.
- [ ] Save a driving route, turn on Flight mode, play it from Library.
- [ ] Set a 1-minute session timer: it stops and notifies.
- [ ] Schedule a route 3 minutes ahead, lock the phone: a notification appears; tapping it starts.
- [ ] Reboot with a future schedule: it still fires.

## New in 1.2.0
- [ ] Start a route, press Stop here halfway: the phone stays there. Stop again: the real location returns.
- [ ] Installing over 1.1.0 keeps places, routes, theme and settings, and does not repeat the setup.
- [ ] Each setup step turns green by itself when you return from Samsung Settings.
- [ ] Deselect Larp GPS as mock app: the map shows one line that opens the right step.
- [ ] Settings > Updates > Check for updates gives a sensible answer; in Flight mode it says there is no connection.
- [ ] Stop and start again quickly, five times: the new session keeps running.
- [ ] Scrolling, tab changes and panning feel smooth, also in Satellite with the joystick shown.
- [ ] Rotate the phone with the floating joystick near an edge: it stays on screen.
- [ ] Battery use after an hour with the screen off is acceptable.

## Optional: instrumented tests (needs a PC and USB debugging)

    ./gradlew connectedDebugAndroidTest
