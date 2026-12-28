# Contributing

Thank you for helping. Bug reports, ideas, translations, tests, documents and code are all welcome.

- **Bugs and ideas:** [open an issue](https://github.com/zenou101/larp-gps/issues/new/choose).
- **Security problems:** do not open an issue. See [SECURITY.md](SECURITY.md).
- **Your own version:** fork and go ahead, you need no permission. See [what the licences ask for](docs/LICENSING.md#if-you-share-your-own-version).

## Send a change

1. For anything large, open an issue first, so that your work is not wasted.
2. Fork the repository and make a branch from `main`. Only the owner can write to this repository.
3. Make one change per pull request. [Build and test it](docs/BUILDING.md); GitHub does it again on your pull request.
4. Open the pull request and fill in the form. The owner reviews it and decides about merging.

| You changed | Run |
|---|---|
| `app/` | `./gradlew testDebugUnitTest lintDebug` |
| `ios/` | The LarpGPS Simulator tests, or let GitHub run them |
| `bridge/` | `.venv\Scripts\python -m pytest -q tests` in `bridge/` |

Say honestly what you tested, and on which device. "Not tested on an iPhone" is a fine answer.

## What the official version stays

- Free: no ads, purchases, premium features, activation keys, accounts or usage limits.
- Private: no analytics or tracking. New network requests need a good reason and an entry in [PRIVACY.md](docs/PRIVACY.md).
- Honest: nothing that hides from other apps that a location is simulated, or gets around the security of a phone. No root or jailbreak.

Changes against these are not merged here. Your own version may differ, within the licences.

## Licence of your contribution

You keep your copyright. By opening a pull request you agree that your change is under the licence of the part it belongs to: **MIT** for
everything outside `bridge/`, **GPL-3.0-or-later** inside it. Send only code that you wrote or may pass on. For a new library, name its
licence and add it to [THIRD_PARTY.md](docs/THIRD_PARTY.md). GPL code cannot go into the Android or iPhone app.

Never commit keys, passwords, tokens, signing files, or real places from your life. Git keeps them forever.

## Where things are

    app/src/main/java/com/larpgps/app/
      core/   geography, movement, GPX (pure Kotlin)
      sim/    simulation state, mock providers, foreground service, overlay, tile
      data/   Room, DataStore, backup
      net/    search, routing and update check
      ui/     Compose screens, design system, map
    app/src/test/         unit and Robolectric behaviour tests
    app/src/androidTest/  instrumented tests
    ios/                  the iPhone app (Swift, SwiftUI) and its documents
    bridge/               the Windows program (Python) and its documents
    docs/                 building, licences, privacy, tests, releasing

Everyone here follows the [code of conduct](CODE_OF_CONDUCT.md).
