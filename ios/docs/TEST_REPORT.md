# iPhone test report, 1.3.0 (2026-12-28)

Built and tested on GitHub's macOS machines (Xcode 26.3, iPhone 17 Pro simulator, iOS 26.2), commit `8d6425d`.
**Not run on a real iPhone.**

| Check | Result |
|---|---|
| Simulator app and unsigned iPhone app | Compile |
| Unit tests | 32 run, 32 passed |
| Interface test: first launch, tutorial, planning and running a route | Passed. Both ends of the route stay in view |
| Interface test: update notice, joystick, schedules, folders, updates, diagnostics, Bridge page, skipping the tutorial | Passed |
| Interface test: phone on its side, pushing the joystick, a saved route, very large text | Passed. All map controls on the screen and reachable |
| Pairing with a running Larp GPS Bridge, which had a pretend iPhone | Passed. It once got no answer in time on a slow machine and passed when repeated |
| Text contrast of all eight themes, calculated | Text at least 15:1, secondary text at least 6:1 |

The tests found that the app closed when the tutorial ended. That is fixed in this version.

Not checked: a real iPhone, small iPhones, dragging markers by hand, speed, memory, battery, VoiceOver, the signed build.
