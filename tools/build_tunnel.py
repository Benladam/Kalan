"""Build the Android tunnel with per-application SOCKS isolation from pinned sources."""
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile

REVISION = "fc3f90040b8d4b537341c96538669a9b2e35d514"
ORIGIN = "https://github.com/heiher/hev-socks5-tunnel.git"


def build_tunnel(cache: Path, ndk: Path) -> Path:
    cache.mkdir(parents=True, exist_ok=True)
    patch = Path(__file__).with_name("hev-android.patch").resolve()
    digest = hashlib.sha256(patch.read_bytes()).hexdigest()
    source = cache / f"hev-{REVISION[:12]}-{digest[:12]}"
    if not source.exists():
        with tempfile.TemporaryDirectory(dir=cache) as work:
            checkout = Path(work) / "source"
            checkout.mkdir()
            git = ["git", "-c", "core.autocrlf=false", "-C", str(checkout)]
            for args in (["init", "-q"], ["remote", "add", "origin", ORIGIN],
                         ["fetch", "--depth=1", "origin", REVISION], ["checkout", "--detach", REVISION],
                         ["submodule", "update", "--init", "--recursive", "--depth=1"],
                         ["apply", "--whitespace=nowarn", str(patch)]):
                subprocess.run(git + args, check=True)
            try:
                checkout.rename(source)
            except OSError:
                if not source.is_dir():
                    raise
    tool = ndk / ("ndk-build.cmd" if os.name == "nt" else "ndk-build")
    # Build separately to keep command-line quoting portable on Windows.
    for abi in ("arm64-v8a", "x86_64"):
        subprocess.run([str(tool), "-s", "-C", str(source), "NDK_PROJECT_PATH=.",
                        "APP_BUILD_SCRIPT=Android.mk", f"APP_ABI={abi}", "APP_PLATFORM=android-29",
                        "APP_MODULES=hev-socks5-tunnel", "APP_SHORT_COMMANDS=true", "-j8"], check=True)
    return source / "libs"

