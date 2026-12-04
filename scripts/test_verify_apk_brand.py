import hashlib
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

import verify_apk_brand as verifier


class VerifyApkBrandTest(unittest.TestCase):
    def setUp(self):
        work = tempfile.TemporaryDirectory()
        self.addCleanup(work.cleanup)
        directory = Path(work.name)
        self.apk = directory / "Nexo fixture.apk"
        self.apk.write_bytes(b"apk fixture")
        self.report = directory / "reports" / "brand.json"
        self.sha = hashlib.sha256(self.apk.read_bytes()).hexdigest()

    def verify(self, *, status="passed", sha=None, exit_code=0, write=True, change_apk=False):
        def scanner(args, check):
            self.assertFalse(check)
            self.assertIn("--strict", args)
            self.assertEqual(str(self.apk.resolve()), args[2])
            self.assertEqual("sdk aapt2", args[args.index("--aapt2") + 1])
            if write:
                raw = Path(args[args.index("--report") + 1])
                raw.write_text(json.dumps({"sha256": sha or self.sha, "audit": {"status": status},
                                           "candidates": [{"review": "unapproved"}] if status == "failed" else []}),
                               encoding="utf-8")
            if change_apk:
                self.apk.write_bytes(b"different bytes")
            return subprocess.CompletedProcess(args, exit_code)

        with patch.object(verifier.subprocess, "run", side_effect=scanner):
            passed = verifier.verify(self.apk, self.report, self.sha, "sdk aapt2")
        return passed, json.loads(self.report.read_text(encoding="utf-8"))

    def test_pass_requires_matching_scanner_and_verifier_hashes(self):
        passed, report = self.verify()
        self.assertTrue(passed)
        self.assertEqual(self.sha, report["sha256"])
        self.assertEqual(self.sha, report["expected_sha256"])
        self.assertEqual(0, report["scanner_exit_code"])

    def test_unknown_brand_preserves_failing_candidates_and_verified_hash(self):
        passed, report = self.verify(status="failed", exit_code=1)
        self.assertFalse(passed)
        self.assertEqual("failed", report["audit"]["status"])
        self.assertEqual(self.sha, report["sha256"])
        self.assertEqual(self.sha, report["expected_sha256"])
        self.assertEqual([{"review": "unapproved"}], report["candidates"])

    def test_wrong_hash_or_unexpected_exit_cannot_pass(self):
        for options in ({"sha": "0" * 64}, {"exit_code": 2}, {"status": "failed"}):
            with self.subTest(options=options):
                passed, report = self.verify(**options)
                self.assertFalse(passed)
                self.assertEqual("error", report["audit"]["status"])
                self.assertEqual(self.sha, report["expected_sha256"])

    def test_missing_report_replaces_even_a_previously_successful_report(self):
        self.assertTrue(self.verify()[0])
        passed, report = self.verify(exit_code=2, write=False)
        self.assertFalse(passed)
        self.assertEqual("error", report["audit"]["status"])
        self.assertIn("did not write", report["verification_error"])

    def test_rejects_a_package_changed_during_audit(self):
        passed, report = self.verify(change_apk=True)
        self.assertFalse(passed)
        self.assertIn("changed during", report["verification_error"])
        self.assertEqual(self.sha, report["expected_sha256"])
        self.assertNotEqual(self.sha, report["observed_sha256"])

    def test_wrong_initial_hash_still_saves_a_failure_report_without_scanning(self):
        expected = "0" * 64
        with patch.object(verifier.subprocess, "run") as scanner:
            self.assertFalse(verifier.verify(self.apk, self.report, expected, None))
            scanner.assert_not_called()
        report = json.loads(self.report.read_text(encoding="utf-8"))
        self.assertEqual(expected, report["expected_sha256"])
        self.assertEqual(self.sha, report["observed_sha256"])
        self.assertEqual("error", report["audit"]["status"])


if __name__ == "__main__":
    unittest.main()
