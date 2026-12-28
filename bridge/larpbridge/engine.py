"""Keeps one iPhone connected and moves its simulated position.

All movement is worked out here, on the PC, so a route keeps going while the iPhone shows another app or is locked.
Rules it never breaks: the event loop is never blocked (iOS drops the simulation if it is), stopping always asks iOS
for the real location back, and a reset that could not be delivered is remembered and sent on the next connection.
"""

from __future__ import annotations

import asyncio
import contextlib
import logging
from pathlib import Path
from time import monotonic
from typing import Callable

from .device import Devices, Session
from .errors import BridgeError
from .motion import (MAX_STEP, Fix, Hold, Route, Stick, Timed, Wander, clamp_speed, number, point, points)

log = logging.getLogger("bridge")

SCAN_EVERY = 2.0
TICK = 1.0
STICK_TICK = 0.5
# iOS 26 and later can fall back to the real location when a fixed position is only sent once.
REFRESH = 4.0
RETRY = (1.0, 2.0, 4.0, 8.0, 15.0)

RESET_LATER = ("The reset could not reach the iPhone. It will be sent as soon as the iPhone is connected again. "
               "Restarting the iPhone also brings the real location back.")


class Bridge:
    def __init__(self, devices: Devices, marker: Path | None = None, on_active: Callable[[bool], None] | None = None,
                 clock: Callable[[], float] = monotonic):
        self.devices = devices
        self.marker = marker
        self.on_active = on_active or (lambda active: None)
        self.clock = clock
        self.conn = "none"  # none, connecting, connected, lost
        self.found: dict = {"driver": True, "usb": [], "wireless": []}
        self.steps: dict[str, str] = {}
        self.error: dict | None = None
        self.sim = "idle"  # idle, active, paused
        self.motion = Hold()
        self.fix: Fix | None = None
        self.speed = 1.4
        self.name = ""
        self.source = "pc"
        self.line: list = []
        self.line_rev = 0
        self.ends: float | None = None  # when the session timer stops everything
        self.needs_reset = bool(marker and marker.exists())
        self._session: Session | None = None
        self._target: tuple[str, bool] | None = None
        self._io = asyncio.Lock()
        self._wake = asyncio.Event()
        self._force = False
        self._sent_at = 0.0
        self._connect_task: asyncio.Task | None = None
        self._tasks: list[asyncio.Task] = []

    # Life cycle

    def start(self) -> None:
        self._tasks = [asyncio.create_task(self._watch()), asyncio.create_task(self._pump())]

    async def shutdown(self) -> None:
        for task in self._tasks:
            task.cancel()
        await asyncio.gather(*self._tasks, return_exceptions=True)
        await self.disconnect()

    # Connection

    async def connect(self, udid: str | None = None, wireless: bool = False) -> None:
        if self.conn in ("connecting", "connected"):
            return
        self.found = await self.devices.scan()
        if not wireless and not self.found["driver"]:
            raise BridgeError("no-driver", "Windows cannot reach iPhones yet. Install Apple Devices from the "
                                           "Microsoft Store and open it once.")
        choices = self.found["wireless" if wireless else "usb"]
        if udid is None:
            if len(choices) > 1:
                raise BridgeError("many", "More than one iPhone is available. Unplug the others first.")
            udid = choices[0] if choices else None
        if udid not in choices:
            raise BridgeError("gone", "No iPhone was set up for Wi-Fi yet. Connect it by cable once." if wireless
                              else "No iPhone found. Plug it in with a data cable and unlock it.")
        self._target = (udid, wireless)
        self._connect_task = asyncio.create_task(self._open())
        try:
            await self._connect_task
        except asyncio.CancelledError:
            if asyncio.current_task().cancelling():  # type: ignore[union-attr]
                raise
        except BridgeError as error:
            self._target = None
            self.conn = "none"
            self._fail(error)
            raise

    async def connect_any(self) -> None:
        """Cable first, then Wi-Fi if it was set up."""
        found = await self.devices.scan()
        await self.connect(wireless=not found["usb"] and bool(found["wireless"]))

    async def _open(self) -> None:
        assert self._target
        again = self.conn == "lost"
        self.conn, self.steps = "connecting", {}
        if not again:
            self.error = None
        try:
            self._session = await self.devices.open(*self._target, self.steps.__setitem__)
        except BaseException:
            self.conn = "lost" if again else "none"
            raise
        self.conn, self.error = "connected", None
        log.info("connected")
        if self.sim == "idle" and self.needs_reset:
            with contextlib.suppress(BridgeError):
                await self._reset()
        self._force = True
        self._wake.set()

    async def disconnect(self) -> None:
        """Gives the real location back and lets go of the iPhone."""
        self._target = None
        if self._connect_task and not self._connect_task.done():
            self._connect_task.cancel()
            await asyncio.gather(self._connect_task, return_exceptions=True)
        with contextlib.suppress(BridgeError):
            await self.stop()
        session, self._session = self._session, None
        self.conn = "none"
        if session:
            await session.close()

    async def _lose(self, error: Exception) -> None:
        log.warning("connection lost: %s", type(error).__name__)
        session, self._session = self._session, None
        self.conn = "lost" if self._target else "none"
        self._fail(BridgeError("lost", "The iPhone was disconnected. Reconnecting as soon as it is reachable."))
        if session:
            await session.close()

    def _fail(self, error: BridgeError) -> None:
        self.error = {"code": error.code, "message": error.message}

    async def _watch(self) -> None:
        attempt, not_before = 0, 0.0
        while True:
            if self.conn != "connecting":
                with contextlib.suppress(Exception):
                    self.found = await self.devices.scan()
            if self.conn == "lost" and self._target and self.clock() >= not_before:
                udid, wireless = self._target
                if wireless or udid in self.found["usb"]:
                    try:
                        self._connect_task = asyncio.create_task(self._open())
                        await self._connect_task
                        attempt = 0
                    except BridgeError:
                        not_before = self.clock() + RETRY[min(attempt, len(RETRY) - 1)]
                        attempt += 1
                    except asyncio.CancelledError:
                        if asyncio.current_task().cancelling():  # type: ignore[union-attr]
                            raise
            else:
                attempt = attempt if self.conn == "lost" else 0
            await asyncio.sleep(SCAN_EVERY)

    # Simulation

    def _begin(self, motion, fix: Fix, name: str, source: str, line: list | None = None) -> None:
        if self.conn != "connected":
            raise BridgeError("not-connected", "Connect the iPhone to Bridge first.")
        self.motion, self.fix, self.name, self.source = motion, fix, str(name)[:80], source
        self.line = line or []
        self.line_rev += 1
        if source == "pc":
            self.ends = None
        self.sim, self.error = "active", None
        self._send_now()
        self.on_active(True)

    def _send_now(self) -> None:
        self._force = True
        self._wake.set()

    def hold(self, lat, lon, name="", source="pc") -> None:
        self._begin(Hold(), Fix(*point(lat, lon)), name, source)

    def route(self, line, speed, end="stop", name="", travelled=0.0, reversed=False, source="pc") -> None:
        motion = Route(points(line), end, number(travelled, "start distance"), bool(reversed))
        pace = clamp_speed(speed)
        spot, heading = motion.sample(motion.length - motion.travelled if motion.reversed else motion.travelled)
        self._begin(motion, Fix(*spot, heading), name, source, motion.line)
        self.speed = pace

    def track(self, line, times, rate=1.0, name="", source="pc") -> None:
        motion = Timed(points(line), times, rate)
        self._begin(motion, Fix(*motion.line[0]), name, source, motion.line)

    def area(self, lat, lon, radius, speed, name="", source="pc") -> None:
        center, pace = point(lat, lon), clamp_speed(speed)
        self._begin(Wander(center, radius), Fix(*center), name, source)
        self.speed = pace

    def stick(self, heading, throttle, speed=None, source="pc") -> None:
        if self.sim == "idle" or self.fix is None:
            raise BridgeError("idle", "Choose a place first, then use the joystick.")
        if speed is not None:
            self.speed = clamp_speed(speed)
        if not isinstance(self.motion, Stick):
            motion = Stick()
            motion.push(heading, throttle)
            self._begin(motion, self.fix, self.name, source)
        else:
            self.motion.push(heading, throttle)
        self.sim = "active"

    def set_speed(self, speed) -> None:
        self.speed = clamp_speed(speed)

    def pause(self) -> None:
        if self.sim == "active":
            self.sim = "paused"

    def resume(self) -> None:
        if self.sim == "paused":
            self.sim = "active"
            self._wake.set()

    def timer(self, seconds) -> None:
        """Ends the simulation after so many seconds, also while the iPhone app is asleep. None turns it off."""
        self.ends = None if seconds is None else self.clock() + min(max(number(seconds, "timer"), 0.0), 86_400.0)

    async def stop(self) -> None:
        """Ends the simulation and asks iOS for the real location back."""
        self.sim, self.motion, self.fix, self.name, self.line = "idle", Hold(), None, "", []
        self.ends = None
        self.line_rev += 1
        self.on_active(False)
        await self._reset()

    async def _reset(self) -> None:
        async with self._io:
            if self._session is None:
                if self.needs_reset:
                    self._fail(BridgeError("reset-later", RESET_LATER))
                return
            try:
                await self._session.clear()
                self._mark(False)
                return
            except Exception as error:  # noqa: BLE001 - every device failure is handled the same way
                await self._lose(error)
        self._fail(BridgeError("reset-later", RESET_LATER))
        raise BridgeError("reset-later", RESET_LATER)

    def _mark(self, dirty: bool) -> None:
        """Remembers on disk that a reset is owed, so it survives a crash. No position is stored."""
        if dirty == self.needs_reset:
            return
        self.needs_reset = dirty
        if self.marker:
            with contextlib.suppress(OSError):
                self.marker.touch() if dirty else self.marker.unlink(missing_ok=True)

    async def _pump(self) -> None:
        last = self.clock()
        while True:
            with contextlib.suppress(TimeoutError):
                async with asyncio.timeout(STICK_TICK if isinstance(self.motion, Stick) else TICK):
                    await self._wake.wait()
            self._wake.clear()
            now = self.clock()
            dt, last = min(max(now - last, 0.0), MAX_STEP), now
            if self.ends is not None and now >= self.ends:
                with contextlib.suppress(BridgeError):
                    await self.stop()
            await self._tick(dt, now)

    async def _tick(self, dt: float, now: float) -> None:
        async with self._io:
            if self.sim == "idle" or self._session is None or self.fix is None:
                return
            force, self._force = self._force, False
            if self.sim == "active" and not force:
                before = self.fix.point
                self.fix = self.motion.step(self.fix, self.speed, dt)
                force = self.fix.point != before
                if not self.motion.moving and not isinstance(self.motion, Hold):
                    self.motion = Hold()
            elif self.sim == "paused":
                self.fix.speed = 0.0
            if not force and now - self._sent_at < REFRESH:
                return
            self._mark(True)
            try:
                await self._session.set(self.fix.lat, self.fix.lon)
                self._sent_at = now
            except Exception as error:  # noqa: BLE001
                self._force = True
                await self._lose(error)

    async def command(self, op: str, args: dict, source: str) -> None:
        """The simulation commands, shared by the window and the paired iPhone."""
        def take(*names: str) -> dict:
            return {n: args[n] for n in names if n in args} | {"source": source}

        try:
            match op:
                case "place":
                    self.hold(**take("lat", "lon", "name"))
                case "route":
                    self.route(**take("line", "speed", "end", "name", "travelled", "reversed"))
                case "area":
                    self.area(**take("lat", "lon", "radius", "speed", "name"))
                case "stick":
                    self.stick(**take("heading", "throttle", "speed"))
                case "speed":
                    self.set_speed(args["speed"])
                case "timer":
                    self.timer(args["seconds"])
                case "pause":
                    self.pause()
                case "resume":
                    self.resume()
                case "stop":
                    await self.stop()
                case "connect":
                    await self.connect_any()
                case _:
                    raise BridgeError("bad-input", "Bridge does not know this command. Update Bridge or Larp GPS.")
        except (TypeError, KeyError):
            raise BridgeError("bad-input", "The command is incomplete.") from None

    # What the window and the iPhone see

    def status(self) -> dict:
        info = self._session.info if self._session else {}
        fix = self.fix
        progress = getattr(self.motion, "progress", None)
        return {
            "conn": self.conn, "ios": info.get("ios"), "wireless": bool(info.get("wireless")),
            "sim": self.sim, "mode": self.motion.kind, "name": self.name, "source": self.source,
            "lat": fix.lat if fix else None, "lon": fix.lon if fix else None,
            "bearing": fix.bearing if fix else 0.0, "moving": fix.speed if fix else 0.0, "speed": self.speed,
            "progress": progress() if progress and self.sim != "idle" else None,
            "line": self.line_rev, "needsReset": self.needs_reset and self.sim == "idle", "error": self.error,
        }
