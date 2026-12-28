# Larp GPS Bridge 0.1.0

A Windows program that changes the location of your whole iPhone, for testing apps you make or may test. It uses the
developer services Apple provides for this, through [pymobiledevice3](https://github.com/doronz88/pymobiledevice3).
No jailbreak, account, subscription, server, ads or tracking.

**Status: the program, its window and the encrypted link are tested with a pretend iPhone. It has never been connected
to a real iPhone.** See [TEST_REPORT.md](docs/TEST_REPORT.md) and, to change that,
[REAL_DEVICE_TEST.md](docs/REAL_DEVICE_TEST.md).

## What you need

- Windows 10 or 11, 64-bit. No administrator rights.
- An iPhone with iOS 17.4 or newer and a data cable for the first setup.
- [Apple Devices](https://apps.microsoft.com/detail/9np83lwlpz9k) from the Microsoft Store, opened once. It contains the iPhone driver.

## Install and use

1. Unzip `LarpGPS-Bridge-0.1.0-windows-x64.zip` and open `LarpGPS-Bridge.exe`. It is not signed, so Windows may warn.
2. Plug in the iPhone, unlock it and follow the steps in the window: Trust, Developer Mode, Connect.
3. Under **Move**, choose a place, draw a route, or open a GPX file. Files with times play as recorded.
4. **Stop** gives the real location back. Closing the window does too.

**Without the cable:** while connected, choose Set up Wi-Fi once. Later, Connect over Wi-Fi.

**From the iPhone:** turn on Phone control, choose Pair an iPhone, and scan the code with the Camera app. Larp GPS then
starts places, routes and areas, and controls speed, joystick, pause and stop. The PC does the moving, so a journey goes
on while the iPhone is locked or shows another app. If Bridge is not reachable, Larp GPS simulates inside itself only.

Do not use it while navigating, driving or relying on your location. Apps may forbid simulated locations in their terms.

## Safety

- A stop, closing the window and a lost connection all lead back to the real location. If a reset cannot be delivered,
  Bridge remembers that and sends it at the next connection. Restarting the iPhone also restores the real location.
- Nothing listens on the network until Phone control is on. Then only private addresses are answered, over TLS 1.3.
  The iPhone accepts only the certificate from the QR code. A code works once, for five minutes.
- Windows may ask whether Bridge may use the network. Allow private networks only.
- Trusting a PC gives it access to data on the iPhone. Use only your own iPhone and PC.
- Bridge does not hide that a location is simulated.

## Build

Python 3.12 (64-bit) on Windows:

```powershell
py -3.12 -m venv .venv
.venv\Scripts\python -m pip install --require-hashes -r requirements.lock
.venv\Scripts\python -m pytest -q tests
.venv\Scripts\python -m larpbridge --demo
.venv\Scripts\python build.py
```

`--demo` uses a pretend iPhone. `node tests/window.mjs <folder> .venv/Scripts/python.exe -m larpbridge` drives the window
and saves screenshots. GitHub Actions does all of this in `bridge.yml`.

| File | Purpose |
|---|---|
| `larpbridge/engine.py` | Connection, movement, reset |
| `larpbridge/device.py` | The iPhone through pymobiledevice3, and the pretend one |
| `larpbridge/link.py` | Encrypted control from the iPhone app |
| `larpbridge/app.py`, `web/` | The window |

## Licence

GPL-3.0-or-later (`LICENSE`), because pymobiledevice3 is. It is a separate program: the Android and iPhone apps contain
none of its code and are under the MIT License; see [LICENSING.md](../docs/LICENSING.md). The download includes the licences of all components. Not affiliated with Apple.
