# Build Larp GPS yourself

No account, key or secret is needed for any build here, except an Apple account to put the iPhone app on an iPhone.

    git clone https://github.com/zenou101/larp-gps.git
    cd larp-gps

| You want | You need |
|---|---|
| [Android APK](#android-apk) | Windows, macOS or Linux; JDK 17 or newer; Android SDK |
| [iPhone app in the simulator](#iphone-app-in-the-simulator) | A Mac with Xcode 26 |
| [iPhone app on an iPhone](#iphone-app-on-an-iphone) | The same, and an Apple account |
| [Bridge](#bridge-for-windows) | Windows 10 or 11 (64-bit), Python 3.12 |

No Mac or PC at hand? Fork the repository and open **Actions** in your fork: the three workflows build everything on GitHub's machines,
which are free for public repositories.

## Android APK

1. Install a JDK, version 17 or newer (tested with 21), for example from https://adoptium.net.
2. Install [Android Studio](https://developer.android.com/studio), or only its command-line tools. Then install what the build uses:

       sdkmanager --licenses
       sdkmanager "platforms;android-37.2" "build-tools;37.0.0" "platform-tools"

3. Tell the build where the SDK is: set `ANDROID_HOME`, or create `local.properties` with `sdk.dir=...`. Android Studio does it for you.
4. Test and build (`gradlew.bat` instead of `./gradlew` on Windows):

       ./gradlew testDebugUnitTest lintDebug
       ./gradlew assembleDebug assembleRelease

   Gradle and all libraries are downloaded the first time.

| Result | For |
|---|---|
| `app/build/outputs/apk/debug/app-debug.apk` | Every CPU type, also emulators |
| `app/build/outputs/apk/release/app-release.apk` | Phones (arm64, armv7) |

Install it with `adb install path/to.apk`. If the official app is installed, Android refuses, because your signature is another one. Export
your data in the app and uninstall it first, or change `applicationId` in `app/build.gradle.kts` to have both.

**Signing.** Without further steps the release build is signed with your computer's debug key. For your own key, make one with
`keytool -genkeypair -v -keystore my.jks -alias larp -keyalg RSA -keysize 4096 -validity 10000`, then create `keystore.properties` in the main folder:

    storeFile=my.jks
    storePassword=...
    keyAlias=larp
    keyPassword=...

Git ignores both files. Never commit them, and keep a copy: without the key you cannot update your own app.

**Windows:** if a path becomes too long, add `-PlarpBuildRoot=C:/larp-build`. The results are then in that folder.

**Update notices** come from `GITHUB_REPO` in `app/build.gradle.kts`. Change it to your fork if you publish your own releases. The links on
the About page follow it.

## iPhone app in the simulator

The app uses no third-party code, so there is nothing else to install. Open `ios/LarpGPS.xcodeproj` in Xcode 26, choose the scheme
**LarpGPS Simulator** and an iPhone, and press Run. From a terminal:

    cd ios
    xcodebuild test -project LarpGPS.xcodeproj -scheme "LarpGPS Simulator" \
      -destination "platform=iOS Simulator,name=iPhone 17" -only-testing:LarpGPSTests
    xcodebuild build -project LarpGPS.xcodeproj -scheme "LarpGPS Simulator" \
      -destination "generic/platform=iOS Simulator" -derivedDataPath build/sim

The app is then in `build/sim/Build/Products/Simulator-iphonesimulator/LarpGPS.app`. `xcrun simctl install booted <that path>` puts it
in the open simulator.

## iPhone app on an iPhone

Apple requires every app on an iPhone to be signed by an Apple account. This project does not go around that.

**With a Mac.** Create `ios/Config/Local.xcconfig`, which Git ignores, with the line `DEVELOPMENT_TEAM = YOURTEAMID`, or choose your team
in Xcode. Connect the iPhone, choose the scheme **LarpGPS Device** and press Run. If the identifier `com.larpgps.app` is taken, use one of your own.

**An unsigned IPA,** to sign later with your own account and tool:

    cd ios
    xcodebuild build -project LarpGPS.xcodeproj -scheme "LarpGPS Device" -destination "generic/platform=iOS" \
      -derivedDataPath build/device CODE_SIGNING_ALLOWED=NO
    mkdir -p build/Payload
    cp -R build/device/Build/Products/Device-iphoneos/LarpGPS.app build/Payload/
    (cd build && zip -qry LarpGPS-unsigned.ipa Payload)

An iPhone does not accept this file until it is signed. With a free Apple account a signature lasts seven days.

**A signed IPA for others** needs a paid Apple Developer account: [ios/README.md](../ios/README.md#automated-builds).

This app has not run on a real iPhone yet. If you try it, please [say how it went](https://github.com/zenou101/larp-gps/issues/new/choose).

## Bridge for Windows

Install 64-bit [Python 3.12](https://www.python.org/downloads/windows/). In PowerShell:

```powershell
cd bridge
py -3.12 -m venv .venv
.venv\Scripts\python -m pip install --require-hashes -r requirements.lock
.venv\Scripts\python -m pytest -q tests
.venv\Scripts\python -m larpbridge --demo
.venv\Scripts\python build.py
```

`--demo` opens the program with a pretend iPhone. `build.py` makes `dist\LarpGPS-Bridge\LarpGPS-Bridge.exe`, a ZIP of that folder and its SHA-256.
The program needs the whole folder. It is not signed, so Windows may warn.

Use the separate `.venv`: `build.py` writes the licence of every installed package into the download.

The window uses Microsoft Edge WebView2, which is part of Windows 11 and most Windows 10 installations. A real iPhone also needs
[Apple Devices](https://apps.microsoft.com/detail/9np83lwlpz9k) from the Microsoft Store.

If you share the program, share its source too: [LICENSING.md](LICENSING.md).
