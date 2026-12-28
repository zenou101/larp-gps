# Location simulation on iPhone

## Inside Larp GPS

The app moves its own simulated position on its own map: fixed places, routes, areas, joystick, pause and playback. No
other app sees it. The app says so while a simulation runs.

## Other apps on the phone

iOS has no public way for an app to change the location other apps receive. Android's mock location setting has no
counterpart. Larp GPS therefore does not offer it, and does not use private interfaces or a jailbreak.

## With a computer (Apple's developer tools)

These act on the whole Simulator or a connected iPhone. The app cannot start them.

| Tool | Works on | Needs |
|---|---|---|
| Xcode, Debug, Simulate Location | Simulator or iPhone | A Mac; Developer Mode on the iPhone |
| `xcrun simctl location` | Simulator | A Mac |

To use a route: in Larp GPS, open Route options and choose **Export for Xcode**. The file contains timed waypoints,
because Xcode ignores GPX tracks. Add it in Xcode through Simulate Location.

Newer Xcode versions may offer location simulation through `devicectl`. This was only seen in a forum post and is not
confirmed here.

From Windows, the third-party project pymobiledevice3 describes the same developer feature. It was not tested, its
Windows support is not confirmed, and Larp GPS neither includes nor needs it.

iOS marks positions that come from developer tools (`isSimulatedBySoftware`). Larp GPS shows a notice when Recentre
receives one, and never tries to hide the mark.
