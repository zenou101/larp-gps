# Location simulation on iPhone

## Inside Larp GPS

The app moves its own simulated position on its own map: fixed places, routes, areas, joystick, pause and playback. No
other app sees it. The app says so while a simulation runs.

## Other apps on the phone

iOS has no public way for an app to change the location other apps receive. Android's mock location setting has no
counterpart. The app cannot do it alone, and does not use private interfaces or a jailbreak.

## The whole iPhone, with Larp GPS Bridge

[Larp GPS Bridge](../../bridge/README.md) is a separate Windows program. It uses Apple's developer services on an
iPhone in Developer Mode, by cable or, after one setup by cable, over Wi-Fi. Pair the app with it under Settings,
Whole iPhone, and what you start in Larp GPS moves the whole iPhone. Without Bridge everything stays inside the app.
**This has not been tried on a real iPhone yet.** The findings are in [RESEARCH.md](../../bridge/docs/RESEARCH.md).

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

iOS can mark positions that come from software (`isSimulatedBySoftware`). Larp GPS shows a notice when Recentre receives
a marked one, and never tries to hide the mark. One [report on Apple's forum](https://developer.apple.com/forums/thread/803179)
says the mark was missing with another tool, so do not count on it.
