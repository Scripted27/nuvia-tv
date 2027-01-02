#!/usr/bin/env python3
"""Regression tests for the verifier using deterministic fake Android tools, not real APKs."""
import os
import pathlib
import subprocess
import tempfile
import unittest

SCRIPT = pathlib.Path(__file__).with_name("verify-validation-apks.sh").resolve()
CERT = "a" * 64

class VerificationTest(unittest.TestCase):
    def test_identity_fail_closed(self):
        with tempfile.TemporaryDirectory() as directory:
            root = pathlib.Path(directory)
            tools = root / "build-tools" / "36.0.0"
            tools.mkdir(parents=True)
            signer = tools / "apksigner"
            signer.write_text("""#!/bin/bash
echo "Verified using v2 scheme (APK Signature Scheme v2): ${V2:-true}"
echo "Signer #1 certificate SHA-256 digest: ${CERT:-$NUVIA_EXPECTED_CERT_SHA256}"
if [[ ${EXTRA:-0} == 1 ]]; then echo "Signer #2 certificate SHA-256 digest: $NUVIA_EXPECTED_CERT_SHA256"; fi
exit ${SIGNER_EXIT:-0}
""")
            aapt = tools / "aapt"
            aapt.write_text("""#!/bin/bash
code=1
if [[ $3 == *new.apk ]]; then code=${NEW_CODE:-2}; fi
echo "package: name='${PACKAGE:-io.nuvia.tv}' versionCode='$code' versionName='${NAME:-0.1.0-alpha.validation.$code}'"
exit ${AAPT_EXIT:-0}
""")
            for tool in (signer, aapt):
                tool.chmod(0o700)
            for name in ("old.apk", "new.apk"):
                (root / name).write_bytes(b"synthetic fixture")
            env = dict(os.environ, ANDROID_HOME=directory,
                       NUVIA_EXPECTED_CERT_SHA256=CERT)
            cases = [({}, True), ({"CERT": "b"*64}, False),
                     ({"V2": "false"}, False), ({"EXTRA": "1"}, False),
                     ({"PACKAGE": "io.fake"}, False), ({"NEW_CODE": "3"}, False),
                     ({"NAME": "same"}, False), ({"SIGNER_EXIT": "1"}, False),
                     ({"AAPT_EXIT": "1"}, False)]
            for extra, expected in cases:
                with self.subTest(extra=extra):
                    result = subprocess.run(["bash", str(SCRIPT), str(root/"old.apk"),
                                             str(root/"new.apk")],
                                            env=env | extra, capture_output=True)
                    self.assertEqual(result.returncode == 0, expected, result.stderr)

if __name__ == "__main__":
    unittest.main()
