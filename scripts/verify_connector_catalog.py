#!/usr/bin/env python3
"""Run the Nexo connector catalog JVM tests from local source and cached dependencies."""

import argparse
from collections import Counter
import csv
import io
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import tomllib
import zipfile

ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / "app/src/main/kotlin/io/github/mangi/nexo"
TEST = ROOT / "app/src/test/kotlin/io/github/mangi/nexo/ui/screens/mcp"
EVIDENCE = ROOT / "docs/nexus/eta-connector-offline-evidence.tsv"
TEST_PACKAGE = "io.github.mangi.nexo.ui.screens.mcp."
TESTS = ("ConnectorOfflineEvidenceTest", "ConnectorCatalogTest", "McpWorkshopPresetsTest")
SOURCES = (
    "ui/screens/mcp/ConnectorCatalog.kt",
    "ui/screens/mcp/McpWorkshopPresets.kt",
    "ui/screens/mcp/StdioPresets.kt",
    "agent/connector/MailConnection.kt",
    "agent/connector/CloudDriveProtocol.kt",
    "agent/connector/CloudDrive115.kt",
    "agent/connector/CloudDrive123.kt",
    "agent/mcp/McpConnectorAuthorization.kt",
    "agent/mcp/McpHttpAuthorization.kt",
    "agent/mcp/McpStdioEnvironment.kt",
    "agent/terminal/LinuxPlaywrightProfile.kt",
    "data/model/McpServer.kt",
)


