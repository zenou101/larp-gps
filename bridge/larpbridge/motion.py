"""How the simulated position moves. The maths matches the Larp GPS apps (spherical earth, metres, degrees)."""

from __future__ import annotations

import math
import random
from bisect import bisect_right
from dataclasses import dataclass

from .errors import BridgeError

EARTH = 6_371_008.8
MAX_STEP = 5.0  # longest catch-up after a stall, so the position never leaps ahead
MIN_SPEED, MAX_SPEED = 0.1, 340.0
MAX_POINTS = 50_000

Point = tuple[float, float]


def number(value: object, name: str = "number") -> float:
    if isinstance(value, bool) or not isinstance(value, (int, float)) or not math.isfinite(value):
        raise BridgeError("bad-input", f"The {name} is not a valid number.")
    return float(value)


def point(lat: object, lon: object) -> Point:
    a, b = number(lat, "latitude"), number(lon, "longitude")
    if not (-90 <= a <= 90 and -180 <= b <= 180):
        raise BridgeError("bad-input", "Latitude must be -90 to 90 and longitude -180 to 180.")
    return a, b


def points(rows: object) -> list[Point]:
    if not isinstance(rows, list) or not 2 <= len(rows) <= MAX_POINTS:
        raise BridgeError("bad-input", f"A route needs 2 to {MAX_POINTS} points.")
    out = []
    for row in rows:
        if not isinstance(row, (list, tuple)) or len(row) != 2:
            raise BridgeError("bad-input", "A route point needs a latitude and a longitude.")
        out.append(point(*row))
    return out


def clamp_speed(value: object) -> float:
    return min(max(number(value, "speed"), MIN_SPEED), MAX_SPEED)


def wrap_lon(lon: float) -> float:
    return (lon + 540) % 360 - 180


