import asyncio
import hashlib
import json
import ssl
from urllib.parse import parse_qs, urlparse

import pytest

from larpbridge import link as link_module
from larpbridge.device import DemoDevices
from larpbridge.engine import Bridge
from larpbridge.errors import BridgeError
from larpbridge.link import Link, private
from larpbridge.store import Store, protect, unprotect


class Phone:
    """Speaks the protocol the way the app does, including the certificate check."""

    def __init__(self, code):
        q = {k: v[0] for k, v in parse_qs(urlparse(code).query).items()}
        self.port, self.print, self.secret, self.token, self.n = int(q["p"]), q["f"], q["s"], None, 0

    async def open(self, hello):
        ctx = ssl.create_default_context()
        ctx.check_hostname, ctx.verify_mode = False, ssl.CERT_NONE
        self.r, self.w = await asyncio.open_connection("127.0.0.1", self.port, ssl=ctx, limit=2**23)
        self.seen = self.w.get_extra_info("ssl_object").getpeercert(binary_form=True)
        self.send({"v": 1} | hello)
        return await self.read()

    def send(self, m):
        self.w.write(json.dumps(m).encode() + b"\n")

    async def read(self):
        return json.loads(await asyncio.wait_for(self.r.readline(), 5) or "null")

    async def pair(self):
        got = await self.open({"op": "pair", "secret": self.secret, "name": "Test iPhone"})
        self.token = got.get("token")
        return got

    async def call(self, op, **args):
        self.n += 1
        self.send({"id": self.n, "op": op} | args)
        while (m := await self.read()).get("id") != self.n:
            pass
        return m


def run(scenario, tmp_path):
    async def main():
        demo = DemoDevices()
        bridge = Bridge(demo)
        bridge.start()
        link = Link(bridge, Store(tmp_path))
        try:
            await scenario(link, bridge, demo)
        finally:
            await link.stop()
            await bridge.shutdown()

    asyncio.run(main())


@pytest.fixture(autouse=True)
def lan(monkeypatch):
    monkeypatch.setattr(link_module, "lan_addresses", lambda: ["192.168.1.2"])


def test_nothing_listens_until_turned_on(tmp_path):
    async def scenario(link, bridge, demo):
        assert not link.on
        with pytest.raises(BridgeError):
            link.new_code()
        await link.start("127.0.0.1")
        port = link.port
        await link.stop()
        with pytest.raises(OSError):
            await asyncio.open_connection("127.0.0.1", port)

    run(scenario, tmp_path)


def test_pair_then_control_everything(tmp_path):
    async def scenario(link, bridge, demo):
        await link.start("127.0.0.1")
        phone = Phone(link.new_code())
        assert (await phone.pair())["ok"]
        assert (await phone.call("place", lat=1, lon=2))["code"] == "not-connected"
        assert (await phone.call("connect"))["status"]["conn"] == "connected"
        assert (await phone.call("place", lat=1, lon=2, name="Here"))["status"]["source"] == "iphone"
        assert (await phone.call("route", line=[[1, 2], [1, 3]], speed=20, end="loop"))["status"]["mode"] == "route"
        assert (await phone.call("speed", speed=30))["status"]["speed"] == 30
        assert (await phone.call("pause"))["status"]["sim"] == "paused"
        assert (await phone.call("resume"))["status"]["sim"] == "active"
        assert (await phone.call("line"))["line"] == [[1, 2], [1, 3]]
        assert (await phone.call("stick", heading=90, throttle=1))["status"]["mode"] == "joystick"
        assert (await phone.call("area", lat=1, lon=2, radius=50, speed=2))["status"]["mode"] == "area"
        big = [[i / 1000, 2] for i in range(50_000)]
        assert (await phone.call("route", line=big, speed=20))["ok"]
        for bad in ({"op": "place", "lat": 100, "lon": 0}, {"op": "place"}, {"op": "disconnect"}, {"op": "route", "line": 5, "speed": 1}):
            assert (await phone.call(bad.pop("op"), **bad))["code"] == "bad-input"
        # The phone going away does not end the simulation; a later connection picks it up.
        phone.w.close()
        await asyncio.sleep(0.05)
        assert bridge.sim == "active"
        assert (await phone.open({"op": "hello", "token": phone.token}))["ok"]
        assert (await phone.call("stop"))["status"]["sim"] == "idle"
        assert demo.position is None

    run(scenario, tmp_path)


def test_strangers_are_refused(tmp_path, monkeypatch):
    async def scenario(link, bridge, demo):
        await link.start("127.0.0.1")
        first = Phone(link.new_code())
        for hello in ({"op": "hello", "token": "x"}, {"op": "hello"}, {"op": "pair", "secret": "x"}, {"op": "stop"}):
            got = await first.open(hello)
            assert not got["ok"] and "status" not in got
            assert await first.read() is None
        assert (await first.pair())["ok"]
        assert not (await first.pair())["ok"]  # one use only
        second = Phone(link.new_code())
        monkeypatch.setattr(link_module, "monotonic", lambda: 1e12)
        assert not (await second.pair())["ok"]  # expired
        assert (await second.open({"v": 9}))["code"] == "version"

    run(scenario, tmp_path)


def test_forgetting_a_phone_ends_its_access(tmp_path):
    async def scenario(link, bridge, demo):
        await link.start("127.0.0.1")
        phone = Phone(link.new_code())
        await phone.pair()
        token = phone.token
        assert token not in (tmp_path / "settings.json").read_text()
        await asyncio.sleep(0.05)
        assert link.status()["phones"][0]["online"]
        link.forget(link.status()["phones"][0]["id"])
        assert not (await phone.open({"op": "hello", "token": token}))["ok"]

    run(scenario, tmp_path)


def test_identity_is_kept_and_key_is_encrypted(tmp_path):
    prints = []

    async def scenario(link, bridge, demo):
        await link.start("127.0.0.1")
        prints.append(link.fingerprint)

    run(scenario, tmp_path)
    run(scenario, tmp_path)
    assert prints[0] == prints[1]
    assert b"ENCRYPTED PRIVATE KEY" in (tmp_path / "bridge-key.pem").read_bytes()
    assert unprotect(protect(b"secret")) == b"secret"


def test_pairing_code_carries_the_certificate_fingerprint(tmp_path):
    async def scenario(link, bridge, demo):
        await link.start("127.0.0.1")
        phone = Phone(link.new_code())
        await phone.pair()
        if b"Norton" in phone.seen or b"Avast" in phone.seen or b"AVG" in phone.seen:
            # The app would refuse this connection, which is what the fingerprint is for.
            assert link_module._b64(hashlib.sha256(phone.seen).digest()) != phone.print
            pytest.skip("an antivirus on this PC replaces certificates of outgoing connections")
        assert link_module._b64(hashlib.sha256(phone.seen).digest()) == phone.print

    run(scenario, tmp_path)


def test_only_private_addresses():
    assert all(map(private, ("192.168.1.5", "10.0.0.1", "127.0.0.1", "fe80::1%3", "169.254.1.1")))
    assert not any(map(private, ("8.8.8.8", "2606:4700::1111", "0.0.0.0", "x")))
