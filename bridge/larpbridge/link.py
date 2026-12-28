"""Phone control: lets a paired Larp GPS app on the same network drive the simulation.

* Off until the user turns it on, and nothing listens while it is off.
* TLS 1.3 only. The iPhone learns the certificate's fingerprint from the pairing code and accepts no other one.
* A pairing code works once, for five minutes. After that the phone holds a random 256-bit token; this PC only
  keeps the token's hash.
* Only private network addresses are answered, and nothing is answered before the phone has proved who it is.
"""

from __future__ import annotations

import asyncio
import base64
import contextlib
import hashlib
import hmac
import ipaddress
import json
import logging
import secrets
import socket
import ssl
from datetime import datetime, timedelta, timezone
from time import monotonic
from urllib.parse import urlencode

from .engine import Bridge
from .errors import BridgeError
from .store import Store, protect, unprotect

log = logging.getLogger("bridge")

VERSION = 1
MAX_LINE = 4 * 1024 * 1024
FIRST_LINE = 4096
CODE_SECONDS = 300
AUTH_SECONDS = 10
QUIET_SECONDS = 20  # the app says something at least every 5 seconds
MAX_CONNECTIONS = 8
MAX_PHONES = 10


def _b64(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).decode().rstrip("=")


def _hash(token: str) -> str:
    return hashlib.sha256(token.encode()).hexdigest()


def private(address: str) -> bool:
    try:
        ip = ipaddress.ip_address(address.split("%")[0])
    except ValueError:
        return False
    return (ip.is_private or ip.is_link_local or ip.is_loopback) and not ip.is_unspecified


def lan_addresses() -> list[str]:
    """This PC's private IPv4 addresses, the one used for ordinary traffic first."""
    out: list[str] = []
    with contextlib.suppress(OSError), socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as probe:
        probe.connect(("192.0.2.1", 9))  # a UDP connect sends nothing, it only picks the route
        out.append(probe.getsockname()[0])
    with contextlib.suppress(OSError):
        out += [i[4][0] for i in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET)]
    return [a for a in dict.fromkeys(out) if private(a) and not ipaddress.ip_address(a).is_loopback]


