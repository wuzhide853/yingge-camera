"""Build a local test APK with Android SDK 35 and a JDK, without Gradle."""
import argparse
import os
from pathlib import Path
import subprocess
import tempfile
import zipfile

root = Path(__file__).resolve().parent
parser = argparse.ArgumentParser()
parser.add_argument("--platform", type=Path, required=True, help="SDK platforms/android-35")
parser.add_argument("--tools", type=Path, required=True, help="SDK build-tools/35.0.0")
parser.add_argument("--jdk", type=Path, required=True)
args = parser.parse_args()
platform = args.platform.resolve() / "android.jar"
tools = args.tools.resolve()
jdk = args.jdk.resolve() / "bin"
src = root / "app/src/main"
work = root / ".build"
work.mkdir(exist_ok=True)
suffix = ".exe" if os.name == "nt" else ""
java = jdk / ("java" + suffix)


def run(*command):
    # Some Windows SDK binaries cannot decode absolute non-ASCII project paths.
    argv = [str(part.relative_to(root)) if isinstance(part, Path) and part.is_relative_to(root)
            else str(part) for part in command]
    argv = [os.path.relpath(part,root) if isinstance(part,Path) and part.is_absolute() and part.drive==root.drive else arg for part,arg in zip(command,argv)]
    argv[0] = str(command[0])
    subprocess.run(argv, check=True, cwd=root)


with tempfile.TemporaryDirectory(dir=work) as directory:
    stage = Path(directory)
    classes = stage / "classes"
    classes.mkdir()
    manifest = stage / "AndroidManifest.xml"
    manifest.write_text((src / manifest.name).read_text(encoding="utf-8").replace(
        "<manifest ", '<manifest package="studio.luma.integration" ', 1), encoding="utf-8")
    compiled = stage / "res.zip"
    unsigned = stage / "unsigned.apk"
    run(tools / ("aapt2" + suffix), "compile", "--dir", src / "res", "-o", compiled)
    run(tools / ("aapt2" + suffix), "link", "-o", unsigned, "-I", platform, "--manifest",
        manifest, "--min-sdk-version", "28", "--target-sdk-version", "35",
        "--version-code", "19", "--version-name", "1.7.1-lab", "-A", src / "assets", compiled)
    dependencies = []
    with zipfile.ZipFile(unsigned, "a", zipfile.ZIP_DEFLATED) as apk:
        for native in sorted((src / "jniLibs").rglob("*.so")):
            apk.write(native, "lib/" + native.relative_to(src / "jniLibs").as_posix())
    for aar in sorted((root / "app/libs").glob("*.aar")):
        with zipfile.ZipFile(aar) as library:
            dependency = stage / (aar.stem + ".jar")
            dependency.write_bytes(library.read("classes.jar"))
            dependencies.append(dependency)
            with zipfile.ZipFile(unsigned, "a", zipfile.ZIP_DEFLATED) as apk:
                for name in library.namelist():
                    if name.startswith("jni/") and name.endswith(".so"):
                        apk.writestr("lib/" + name[4:], library.read(name))
    run(jdk / ("javac" + suffix), "-encoding", "UTF-8", "-source", "8", "-target", "8",
        "-bootclasspath", str(platform) + os.pathsep + str(tools / "core-lambda-stubs.jar"),
        "-classpath", os.pathsep.join(map(str,dependencies)), "-d", classes, *sorted((src / "java").rglob("*.java")))
    jar = stage / "classes.jar"
    with zipfile.ZipFile(jar, "w") as output:
        for path in classes.rglob("*.class"):
            output.write(path, path.relative_to(classes))
    run(java, "-cp", tools / "lib/d8.jar", "com.android.tools.r8.D8", "--release",
        "--min-api", "28", "--lib", platform, "--output", stage, jar, *dependencies)
    with zipfile.ZipFile(unsigned, "a", compression=zipfile.ZIP_DEFLATED) as apk:
        apk.write(stage / "classes.dex", "classes.dex")
    aligned = stage / "aligned.apk"
    run(tools / ("zipalign" + suffix), "-f", "4", unsigned, aligned)
    key = work / "local-test.jks"
    if not key.exists():
        run(jdk / ("keytool" + suffix), "-genkeypair", "-keystore", key, "-storepass",
            "android", "-keypass", "android", "-alias", "androiddebugkey", "-keyalg", "RSA",
            "-keysize", "2048", "-validity", "3650", "-dname", "CN=Luma Local Test")
    dest = root / "LumaIntegration.apk"
    signer = tools / "lib/apksigner.jar"
    run(java, "-jar", signer, "sign", "--ks", key, "--ks-pass", "pass:android",
        "--v4-signing-enabled", "false", "--out", dest, aligned)
    run(java, "-jar", signer, "verify", "--verbose", dest)
    run(tools / ("zipalign" + suffix), "-c", "4", dest)
    print(dest)
