# Test with a real iPhone

Takes about 30 minutes. Use your own iPhone. Do not do this while travelling. **A moving marker in Larp GPS proves
nothing: always look at Apple Maps.**

## Before

1. Install Apple Devices from the Microsoft Store and open it once.
2. Unzip Bridge and open it. The first step should have a tick.
3. Plug in and unlock the iPhone, tap Trust, then **Connect iPhone**.
4. If Developer Mode is missing or off, follow the window. The iPhone restarts once.
5. In Apple Maps on the iPhone, tap the location arrow and note where you are.

Write down: iPhone model, iOS version, Windows version, and for each line OK, failed, or what you saw.

| # | Do this | Expected in Apple Maps |
|---|---|---|
| 1 | Move, Place: paste `48.8584, 2.2945`, Set iPhone location | Eiffel Tower within a few seconds |
| 2 | Wait 3 minutes | Still there, no jump to your real place |
| 3 | Route: click two points, Car, Start route | Moves along the road without large jumps |
| 4 | Pause, wait, resume | Stands still, then goes on |
| 5 | Open a GPX file with times | Moves as recorded |
| 6 | During a route, use other apps for 2 minutes | It kept moving |
| 7 | During a route, lock the iPhone for 2 minutes | It kept moving |
| 8 | Stop | Real location returns. Note how long it takes |
| 9 | Start a place, then pull out the cable | Bridge says Reconnecting. Real location returns |
| 10 | Plug in again | The simulation continues by itself |
| 11 | Start a place, close Bridge | Real location returns |
| 12 | Start a place, end Bridge in Task Manager | Note what happens. Then open Bridge and connect: it resets |
| 13 | Start a place, restart the iPhone | Real location after the restart |
| 14 | Set up Wi-Fi, disconnect, unplug, Connect over Wi-Fi, repeat 1, 3 and 7 | The same. Note any interruptions |
| 15 | Phone control: pair Larp GPS, start a place and a route there, use the joystick, leave the app, come back | Maps follows; Larp GPS picks the journey up again |
| 16 | Turn phone control off during a simulation in Larp GPS | Larp GPS says it is in the app only |

If the real location does not return: Settings, Reset iPhone location in Bridge, or restart the iPhone.

For a failure, choose Settings, Copy diagnostics. The text contains no location or device number.
