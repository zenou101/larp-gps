import math

import pytest

from larpbridge.errors import BridgeError
from larpbridge.gpx import read
from larpbridge.motion import Fix, Route, Timed, Wander, destination, distance, point, points

A = (0.0, 0.0)
B = (0.0, 0.01)


def drive(motion, start, speed, seconds):
    fix, out = Fix(*start), []
    for _ in range(seconds):
        fix = motion.step(fix, speed, 1.0)
        out.append(fix)
    return out


def test_route_keeps_its_speed_and_stops():
    r = Route([A, B, (0.01, 0.01)])
    path = drive(r, A, 10, 300)
    assert all(abs(distance(a.point, b.point) - 10) < 0.01 for a, b in zip(path, path[1:50]))
    assert path[-1].point == (0.01, 0.01) and not r.moving and path[-1].speed == 0
    assert abs(path[0].bearing - 90) < 0.01


def test_back_and_forth_and_loop():
    r = Route([A, B], "pingPong")
    lon = [f.lon for f in drive(r, A, 100, 20)]
    assert max(lon) <= 0.01 and lon[-1] < lon[10] and r.moving
    r = Route([A, B], "loop")
    drive(r, A, 100, 12)
    assert not r.reversed and r.travelled < 100


def test_antimeridian_takes_the_short_way():
    r = Route([(0, 179.99), (0, -179.99)])
    assert r.length < 2300
    assert all(abs(f.lon) > 179.9 for f in drive(r, (0, 179.99), 100, 20))


def test_track_follows_its_own_times():
    t = Timed([A, B, B, (0.0, 0.02)], [0, 10, 20, 30])
    path = drive(t, A, 999, 30)
    assert abs(path[4].lon - 0.005) < 1e-9 and path[14].point == pytest.approx(B) and path[14].speed == 0
    assert path[-1].point == (0.0, 0.02) and not t.moving


def test_wander_stays_inside():
    w = Wander((51.5, 0.0), 100)
    assert all(distance((51.5, 0.0), f.point) <= 100.5 for f in drive(w, (51.5, 0.0), 5, 2000))


def test_bad_numbers_are_refused():
    for bad in ((91, 0), (0, 181), (math.nan, 0), ("1", 0), (True, 0), (None, 0)):
        with pytest.raises(BridgeError):
            point(*bad)
    for bad in ([], [[0, 0]], [[0, 0], [1]], "x", [[0, 0]] * 50_001):
        with pytest.raises(BridgeError):
            points(bad)
    assert distance(A, destination(A, 45, 1000)) == pytest.approx(1000)


def gpx(body):
    return f'<?xml version="1.0"?><gpx xmlns="http://www.topografix.com/GPX/1/1">{body}</gpx>'.encode()


def test_gpx_with_and_without_times():
    pt = '<trkpt lat="1" lon="{}"><time>2026-01-01T00:00:{:02}Z</time></trkpt>'
    got = read(gpx("<trk><name>Run</name><trkseg>" + pt.format(1, 0) + "</trkseg><trkseg>" + pt.format(2, 9) + "</trkseg></trk>"))
    assert got == {"name": "Run", "points": [(1, 1), (1, 2)], "times": [0, 9]}
    assert read(gpx('<rte><rtept lat="1" lon="1"/><rtept lat="2" lon="2"/></rte>'))["times"] is None


@pytest.mark.parametrize("data", [
    b"no", b"<kml/>", gpx(""), gpx('<wpt lat="100" lon="0"/>'), gpx('<wpt lon="0"/>'),
    b'<!DOCTYPE g [<!ENTITY a "b">]><gpx><wpt lat="1" lon="1"/></gpx>', b" " * (10 * 1024 * 1024 + 1),
    gpx('<wpt lat="1" lon="1"><time>2026-01-01T00:00:09Z</time></wpt><wpt lat="1" lon="2"><time>2026-01-01T00:00:01Z</time></wpt>'),
])
def test_bad_gpx_is_refused(data):
    with pytest.raises(BridgeError):
        read(data)
