# Licences and what they cover

This is an explanation, not legal advice. The licence files are what counts.

| Files | Licence | Text |
|---|---|---|
| `app/`, `ios/`, `docs/`, `.github/`, build files, and everything else not named below | MIT | [LICENSE](../LICENSE) |
| `bridge/` | GPL-3.0-or-later | [bridge/LICENSE](../bridge/LICENSE) |
| `bridge/larpbridge/web/vendor/` (MapLibre GL JS) | BSD 3-Clause and the notices in its file | [maplibre-LICENSE.txt](../bridge/larpbridge/web/vendor/maplibre-LICENSE.txt) |
| `gradlew`, `gradlew.bat`, `gradle/wrapper/` (Gradle) | Apache 2.0 | [apache-2.0.txt](../app/src/main/assets/licenses/apache-2.0.txt) |
| `CODE_OF_CONDUCT.md` (Contributor Covenant) | CC BY 4.0 | https://creativecommons.org/licenses/by/4.0/ |
| Licence texts themselves | May be copied, not changed | |

Libraries that are downloaded during a build, map data and online services: [THIRD_PARTY.md](THIRD_PARTY.md).

## Why two licences

Bridge is built on pymobiledevice3, which is under the GPL, version 3 or later. A program that contains it can only be shared under
the GPL. The Android and iPhone apps contain none of that code. The iPhone app and Bridge are separate programs that talk
over the network, and neither contains code of the other.

So: do not copy code from `bridge/` into the apps, unless you wrote it. MIT code from the apps may be copied into Bridge if its notice stays.

## If you share your own version

- **Android or iPhone app:** keep the copyright line and the MIT text. The apps show both under Settings › About. You may sell it
  or keep your changes private. Keep the notices of the libraries too.
- **Bridge:** keep the GPL, say what you changed, and give the people who get the program its complete source.
- **Any part:** give your version its own name, icon and app identifier, so that nobody mistakes it for the official one. The licences
  do not require this; it is a request.
- Android updates need the same signing key, so your build cannot update an official installation.
- The map, search and road services are run by others and have their own rules. A version with many users needs its own arrangement.

## Copyright

The copyright of the code belongs to the people who wrote it. `zenou101` is the GitHub account of the project's owner. Contributors keep
the copyright of their contributions and license them under the licence of the part they change.

## Things to know

- **Google Play services Location** in the Android app is under the Android Software Development Kit License. It is free to use and share as
  part of an app, but it is not open source. MIT covers this project's code, not that library. A version without it is possible but does
  not exist yet; stores that accept only open-source software, such as F-Droid, would need one.
- **Apple's frameworks** (MapKit and others) belong to iOS and are not part of this repository.
- **Bridge and Apple's app store:** Bridge is a Windows program and is not meant for a store.
- **Bridge downloads Apple's developer files** when it first connects to an iPhone. They are Apple's, are not part of this project and are
  not included in the download.
- One package that is installed for building Bridge, `symbolicator-server` 0.7.0, does not state its licence. It is left out of the program
  that is shared, see `bridge/bridge.spec`.
