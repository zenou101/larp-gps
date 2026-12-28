# PyInstaller recipe: a folder with one program, no console, no administrator rights. A single packed file would have
# to unpack itself on every start, which takes half a minute with an antivirus watching.
from PyInstaller.utils.hooks import collect_data_files, collect_submodules, copy_metadata

datas = [("larpbridge/web", "larpbridge/web")]
for package in ("pymobiledevice3", "webview", "ipsw_parser"):
    datas += collect_data_files(package)
datas += copy_metadata("pymobiledevice3", recursive=True)

hidden = collect_submodules("pymobiledevice3.remote") + collect_submodules("pymobiledevice3.services.dvt") + [
    "pymobiledevice3.services.amfi", "pymobiledevice3.services.mobile_image_mounter", "pymobiledevice3.services.cryptexd",
    "webview.platforms.edgechromium", "webview.platforms.winforms", "clr"]

# Parts of the library that Bridge never uses: its command line, web server, screen streaming, and the kernel network
# driver (pytun_pmd3 with wintun.dll), which would need administrator rights. See larpbridge/device.py.
unused = ["pytun_pmd3", "av", "IPython", "jedi", "fastapi", "uvicorn", "asgi_webdav", "symbolicator_server", "tkinter",
          "matplotlib", "PIL", "numpy", "pytest", "PyInstaller", "setuptools", "pip", "win32com", "pythonwin"]
a = Analysis(["start.py"], datas=datas, hiddenimports=hidden, excludes=unused)
exe = EXE(PYZ(a.pure), a.scripts, exclude_binaries=True, name="LarpGPS-Bridge", console=False, upx=False,
          icon="icon.ico", version="version.txt")
COLLECT(exe, a.binaries, a.datas, name="LarpGPS-Bridge", upx=False)
