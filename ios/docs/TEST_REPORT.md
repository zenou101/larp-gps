# iPhone test report, 1.3.0 (2026-12-28)

Built and tested on GitHub's macOS machines (Xcode 26.6, iPhone simulator). **Not run on a real iPhone.**

| Check | Result |
|---|---|
| Simulator app | Compiles |
| Unsigned iPhone app | Compiled before Bridge was added. The repeat is waiting for a machine |
| Unit tests | 31 run, 31 passed |
| Interface test, first launch to a finished route | Passed before Bridge was added. The repeat is waiting for a machine |
| Interface test, update notice, joystick, schedules, folders, updates, diagnostics | Passed before Bridge was added. The repeat is waiting for a machine |
| Pairing with a running Larp GPS Bridge, which had a pretend iPhone | Passed |
| Text contrast of all eight themes, calculated | Text at least 15:1, secondary text at least 6:1 |

Not checked: a real iPhone, dragging markers by hand, speed, memory, battery, VoiceOver, large text, landscape, the signed build.
