# Test report, Bridge 0.1.0 (28 December 2026)

**No iPhone was available. Nothing below shows that a real iPhone's location changes.**

| Check | Where | Result |
|---|---|---|
| Automated tests: movement, GPX, engine, link | Windows 10, Python 3.12 | 35 passed, 1 skipped |
| Certificate fingerprint over a real connection | Same PC | Skipped: Norton replaces certificates of outgoing connections there. Bridge noticed the difference |
| All automated tests, including the certificate check | GitHub, Windows | 36 passed, none skipped |
| Packaged program and window test | GitHub, Windows | Passed |
| Packaged program loads all parts | Same PC | Passed |
| Packaged window, driven automatically with a pretend iPhone | Same PC | Passed: connect, place, joystick, route, pause, pairing code, themes, reset on closing |
| Start time of the packaged program's self-check | Same PC, Norton active | 11 to 14 seconds |
| The iPhone app talking to Bridge | GitHub, iPhone simulator | Passed: pairs and controls a running Bridge, which moves a pretend iPhone |
| Apple Devices driver | Same PC | Not installed; Bridge reports that correctly |

The automated tests cover, with a pretend iPhone: unplugging during a route and continuing at the same spot, a reset that
could not be delivered, a crash, Developer Mode off, the session timer, a joystick that goes quiet, strangers and reused
codes on the network.

## Not verified

Everything that needs an iPhone: trust, Developer Mode, mounting the image, the tunnel, whether Maps follows, app
switching, screen lock, unplugging, Wi-Fi, restart, iOS versions, battery use, and whether Windows' firewall lets the
iPhone connect. Use [REAL_DEVICE_TEST.md](REAL_DEVICE_TEST.md).
