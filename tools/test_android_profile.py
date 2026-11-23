"""Exercise creation, Android's document picker and mock GPS on an empty CI emulator."""
import json
from pathlib import Path
import re
import subprocess
import time
import xml.etree.ElementTree as ET


def shell(*args):
    return subprocess.check_output(["adb", "shell", *args], encoding="utf-8", errors="replace")


def screen():
    path = "/data/local/tmp/kalan-test-ui.xml"
    output = shell("uiautomator", "dump", path)
    if "dumped to" not in output:
        return []
    return list(ET.fromstring(shell("cat", path)).iter("node"))


def lookup(predicate):
    deadline = time.monotonic() + 40
    while time.monotonic() < deadline:
        nodes = screen()
        for node in nodes:
            if predicate(node):
                return node
    raise RuntimeError("Control unavailable: " + str([(n.get("text"), n.get("content-desc")) for n in nodes if n.get("text") or n.get("content-desc")]))


def tap(node):
    left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
    shell("input", "tap", str((left + right) // 2), str((top + bottom) // 2))


def button(label):
    return lookup(lambda n: n.get("package") == "fr.kalan.mobile" and label in (n.get("text"), n.get("content-desc")))


def main():
    shell("am", "start", "-W", "-n", "fr.kalan.mobile/.Dashboard")
    tap(button("Matériel"))
    tap(button("Créer un profil"))
    button("Exporter le profil JSON")
    nodes = screen()
    text = " ".join(n.get(key, "") for n in nodes for key in ("text", "content-desc"))
    mac = re.search(r"\b(?:[0-9a-f]{2}:){5}[0-9a-f]{2}\b", text).group()
    uuid = re.search(r"\b[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\b", text).group()
    tap(button("Exporter le profil JSON"))
    tap(lookup(lambda n: "documentsui" in n.get("package", "") and
               (n.get("text", "").upper() in ("SAVE", "ENREGISTRER") or
                n.get("resource-id", "").endswith(":id/action_menu_select"))))
    for _ in range(20):
        files = shell("find /sdcard/Download /sdcard/Documents -name kalan-materiel.json 2>/dev/null || true").splitlines()
        if files:
            data = json.loads(shell("cat", files[0]))
            assert data == {"mac": mac, "uuid": uuid}
            Path("profil-android.json").write_text(json.dumps(data), encoding="utf-8")
            break
        time.sleep(0.5)
    else:
        raise RuntimeError("Export JSON Android introuvable")
    print("Android: the document picker saved the displayed MAC and SMBIOS UUID.", flush=True)
    tap(button("Carte"))
    tap(button("Saisir des coordonnées"))
    for field_index, value in enumerate(("35.6762", "139.6503")):
        fields = [node for node in screen() if node.get("class") == "android.widget.EditText"]
        tap(fields[field_index])
        shell("input", "keycombination", "113", "29")
        shell("input", "text", value)
        shell("input", "keyevent", "KEYCODE_BACK")
    tap(button("Placer le repère"))
    tap(button("Simuler cette position"))
    for _ in range(25):
        fixes = shell("dumpsys", "location").splitlines()
        if any("gps 35.6762" in fix and ",139.6503" in fix and "mock" in fix.lower() for fix in fixes):
            break
        time.sleep(0.5)
    else:
        raise RuntimeError("Android did not publish the requested mock GPS position")
    tap(button("Arrêter la simulation"))
    print("Android: Tokyo (35.6762, 139.6503) read from the system GPS provider.", flush=True)


if __name__ == "__main__":
    main()
