#!/usr/bin/env python3
"""Run the strict APK brand audit and bind its report to the verifier's APK hash."""

import argparse
import json
from pathlib import Path
import subprocess
import sys
import tempfile

from scan_apk_brand_candidates import DEFAULT_ALLOWLIST, SHA256, digest, same_file, write_report

SCANNER = Path(__file__).with_name("scan_apk_brand_candidates.py")


def verify(apk, report_path, expected_sha256, aapt2):
    if any(same_file(report_path, item) for item in (apk, DEFAULT_ALLOWLIST, SCANNER, Path(__file__))):
        raise ValueError("the report must not overwrite the APK, scanner, or allowlist")

    apk = apk.resolve()
    report_path = report_path.resolve()
    report_path.parent.mkdir(parents=True, exist_ok=True)
    report = {"apk": str(apk), "audit": {"status": "error"}}
    exit_code = None
    try:
        observed = digest(apk)
        if observed != expected_sha256:
            report["observed_sha256"] = observed
            raise ValueError("APK does not match the expected SHA-256 before brand audit")
        # Use a fresh raw report so a previous success can never hide a failed invocation.
        with tempfile.TemporaryDirectory(prefix="nexo-brand-", dir=report_path.parent) as temporary:
            raw = Path(temporary) / "audit.json"
            args = [sys.executable, str(SCANNER), str(apk), "--strict", "--report", str(raw)]
            if aapt2:
                args.extend(("--aapt2", aapt2))
            exit_code = subprocess.run(args, check=False).returncode
            if raw.is_file():
                result = json.loads(raw.read_text(encoding="utf-8"))
                if not isinstance(result, dict) or not isinstance(result.get("audit"), dict):
                    raise ValueError("brand scanner wrote an invalid report")
                report = result
            else:
                raise ValueError("brand scanner did not write a report")
        observed = digest(apk)
        if observed != expected_sha256:
            report["observed_sha256"] = observed
            raise ValueError("APK changed during brand verification")
        if report.get("sha256") != expected_sha256 and (exit_code == 0 or "sha256" in report):
            raise ValueError("brand report does not match the expected APK SHA-256")
        if (exit_code == 0) != (report["audit"].get("status") == "passed"):
            raise ValueError("brand scanner exit code and report status disagree")
    except (OSError, ValueError) as error:
        report["audit"]["status"] = "error"
        report["verification_error"] = str(error)
    report["expected_sha256"] = expected_sha256
    report["scanner_exit_code"] = exit_code
    with tempfile.TemporaryDirectory(prefix="nexo-brand-report-", dir=report_path.parent) as temporary:
        completed_report = Path(temporary) / "audit.json"
        write_report(completed_report, report)
        completed_report.replace(report_path)
    return report["audit"]["status"] == "passed"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--report", type=Path, required=True)
    parser.add_argument("--expected-sha256", required=True)
    parser.add_argument("--aapt2")
    args = parser.parse_args()
    expected = args.expected_sha256.lower()
    if not SHA256.fullmatch(expected):
        parser.error("expected SHA-256 must be 64 hexadecimal digits")
    try:
        passed = verify(args.apk, args.report, expected, args.aapt2)
    except (OSError, ValueError) as error:
        parser.exit(1, f"Cannot save APK brand verification: {error}\n")
    print(f"APK brand verification {'passed' if passed else 'failed'}. Report: {args.report}")
    return 0 if passed else 1


if __name__ == "__main__":
    raise SystemExit(main())
