# Testing the iPhone app from Windows

Nothing here has been carried out yet. Prices and limits were read on the providers' own pages in December 2026 and can
change.

## 1. Build it on GitHub

Push the `ios` folder and `.github/workflows/ios.yml`. On GitHub, open **Actions**, **iOS**, the newest run. When it is
green, download `ios-apps` and the `test-results-…` files at the bottom. The two walkthrough ones hold screenshots, so this step alone shows
the app without any other service. Standard GitHub machines are free for public repositories.

The downloads are zip files. Unpack once; keep `LarpGPS-simulator.app.tar.gz` as it is.

## 2. Use it in your browser (optional)

Both services run the simulator build. Neither can run the IPA. Both need an account, which you create yourself.

**Run Cloud** (https://run.cloud): $5 of trial use without a card, about 250 minutes. The $15 monthly credit needs a
card.

    npm install -g runcloud
    runcloud login
    runcloud ios create --install ./LarpGPS-simulator.app.tar.gz

End the session with `runcloud ios delete SESSION_ID`, or minutes keep running.

**Revyl** (https://revyl.com): installation for Windows is at https://docs.revyl.com/install.md. It advertises free
monthly minutes without a card. After signing in and creating an app there:

    revyl build upload --file ./LarpGPS-simulator.app.tar.gz --platform ios --app YOUR_APP_ID

### What to try

1. Go through the welcome pages. Press **Choose starting location**.
2. Tap the map, drag the marker, confirm. Do the same for the destination.
3. Check that the line is drawn and the whole route is visible above the panel.
4. Start, pause, resume, **Stop here**: the marker must stay where it stopped.
5. Turn on the joystick and push it in each direction, also after rotating the map.
6. Try Pearl and one dark theme, large text, and landscape.
7. Export a route as GPX and import it again.
8. Press **My location** and refuse the permission: the app must say so and carry on.

A simulator does not show real GPS, haptics, battery use or true speed.

## 3. A real iPhone

**Free Apple account, from Windows.** Sideloadly or AltStore can sign `LarpGPS-unsigned.ipa` with an Apple account.
The app then runs for 7 days before it must be signed again, with about three such apps at a time. These are third-party
tools that ask for your Apple account; use a separate one. On the iPhone, turn on Developer Mode (Settings, Privacy and
Security) and trust the certificate (Settings, General, VPN and Device Management).

**Free Apple account, with a Mac.** Open the project, pick your team, choose your iPhone, press Run. Also 7 days.

**Paid account ($99 a year).** Use the signed build described in the [README](../README.md) for registered devices or
TestFlight. Nothing in this project needs you to buy this.
