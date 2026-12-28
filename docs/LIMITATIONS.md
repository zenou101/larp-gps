# Known limitations on Android

For the iPhone app see [ios/README.md](../ios/README.md#known-limitations).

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
