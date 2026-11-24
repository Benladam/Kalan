"""Check the hosted Windows WebView2 test build and its exported profile."""
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import time


def report(folder, name, seconds, proc):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        if proc.poll() is not None:
            raise RuntimeError(f"Kalan a quitté avec {proc.returncode}")
        for path in (folder / "failure.json", folder / name):
            try:
                value = json.loads(path.read_bytes())
            except (FileNotFoundError, json.JSONDecodeError, PermissionError):
                continue
            if path.name == "failure.json":
                raise RuntimeError(value)
            return value
        time.sleep(0.5)
    raise TimeoutError(f"Résultat absent : {name}")


def main():
    if os.environ.get("GITHUB_ACTIONS") != "true":
        raise SystemExit("Ce contrôle se lance sur un poste Windows éphémère GitHub.")
    root = Path(tempfile.mkdtemp(prefix="kalan-runner-"))
    folder = root / "Kalan"
    proc = subprocess.Popen([Path("build/Kalan-Windows/Kalan-smoke.exe").resolve()],
                            env={**os.environ,"LOCALAPPDATA":str(root)})
    try:
        shown = report(folder, "display.json", 80, proc)
        saved = folder / "profils" / (shown["uuid"] + ".json")
        assert json.loads(saved.read_bytes()) == shown
        Path(sys.argv[1]).write_bytes(saved.read_bytes())
        print("Verified Windows UI export.", flush=True)
        observed = report(folder, "observed.json", 300, proc)
        assert observed["tor"] is True
        lat, lon = observed["coordinates"]
        assert abs(lat-48.8566)<1e-5 and abs(lon-2.3522)<1e-5, observed
        print("check.torproject.org: IsTor=true. Browser geolocation:", lat, lon, flush=True)
    finally:
        if proc.poll() is None:
            proc.terminate()
        proc.wait(timeout=10)


if __name__ == "__main__":
    main()
