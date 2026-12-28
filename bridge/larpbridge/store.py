"""Settings and secrets, kept in this Windows account only. No places, routes or history are stored."""

from __future__ import annotations

import base64
import ctypes
import json
import os
import sys
from pathlib import Path

DEFAULTS: dict = {"theme": "amethyst", "phones": [], "port": 0, "key": "", "phoneControl": False}


def data_folder() -> Path:
    base = os.environ.get("LOCALAPPDATA") or Path.home()
    return Path(base) / "LarpGPSBridge"


class Store:
    def __init__(self, folder: Path):
        self.folder = folder
        folder.mkdir(parents=True, exist_ok=True)
        self.file = folder / "settings.json"
        self.data = json.loads(json.dumps(DEFAULTS))
        try:
            saved = json.loads(self.file.read_text("utf-8"))
        except (OSError, ValueError):
            saved = {}
        if isinstance(saved, dict):
            self.data.update({k: v for k, v in saved.items() if k in DEFAULTS and type(v) is type(DEFAULTS[k])})

    def save(self) -> None:
        temp = self.file.with_suffix(".tmp")
        temp.write_text(json.dumps(self.data, indent=1), "utf-8")
        os.replace(temp, self.file)


class _Blob(ctypes.Structure):
    _fields_ = [("size", ctypes.c_uint32), ("data", ctypes.POINTER(ctypes.c_char))]


def _dpapi(name: str, data: bytes) -> bytes:
    source, result = _Blob(len(data), ctypes.create_string_buffer(data, len(data))), _Blob()
    call = getattr(ctypes.windll.crypt32, name)
    # Flag 1: never show a system prompt.
    if not call(ctypes.byref(source), None, None, None, None, 1, ctypes.byref(result)):
        raise OSError("Windows could not protect or read the Bridge key.")
    try:
        return ctypes.string_at(result.data, result.size)
    finally:
        ctypes.windll.kernel32.LocalFree(ctypes.cast(result.data, ctypes.c_void_p))


def protect(data: bytes) -> str:
    """Encrypts with the Windows account's own key, so the stored value is useless to other accounts and PCs."""
    if sys.platform != "win32":  # only for running the tests elsewhere
        return "plain:" + base64.b64encode(data).decode()
    return base64.b64encode(_dpapi("CryptProtectData", data)).decode()


def unprotect(text: str) -> bytes:
    if sys.platform != "win32":
        return base64.b64decode(text.removeprefix("plain:"))
    return _dpapi("CryptUnprotectData", base64.b64decode(text))
