"""Build Kalan with Python 3.9+, a JDK (17+) and Android SDK 35 build-tools."""
import argparse
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parent
MAVEN = "https://repo.maven.apache.org/maven2/com/zaneschepke/hevtunnel/1.0.1/"
GUARDIAN = "https://raw.githubusercontent.com/guardianproject/gpmaven/master/info/guardianproject/tor-android/0.4.9.17/"
LIBRARIES = [
    ("tor.aar", GUARDIAN + "tor-android-0.4.9.17.aar", "6348724ccd8194baa364fd065f083e534c4ce2ede4af45414bbd755cfdb4512d", "libtor.so"),
    ("hev.aar", MAVEN + "hevtunnel-1.0.1.aar", "8d0843c73155c0c67ef53e05b1fe0bb3140483763340108f8a599a19eeb34613", "libhev-socks5-tunnel.so"),
]


def run(*args):
    subprocess.run([str(x) for x in args], check=True)


def library(cache, name, url, digest):
    target = cache / name
    if not target.is_file() or hashlib.sha256(target.read_bytes()).hexdigest() != digest:
        with urllib.request.urlopen(url, timeout=120) as response:
            data = response.read()
        if hashlib.sha256(data).hexdigest() != digest:
            raise RuntimeError(f"Unexpected SHA-256 for {name}")
        target.write_bytes(data)
    return target


def main():
    sdk = Path(os.getenv("ANDROID_HOME") or os.getenv("ANDROID_SDK_ROOT") or "sdk")
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--platform", type=Path, default=sdk / "platforms/android-35/android.jar")
    parser.add_argument("--tools", type=Path, default=sdk / "build-tools/35.0.0")
    parser.add_argument("--cache", type=Path, default=ROOT / "build/cache")
    args = parser.parse_args()
    suffix = ".exe" if os.name == "nt" else ""
    tools = args.tools.resolve()
    platform = args.platform.resolve()
    args.cache.mkdir(parents=True, exist_ok=True)
    output = ROOT / "build"
    output.mkdir(exist_ok=True)
    key = Path.home() / ".android/kalan-development.jks"
    key.parent.mkdir(exist_ok=True)
    if not key.exists():
        run("keytool", "-genkeypair", "-keystore", key, "-alias", "kalan", "-keyalg", "RSA", "-keysize", 3072,
            "-validity", 10000, "-dname", "CN=Kalan Local Build", "-storepass", "android", "-keypass", "android")
    with tempfile.TemporaryDirectory(dir=output) as tmp:
        work = Path(tmp)
        classes, dex, generated = [work / s for s in ("classes", "dex", "generated")]
        for folder in (classes, dex, generated):
            folder.mkdir()
        resources, linked, apk = work / "res.zip", work / "linked.apk", work / "package.apk"
        aapt = tools / ("aapt2" + suffix)
        run(aapt, "compile", "--dir", ROOT / "res", "-o", resources)
        run(aapt, "link", "-I", platform, "--manifest", ROOT / "AndroidManifest.xml", "--java", generated,
            "-A", ROOT / "assets", "-o", linked, resources)
        sources = sorted((ROOT / "src").rglob("*.java")) + sorted(generated.rglob("*.java"))
        boot = os.pathsep.join(map(str, (platform, tools / "core-lambda-stubs.jar")))
        run("javac", "-encoding", "UTF-8", "-source", "8", "-target", "8", "-bootclasspath", boot,
            "-d", classes, *sources)
        jar = work / "classes.jar"
        with zipfile.ZipFile(jar, "w") as archive:
            for item in classes.rglob("*.class"):
                archive.write(item, item.relative_to(classes))
        run("java", "-cp", tools / "lib/d8.jar", "com.android.tools.r8.D8", "--min-api", "29", "--lib", platform,
            "--output", dex, jar)
        with zipfile.ZipFile(apk, "w", compression=zipfile.ZIP_DEFLATED) as archive:
            with zipfile.ZipFile(linked) as bundle:
                for entry in bundle.infolist():
                    archive.writestr(entry.filename, bundle.read(entry), compress_type=entry.compress_type)
            archive.write(dex / "classes.dex", "classes.dex")
            for name, url, digest, so in LIBRARIES:
                with zipfile.ZipFile(library(args.cache, name, url, digest)) as aar:
                    for abi in ("arm64-v8a", "x86_64"):
                        archive.writestr(f"lib/{abi}/{so}", aar.read(f"jni/{abi}/{so}"))
        aligned, signed = work / "aligned.apk", work / "signed.apk"
        run(tools / ("zipalign" + suffix), "-f", "4", apk, aligned)
        signer = tools / "lib/apksigner.jar"
        run("java", "-jar", signer, "sign", "--ks", key, "--ks-key-alias", "kalan",
            "--ks-pass", "pass:android", "--v4-signing-enabled", "false", "--out", signed, aligned)
        run("java", "-jar", signer, "verify", "--verbose", signed)
        destination = output / "Kalan.apk"
        os.replace(signed, destination)
        print(destination, hashlib.sha256(destination.read_bytes()).hexdigest())


if __name__ == "__main__":
    main()
