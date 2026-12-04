"""Build or run the test-only GGUF host instrumentation without project Gradle."""
import argparse
import hashlib
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import zipfile

SOURCE = Path(__file__).resolve().parent
OUTPUT = SOURCE.parents[2] / "build" / "gguf-host-test"
TEST_APK = OUTPUT / "gguf-host-test.apk"
TARGET = "io.github.zhh_lgtm.nexo"
TEST = TARGET + ".test.ggufhost"
RUNNER = TEST + "/.HostIsolationTest"


def output(*command, timeout=90):
    return subprocess.check_output(command, text=True, encoding="utf-8", errors="replace",
                                   stderr=subprocess.STDOUT, timeout=timeout).strip()


def build(sdk, args):
    tools = sdk / "build-tools" / args.build_tools
    exe = ".exe" if os.name == "nt" else ""
    android = sdk / "platforms/android-34/android.jar"
    OUTPUT.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=OUTPUT) as temp:
        work = Path(temp)
        classes = work / "classes"
        classes.mkdir()
        subprocess.run(["javac", "--release", "8", "-encoding", "UTF-8", "-cp", android,
                        "-d", classes, SOURCE / "HostIsolationTest.java", SOURCE / "NativeHostProbe.java"], check=True)
        subprocess.run(["java", "-cp", tools / "lib/d8.jar", "com.android.tools.r8.D8",
                        "--lib", android, "--min-api", "34", "--output", work,
                        *sorted(classes.rglob("*.class"))], check=True)
        unsigned = work / "unsigned.apk"
        subprocess.run([tools / ("aapt2" + exe), "link", "-I", android, "--manifest",
                        SOURCE / "AndroidManifest.xml", "-o", unsigned], check=True)
        with zipfile.ZipFile(unsigned, "a") as archive:
            archive.write(work / "classes.dex", "classes.dex", zipfile.ZIP_DEFLATED)
            if args.gguf:
                # Public ggml-org/models tinyllamas/stories260K.gguf.
                if (args.gguf.stat().st_size != 1185376 or hashlib.sha256(args.gguf.read_bytes()).hexdigest()
                        != "270cba1bd5109f42d03350f60406024560464db173c0e387d91f0426d3bd256d"):
                    raise ValueError("Expected the published stories260K.gguf test fixture")
                archive.write(args.gguf, "assets/stories260K.gguf", zipfile.ZIP_STORED)
        aligned = work / "aligned.apk"
        subprocess.run([tools / ("zipalign" + exe), "-f", "4", unsigned, aligned], check=True)
        signer = ["java", "-jar", tools / "lib/apksigner.jar"]
        if args.keystore:
            options = ["--ks", args.keystore, "--ks-key-alias", args.alias]
            if "GGUF_TEST_STORE_PASSWORD" in os.environ:
                options += ["--ks-pass", "env:GGUF_TEST_STORE_PASSWORD"]
            if "GGUF_TEST_KEY_PASSWORD" in os.environ:
                options += ["--key-pass", "env:GGUF_TEST_KEY_PASSWORD"]
        else:
            options = ["--ks", Path.home() / ".android/debug.keystore", "--ks-key-alias",
                       "androiddebugkey", "--ks-pass", "pass:android", "--key-pass", "pass:android"]
        signed = work / "signed.apk"
        subprocess.run([*signer, "sign", *options, "--out", signed, aligned], check=True)
        subprocess.run([*signer, "verify", "--verbose", "--print-certs", signed], check=True)
        signed.replace(TEST_APK)
    print(TEST_APK)


def run(sdk, serial, mode):
    if not re.fullmatch(r"emulator-[0-9]+", serial):
        raise ValueError("Pass an explicit Android Emulator serial (emulator-PORT)")
    adb = [sdk / "platform-tools" / ("adb.exe" if os.name == "nt" else "adb"), "-s", serial]
    if (output(*adb, "shell", "getprop", "ro.kernel.qemu") != "1"
            or output(*adb, "shell", "getprop", "ro.build.version.sdk") != "34"
            or output(*adb, "shell", "getprop", "ro.hardware") not in {"ranchu", "goldfish"}):
        raise ValueError("Device is not an Android 14 Android Emulator")
    user = output(*adb, "shell", "am", "get-current-user")
    if not user.isdecimal():
        raise ValueError("Cannot determine emulator user")
    packages = set(output(*adb, "shell", "pm", "list", "packages", "--user", user).splitlines())
    if "package:" + TARGET not in packages:
        raise ValueError("Install the integrated target build on this emulator first")
    if not TEST_APK.is_file():
        raise ValueError("Run the build subcommand first")
    if mode == "jni":
        with zipfile.ZipFile(TEST_APK) as archive:
            if "assets/stories260K.gguf" not in archive.namelist():
                raise ValueError("Build with --gguf pointing to stories260K.gguf first")
    # Keep an existing test package installed. Remove only a fresh test installation.
    already_installed = "package:" + TEST in packages
    install = output(*adb, "install", "--user", user, "-r", "-t", TEST_APK)
    if "Success" not in install.splitlines():
        raise RuntimeError(install)
    try:
        result = output(*adb, "shell", "am", "instrument", "--user", user, "-w", "-r", "-e", "mode", mode, RUNNER,
                        timeout=150)
        (OUTPUT / (mode + "-receipt.txt")).write_text(result + "\n", encoding="utf-8")
        print(result)
        lines = result.splitlines()
        if ("INSTRUMENTATION_RESULT: gguf_isolation=PASS" not in lines
                or "INSTRUMENTATION_CODE: -1" not in lines):
            raise RuntimeError("GGUF host isolation did not pass")
    finally:
        if not already_installed:
            removed = output(*adb, "shell", "pm", "uninstall", "--user", user, TEST)
            if "Success" not in removed.splitlines():
                raise RuntimeError("Test package cleanup failed: " + removed)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sdk", default=os.getenv("ANDROID_HOME") or os.getenv("ANDROID_SDK_ROOT"))
    commands = parser.add_subparsers(dest="command", required=True)
    builder = commands.add_parser("build", help="Compile, package and sign locally; no ADB")
    builder.add_argument("--build-tools", default="34.0.0")
    builder.add_argument("--gguf", type=Path, help="Bundle public ggml-org/models tinyllamas/stories260K.gguf")
    builder.add_argument("--keystore", type=Path, help="Target's signer; defaults to Android debug key")
    builder.add_argument("--alias", help="Required with --keystore")
    runner = commands.add_parser("run", help="Install only the instrumentation and run it")
    runner.add_argument("--serial", required=True)
    runner.add_argument("--mode", choices=("isolation", "jni"), default="isolation")
    args = parser.parse_args()
    if not args.sdk:
        parser.error("Set ANDROID_HOME or pass --sdk")
    if args.command == "build":
        if bool(args.keystore) != bool(args.alias):
            parser.error("--keystore and --alias must be supplied together")
        build(Path(args.sdk), args)
    else:
        run(Path(args.sdk), args.serial, args.mode)


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as error:
        sys.exit(error.output or str(error))
    except (OSError, ValueError, RuntimeError, subprocess.TimeoutExpired) as error:
        sys.exit(str(error))
