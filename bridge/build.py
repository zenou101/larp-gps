"""Builds the dist/LarpGPS-Bridge folder and a ZIP of it. Run it with the Python that has requirements.lock installed."""

import hashlib
import shutil
import subprocess
import sys
from importlib import metadata
from pathlib import Path

from larpbridge import __version__

HERE = Path(__file__).parent


def notices() -> str:
    """The licence of every package that was installed, because their code is inside the executable."""
    parts = [f"Python {sys.version.split()[0]}\nhttps://docs.python.org/3/license.html\n",
             "MapLibre GL JS\n\n" + (HERE / "larpbridge/web/vendor/maplibre-LICENSE.txt").read_text("utf-8")]
    for dist in sorted(metadata.distributions(), key=lambda d: d.metadata["Name"].lower()):
        info = dist.metadata
        labels = [c.split(" :: ")[-1] for c in info.get_all("Classifier") or [] if c.startswith("License")]
        name = info.get("License-Expression") or ", ".join(labels) or (info.get("License") or "see the project page").splitlines()[0]
        texts = []
        for file in dist.files or []:
            if ".dist-info" in str(file) and any(w in file.name.lower() for w in ("licen", "copying", "notice")):
                path = Path(str(dist.locate_file(file)))
                if path.is_file():
                    texts.append(path.read_text("utf-8", "replace").strip())
        parts.append(f"{info['Name']} {info['Version']}\nLicence: {name}\nhttps://pypi.org/project/{info['Name']}/{info['Version']}/\n\n" + "\n\n".join(texts))
    return ("\n\n" + "=" * 80 + "\n\n").join(parts) + "\n"


def main() -> None:
    dist = HERE / "dist"
    dist.mkdir(exist_ok=True)
    subprocess.run([sys.executable, "-m", "PyInstaller", "--noconfirm", "--log-level", "ERROR", "--distpath", str(dist),
                    "--workpath", str(HERE / "build"), str(HERE / "bridge.spec")], check=True, cwd=HERE)
    folder = dist / "LarpGPS-Bridge"
    (folder / "THIRD_PARTY_LICENSES.txt").write_text(notices(), "utf-8")
    shutil.copy(HERE / "LICENSE", folder / "LICENSE.txt")
    shutil.copy(HERE / "START_HERE.txt", folder / "START_HERE.txt")
    archive = Path(shutil.make_archive(str(dist / f"LarpGPS-Bridge-{__version__}-windows-x64"), "zip", dist, folder.name))
    digest = hashlib.sha256(archive.read_bytes()).hexdigest()
    (dist / "SHA256SUMS.txt").write_text(f"{digest}  {archive.name}\n", "utf-8")
    print(f"{archive} {archive.stat().st_size / 1e6:.0f} MB {digest}")


if __name__ == "__main__":
    main()
