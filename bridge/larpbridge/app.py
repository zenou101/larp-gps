"""The Larp GPS Bridge window. The page talks to this process directly; there is no local web server."""

from __future__ import annotations

import argparse
import asyncio
import concurrent.futures
import ctypes
import logging
import logging.handlers
import os
import platform
import sys
import threading
import webbrowser
from importlib import metadata
from pathlib import Path

from . import __version__
from .device import AppleDevices, DemoDevices, explain, open_store
from .engine import Bridge
from .errors import BridgeError
from .gpx import MAX_BYTES, read
from .link import Link
from .motion import Route
from .store import Store, data_folder

log = logging.getLogger("bridge")
WEB = Path(__file__).parent / "web"
THEMES = ("amethyst", "obsidian", "glacier", "emerald", "crimson", "midnight", "pearl")
SOURCE = "https://github.com/zenou101/larp-gps"
LINKS = {
    "source": SOURCE,
    "licence": SOURCE + "/blob/main/bridge/LICENSE",
    "thirdparty": SOURCE + "/blob/main/docs/THIRD_PARTY.md",
    "bug": SOURCE + "/issues/new?template=bug_report.yml",
    "idea": SOURCE + "/issues/new?template=feature_request.yml",
    "contribute": SOURCE + "/blob/main/CONTRIBUTING.md",
    "privacy": SOURCE + "/blob/main/docs/PRIVACY.md",
    "developer": "https://developer.apple.com/documentation/xcode/enabling-developer-mode-on-a-device",
}
# The download contains these texts, so they open without a connection.
BUNDLED = {"licence": "LICENSE.txt", "thirdparty": "THIRD_PARTY_LICENSES.txt"}
DRAWN = 4000


def keep_awake(active: bool) -> None:
    """A sleeping PC would end the simulation. The screen may still turn off."""
    if sys.platform == "win32":
        ctypes.windll.kernel32.SetThreadExecutionState(0x80000000 | (0x00000001 if active else 0))


class Engine:
    """Runs the asyncio side on its own thread, so a busy window can never hold up the iPhone connection."""

    def __init__(self, folder: Path, demo: bool):
        self.loop = asyncio.new_event_loop()
        self.store = Store(folder)
        self.bridge = Bridge(DemoDevices() if demo else AppleDevices(), folder / "reset-needed", keep_awake)
        self.link = Link(self.bridge, self.store)
        self.thread = threading.Thread(target=self._run, name="bridge", daemon=True)

    def _run(self) -> None:
        asyncio.set_event_loop(self.loop)
        self.loop.call_soon(self.bridge.start)
        self.loop.run_forever()

    def do(self, work, timeout: float = 400):
        return asyncio.run_coroutine_threadsafe(work, self.loop).result(timeout)

    async def _close(self) -> None:
        await self.link.stop()
        await self.bridge.shutdown()

    def close(self) -> None:
        if not self.thread.is_alive():
            return
        try:
            self.do(self._close(), 20)
        except (concurrent.futures.TimeoutError, Exception) as error:  # noqa: BLE001
            log.warning("closing: %s", type(error).__name__)
        self.loop.call_soon_threadsafe(self.loop.stop)
        self.thread.join(3)


