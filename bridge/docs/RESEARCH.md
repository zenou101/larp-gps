# Can Larp GPS move the location of the whole iPhone?

Researched on 28 December 2026 from project source code, release notes and forum posts. "Read" means taken from source
code or documentation. "Reported" means someone else says so. Nothing here was measured on an iPhone by this project.

## Short answer

Yes, with a computer. An iPhone in Developer Mode accepts a simulated location from a computer it trusts, and passes it to
apps that use Core Location. An app on the iPhone cannot do this for other apps. The practical design is a companion on
the PC that holds the developer connection and does the moving, and the iPhone app as its remote control.

## Options

| Option | Whole iPhone | Verdict |
|---|---|---|
| App alone | No | No public interface exists |
| Windows PC by USB, pymobiledevice3 | Yes, reported | **Used.** Since [9.30](https://newreleases.io/project/github/doronz88/pymobiledevice3/release/v9.30.0) without administrator rights |
| The same over Wi-Fi, after one setup by cable | Yes, reported | **Used, as an option.** Less reliable: the iPhone can drop Wi-Fi when locked |
| Xcode on a Mac | Yes | Documented by [Apple](https://help.apple.com/xcode/mac/current/en.lproj/dev1b4074150.html). Works without Bridge; needs a Mac |
| XCUITest `XCUIDevice.location` | For [tests](https://developer.apple.com/documentation/xcode/simulating-location-in-tests) | Needs Xcode and a test run; not suited for everyday use |
| iPhone alone after setup, as in [StikDebug](https://github.com/StikDebug/StikDebug/releases) | Reported | Not used: it keeps the pairing key on the phone and routes traffic through a local VPN, against this project's rules |
| External GPS accessory | In principle | Not used: accessories need Apple's MFi programme, and [Bad Elf reported](https://badelf.freshdesk.com/support/solutions/articles/5000749742) a limit on positions far from the real one in iOS 11 |

Similar open programs: [Locus](https://github.com/abdiopp/locus) (USB, Windows and Mac),
[iphone-location-simulator](https://github.com/vicentefc/iphone-location-simulator) (Wi-Fi, Windows). Their notes support
the choices below. No code was copied from them.

## What the library does (read in pymobiledevice3 11.84.0)

1. Apple's Windows driver connects to the iPhone over USB. The iPhone must trust the PC.
2. From iOS 17.4 a tunnel runs inside the program, so no network driver or administrator is needed.
3. A developer image is mounted once per restart of the iPhone. It is downloaded and signed by Apple for that iPhone.
4. The `LocationSimulation` developer channel takes one coordinate at a time, or the request to stop.

The simulated location ends with the connection, so the program has to stay open and the PC awake.

## Findings that shaped Bridge

| Finding | Source | What Bridge does |
|---|---|---|
| The location reverts if the program's network loop stalls | [Issue 2176](https://github.com/doronz88/pymobiledevice3/issues/2176) | The connection runs on its own thread and never waits for the window |
| On iOS 26 and 27 a location sent once can revert | iphone-location-simulator notes | A fixed place is repeated every 4 seconds |
| Stopping gets no answer from iOS | Read | The window says "reset sent", not "restored", and asks you to check Maps |
| The list of services is read once per tunnel | Read | The image is mounted first, then the lasting tunnel is opened |
| Windows cannot use the iPhone's `fe80` addresses, and trying ends the search | iphone-location-simulator notes, read | They are skipped; IPv4 comes first |
| iOS suspends apps in the background | Apple's design | Routes run on the PC, not on the iPhone |
| Apple may change these services in any iOS release | Reported for several versions | The library version is pinned; a new iOS may need a new Bridge |

## Audit of the prototype (LarpGPS-Bridge-Windows.zip)

Harmless: no hidden network use, no stored secrets. Its 13 tests pass on Windows, all with a simulated phone.
Kept as ideas: strict GPX reading, a reset at every exit, errors without device identifiers.

Problems found:

- After mounting the developer image it keeps the tunnel opened before. By the library's code, that tunnel does not know
  the location service yet, so the first preparation after a restart of the iPhone should fail and the second succeed.
- A fixed place is sent only once.
- Console menu only, needs Python, no automatic detection, reconnection, pause or phone control, 15 minutes at most.

## Compatibility

| | Bridge 0.1.0 |
|---|---|
| Windows 10 and 11, 64-bit | Intended. Program and window tested on Windows 10 |
| Windows on Arm, macOS, Linux | No |
| iOS 17.4 to 18 | Intended by cable. Not tested |
| iOS 26 and 27 | Intended by cable. Not tested |
| iOS 17.0 to 17.3 | No, update the iPhone. They need a different connection |
| iOS 16 and older | No. Larp GPS itself needs iOS 17 |
| Wi-Fi, after one setup by cable | Experimental. Not tested |
| iPad | Accepted by the program. Not tested |

Limits outside Bridge: apps that use other signals (IP address, Wi-Fi, mobile network) or detect simulation may show
something else. Reportedly Find My can keep the real location.
