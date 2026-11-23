"""Export a synthetic profile through the real Windows WebView into a clean test directory."""
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import time

from playwright.sync_api import expect, sync_playwright


def endpoint(root, pattern):
    for _ in range(240):
        for port_file in (root / "Kalan").glob(pattern):
            try:
                port = int(port_file.read_text().splitlines()[0])
                return f"http://127.0.0.1:{port}"
            except (OSError, IndexError, ValueError):
                pass
        time.sleep(0.25)
    paths = [str(p.relative_to(root)) for p in (root / "Kalan").glob("*/*")][:35]
    raise RuntimeError(f"WebView2 unavailable for {pattern}, profile directories: {paths}")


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


def verify_browser(page, pw, root):
    page.locator("nav [data-page=atlas]").click()
    page.locator("#gps").click()
    page.locator("nav [data-page=vpn]").click()
    page.locator("#chooseExit").click()
    page.locator("#exitList").select_option("-1")
    page.locator("#exitPanel button").click()
    expect(page.locator("#vpnStatus")).to_have_text("Tor connecté", timeout=150000)
    page.locator("#address").fill("https://check.torproject.org/api/ip")
    page.locator("#browse").click()
    ctx = pw.chromium.connect_over_cdp(endpoint(root, "browser-*/**/DevToolsActivePort")).contexts[0]
    site = ctx.pages[0]
    expect(site.locator("body")).to_contain_text('"IsTor":true', timeout=90000)
    ctx.grant_permissions(["geolocation"], origin="https://check.torproject.org")
    pos = site.evaluate("""() => new Promise((resolve,reject) => navigator.geolocation.getCurrentPosition(
      p=>resolve([p.coords.latitude,p.coords.longitude]),reject,{timeout:15000}))""")
    assert abs(pos[0] - 48.8566) < 1e-5 and abs(pos[1] - 2.3522) < 1e-5, pos
    page.locator("#connect").click()
    print(f"Remote website: IsTor=true, browser geolocation={pos}", flush=True)


def main():
    root = Path(tempfile.mkdtemp(prefix="kalan-runner-"))
    env = {**os.environ, "LOCALAPPDATA": str(root),
           "WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS": "--remote-debugging-port=0"}
    exe = Path("build/Kalan-Windows/Kalan.exe").resolve()
    runtime_root = Path(os.environ["ProgramFiles(x86)"]) / "Microsoft/EdgeWebView/Application"
    versions = sorted(runtime_root.glob("*/msedgewebview2.exe"), key=lambda p: p.stat().st_mtime)
    if versions:
        env["WEBVIEW2_BROWSER_EXECUTABLE_FOLDER"] = str(versions[-1].parent)
    proc = subprocess.Popen([exe], env=env)
    try:
        with sync_playwright() as pw:
            ctx = pw.chromium.connect_over_cdp(endpoint(root, "atlas-profile/**/DevToolsActivePort")).contexts[0]
            page = ctx.pages[0]
            expect(page.locator("#gps")).to_be_visible(timeout=30000)
            export(page, root, Path(sys.argv[1]))
            if "--browser" in sys.argv:
                verify_browser(page, pw, root)
    finally:
        proc.terminate()
        proc.wait(timeout=10)


if __name__ == "__main__":
    main()
