"""Build and run the instrumentation probe on an ephemeral Android emulator."""
from pathlib import Path
import json
import os
import re
import subprocess
import sys
import tempfile
from zipfile import ZipFile


def main():
    if os.environ.get("GITHUB_ACTIONS") != "true":
        raise SystemExit("Ce contrôle s’exécute sur Android virtuel chez GitHub.")
    sdk = Path(os.environ["ANDROID_HOME"])
    tools = sdk / "build-tools/35.0.0"
    platform = sdk / "platforms/android-35/android.jar"
    source = Path(__file__).parent / "android-smoke/Smoke.java"
    key = Path.home() / ".android/kalan-development.jks"
    with tempfile.TemporaryDirectory() as folder:
        work = Path(folder)
        classes = work / "classes"
        classes.mkdir()
        def run(*args):
            subprocess.run(list(map(str,args)), cwd=work, check=True)

        run("javac", "-encoding", "UTF-8", "-source", "8", "-target", "8", "-bootclasspath",
            os.pathsep.join(map(str,(platform, tools / "core-lambda-stubs.jar"))), "-d", classes, source.resolve(), source.with_name("NetworkProbe.java").resolve())
        with ZipFile(work / "test.jar", "w") as jar:
            for f in classes.rglob("*.class"): jar.write(f, f.relative_to(classes))
        run("java", "-cp", tools / "lib/d8.jar", "com.android.tools.r8.D8", "--min-api", "31",
            "--lib", platform, "--output", work, "test.jar")
        (work / "AndroidManifest.xml").write_text(
            '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="fr.kalan.validation">'
            '<uses-sdk android:minSdkVersion="31" android:targetSdkVersion="35"/>'
            '<uses-permission android:name="android.permission.INTERNET"/>'
            '<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE"/>'
            '<application android:label="Vérification Kalan"><activity android:name=".NetworkProbe" '
            'android:exported="true"/></application>'
            '<instrumentation android:name=".Smoke" android:targetPackage="fr.kalan.mobile"/></manifest>',
            encoding="utf-8")
        run(tools / "aapt2", "link", "-I", platform, "--manifest", "AndroidManifest.xml", "-o", "test.apk")
        with ZipFile(work / "test.apk", "a") as apk: apk.write(work / "classes.dex", "classes.dex")
        run("java", "-jar", tools / "lib/apksigner.jar", "sign", "--ks", key, "--ks-key-alias", "kalan",
            "--ks-pass", "pass:android", "--out", "signed.apk", "test.apk")
        run("adb", "install", "--no-incremental", "-r", "signed.apk")
        mode = "tor" if "--tor" in sys.argv else "profile"
        completed = subprocess.run(["adb","shell","am","instrument","-w","-e","mode",mode,"fr.kalan.validation/.Smoke"],
                                        text=True,capture_output=True,timeout=300)
        probe = completed.stdout
        if completed.returncode:
            raise RuntimeError(f"Instrumentation Android {completed.returncode} : {probe} {completed.stderr}")
        print(probe,flush=True)
        if "outcome=PASS" not in probe: raise RuntimeError("Le contrôle Android a échoué.")
        if mode == "tor": return
        profile = json.loads(re.search(r"(?m)^INSTRUMENTATION_RESULT: profile=(.+)", probe).group(1))
        Path("profil-android.json").write_text(json.dumps(profile),encoding="utf-8")


if __name__ == "__main__":
    main()