def run_checks(work: Path, main_classes: Path) -> bytes:
    versions = tomllib.loads((ROOT / "gradle/libs.versions.toml").read_text(encoding="utf-8"))["versions"]
    cache = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle")) / "caches/modules-2/files-2.1"

    def artifact(group: str, name: str, version: str, filename: str | None = None) -> Path:
        matches = sorted((cache / group / name / version).glob(f"*/{filename or f'{name}-{version}.jar'}"))
        if not matches:
            raise FileNotFoundError(f"missing local dependency: {group}:{name}:{version}")
        return matches[0].resolve()

    sdk_value = os.environ.get("ANDROID_SDK_ROOT") or os.environ.get("ANDROID_HOME")
    if not sdk_value:
        raise FileNotFoundError("set ANDROID_SDK_ROOT or ANDROID_HOME to the local Android SDK")
    sdk = Path(sdk_value)
    android_jars = sorted(sdk.glob("platforms/android-*/android.jar"))
    if not android_jars:
        raise FileNotFoundError(f"missing Android platform stubs under {sdk}")
    if not (main_classes / "META-INF/app.kotlin_module").is_file():
        raise FileNotFoundError(f"missing pre-existing app JVM classes: {main_classes}")
    java_home = os.environ.get("JAVA_HOME")
    java = (str(Path(java_home) / "bin" / ("java.exe" if os.name == "nt" else "java"))
            if java_home else shutil.which("java"))
    if not java or not Path(java).is_file():
        raise FileNotFoundError("missing local Java executable; set JAVA_HOME or add Java to PATH")

    kotlin_version = versions["kotlin"]

    def kotlin(name: str, version: str = kotlin_version) -> Path:
        return artifact("org.jetbrains.kotlin", f"kotlin-{name}", version)

    def kotlinx(name: str, version: str) -> Path:
        return artifact("org.jetbrains.kotlinx", f"kotlinx-{name}-jvm", version)

    stdlib = kotlin("stdlib")
    annotations = artifact("org.jetbrains", "annotations", "13.0")
    compiler = [kotlin(name) for name in ("compiler-embeddable", "build-tools-api", "script-runtime", "daemon-embeddable")]
    compiler += [stdlib, kotlin("reflect", "1.6.10"), kotlinx("coroutines-core", "1.8.0"), annotations]
    serialization = kotlin("serialization-compiler-plugin-embeddable")
    okhttp = work / "okhttp-classes.jar"
    with zipfile.ZipFile(artifact("com.squareup.okhttp3", "okhttp-android", versions["okhttp"], "okhttp.aar")) as aar:
        okhttp.write_bytes(aar.read("classes.jar"))

    app_classpath = [
        main_classes, stdlib, okhttp, annotations,
        artifact("com.squareup.okio", "okio-jvm", "3.18.1"),
        kotlinx("serialization-core", versions["kotlinx-serialization"]),
        kotlinx("serialization-json", versions["kotlinx-serialization"]),
        kotlinx("coroutines-core", versions["kotlinx-coroutines"]),
        artifact("com.sun.mail", "android-mail", "1.6.8"),
        artifact("com.sun.mail", "android-activation", "1.6.8"),
        artifact("org.json", "json", versions["json"]),
        artifact("junit", "junit", versions["junit"]),
        artifact("org.hamcrest", "hamcrest-core", "1.3"),
    ]

    def cp(paths: list[Path]) -> str:
        return os.pathsep.join(map(str, paths))

    env = {k: v for k, v in os.environ.items() if k not in {"JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS"}}
    def execute(command: list[str], stage: str, timeout: int) -> None:
        try:
            result = subprocess.run(command, cwd=ROOT, env=env, timeout=timeout)
        except subprocess.TimeoutExpired as exc:
            raise ValueError(f"{stage} exceeded {timeout}s") from exc
        if result.returncode:
            raise ValueError(f"{stage} exited with status {result.returncode}")

    classes = work / "catalog.jar"
    report = work / "evidence.tsv"
    execute([
        java, "-Dfile.encoding=UTF-8", "-cp", cp(compiler), "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
        "-no-stdlib", "-no-reflect", "-jvm-target", "25", f"-Xfriend-paths={main_classes}",
        f"-Xplugin={serialization}", "-classpath", cp([*app_classpath, android_jars[-1]]), "-d", str(classes),
        *(str(MAIN / relative) for relative in SOURCES), *(str(TEST / f"{name}.kt") for name in TESTS),
    ], "Kotlin compiler", 120)
    execute([
        java, "-Dfile.encoding=UTF-8", f"-Dnexo.connector.evidence.output={report}",
        "-cp", cp([classes, *app_classpath]), "org.junit.runner.JUnitCore", *(TEST_PACKAGE + name for name in TESTS),
    ], "JUnit", 30)
    return report.read_bytes()


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--main-classes", type=Path, default=ROOT / (
        "app/build/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes"),
        help="existing app JVM classes for transitive types (never built by this tool)")
    parser.add_argument("--write-evidence", action="store_true", help="refresh the checked-in TSV after the tests pass")
    args = parser.parse_args()
    try:
        with tempfile.TemporaryDirectory(prefix="nexo-connector-catalog-") as work:
            report = run_checks(Path(work), args.main_classes.resolve())
        rows = list(csv.DictReader(io.StringIO(report.decode("utf-8")), delimiter="\t", quoting=csv.QUOTE_NONE))
        if len(rows) != 185 or len({row["id"] for row in rows}) != 185:
            raise ValueError("evidence must cover 185 distinct IDs")
        if args.write_evidence:
            EVIDENCE.write_bytes(report)
        elif report.replace(b"\r\n", b"\n") != EVIDENCE.read_bytes().replace(b"\r\n", b"\n"):
            raise ValueError("per-ID evidence drifted; inspect the change before rerunning with --write-evidence")
        counts = Counter(row["install_kind"] for row in rows)
        print(f"Offline evidence: {len(rows)} distinct IDs; " + ", ".join(f"{k}={v}" for k, v in sorted(counts.items())))
        candidates = [row["id"] for row in rows if row["live_disposition"] == "candidate_discovery_only_not_run"]
        print(f"Discovery-only candidate(s), not run: {', '.join(candidates)}. Connector requests: 0.")
    except (OSError, ValueError, zipfile.BadZipFile) as exc:
        sys.exit(f"Connector catalog check failed: {exc}")


if __name__ == "__main__":
    main()