class Api:
    """Everything the page may ask for. Names without an underscore are callable from the page."""

    def __init__(self, engine: Engine, demo: bool):
        self._e, self._demo = engine, demo
        self._window = None
        self._gpx: dict | None = None

    def _run(self, work) -> dict:
        try:
            result = self._e.do(work)
            return {"ok": True} | (result if isinstance(result, dict) else {})
        except BridgeError as error:
            return {"ok": False, "code": error.code, "message": error.message}
        except Exception as error:  # noqa: BLE001 - shown in plain words, details stay out of the page
            log.warning("request failed: %s", type(error).__name__)
            known = explain(error)
            return {"ok": False, "code": known.code, "message": known.message}

    def boot(self) -> dict:
        return {"version": __version__, "demo": self._demo, "theme": self._e.store.data["theme"],
                "style": (WEB / "dark.json").read_text("utf-8")}

    def state(self) -> dict:
        async def work():
            b = self._e.bridge
            found = {"driver": b.found["driver"], "usb": len(b.found["usb"]), "wireless": len(b.found["wireless"])}
            return b.status() | {"found": found, "steps": dict(b.steps), "phone": self._e.link.status()}
        return self._run(work())

    def line(self) -> dict:
        async def work():
            rows = self._e.bridge.line
            step = max(1, len(rows) // DRAWN)
            return {"line": rows[::step] + (rows[-1:] if step > 1 else [])}
        return self._run(work())

    def connect(self, wireless: bool = False) -> dict:
        return self._run(self._e.bridge.connect(wireless=bool(wireless)))

    def disconnect(self) -> dict:
        return self._run(self._e.bridge.disconnect())

    def command(self, op: str, args: dict | None = None) -> dict:
        return self._run(self._e.bridge.command(str(op), args or {}, "pc"))

    def developer_mode(self) -> dict:
        async def work():
            await self._e.bridge.devices.show_developer_mode(self._only_usb())
        return self._run(work())

    def allow_wireless(self) -> dict:
        async def work():
            b = self._e.bridge
            await b.devices.allow_wireless(self._only_usb())
            b.found = await b.devices.scan()
        return self._run(work())

    def forget_wireless(self) -> dict:
        async def work():
            b = self._e.bridge
            for udid in b.found["wireless"]:
                b.devices.forget_wireless(udid)
            b.found = await b.devices.scan()
        return self._run(work())

    def _only_usb(self) -> str:
        usb = self._e.bridge.found["usb"]
        if len(usb) != 1:
            raise BridgeError("gone", "Connect one iPhone with a cable and unlock it.")
        return usb[0]

    def open_gpx(self) -> dict:
        import webview

        picked = self._window.create_file_dialog(webview.FileDialog.OPEN, file_types=("GPX files (*.gpx)",))
        return self._load(Path(picked[0])) if picked else {"ok": False, "code": "cancelled", "message": ""}

    def _load(self, path: Path) -> dict:
        async def work():
            try:
                if path.stat().st_size > MAX_BYTES:
                    raise BridgeError("gpx", "This GPX file is larger than 10 MB.")
                data = await asyncio.to_thread(lambda: read(path.read_bytes()))
            except OSError:
                raise BridgeError("gpx", "Windows could not open this file.") from None
            self._gpx = data
            rows, times = data["points"], data["times"]
            step = max(1, len(rows) // DRAWN)
            return {"name": data["name"] or path.stem[:80], "count": len(rows),
                    "duration": times[-1] if times else None,
                    "length": Route(rows).length if len(rows) > 1 else 0,
                    "line": rows[::step] + (rows[-1:] if step > 1 else [])}
        return self._run(work())

    def play_gpx(self, name: str, rate: float, speed: float, end: str) -> dict:
        async def work():
            g, b = self._gpx, self._e.bridge
            if not g:
                raise BridgeError("gpx", "Open a GPX file first.")
            if len(g["points"]) == 1:
                b.hold(*g["points"][0], name=name)
            elif g["times"]:
                b.track(g["points"], g["times"], rate, name)
            else:
                b.route(g["points"], speed, end, name)
        return self._run(work())

    def phone_control(self, on: bool) -> dict:
        async def work():
            await (self._e.link.start() if on else self._e.link.stop())
            self._e.store.data["phoneControl"] = bool(on)
            self._e.store.save()
        return self._run(work())

    def new_code(self) -> dict:
        async def work():
            import segno

            text = self._e.link.new_code()
            return {"text": text, "qr": segno.make(text, error="m").svg_data_uri(scale=6, border=3, dark="#08080c", light="#fff")}
        return self._run(work())

    def cancel_code(self) -> dict:
        async def work():
            self._e.link.cancel_code()
        return self._run(work())

    def forget_phone(self, phone_id: str) -> dict:
        async def work():
            self._e.link.forget(str(phone_id))
        return self._run(work())

    def theme(self, name: str) -> dict:
        if name in THEMES:
            self._e.store.data["theme"] = name
            self._e.store.save()
        return {"ok": True}

    def store(self) -> dict:
        open_store()
        return {"ok": True}

    def open_link(self, key: str) -> dict:
        beside = Path(sys.executable).parent / BUNDLED.get(key, "-")
        if getattr(sys, "frozen", False) and beside.is_file():
            os.startfile(beside)
        elif key in LINKS:
            webbrowser.open(LINKS[key])
        return {"ok": True}

    def test_close(self) -> dict:
        """Closes the window the way the X button does. Demo only, for the window test."""
        if self._demo:
            threading.Timer(0.1, self._window.destroy).start()
        return {"ok": True}

    def diagnostics(self) -> dict:
        """Text to paste into a bug report. No device identifiers, positions, addresses or names."""
        b = self._e.bridge
        try:
            library = metadata.version("pymobiledevice3")
        except metadata.PackageNotFoundError:
            library = "unknown"
        rows = [f"Larp GPS Bridge {__version__}{' (demo)' if self._demo else ''}",
                f"Windows {platform.version()} · pymobiledevice3 {library}",
                f"Apple driver: {'yes' if b.found['driver'] else 'no'} · by cable: {len(b.found['usb'])} · Wi-Fi: {len(b.found['wireless'])}",
                f"Connection: {b.conn} · iOS {b.status()['ios'] or '-'} · simulation: {b.sim}",
                "Steps: " + (", ".join(f"{k}={v}" for k, v in b.steps.items()) or "-"),
                f"Last problem: {b.error['code'] if b.error else '-'}",
                f"Phone control: {'on' if self._e.link.on else 'off'} · paired: {len(self._e.store.data['phones'])}"]
        return {"ok": True, "text": "\n".join(rows)}


def message(text: str) -> None:
    if sys.platform == "win32":
        ctypes.windll.user32.MessageBoxW(None, text, "Larp GPS Bridge", 0x40)


def single_instance():
    """Two copies would fight over one iPhone. The returned handle has to stay referenced."""
    kernel = ctypes.WinDLL("kernel32", use_last_error=True)
    handle = kernel.CreateMutexW(None, False, "Local\\LarpGPSBridge")
    return None if ctypes.get_last_error() == 183 else handle


def self_test(folder: Path) -> int:
    """Loads everything the packaged program needs, without a window or an iPhone, and writes the result to a file."""
    import importlib
    import traceback

    rows, code = [], 0
    try:
        for name in ("cryptography.x509", "segno", "webview.platforms.edgechromium", "pymobiledevice3.lockdown",
                     "pymobiledevice3.remote.userspace_tunnel", "pymobiledevice3.remote.tunnel_service",
                     "pymobiledevice3.services.amfi", "pymobiledevice3.services.cryptexd",
                     "pymobiledevice3.services.mobile_image_mounter", "pymobiledevice3.services.dvt.instruments.dvt_provider",
                     "pymobiledevice3.services.dvt.instruments.location_simulation"):
            importlib.import_module(name)
            rows.append("ok " + name)
        for name in ("index.html", "app.js", "style.css", "dark.json", "icon.png", "vendor/maplibre-gl.js"):
            assert (WEB / name).is_file(), name
        found = asyncio.run(AppleDevices().scan())
        rows.append(f"ok scan, Apple driver: {found['driver']}, iPhones by cable: {len(found['usb'])}")
    except Exception:  # noqa: BLE001 - a windowed program has nowhere else to show this
        code = 1
        rows.append(traceback.format_exc())
    folder.mkdir(parents=True, exist_ok=True)
    (folder / "self-test.txt").write_text("\n".join(rows) + "\n", "utf-8")
    return code


def main() -> int:
    parser = argparse.ArgumentParser(prog="LarpGPS Bridge")
    parser.add_argument("--demo", action="store_true", help="use a pretend iPhone")
    parser.add_argument("--self-test", action="store_true", help="check the installation and exit")
    parser.add_argument("--data", type=Path, default=None, help="use another settings folder")
    options = parser.parse_args()
    if options.self_test:
        return self_test(options.data or data_folder())

    mutex = single_instance() if sys.platform == "win32" and not options.data else True
    if not mutex:
        message("Larp GPS Bridge is already open.")
        return 0
    folder = options.data or (data_folder() / "demo" if options.demo else data_folder())
    folder.mkdir(parents=True, exist_ok=True)
    handler = logging.handlers.RotatingFileHandler(folder / "bridge.log", maxBytes=200_000, backupCount=1, encoding="utf-8")
    handler.setFormatter(logging.Formatter("%(asctime)s %(message)s"))
    # Only this program's own short messages are written. Library messages can contain device identifiers.
    log.addHandler(handler)
    log.setLevel(logging.INFO)
    log.propagate = False
    logging.getLogger().setLevel(logging.CRITICAL)

    import webview

    webview.settings["ALLOW_DOWNLOADS"] = False
    webview.settings["OPEN_EXTERNAL_LINKS_IN_BROWSER"] = True
    if options.demo and os.environ.get("BRIDGE_TEST_PORT", "").isdigit():
        # Lets the automated window test drive the page. Demo only: a real iPhone is never within reach of it.
        webview.settings["REMOTE_DEBUGGING_PORT"] = int(os.environ["BRIDGE_TEST_PORT"])
    engine = Engine(folder, options.demo)
    engine.thread.start()
    api = Api(engine, options.demo)
    if engine.store.data["phoneControl"]:
        api.phone_control(True)
    window = webview.create_window("Larp GPS Bridge", (WEB / "index.html").as_uri(), js_api=api, width=1180, height=780,
                                   min_size=(900, 640), background_color="#08080C")
    api._window = window
    closing = threading.Event()

    def finish() -> None:
        engine.close()
        window.destroy()

    def on_closing() -> bool:
        if closing.is_set():
            return not engine.thread.is_alive()
        closing.set()
        window.hide()
        threading.Thread(target=finish, daemon=True).start()
        return False  # the window really closes once the iPhone has its real location back

    window.events.closing += on_closing
    try:
        webview.start(gui="edgechromium", http_server=False, private_mode=True)
    finally:
        engine.close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
