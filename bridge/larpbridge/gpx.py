"""Reads GPX files without trusting them: size limits, no DTDs, no external entities."""

from __future__ import annotations

import io
from datetime import datetime, timezone

from defusedxml import DefusedXmlException, ElementTree

from .errors import BridgeError
from .motion import MAX_POINTS, Point, distance, point

MAX_BYTES = 10 * 1024 * 1024


def _name(tag: object) -> str:
    return tag.rsplit("}", 1)[-1] if isinstance(tag, str) else ""


def _time(text: str | None) -> float | None:
    try:
        when = datetime.fromisoformat((text or "").strip())
    except ValueError:
        return None
    return (when if when.tzinfo else when.replace(tzinfo=timezone.utc)).timestamp()


def read(data: bytes) -> dict:
    """Returns {name, points, times}. `times` is None when the file has no usable timestamps.

    Tracks are used first, then routes, then waypoints. The pieces of a track are joined in order.
    """
    if len(data) > MAX_BYTES:
        raise BridgeError("gpx", "This GPX file is larger than 10 MB.")
    try:
        root = ElementTree.parse(io.BytesIO(data), forbid_dtd=True).getroot()
    except (DefusedXmlException, ElementTree.ParseError, ValueError, LookupError):
        raise BridgeError("gpx", "This is not a readable GPX file.") from None
    if _name(root.tag) != "gpx":
        raise BridgeError("gpx", "This is not a GPX file.")

    found: dict[str, list[tuple[Point, float | None]]] = {"trkpt": [], "rtept": [], "wpt": []}
    title = ""
    for node in root.iter():
        kind = _name(node.tag)
        if kind == "name" and not title:
            title = (node.text or "").strip()[:80]
        if kind not in found:
            continue
        try:
            spot = point(float(node.get("lat", "")), float(node.get("lon", "")))
        except ValueError:
            raise BridgeError("gpx", "A point in this file has no valid position.") from None
        when = next((_time(c.text) for c in node if _name(c.tag) == "time"), None)
        found[kind].append((spot, when))
        if len(found[kind]) > MAX_POINTS:
            raise BridgeError("gpx", f"This file has more than {MAX_POINTS} points.")

    rows = next((r for r in found.values() if len(r) > 1), None) or next((r for r in found.values() if r), None)
    if not rows:
        raise BridgeError("gpx", "This file has no points.")
    line = [r[0] for r in rows]
    stamps = [r[1] for r in rows]
    if len(line) < 2 or None in stamps:
        return {"name": title, "points": line, "times": None}

    kept, times = [line[0]], [0.0]
    for spot, stamp in zip(line[1:], stamps[1:]):
        t = stamp - stamps[0]  # type: ignore[operator]
        if t < times[-1]:
            raise BridgeError("gpx", "The times in this file go backwards.")
        if t == times[-1]:
            if distance(spot, kept[-1]) > 1:
                raise BridgeError("gpx", "Two different places in this file have the same time.")
            continue
        kept.append(spot)
        times.append(t)
    if len(kept) < 2:
        return {"name": title, "points": line, "times": None}
    return {"name": title, "points": kept, "times": times}
