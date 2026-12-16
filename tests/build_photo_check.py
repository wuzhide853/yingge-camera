"""Build (not run) the isolated Android photo-workflow instrumentation APK.

Uses the same --platform, --tools and --jdk arguments as build_apk.py.
After installing the app and this APK on an unlocked test device, run:
adb shell am instrument -w studio.luma.photocheck/studio.luma.camera.PhotoWorkflowCheck
The check uses a cache-only shelf and does not export to the gallery.
"""
import argparse
import os
from pathlib import Path
import subprocess
import tempfile
import zipfile

root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
for arg in ("platform", "tools", "jdk"):
    parser.add_argument("--" + arg, type=Path, required=True)
args = parser.parse_args()
sdk = args.platform.resolve() / "android.jar"
tools = args.tools.resolve()
jdk = args.jdk.resolve() / "bin"
build = root / ".build"
build.mkdir(exist_ok=True)
suffix = ".exe" if os.name == "nt" else ""


def run(*parts):
    values = [str(p.relative_to(root)) if isinstance(p, Path) and p.is_relative_to(root) else str(p) for p in parts]
    values = [os.path.relpath(p, root) if isinstance(p, Path) and p.is_absolute() and p.drive == root.drive else value for p, value in zip(parts, values)]
    values[0] = str(parts[0])
    subprocess.run(values, cwd=root, check=True)


with tempfile.TemporaryDirectory(dir=build) as temporary:
    stage = Path(temporary)
    classes = stage / "classes"
    classes.mkdir()
    dependencies = []
    for aar in (root / "app/libs").glob("*.aar"):
        path = stage / (aar.stem + ".jar")
        with zipfile.ZipFile(aar) as library:
            path.write_bytes(library.read("classes.jar"))
        dependencies.append(str(path.relative_to(root)))
    run(jdk / ("javac" + suffix), "-encoding", "UTF-8", "-source", "8", "-target", "8",
        "-bootclasspath", str(sdk) + os.pathsep + str(tools / "core-lambda-stubs.jar"),
        "-cp", os.pathsep.join(dependencies), "-sourcepath", "app/src/main/java", "-d", classes,
        root / "tests/PhotoWorkflowCheck.java")
    run(jdk / ("java" + suffix), "-cp", tools / "lib/d8.jar", "com.android.tools.r8.D8",
        "--min-api", "28", "--lib", sdk, "--output", stage,
        classes / "studio/luma/camera/PhotoWorkflowCheck.class")
    manifest = stage / "AndroidManifest.xml"
    manifest.write_text('<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="studio.luma.photocheck">'
                        '<uses-sdk android:minSdkVersion="28" android:targetSdkVersion="35"/>'
                        '<application android:label="Luma photo check"/>'
                        '<instrumentation android:name="studio.luma.camera.PhotoWorkflowCheck" android:targetPackage="studio.luma.integration"/>'
                        '</manifest>', encoding="utf-8")
    apk = build / "photo-workflow-check.apk"
    run(tools / ("aapt2" + suffix), "link", "-I", sdk, "--manifest", manifest, "-o", apk)
    with zipfile.ZipFile(apk, "a") as archive:
        archive.write(stage / "classes.dex", "classes.dex")
    run(jdk / ("java" + suffix), "-jar", tools / "lib/apksigner.jar", "sign",
        "--ks", build / "local-test.jks", "--ks-pass", "pass:android", apk)
    print("Built only; device execution is still required:", apk)
