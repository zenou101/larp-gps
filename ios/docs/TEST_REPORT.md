# iPhone test report, 1.3.0 (2026-12-28)

Built and tested on GitHub's macOS machines (Xcode 26.6, iPhone simulator). **Not run on a real iPhone.**

| Check | Result |
|---|---|
| Simulator app and unsigned iPhone app | Compile |
| Unit tests | 19 run, 19 passed, before the features added later that day. There are now 26; their first run is pending |
| Interface test, first launch to a finished route | Stopped at the first tap on Routes: the simulator was slower than the 5 seconds allowed. Being repeated |
| Text contrast of all eight themes, calculated | Text at least 15:1, secondary text at least 6:1 |

Not checked: a real iPhone, dragging markers by hand, speed, memory, battery, VoiceOver, large text, landscape, the signed build.
