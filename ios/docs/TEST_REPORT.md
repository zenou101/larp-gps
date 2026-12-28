# iPhone test report, 1.3.0 (2026-12-28)

**Not compiled. Not run in a simulator, on a cloud device or on an iPhone.** No Mac was available and nothing has been
pushed to GitHub's macOS machines yet. Expect the first build to need corrections.

| Check done on Windows | Result |
|---|---|
| Syntax of all Swift files with a third-party parser | No errors. This does not check types or Apple's interfaces |
| Project file: every reference exists, brackets balance | Pass. Not opened in Xcode |
| Schemes, property lists, privacy manifest, workflow file | Well-formed |
| Text contrast of all eight themes, calculated | Text at least 15:1, secondary text at least 6:1 |

Written, but **never run**:

- 19 unit tests: distances, movement, GPX, routing replies, themes, the guided flow, stopping on the spot, saved data.
- 1 interface test from first launch to a finished route, saving 12 screenshots.

Nothing is known yet about map drawing, dragging, speed, memory, VoiceOver, large text or layout.
