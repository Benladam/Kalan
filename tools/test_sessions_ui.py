"""Exercise the shared interface with simulated host responses, without accessing device settings."""
import argparse
import json
import mimetypes
from pathlib import Path
from urllib.parse import urlparse

from playwright.sync_api import expect, sync_playwright

UI = Path(__file__).resolve().parents[1] / "assets/ui"
BRIDGE = """
window.calls = [];
const initial = {lat:48.8566, lon:2.3522, zoom:13, tab:'atlas', style:'plan', speed:2,
  exit:'', network:'Déconnecté', gps:false, vpn:false, route:0, accuracy:8, launcher:'Launcher'};
window.Kalan = new Proxy({}, {get: (_,key) => (...args) => {
  calls.push([key,...args]);
  if (key === 'systemDark') return false;
  if (key === 'ready') updateKalan({...initial});
  if (key === 'page') initial.tab=args[0];
  if (key === 'point') [initial.lat,initial.lon]=args;
  if (['point','speed','style','page'].includes(key)) {
    if (key==='style'||key==='speed') initial[key]=args[0];
    updateKalan({...initial});
  }
}});
"""

def serve(route):
    path = urlparse(route.request.url).path
    if path.startswith("/ui/"):
        file = UI / Path(path).name
        if file.is_file():
            route.fulfill(path=file, content_type=mimetypes.guess_type(file.name)[0] or "application/octet-stream")
            return
    route.fulfill(status=404, body="")


def check(browser, desktop, screenshots):
    ctx = browser.new_context(viewport={"width":1120 if desktop else 390, "height":780 if desktop else 844})
    page = ctx.new_page()
    page.route("**/*", serve)
    errors = []
    page.on("pageerror", lambda err: errors.append(str(err)))
    page.add_init_script("window.desktopKalan=" + json.dumps(desktop) + ";" + BRIDGE)
    page.goto("https://kalan.test/ui/index.html")
    expect(page.locator("#gps")).to_be_visible()
    expect(page.locator("#stick")).to_have_count(0 if desktop else 1)
    expect(page.locator("#stick")).to_be_hidden()
    page.locator("#manual").click()
    page.locator("#lat").fill("35.6762")
    page.locator("#lon").fill("139.6503")
    page.locator("#manualPanel button").click()
    page.locator("#styles").click()
    page.locator('[data-style="night"]').click()
    page.locator("#options").click()
    page.locator('[data-speed="6"]').click()
    page.locator("#close").click()
    page.locator("#openSessions").click()
    page.locator("#sessionName").fill("Tokyo en course")
    page.locator("#sessionExit").select_option("auto")
    page.locator("#saveSession button").click()
    expect(page.locator("#sessionFeedback")).to_contain_text("enregistrée")
    page.reload()
    page.locator("#openSessions").click()
    expect(page.locator("#sessionList h4")).to_have_text("Tokyo en course")
    page.get_by_role("button", name="Appliquer", exact=True).click()
    assert page.evaluate("calls.some(c=>c[0]==='point' && c[1]===35.6762 && c[2]===139.6503)")
    expect(page.locator("#styleLabel")).to_have_text("Nuit")
    assert page.evaluate("calls.some(c=>c[0]==='speed' && c[1]===6)")
    assert not page.evaluate("calls.some(c=>c[0]==='connect'||c[0]==='plan')")
    page.locator("#openSessions").click()
    page.get_by_role("button", name="Appliquer et connecter Tor").click()
    assert page.evaluate("calls.some(c=>c[0]==='connect' && c[1]===-1)")
    page.locator("#routesButton").click()
    page.locator("#routeEdit").click()
    page.evaluate("addRoutePoint({lat:0,lng:1});addRoutePoint({lat:0,lng:2})")
    page.locator("#routeUndo").click()
    expect(page.locator("#routeProgress")).to_have_text("1 étape")
    page.locator("#routeDone").click()
    page.evaluate("routePoints=[[0,0],[0,1]]; drawRoute()")
    expect(page.locator("#routeStats")).to_contain_text("111,2 km")
    expect(page.locator("#routeStats")).to_contain_text("5 h 9 min")
    page.locator("#close").click()
    for theme in ("light","dark"):
        page.locator("#themeButton").click()
        page.locator(f"input[name=theme][value={theme}]").check()
        page.locator("#close").click()
        for tab in ("vpn","device","atlas"):
            page.locator(f"nav [data-page={tab}]").click()
            expect(page.locator("#"+tab)).to_be_visible()
            assert page.evaluate("document.documentElement.scrollWidth <= innerWidth")
            assert page.locator("nav").bounding_box()["y"] >= 0
            if screenshots and tab in ("vpn","device"):
                screenshots.mkdir(parents=True, exist_ok=True)
                device = "pc" if desktop else "mobile"
                page.screenshot(path=screenshots / f"{device}-{theme}-{tab}.png")
    page.locator("#openSessions").click()
    page.get_by_role("button", name="Supprimer").click()
    expect(page.locator("#sessionList")).to_have_text("Aucune session enregistrée.")
    page.locator("#close").click()
    page.locator('nav [data-page=device]').click()
    profile={"mac":"02:11:22:33:44:55","uuid":"12345678-1234-4234-9234-123456789abc"}
    page.evaluate("profile => guestCreated(profile)",profile)
    page.locator("#guestLibraryButton").click()
    page.locator("#guestName").fill("VM de test")
    page.locator("#saveGuestProfile button").click()
    page.reload()
    page.locator('nav [data-page=device]').click()
    page.evaluate("() => guestCreated({mac:'02:00:00:00:00:01',uuid:'abcdef12-1234-4234-9234-123456789abc'})")
    page.locator("#guestLibraryButton").click()
    page.get_by_role("button",name="VM de test",exact=True).click()
    expect(page.locator("#guestMac")).to_have_text(profile["mac"])
    expect(page.locator("#guestUuid")).to_have_text(profile["uuid"])
    assert not errors, errors
    ctx.close()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--browser", help="Chemin facultatif vers Chromium ou Edge")
    parser.add_argument("--screenshots", type=Path)
    args = parser.parse_args()
    with sync_playwright() as pw:
        browser = pw.chromium.launch(executable_path=args.browser)
        for desktop in (False, True):
            check(browser, desktop, args.screenshots)
        browser.close()
    print("Sessions, preferences Tor, distance, duree, themes et navigation verifies.")
