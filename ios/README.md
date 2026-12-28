# Larp GPS for iPhone

Native Swift app (SwiftUI, MapKit, Core Location) with no third-party code. iPhone only, iOS 17 and newer, version 1.3.0.
It is separate from the Android project in the folder above. Licence: [MIT](../LICENSE). All builds step by step: [BUILDING.md](../docs/BUILDING.md).

**Status: in development, no release yet. It compiles and all its tests pass on GitHub's macOS machines. It has not run on a
real iPhone.** See [TEST_REPORT.md](docs/TEST_REPORT.md).

- No Mac or iPhone? Read [TESTING_ON_WINDOWS.md](docs/TESTING_ON_WINDOWS.md).
- What iPhones allow: [LOCATION_SIMULATION.md](docs/LOCATION_SIMULATION.md).
- Changes: [CHANGELOG.md](CHANGELOG.md).

## Open and run on a Mac

Open `LarpGPS.xcodeproj` in Xcode 26, choose a scheme, press Run.

| Scheme and configuration | For | Signing |
|---|---|---|
| LarpGPS Simulator | Simulator, tests, cloud simulators | None |
| LarpGPS Device | Your own iPhone | Your Apple account, free or paid |
| LarpGPS Distribution | Signed IPA for others | Paid account, certificate and profile |

For Device, create `Config/Local.xcconfig` (ignored by git) containing `DEVELOPMENT_TEAM = YOURTEAMID`, or pick your
team in Xcode. If Xcode says the bundle identifier is taken, change `com.larpgps.app` to one of your own.

Tests from a terminal:

    xcodebuild test -project LarpGPS.xcodeproj -scheme "LarpGPS Simulator" -destination "platform=iOS Simulator,name=iPhone 17"

## Automated builds

`.github/workflows/ios.yml` runs when files in `ios/` or Bridge's program code are pushed, or by hand from the Actions tab. It should produce:

| Artifact | Contents |
|---|---|
| `test-results-…` | Results of the unit tests and of three walkthroughs with a screenshot of each screen |
| `ios-apps` | `LarpGPS-simulator.app.tar.gz`, and `LarpGPS-unsigned.ipa`, which must be signed before an iPhone accepts it |
| `ios-signed` | A signed IPA. Only by hand, with "signed" ticked, and only when the secrets below exist |

The signed build needs a paid Apple Developer account. Add these under Settings, Secrets and variables, Actions. Never
commit them.

| Secret | Value |
|---|---|
| `IOS_CERTIFICATE_P12_BASE64` | Your distribution certificate, exported as .p12, in base64 |
| `IOS_CERTIFICATE_PASSWORD` | The password of that file |
| `IOS_PROVISIONING_PROFILE_BASE64` | The provisioning profile for `com.larpgps.app`, in base64 |
| `IOS_TEAM_ID` | Your team identifier |

The optional variable `IOS_EXPORT_METHOD` defaults to `release-testing` (registered devices).

## Update notices

The app asks GitHub for the newest release at most once a day and shows a card on the map. It counts a release as an
iPhone update only if a file ending in `.ipa` is attached, so an Android-only release does not bother iPhone users.

## Layout

    LarpGPS/Core    geography, movement, GPX
    LarpGPS/Sim     the in-app simulation and the link to Bridge
    LarpGPS/Data    themes, settings, saved data (JSON files)
    LarpGPS/Net     road routes, search, one-time location, encrypted connection to Bridge
    LarpGPS/App     app state and the guided route flow
    LarpGPS/UI      screens and the map
    LarpGPSTests, LarpGPSUITests, Config

Folders are synchronised with Xcode: a new file in one of them joins the project by itself.

## Known limitations

- By itself, the app simulates only inside itself. For the whole iPhone it needs [Larp GPS Bridge](../bridge/README.md) on a Windows PC.
- Without Bridge, a journey pauses when you leave the app or lock the phone, and carries on from the same spot.
- iOS does not allow these Android features: changing the location of the whole phone without a computer, a joystick over other apps, a
  schedule that starts without a tap (you get a notification instead), and a Quick Settings tile (Shortcuts and Siri
  actions take its place). Apple manages the map cache, so there is no button to clear it.
- Apple's map can be dark or light but not recoloured, so the "Themed" map is not purple.
- The map, search and road routes need a connection. Straight lines, areas, coordinates and saved routes do not.
- Up to 25 points on a road route. The free routing service allows about one request a second.
- No iPad layout.
