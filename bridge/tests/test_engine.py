import asyncio

import pytest

from larpbridge import engine
from larpbridge.device import DemoDevices
from larpbridge.engine import Bridge
from larpbridge.errors import BridgeError
from larpbridge.motion import distance

HOME, NEXT = (51.5007, -0.1246), (51.5033, -0.1196)


@pytest.fixture(autouse=True)
def fast(monkeypatch):
    for name, value in (("SCAN_EVERY", 0.01), ("TICK", 0.01), ("STICK_TICK", 0.01), ("REFRESH", 0.05), ("RETRY", (0.01,))):
        monkeypatch.setattr(engine, name, value)


async def until(check, seconds=3):
    async with asyncio.timeout(seconds):
        while not check():
            await asyncio.sleep(0.005)


def run(scenario, tmp_path, **setup):
    async def main():
        phone = DemoDevices()
        for key, value in setup.items():
            setattr(phone, key, value)
        bridge = Bridge(phone, tmp_path / "reset-needed")
        bridge.start()
        try:
            await scenario(bridge, phone)
        finally:
            await bridge.shutdown()
        return bridge, phone

    return asyncio.run(main())


def test_place_is_sent_repeated_and_reset(tmp_path):
    async def scenario(b, p):
        await b.connect()
        assert b.status()["conn"] == "connected"
        b.hold(*HOME, name="Home")
        await until(lambda: len(p.sent) >= 3)  # refreshed without any movement
        assert set(p.sent) == {HOME} and p.position == HOME
        assert (tmp_path / "reset-needed").exists()
        await b.stop()
        assert p.position is None and p.cleared == 1
        assert not (tmp_path / "reset-needed").exists()
        count = len(p.sent)
        await asyncio.sleep(0.1)
        assert len(p.sent) == count  # nothing is sent after a stop

    run(scenario, tmp_path)


def test_route_moves_pauses_resumes_and_arrives(tmp_path):
    async def scenario(b, p):
        await b.connect()
        b.route([HOME, NEXT], 300)
        await until(lambda: len(p.sent) > 5)
        assert distance(p.sent[0], HOME) < 0.01
        b.pause()
        await asyncio.sleep(0.05)
        held = b.fix.point
        await asyncio.sleep(0.1)
        assert b.fix.point == held and b.status()["sim"] == "paused"
        b.resume()
        await until(lambda: p.position and distance(p.position, NEXT) < 0.01)
        assert b.status()["sim"] == "active" and b.status()["mode"] == "place"  # stays at the end

    run(scenario, tmp_path)


def test_unplugging_freezes_and_reconnects(tmp_path):
    async def scenario(b, p):
        await b.connect()
        b.route([HOME, NEXT], 5)
        await until(lambda: len(p.sent) > 3)
        p.reachable = False
        await until(lambda: b.conn == "lost")
        assert b.status()["error"]["code"] == "lost"
        where, count = b.fix.point, len(p.sent)
        await asyncio.sleep(0.1)
        assert b.fix.point == where
        p.reachable = True
        await until(lambda: b.conn == "connected" and len(p.sent) > count)
        assert distance(p.sent[count], where) < 1  # continues where it was, no jump
        assert b.status()["error"] is None

    run(scenario, tmp_path)


def test_reset_that_fails_is_sent_after_reconnecting(tmp_path):
    async def scenario(b, p):
        await b.connect()
        b.hold(*HOME)
        await until(lambda: p.sent)
        p.reachable = False
        with pytest.raises(BridgeError) as e:
            await b.stop()
        assert e.value.code == "reset-later" and b.status()["needsReset"]
        p.reachable = True
        await until(lambda: b.conn == "connected" and not b.needs_reset)
        assert p.cleared == 1

    run(scenario, tmp_path)


def test_a_crash_is_cleaned_up_on_the_next_connection(tmp_path):
    (tmp_path / "reset-needed").touch()

    async def scenario(b, p):
        assert b.status()["needsReset"]
        await b.connect()
        assert p.cleared == 1 and not b.needs_reset

    run(scenario, tmp_path)


def test_closing_gives_the_real_location_back(tmp_path):
    async def scenario(b, p):
        await b.connect()
        b.hold(*HOME)
        await until(lambda: p.sent)

    bridge, phone = run(scenario, tmp_path)
    assert phone.cleared == 1 and phone.position is None and bridge.conn == "none"


@pytest.mark.parametrize("setup,code", [({"driver": False}, "no-driver"), ({"plugged": False}, "gone"),
                                        ({"developer_mode": False}, "developer-mode")])
def test_setup_problems_are_explained(tmp_path, setup, code):
    async def scenario(b, p):
        with pytest.raises(BridgeError) as e:
            await b.connect()
        assert e.value.code == code and b.conn == "none"
        with pytest.raises(BridgeError):
            b.hold(*HOME)
        assert not p.sent

    run(scenario, tmp_path, **setup)


def test_wireless_needs_the_one_time_setup(tmp_path):
    async def scenario(b, p):
        p.plugged = False
        with pytest.raises(BridgeError):
            await b.connect(wireless=True)
        await p.allow_wireless(p.UDID)
        await b.connect(wireless=True)
        assert b.status()["wireless"]

    run(scenario, tmp_path)


def test_joystick_stops_when_it_goes_quiet(tmp_path, monkeypatch):
    from larpbridge.motion import Stick

    monkeypatch.setattr(Stick, "LEASE", 0.05)

    async def scenario(b, p):
        await b.connect()
        with pytest.raises(BridgeError):
            b.stick(90, 1)
        b.hold(*HOME)
        b.stick(90, 1, 50)
        await until(lambda: b.fix.lon > HOME[1])
        await asyncio.sleep(0.15)
        at = b.fix.point
        await asyncio.sleep(0.05)
        assert b.fix.point == at and distance(HOME, at) < 5

    run(scenario, tmp_path)


def test_disconnecting_while_connecting(tmp_path):
    async def scenario(b, p):
        p.delay = 0.5
        task = asyncio.create_task(b.connect())
        await until(lambda: b.conn == "connecting")
        await b.disconnect()
        await task
        assert b.conn == "none"

    run(scenario, tmp_path)


def test_timer_ends_the_simulation_without_the_phone(tmp_path):
    async def scenario(b, p):
        await b.connect()
        await b.command("place", {"lat": 1, "lon": 2}, "iphone")
        await b.command("timer", {"seconds": 0.1}, "iphone")
        await b.command("place", {"lat": 1, "lon": 3}, "iphone")  # a new place keeps the timer, as in the app
        await until(lambda: b.sim == "idle")
        assert p.cleared == 1 and p.position is None

    run(scenario, tmp_path)


def test_reversed_route_continues_from_the_right_place(tmp_path):
    async def scenario(b, p):
        await b.connect()
        await b.command("route", {"line": [HOME, NEXT], "speed": 1, "end": "pingPong", "travelled": 50, "reversed": True}, "iphone")
        assert abs(distance(b.fix.point, NEXT) - 50) < 0.5 and b.status()["progress"]["reversed"]

    run(scenario, tmp_path)
