import re
import sys

from larpbridge import app


def shown() -> list[str]:
    page = (app.WEB / "app.js").read_text("utf-8")
    return re.findall(r'\["(\w+)", "[^"]+"\]', page[page.index("About and open source"):].split("\n")[0])


def test_every_link_in_the_window_leads_to_the_project(monkeypatch):
    opened = []
    monkeypatch.setattr(app.webbrowser, "open", opened.append)
    api = app.Api.__new__(app.Api)
    assert len(shown()) == 7
    for key in shown():
        api.open_link(key)
    assert len(set(opened)) == 7 and all(url.startswith(app.SOURCE) for url in opened)
    api.open_link("https://example.com")
    assert len(opened) == 7


def test_the_download_opens_its_own_licences(monkeypatch, tmp_path):
    opened = []
    for name in app.BUNDLED.values():
        (tmp_path / name).write_text("text")
    monkeypatch.setattr(sys, "frozen", True, raising=False)
    monkeypatch.setattr(sys, "executable", str(tmp_path / "LarpGPS-Bridge.exe"))
    monkeypatch.setattr(app.os, "startfile", opened.append, raising=False)
    api = app.Api.__new__(app.Api)
    api.open_link("licence")
    api.open_link("thirdparty")
    assert [p.name for p in opened] == ["LICENSE.txt", "THIRD_PARTY_LICENSES.txt"]
