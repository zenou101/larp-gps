"""Offers phone control with a pretend iPhone, for the iPhone app's own tests. Prints the pairing link."""

import asyncio
import re
import sys
import tempfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parents[1]))

from larpbridge import link as link_module  # noqa: E402
from larpbridge.device import DemoDevices  # noqa: E402
from larpbridge.engine import Bridge  # noqa: E402
from larpbridge.store import Store  # noqa: E402


async def main() -> None:
    link_module.lan_addresses = lambda: ["127.0.0.1"]
    link_module.CODE_SECONDS = 3600
    bridge = Bridge(DemoDevices())
    bridge.start()
    link = link_module.Link(bridge, Store(Path(tempfile.mkdtemp())))
    await link.start("127.0.0.1")
    print(re.sub(r"h=[^&]*", "h=127.0.0.1", link.new_code()), flush=True)
    await asyncio.Event().wait()


asyncio.run(main())
