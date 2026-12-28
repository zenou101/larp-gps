"""Talks to the iPhone through Apple's own developer services, using pymobiledevice3.

Nothing here works around iOS security: the phone must be unlocked, trust this PC, and have Developer Mode
switched on by its owner. Bridge never tries to hide that a position is simulated.
"""

from __future__ import annotations

import asyncio
import contextlib
import logging
import sys
import types
import webbrowser
from typing import Callable, Protocol

from .errors import BridgeError

log = logging.getLogger("bridge")

STORE_PAGE = "https://apps.microsoft.com/detail/9np83lwlpz9k"
MIN_IOS = (17, 4)
SET_TIMEOUT = 6.0



def _no_kernel_driver() -> None:
    """The library imports its administrator-only network driver even when the in-process tunnel is used. Bridge never
    needs it, so it is neither shipped nor loaded; using it by mistake fails."""
    if "pytun_pmd3" not in sys.modules:
        def refuse(*_args, **_kwargs):
            raise RuntimeError("Bridge does not use a kernel network driver")

        driver = types.ModuleType("pytun_pmd3")
        driver.TunTapDevice = type("TunTapDevice", (), {"__init__": refuse})  # type: ignore[attr-defined]
        sys.modules["pytun_pmd3"] = driver


_no_kernel_driver()

# Called with (step, state): the steps are trust, developer, image, tunnel, location; states are busy, ok, fail.
Report = Callable[[str, str], None]


class Session(Protocol):
    info: dict

    async def set(self, lat: float, lon: float) -> None: ...
    async def clear(self) -> None: ...
    async def close(self) -> None: ...


class Devices(Protocol):
    async def scan(self) -> dict: ...
    async def open(self, udid: str, wireless: bool, report: Report) -> Session: ...
    async def allow_wireless(self, udid: str) -> None: ...
    def forget_wireless(self, udid: str) -> None: ...
    async def show_developer_mode(self, udid: str) -> None: ...


def explain(error: BaseException) -> BridgeError:
    """Turns a library error into plain words. The original text can hold device identifiers, so it is dropped."""
    if isinstance(error, BridgeError):
        return error
    names = {c.__name__ for c in type(error).__mro__}
    for keys, code, text in (
        ({"ConnectionFailedToUsbmuxdError"}, "no-driver",
         "Windows cannot reach iPhones yet. Install Apple Devices from the Microsoft Store and open it once."),
        ({"PairingDialogResponsePendingError"}, "trust", "Unlock the iPhone and tap Trust, then try again."),
        ({"UserDeniedPairingError"}, "trust", "The iPhone did not trust this PC. Reconnect the cable and tap Trust."),
        ({"PasswordRequiredError"}, "locked", "Unlock the iPhone, then try again."),
        ({"NotTrustedError", "NotPairedError", "PairingError", "FatalPairingError", "InvalidHostIDError"}, "trust",
         "This PC is not trusted by the iPhone yet. Reconnect the cable, unlock the iPhone and tap Trust."),
        ({"DeveloperModeIsNotEnabledError", "DeveloperModeError"}, "developer-mode",
         "Developer Mode is off. Turn it on in Settings › Privacy & Security on the iPhone."),
        ({"DeveloperDiskImageNotFoundError", "DeveloperDiskImagePlatformError"}, "image",
         "There is no developer support file for this iOS version yet. A newer Bridge may be needed."),
        ({"UserspaceTunnelUnavailableError"}, "tunnel",
         "This iPhone did not offer the developer connection. Bridge needs iOS 17.4 or newer."),
        ({"NoDeviceConnectedError", "DeviceNotFoundError", "ConnectionFailedError", "MuxException"}, "gone",
         "The iPhone is not reachable. Check the cable or Wi-Fi and keep it unlocked."),
        ({"TimeoutError"}, "timeout", "The iPhone did not answer in time. Unlock it and try again."),
        ({"OSError", "ConnectionTerminatedError", "IncompleteReadError"}, "gone",
         "The connection to the iPhone was lost."),
    ):
        if names & keys:
            return BridgeError(code, text)
    return BridgeError("unknown", f"The iPhone refused or the connection failed ({type(error).__name__}).")


def _version(text: str) -> tuple[int, ...]:
    return tuple(int(p) for p in text.split(".") if p.isdigit())