class Link:
    def __init__(self, bridge: Bridge, store: Store):
        self.bridge, self.store = bridge, store
        self.fingerprint = ""
        self.port = 0
        self._server: asyncio.Server | None = None
        self._code: tuple[str, float] | None = None
        self._clients: dict[asyncio.StreamWriter, str] = {}
        self._handlers: set[asyncio.Task] = set()

    # Identity

    def _identity(self) -> ssl.SSLContext:
        cert, key = self.store.folder / "bridge-cert.pem", self.store.folder / "bridge-key.pem"
        context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        context.minimum_version = ssl.TLSVersion.TLSv1_3
        try:
            context.load_cert_chain(cert, key, unprotect(self.store.data["key"]))
        except (OSError, ValueError, ssl.SSLError):
            # First use, or the files belong to another account: make a new identity. Old pairings end with it.
            self._create_identity(cert, key)
            context.load_cert_chain(cert, key, unprotect(self.store.data["key"]))
        der = ssl.PEM_cert_to_DER_cert(cert.read_text("ascii"))
        self.fingerprint = _b64(hashlib.sha256(der).digest())
        return context

    def _create_identity(self, cert_file, key_file) -> None:
        from cryptography import x509
        from cryptography.hazmat.primitives import hashes, serialization
        from cryptography.hazmat.primitives.asymmetric import ec
        from cryptography.x509.oid import ExtendedKeyUsageOID, NameOID

        key = ec.generate_private_key(ec.SECP256R1())
        name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "Larp GPS Bridge")])
        now = datetime.now(timezone.utc)
        usage = dict.fromkeys(("content_commitment", "key_encipherment", "data_encipherment", "key_agreement",
                               "key_cert_sign", "crl_sign", "encipher_only", "decipher_only"), False)
        cert = (x509.CertificateBuilder().subject_name(name).issuer_name(name).public_key(key.public_key())
                .serial_number(x509.random_serial_number())
                .not_valid_before(now - timedelta(days=1)).not_valid_after(now + timedelta(days=3650))
                .add_extension(x509.BasicConstraints(ca=False, path_length=None), critical=True)
                .add_extension(x509.KeyUsage(digital_signature=True, **usage), critical=True)
                .add_extension(x509.ExtendedKeyUsage([ExtendedKeyUsageOID.SERVER_AUTH]), critical=False)
                .add_extension(x509.SubjectAlternativeName([x509.DNSName("larpgps-bridge.local")]), critical=False)
                .sign(key, hashes.SHA256()))
        password = secrets.token_urlsafe(32).encode()
        key_file.write_bytes(key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
                                               serialization.BestAvailableEncryption(password)))
        cert_file.write_bytes(cert.public_bytes(serialization.Encoding.PEM))
        self.store.data.update(key=protect(password), phones=[])
        self.store.save()

    # Listening

    @property
    def on(self) -> bool:
        return self._server is not None

    async def start(self, host: str = "0.0.0.0") -> None:
        if self._server:
            return
        context = self._identity()
        wanted = self.store.data["port"]
        for port in dict.fromkeys((wanted if 1024 <= wanted <= 65535 else 0, 0)):
            try:
                self._server = await asyncio.start_server(self._client, host, port, ssl=context, limit=MAX_LINE,
                                                          ssl_handshake_timeout=AUTH_SECONDS)
                break
            except OSError:
                if port == 0:
                    raise BridgeError("port", "Windows did not allow Bridge to listen for the iPhone.") from None
        self.port = self._server.sockets[0].getsockname()[1]  # type: ignore[union-attr]
        self.store.data["port"] = self.port
        self.store.save()

    async def stop(self) -> None:
        self._code = None
        server, self._server = self._server, None
        if not server:
            return
        server.close()
        for task in list(self._handlers):
            task.cancel()
        await asyncio.gather(*self._handlers, return_exceptions=True)

    def new_code(self) -> str:
        """The text inside the QR code. Opening it on the iPhone starts Larp GPS and offers to pair."""
        if not self._server:
            raise BridgeError("off", "Turn on phone control first.")
        hosts = lan_addresses()
        if not hosts:
            raise BridgeError("network", "This PC is not on a local network. Connect it to the same Wi-Fi as the iPhone.")
        secret = secrets.token_urlsafe(24)
        self._code = (secret, monotonic() + CODE_SECONDS)
        # Windows answers to its own name on the local network, which keeps working when the address changes.
        hosts = hosts[:4] + [socket.gethostname().split(".")[0] + ".local"]
        return "larpgps://bridge?" + urlencode(
            {"v": VERSION, "h": ",".join(hosts), "p": self.port, "f": self.fingerprint, "s": secret}, safe=",")

    def code_left(self) -> int:
        return max(0, round(self._code[1] - monotonic())) if self._code else 0

    def cancel_code(self) -> None:
        self._code = None

    def forget(self, phone_id: str) -> None:
        self.store.data["phones"] = [p for p in self.store.data["phones"] if p.get("id") != phone_id]
        self.store.save()
        for writer, owner in list(self._clients.items()):
            if owner == phone_id:
                writer.close()

    def status(self) -> dict:
        online = set(self._clients.values())
        return {"on": self.on, "codeLeft": self.code_left(),
                "phones": [{"id": p["id"], "name": p["name"], "online": p["id"] in online} for p in self.store.data["phones"]]}

    # One connection

    async def _client(self, reader: asyncio.StreamReader, writer: asyncio.StreamWriter) -> None:
        task = asyncio.current_task()
        assert task
        peer = writer.get_extra_info("peername")
        if not peer or not private(peer[0]) or len(self._handlers) >= MAX_CONNECTIONS:
            writer.close()
            return
        self._handlers.add(task)
        pusher = None
        try:
            async with asyncio.timeout(AUTH_SECONDS):
                phone_id = await self._sign_in(reader, writer)
            if phone_id is None:
                return
            self._clients[writer] = phone_id
            pusher = asyncio.create_task(self._push(writer))
            while phone_id and writer in self._clients:
                async with asyncio.timeout(QUIET_SECONDS):
                    line = await reader.readline()
                if not line:
                    return
                await self._handle(line, writer, phone_id)
        except (OSError, ValueError, TimeoutError, asyncio.IncompleteReadError):
            pass  # the phone went away or sent something unreadable; the simulation itself carries on
        except asyncio.CancelledError:
            pass
        finally:
            if pusher:
                pusher.cancel()
            self._clients.pop(writer, None)
            self._handlers.discard(task)
            writer.close()

    @staticmethod
    async def _send(writer: asyncio.StreamWriter, message: dict) -> None:
        writer.write(json.dumps(message, separators=(",", ":")).encode() + b"\n")
        async with asyncio.timeout(QUIET_SECONDS):
            await writer.drain()

    async def _sign_in(self, reader: asyncio.StreamReader, writer: asyncio.StreamWriter) -> str | None:
        line = await reader.readline()
        message = json.loads(line) if len(line) <= FIRST_LINE else None
        if not isinstance(message, dict):
            return None
        if message.get("v") != VERSION:
            await self._send(writer, {"ok": False, "code": "version", "message": "Update Larp GPS and Bridge to match."})
            return None
        if message.get("op") == "hello":
            given = _hash(str(message.get("token", "")))
            for phone in self.store.data["phones"]:
                if hmac.compare_digest(str(phone.get("hash", "")), given):
                    await self._send(writer, {"ok": True, "pc": socket.gethostname()})
                    return phone["id"]
        elif message.get("op") == "pair" and self._code:
            secret, expires = self._code
            if monotonic() < expires and hmac.compare_digest(secret.encode(), str(message.get("secret", "")).encode()):
                self._code = None
                token = secrets.token_urlsafe(32)
                name = "".join(c for c in str(message.get("name", "")) if c.isprintable()).strip()[:40] or "iPhone"
                phone = {"id": secrets.token_hex(8), "name": name, "hash": _hash(token)}
                self.store.data["phones"] = self.store.data["phones"][-(MAX_PHONES - 1):] + [phone]
                self.store.save()
                await self._send(writer, {"ok": True, "pc": socket.gethostname(), "token": token})
                return phone["id"]
        await asyncio.sleep(1)  # slows guessing down
        await self._send(writer, {"ok": False, "code": "denied", "message": "This iPhone is not paired with Bridge. Pair it again."})
        return None

    async def _push(self, writer: asyncio.StreamWriter) -> None:
        with contextlib.suppress(OSError, TimeoutError):
            while True:
                await self._send(writer, {"status": self.bridge.status()})
                await asyncio.sleep(1)

    async def _handle(self, line: bytes, writer: asyncio.StreamWriter, phone_id: str) -> None:
        message = json.loads(line)
        if not isinstance(message, dict):
            raise ValueError
        op, reply = message.get("op"), {"id": message.get("id"), "ok": True}
        try:
            if op == "ping":
                pass
            elif op == "line":
                reply["line"] = [[round(a, 6), round(b, 6)] for a, b in self.bridge.line]
            elif op == "unpair":
                await self._send(writer, reply)
                self.forget(phone_id)
                return
            else:
                await self.bridge.command(str(op), message, "iphone")
                reply["status"] = self.bridge.status()
        except BridgeError as error:
            reply |= {"ok": False, "code": error.code, "message": error.message}
        await self._send(writer, reply)
