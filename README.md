# Larp GPS

[![Android](https://img.shields.io/github/v/release/zenou101/larp-gps?label=Android&color=7c3aed)](https://github.com/zenou101/larp-gps/releases/latest)
[![Apps: MIT](https://img.shields.io/badge/apps-MIT-blue)](LICENSE)
[![Bridge: GPL-3.0-or-later](https://img.shields.io/badge/Bridge-GPL--3.0--or--later-blue)](bridge/LICENSE)
![Platforms](https://img.shields.io/badge/platforms-Android%209%2B%20%7C%20iOS%2017%2B%20%7C%20Windows%2010%2B-555)

[![Android build](https://github.com/zenou101/larp-gps/actions/workflows/android.yml/badge.svg?branch=main)](https://github.com/zenou101/larp-gps/actions/workflows/android.yml)
[![iOS build](https://github.com/zenou101/larp-gps/actions/workflows/ios.yml/badge.svg?branch=main)](https://github.com/zenou101/larp-gps/actions/workflows/ios.yml)
[![Bridge build](https://github.com/zenou101/larp-gps/actions/workflows/bridge.yml/badge.svg?branch=main)](https://github.com/zenou101/larp-gps/actions/workflows/bridge.yml)

Larp GPS is a free and open-source location simulation toolkit built around privacy, transparency and user control.

No ads, subscriptions, premium features, activation keys, accounts, analytics or usage limits. Everyone gets every feature.

| Part | What it does | Status |
|---|---|---|
| **Android app** (`app/`) | Changes the location of the whole phone through Android's mock location setting. No root | [Released](https://github.com/zenou101/larp-gps/releases/latest) |
| **iPhone app** (`ios/`) | Simulates inside the app, or controls the whole iPhone through Bridge | In development. Not tried on a real iPhone |
| **Larp GPS Bridge** (`bridge/`) | Windows program that changes the location of the whole iPhone with Apple's developer services | In development. Not tried with a real iPhone |

Do not use it while you navigate, drive or rely on your location, for example for emergency calls.

## Features

- Guided routes along real roads, with stops, draggable markers and a preview
- Driving, cycling, walking, running, flight, custom speed, and random movement inside an area
- Pause, resume, stop on the spot, session timer, schedules and a joystick
- Search, saved places and routes, folders, history, GPX import and export
- Eight themes, including one with your own colour

## Install on Android

Needs Android 9 or newer.

1. Download the APK from the [latest release](https://github.com/zenou101/larp-gps/releases/latest) and open it on the phone. Allow installs from your
   browser or file manager if Android asks.
2. Follow the setup in the app: turn on Developer options, choose Larp GPS as the mock location app, allow precise location.
3. Pick a place and press **Start simulation**, or open **Routes** and press **Choose starting location**.

It installs over older versions and keeps your data. The app tells you about new releases and never installs anything by itself.

There is no iPhone or Bridge release yet. You can [build them yourself](docs/BUILDING.md).

## Take part

Download it, change it, make your own version, share it. Improvements are welcome as pull requests.

- [Build every part from source](docs/BUILDING.md)
- [Contribute](CONTRIBUTING.md) · [Code of conduct](CODE_OF_CONDUCT.md)
- [Report a bug or suggest a feature](https://github.com/zenou101/larp-gps/issues/new/choose) · [Report a security problem](SECURITY.md)

## Documents

| | |
|---|---|
| Privacy | [Privacy policy and online services](docs/PRIVACY.md) |
| Limits | [Android](docs/LIMITATIONS.md) · [iPhone](ios/README.md#known-limitations) · [What iPhones allow](ios/docs/LOCATION_SIMULATION.md) |
| Tests | [Android](docs/TEST_REPORT.md) · [iPhone](ios/docs/TEST_REPORT.md) · [Bridge](bridge/docs/TEST_REPORT.md) |
| Changes | [Project and Android](CHANGELOG.md) · [iPhone](ios/CHANGELOG.md) |
| More | [iPhone app](ios/README.md) · [Bridge](bridge/README.md) · [Releasing](docs/RELEASING.md) |

## Licences

| Part | Licence |
|---|---|
| Android app, iPhone app and everything else outside `bridge/` | [MIT](LICENSE) |
| Larp GPS Bridge, everything in `bridge/` | [GPL-3.0-or-later](bridge/LICENSE) |
| Libraries, map data and services | Their own: [third-party notices](docs/THIRD_PARTY.md) |

What this means when you share a changed version: [docs/LICENSING.md](docs/LICENSING.md). Not affiliated with Apple, Google or Samsung.