class AppleSession:
    def __init__(self, stack: contextlib.AsyncExitStack, location, info: dict):
        self._stack, self._location, self.info = stack, location, info

    async def set(self, lat: float, lon: float) -> None:
        async with asyncio.timeout(SET_TIMEOUT):
            await self._location.set(lat, lon)

    async def clear(self) -> None:
        async with asyncio.timeout(SET_TIMEOUT):
            await self._location.clear()
            # iOS sends no answer to this request, so give it a moment to leave before anything closes.
            await asyncio.sleep(0.4)

    async def close(self) -> None:
        with contextlib.suppress(Exception):
            async with asyncio.timeout(8):
                await self._stack.aclose()


class AppleDevices:
    def __init__(self) -> None:
        self._patched = False

    async def scan(self) -> dict:
        """Which iPhones are plugged in, and which were set up for Wi-Fi. No network traffic."""
        from pymobiledevice3.exceptions import ConnectionFailedToUsbmuxdError
        from pymobiledevice3.pair_records import iter_remote_paired_identifiers
        from pymobiledevice3.usbmux import list_devices

        wireless = sorted(set(iter_remote_paired_identifiers()))
        try:
            async with asyncio.timeout(5):
                usb = [d.serial for d in await list_devices() if d.is_usb]
        except (ConnectionFailedToUsbmuxdError, OSError, TimeoutError):
            return {"driver": False, "usb": [], "wireless": wireless}
        return {"driver": True, "usb": usb, "wireless": wireless}

    async def _lockdown(self, udid: str):
        from pymobiledevice3.lockdown import create_using_usbmux

        return await create_using_usbmux(serial=udid, connection_type="USB", pair_timeout=60)

    async def open(self, udid: str, wireless: bool, report: Report) -> AppleSession:
        step = "trust"

        def start(name: str) -> None:
            nonlocal step
            if name != step:
                report(step, "ok")
            step = name
            report(name, "busy")

        try:
            start("trust")
            if wireless:
                session = await self._connect(udid, True, None, start)
            else:
                async with asyncio.timeout(75):
                    phone = await self._lockdown(udid)
                async with phone:
                    if not phone.product_type.startswith(("iPhone", "iPad")):
                        raise BridgeError("wrong-device", "This is not an iPhone or iPad.")
                    self._check_version(phone.product_version)
                    start("developer")
                    if not await phone.get_developer_mode_status():
                        raise BridgeError("developer-mode",
                                          "Developer Mode is off. Turn it on in Settings › Privacy & Security.")
                    session = await self._connect(udid, False, phone, start)
            report(step, "ok")
            return session
        except Exception as error:
            report(step, "fail")
            log.warning("connect failed at %s: %s", step, type(error).__name__)
            raise explain(error) from None

    @staticmethod
    def _check_version(version: str) -> None:
        if _version(version) < MIN_IOS:
            raise BridgeError("too-old", f"This iPhone runs iOS {version}. Bridge needs iOS 17.4 or newer.")

    async def _connect(self, udid: str, wireless: bool, phone, start: Callable[[str], None]) -> AppleSession:
        from pymobiledevice3.exceptions import AlreadyMountedError
        from pymobiledevice3.remote.userspace_tunnel import UserspaceRsdTunnel
        from pymobiledevice3.services.dvt.instruments.dvt_provider import DvtProvider
        from pymobiledevice3.services.dvt.instruments.location_simulation import LocationSimulation
        from pymobiledevice3.services.mobile_image_mounter import auto_mount

        if wireless:
            self._skip_link_local()

        def tunnel():
            if wireless:
                return UserspaceRsdTunnel(serial=udid, remotepairing=True)
            return UserspaceRsdTunnel(serial=udid, remotepairing_fallback=False)

        # The phone lists its services once per tunnel, so a tunnel opened before the developer image was
        # mounted never sees the location service. Mount first, then open the tunnel that is kept.
        start("image")
        with contextlib.suppress(AlreadyMountedError):
            async with asyncio.timeout(300):
                if phone is not None and _version(phone.product_version)[0] < 27:
                    await auto_mount(phone)
                else:
                    async with tunnel() as rsd:
                        self._check_version(rsd.product_version)
                        await auto_mount(rsd)

        stack = contextlib.AsyncExitStack()
        try:
            async with asyncio.timeout(45):
                start("tunnel")
                rsd = await stack.enter_async_context(tunnel())
                start("location")
                dvt = await stack.enter_async_context(DvtProvider(rsd))
                location = await stack.enter_async_context(LocationSimulation(dvt))
        except BaseException:
            with contextlib.suppress(Exception):
                await stack.aclose()
            raise
        return AppleSession(stack, location, {"ios": rsd.product_version, "wireless": wireless})

    def _skip_link_local(self) -> None:
        """Windows cannot connect to the scoped IPv6 addresses (fe80::…%name) that iPhones also announce, and the
        library's attempt ends the whole search. Leave them out and try IPv4 first."""
        if self._patched:
            return
        from pymobiledevice3.remote import tunnel_service

        browse = tunnel_service.iter_browse_remotepairing

        async def reachable(*args, **kwargs):
            answers = browse(*args, **kwargs)
            try:
                async for answer in answers:
                    usable = [a for a in answer.addresses if not a.ip.lower().startswith("fe80:")]
                    answer.addresses[:] = sorted(usable, key=lambda a: ":" in a.ip)
                    yield answer
            finally:
                await answers.aclose()

        tunnel_service.iter_browse_remotepairing = reachable
        self._patched = True

    async def allow_wireless(self, udid: str) -> None:
        """Creates the Wi-Fi pairing over the trusted cable. The keys stay in this Windows account."""
        from pymobiledevice3.exceptions import RemotePairingCompletedError
        from pymobiledevice3.pair_records import iter_remote_paired_identifiers
        from pymobiledevice3.remote.tunnel_service import RemotePairingLockdownService

        try:
            async with asyncio.timeout(60):
                async with await self._lockdown(udid) as phone:
                    service = await RemotePairingLockdownService.create(phone)
                    try:
                        with contextlib.suppress(RemotePairingCompletedError):
                            await service.connect()
                    finally:
                        with contextlib.suppress(Exception):
                            await service.close()
        except Exception as error:
            raise explain(error) from None
        if udid not in set(iter_remote_paired_identifiers()):
            raise BridgeError("wireless", "The iPhone did not finish the Wi-Fi setup. Unlock it and try again.")

    def forget_wireless(self, udid: str) -> None:
        from pymobiledevice3.pair_records import iter_remote_pair_records_by_identifier

        for identifier, path, _ in list(iter_remote_pair_records_by_identifier()):
            if identifier == udid:
                path.unlink(missing_ok=True)

    async def show_developer_mode(self, udid: str) -> None:
        """Makes the Developer Mode switch visible in Settings. It stays off until the owner turns it on."""
        from pymobiledevice3.services.amfi import AmfiService

        try:
            async with asyncio.timeout(75):
                async with await self._lockdown(udid) as phone:
                    await AmfiService(phone).reveal_developer_mode_option_in_ui()
        except Exception as error:
            raise explain(error) from None


