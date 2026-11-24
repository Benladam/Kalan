"""Build the portable Windows x64 distribution. Run from a Windows host with Rust MSVC."""
import argparse
import hashlib
import shutil
import subprocess
import tarfile
import urllib.request
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
VERSION = "16.0.1"
URL = f"https://archive.torproject.org/tor-package-archive/torbrowser/{VERSION}/tor-expert-bundle-windows-x86_64-{VERSION}.tar.gz"
SHA256 = "9eed3c3ff1fe43df034ce360196c9ec95472560d77ff55614d0cd5120edea27b"
def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cache", type=Path, default=ROOT / "build/cache")
    args = parser.parse_args()
    args.cache.mkdir(parents=True, exist_ok=True)
    bundle = args.cache / f"tor-win-{VERSION}.tgz"
    if not bundle.exists():
        with urllib.request.urlopen(URL, timeout=120) as src, bundle.open("wb") as dst:
            shutil.copyfileobj(src, dst)
    if hashlib.sha256(bundle.read_bytes()).hexdigest() != SHA256:
        raise ValueError("Tor Expert Bundle checksum mismatch")
    subprocess.run(["cargo","build","--release","--locked","-p","kalan-desktop"], cwd=ROOT, check=True)
    folder = ROOT / "build/Kalan-Windows"
    folder.mkdir(parents=True, exist_ok=True)
    shutil.copy2(ROOT / "target/release/Kalan.exe", folder / "Kalan.exe")
    subprocess.run(["cargo","build","--release","--locked","-p","kalan-core","--bin","kalan-vm"], cwd=ROOT, check=True)
    shutil.copy2(ROOT / "target/release/kalan-vm.exe", folder / "kalan-vm.exe")
    files = ["Kalan.exe", "kalan-vm.exe"]
    with tarfile.open(bundle) as tar:
        for name in ["tor/tor.exe","tor/pluggable_transports/lyrebird.exe","docs/lyrebird.txt","docs/tor.txt","docs/libevent.txt","docs/openssl.txt","docs/zlib.txt"]:
            dst_name = "tor/lyrebird.exe" if name.endswith("lyrebird.exe") else name
            path = folder / dst_name
            path.parent.mkdir(parents=True, exist_ok=True)
            with path.open("wb") as out:
                shutil.copyfileobj(tar.extractfile(name), out)
            files.append(dst_name)
    for src in [ROOT / "LICENSE", ROOT / "README.md", ROOT / "assets/licenses/Leaflet.txt", ROOT / "assets/licenses/Geo.txt", ROOT / "assets/licenses/MapLibre.txt", ROOT / "assets/licenses/MapLibreLeaflet.txt", ROOT / "assets/licenses/OpenFreeMap.txt"]:
        shutil.copy2(src, folder / src.name)
        files.append(src.name)
    comparison = "docs/Applications-de-reference.md"
    shutil.copy2(ROOT / comparison, folder / comparison)
    files.append(comparison)
    dest = ROOT / "build/Kalan-Windows-x64.zip"
    with zipfile.ZipFile(dest, "w", zipfile.ZIP_DEFLATED) as archive:
        for name in files:
            archive.write(folder/name,"Kalan-Windows/"+name)
    print(dest, hashlib.sha256(dest.read_bytes()).hexdigest())
if __name__ == "__main__":
    main()