def distance(a: Point, b: Point) -> float:
    p1, p2 = math.radians(a[0]), math.radians(b[0])
    dl = math.radians(b[1] - a[1])
    h = math.sin((p2 - p1) / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2 * EARTH * math.asin(math.sqrt(min(max(h, 0.0), 1.0)))


def bearing(a: Point, b: Point) -> float:
    p1, p2, dl = math.radians(a[0]), math.radians(b[0]), math.radians(b[1] - a[1])
    y = math.sin(dl) * math.cos(p2)
    x = math.cos(p1) * math.sin(p2) - math.sin(p1) * math.cos(p2) * math.cos(dl)
    return math.degrees(math.atan2(y, x)) % 360


def destination(start: Point, heading: float, metres: float) -> Point:
    d, t = metres / EARTH, math.radians(heading)
    p1, l1 = math.radians(start[0]), math.radians(start[1])
    sine = min(max(math.sin(p1) * math.cos(d) + math.cos(p1) * math.sin(d) * math.cos(t), -1.0), 1.0)
    lon = l1 + math.atan2(math.sin(t) * math.sin(d) * math.cos(p1), math.cos(d) - math.sin(p1) * sine)
    return math.degrees(math.asin(sine)), wrap_lon(math.degrees(lon))


@dataclass
class Fix:
    lat: float
    lon: float
    bearing: float = 0.0
    speed: float = 0.0

    @property
    def point(self) -> Point:
        return self.lat, self.lon


class Hold:
    """Stays where it is."""

    kind = "place"
    moving = False

    def step(self, fix: Fix, speed: float, dt: float) -> Fix:
        return Fix(fix.lat, fix.lon, fix.bearing, 0.0)


class Route:
    """Follows a line at the chosen speed. `end` is stop, loop or pingPong, as in the apps."""

    kind = "route"

    def __init__(self, line: list[Point], end: str = "stop", travelled: float = 0.0, reversed_: bool = False):
        if end not in ("stop", "loop", "pingPong"):
            raise BridgeError("bad-input", "Unknown choice for the end of the route.")
        self.line, self.end, self.reversed = line, end, reversed_
        self.at = [0.0]
        for a, b in zip(line, line[1:]):
            self.at.append(self.at[-1] + distance(a, b))
        self.length = self.at[-1]
        self.travelled = min(max(travelled, 0.0), self.length)
        self.moving = True

    def sample(self, metres: float) -> tuple[Point, float]:
        d = min(max(metres, 0.0), self.length)
        i = min(bisect_right(self.at, d) - 1, len(self.line) - 2)
        a, b = self.line[i], self.line[i + 1]
        initial = bearing(a, b)
        if d >= self.length:
            return self.line[-1], initial
        spot = destination(a, initial, d - self.at[i])
        return spot, bearing(spot, b) if distance(spot, b) > 1 else initial

    def step(self, fix: Fix, speed: float, dt: float) -> Fix:
        travelled = self.travelled + speed * dt
        if travelled >= self.length:
            if self.end == "stop" or self.length < 1:
                travelled, self.moving = self.length, False
            else:
                legs, travelled = divmod(travelled, self.length)
                if self.end == "pingPong" and legs % 2:
                    self.reversed = not self.reversed
        self.travelled = travelled
        spot, heading = self.sample(self.length - travelled if self.reversed else travelled)
        if self.reversed:
            heading = (heading + 180) % 360
        return Fix(*spot, heading, speed if self.moving else 0.0)

    def progress(self) -> dict:
        return {"done": self.travelled, "total": self.length, "reversed": self.reversed}


class Timed:
    """Plays a recorded track at the times it was recorded, optionally faster or slower."""

    kind = "track"

    def __init__(self, line: list[Point], times: list[float], rate: float = 1.0):
        self.line, self.times = line, times
        self.rate = min(max(number(rate, "playback rate"), 0.1), 20.0)
        self.clock = 0.0
        self.total = times[-1]
        self.moving = True

    def step(self, fix: Fix, speed: float, dt: float) -> Fix:
        self.clock = min(self.clock + dt * self.rate, self.total)
        if self.clock >= self.total:
            self.moving = False
            return Fix(*self.line[-1], fix.bearing, 0.0)
        i = min(bisect_right(self.times, self.clock) - 1, len(self.line) - 2)
        a, b = self.line[i], self.line[i + 1]
        span = self.times[i + 1] - self.times[i]
        k = (self.clock - self.times[i]) / span
        metres = distance(a, b)
        heading = bearing(a, b) if metres > 0.01 else fix.bearing
        return Fix(*destination(a, heading, metres * k), heading, metres / span * self.rate)

    def progress(self) -> dict:
        return {"clock": self.clock, "duration": self.total}


class Wander:
    """Moves between random spots inside a circle."""

    kind = "area"
    moving = True

    def __init__(self, center: Point, radius: float):
        self.center = center
        self.radius = min(max(number(radius, "radius"), 5.0), 50_000.0)
        self.target = self.pick()

    def pick(self) -> Point:
        return destination(self.center, random.uniform(0, 360), self.radius * math.sqrt(random.random()))

    def step(self, fix: Fix, speed: float, dt: float) -> Fix:
        left, heading = distance(fix.point, self.target), bearing(fix.point, self.target)
        if left <= speed * dt:
            spot, self.target = self.target, self.pick()
            return Fix(*spot, heading, speed)
        return Fix(*destination(fix.point, heading, speed * dt), heading, speed)


class Stick:
    """Joystick movement. It stops by itself when the stick is not refreshed, for example if the phone goes quiet."""

    kind = "joystick"
    moving = True
    LEASE = 1.5

    def __init__(self) -> None:
        self.heading, self.throttle, self.left = 0.0, 0.0, 0.0

    def push(self, heading: float, throttle: float) -> None:
        self.heading = number(heading, "direction") % 360
        self.throttle = min(max(number(throttle, "throttle"), 0.0), 1.0)
        self.left = self.LEASE

    def step(self, fix: Fix, speed: float, dt: float) -> Fix:
        usable = min(dt, self.left)
        self.left -= usable
        pace = speed * self.throttle
        if usable <= 0 or pace <= 0:
            return Fix(fix.lat, fix.lon, fix.bearing, 0.0)
        return Fix(*destination(fix.point, self.heading, pace * usable), self.heading, pace)
