#!/usr/bin/env python3
"""Mutation tests for tools/security_gate.py (offline, no network)."""
import io
import json
import subprocess
import sys
import tempfile
import unittest
import urllib.request
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
import security_gate as gate

FIXED = {coordinate: fixed
         for coordinate, (_, fixed) in gate.PROTECTED.items()}


def write_metadata(directory, versions):
    components = []
    for coordinate, version_list in versions.items():
        group, name = coordinate.split(":", 1)
        for version in version_list:
            components.append(
                f'<component group="{group}" name="{name}" '
                f'version="{version}"/>')
    path = Path(directory) / "verification-metadata.xml"
    path.write_text(
        "<verification-metadata><components>"
        + "".join(components)
        + "</components></verification-metadata>",
        encoding="utf-8")
    return path


def exact_versions():
    return {coordinate: [version] for coordinate, version in FIXED.items()}


class SecurityGateTest(unittest.TestCase):
    def check(self, versions):
        with tempfile.TemporaryDirectory() as directory:
            path = write_metadata(directory, versions)
            return gate.check_metadata(path, online=False)

    def test_pass_exact_eight(self):
        examined, verified, findings = self.check(exact_versions())
        self.assertEqual(examined, 8)
        self.assertEqual(len(verified), 8)
        self.assertEqual(findings, [])

    def test_missing_coordinate_fails(self):
        versions = exact_versions()
        del versions["org.jdom:jdom2"]
        _, verified, findings = self.check(versions)
        self.assertEqual(len(verified), 7)
        self.assertTrue(any("org.jdom:jdom2 missing" in f for f in findings))

    def test_downgrade_to_known_vulnerable_fails(self):
        versions = exact_versions()
        versions["org.apache.httpcomponents:httpclient"] = ["4.5.6"]
        _, _, findings = self.check(versions)
        self.assertTrue(any("known vulnerable" in f for f in findings))

    def test_bouncy_castle_trio_misaligned_fails(self):
        versions = exact_versions()
        versions["org.bouncycastle:bcutil-jdk18on"] = ["1.84"]
        _, verified, findings = self.check(versions)
        self.assertEqual(len(verified), 7)
        self.assertTrue(any("bcutil-jdk18on:1.84" in f for f in findings))

    def test_other_version_fails_even_if_newer(self):
        versions = exact_versions()
        versions["com.google.guava:guava"] = ["33.8.0-jre"]
        _, _, findings = self.check(versions)
        self.assertTrue(any("not the reviewed fixed" in f for f in findings))

    def test_fixed_plus_extra_version_fails(self):
        versions = exact_versions()
        versions["org.bitbucket.b_c:jose4j"] = ["0.9.6", "0.9.5"]
        _, verified, findings = self.check(versions)
        self.assertEqual(len(verified), 7)
        self.assertTrue(findings)

    def test_osv_response_without_vulns_key(self):
        class Response(io.BytesIO):
            def __enter__(self):
                return self

            def __exit__(self, *args):
                self.close()

        with mock.patch.object(
                urllib.request, "urlopen",
                return_value=Response(json.dumps({}).encode())):
            self.assertEqual(gate.osv_vulns("org.jdom:jdom2", "2.0.6.1"), [])

    def test_malformed_osv_responses_fail_closed(self):
        class Response(io.BytesIO):
            def __enter__(self):
                return self

            def __exit__(self, *args):
                self.close()

        for body in (None, [], {"error": "unavailable"}, {"vulns": None},
                     {"vulns": False}, {"vulns": {}}, {"vulns": [{}]},
                     {"vulns": [{"id": "OSV-test", "aliases": "bad"}]}):
            with self.subTest(body=body), mock.patch.object(
                    urllib.request, "urlopen",
                    return_value=Response(json.dumps(body).encode())):
                with self.assertRaises(SystemExit):
                    gate.osv_vulns("org.jdom:jdom2", "2.0.6.1")

    def test_valid_osv_advisory_is_returned(self):
        class Response(io.BytesIO):
            def __enter__(self):
                return self

            def __exit__(self, *args):
                self.close()

        advisory = {"id": "OSV-test", "aliases": ["CVE-test"]}
        with mock.patch.object(urllib.request, "urlopen", return_value=
                Response(json.dumps({"vulns": [advisory]}).encode())):
            self.assertEqual(gate.osv_vulns("org.jdom:jdom2", "2.0.6.1"), [advisory])

    def test_cli_pass_message_counts_eight(self):
        with tempfile.TemporaryDirectory() as directory:
            path = write_metadata(directory, exact_versions())
            result = subprocess.run(
                [sys.executable,
                 str(Path(__file__).resolve().parent / "security_gate.py"),
                 "--metadata", str(path), "--offline"],
                capture_output=True, text=True)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("PASS: 8 protected coordinates", result.stdout)


if __name__ == "__main__":
    unittest.main(verbosity=2)