def open_store() -> None:
    webbrowser.open(STORE_PAGE)


class DemoSession:
    def __init__(self, owner: "DemoDevices", wireless: bool):
        self.owner, self.info = owner, {"ios": "26.5", "wireless": wireless}

    def _check(self) -> None:
        if not self.owner.reachable:
            raise explain(ConnectionResetError())

    async def set(self, lat: float, lon: float) -> None:
        self._check()
        self.owner.position = (lat, lon)
        self.owner.sent.append((lat, lon))

    async def clear(self) -> None:
        self._check()
        self.owner.position = None
        self.owner.cleared += 1

    async def close(self) -> None:
        # iOS drops the simulated position when the developer connection ends.
        self.owner.position = None


class DemoDevices:
    """A pretend iPhone for tests and `--demo`. It proves the program's logic, never a real phone's behaviour."""

    UDID = "DEMO-IPHONE"

    def __init__(self) -> None:
        self.driver = self.plugged = self.developer_mode = True
        self.reachable = True
        self.wireless: set[str] = set()
        self.position: tuple[float, float] | None = None
        self.sent: list[tuple[float, float]] = []
        self.cleared = 0
        self.delay = 0.0

    async def scan(self) -> dict:
        usb = [self.UDID] if self.driver and self.plugged and self.reachable else []
        return {"driver": self.driver, "usb": usb, "wireless": sorted(self.wireless)}

    async def open(self, udid: str, wireless: bool, report: Report) -> DemoSession:
        for step in ("trust", "developer", "image", "tunnel", "location"):
            report(step, "busy")
            await asyncio.sleep(self.delay)
            if not self.reachable or not (self.plugged or wireless):
                report(step, "fail")
                raise BridgeError("gone", "The iPhone is not reachable. Check the cable or Wi-Fi and keep it unlocked.")
            if step == "developer" and not self.developer_mode:
                report(step, "fail")
                raise BridgeError("developer-mode", "Developer Mode is off. Turn it on in Settings › Privacy & Security.")
            report(step, "ok")
        return DemoSession(self, wireless)

    async def allow_wireless(self, udid: str) -> None:
        self.wireless.add(udid)

    def forget_wireless(self, udid: str) -> None:
        self.wireless.discard(udid)

    async def show_developer_mode(self, udid: str) -> None:
        pass
