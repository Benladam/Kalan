"""Export a synthetic profile through the real Windows WebView into a clean test directory."""
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import time
import urllib.request
import winreg
from contextlib import contextmanager

from playwright.sync_api import expect, sync_playwright


@contextmanager
def runner_debug_ports():
    """WebView2 reads this app-specific argument when each environment starts."""
    if os.environ.get("GITHUB_ACTIONS") != "true":
        raise RuntimeError("Ce contrôle nécessite une machine Windows GitHub éphémère.")
    path = r"Software\Policies\Microsoft\Edge\WebView2\AdditionalBrowserArguments"
    with winreg.CreateKey(winreg.HKEY_CURRENT_USER, path) as key:
        try:
            previous = winreg.QueryValueEx(key, "Kalan.exe")
        except FileNotFoundError:
            previous = None
        def select(port):
            winreg.SetValueEx(key, "Kalan.exe", 0, winreg.REG_SZ, f"--remote-debugging-port={port}")
        try:
            select(19222)
            yield select
        finally:
            if previous is None:
                winreg.DeleteValue(key, "Kalan.exe")
            else:
                winreg.SetValueEx(key, "Kalan.exe", 0, previous[1], previous[0])


def endpoint(port):
    import psutil
    root = CURRENT_TEST_ROOT / "Kalan"
    group = "atlas-profile" if port == 19222 else "browser-*"
    for _ in range(40):
        for profile in root.glob(group):
            files = list(profile.rglob("DevToolsActivePort"))
            if files:
                return "http://127.0.0.1:" + files[0].read_text().splitlines()[0]
            for proc in psutil.process_iter(["name", "cmdline"]):
                if (proc.info["name"] or "").lower() != "msedgewebview2.exe":
                    continue
                args = proc.info["cmdline"] or []
                if not any(str(profile).lower() in arg.lower() for arg in args):
                    continue
                try:
                    ports = [c.laddr.port for c in proc.net_connections("tcp") if c.status == "LISTEN"]
                except (psutil.NoSuchProcess, psutil.AccessDenied):
                    continue
                for candidate in ports:
                    try:
                        base = f"http://127.0.0.1:{candidate}"
                        with urllib.request.urlopen(base + "/json/list", timeout=1) as reply:
                            if any(t.get("type") == "page" for t in json.load(reply)): return base
                    except (ValueError, OSError):
                        pass
        time.sleep(0.5)
    url = f"http://127.0.0.1:{port}"
    for _ in range(120):
        try:
            with urllib.request.urlopen(url + "/json/list", timeout=1) as response:
                if any(target.get("type") == "page" for target in json.load(response)):
                    return url
        except OSError:
            pass
        time.sleep(0.5)
    raise RuntimeError(f"WebView2 inaccessible sur le port {port}")


def export(page, root, output):
    page.locator("nav [data-page=device]").click()
    page.locator("#newGuest").click()
    expect(page.locator("#exportGuest")).to_be_visible()
    profile = {key: page.locator(selector).inner_text()
               for key, selector in (("mac", "#guestMac"), ("uuid", "#guestUuid"))}
    page.locator("#exportGuest").click()
    expect(page.locator("#guestNotice")).to_contain_text("Profil exporté")
    saved = root / "Kalan" / "profils" / (profile["uuid"] + ".json")
    assert json.loads(saved.read_bytes()) == profile
    output.write_bytes(saved.read_bytes())
    print("Windows UI exported the displayed VM profile.", flush=True)


def verify_browser(page, pw, select_port):
    page.locator("nav [data-page=atlas]").click()
    page.locator("#gps").click()
    page.locator("nav [data-page=vpn]").click()
    page.locator("#chooseExit").click()
    page.locator("#exitList").select_option("-1")
    page.locator("#exitPanel button").click()
    expect(page.locator("#vpnStatus")).to_have_text("Tor connecté", timeout=150000)
    page.locator("#address").fill("https://check.torproject.org/api/ip")
    select_port(19223)
    page.locator("#browse").click()
    ctx = pw.chromium.connect_over_cdp(endpoint(19223)).contexts[0]
    site = ctx.pages[0]
    expect(site.locator("body")).to_contain_text('"IsTor":true', timeout=90000)
    ctx.grant_permissions(["geolocation"], origin="https://check.torproject.org")
    pos = site.evaluate("""() => new Promise((resolve,reject) => navigator.geolocation.getCurrentPosition(
      p=>resolve([p.coords.latitude,p.coords.longitude]),reject,{timeout:15000}))""")
    assert abs(pos[0] - 48.8566) < 1e-5 and abs(pos[1] - 2.3522) < 1e-5, pos
    page.locator("#connect").click()
    print(f"Remote website: IsTor=true, browser geolocation={pos}", flush=True)


def main(select_port):
    global CURRENT_TEST_ROOT
    root = CURRENT_TEST_ROOT = Path(tempfile.mkdtemp(prefix="kalan-runner-"))
    env = {**os.environ, "LOCALAPPDATA": str(root),
           "WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS": "--remote-debugging-port=0 --force-renderer-accessibility"}
    exe = Path("build/Kalan-Windows/Kalan.exe").resolve()
    runtime_root = Path(os.environ["ProgramFiles(x86)"]) / "Microsoft/EdgeWebView/Application"
    versions = sorted(runtime_root.glob("*/msedgewebview2.exe"), key=lambda p: p.stat().st_mtime)
    if versions:
        env["WEBVIEW2_BROWSER_EXECUTABLE_FOLDER"] = str(versions[-1].parent)
    proc = subprocess.Popen([exe], env=env)
    try:
        with sync_playwright() as pw:
            ctx = pw.chromium.connect_over_cdp(endpoint(19222)).contexts[0]
            page = ctx.pages[0]
            expect(page.locator("#gps")).to_be_visible(timeout=30000)
            export(page, root, Path(sys.argv[1]))
            if "--browser" in sys.argv:
                verify_browser(page, pw, select_port)
    finally:
        proc.terminate()
        proc.wait(timeout=10)


if __name__ == "__main__":
    with runner_debug_ports() as select_port:
        main(select_port)
