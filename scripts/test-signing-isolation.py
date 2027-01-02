"""Offline gates for separation of unsigned build and protected signing."""
import os
from pathlib import Path
import subprocess
import unittest

ROOT = Path(__file__).resolve().parents[1]
WORKFLOW = (ROOT / ".github/workflows/durable-validation-signing.yml").read_text()
BUILD = (ROOT / "scripts/build-validation-apks.sh").read_text()

class SigningIsolationTests(unittest.TestCase):
    def test_only_manual_main_owner_gate(self):
        self.assertIn("workflow_dispatch:", WORKFLOW)
        self.assertNotIn("pull_request:", WORKFLOW)
        self.assertNotIn("push:", WORKFLOW)
        self.assertEqual(WORKFLOW.count("github.ref == 'refs/heads/main' && inputs.owner_approved == true"), 2)
        self.assertIn("default: false", WORKFLOW)

    def test_separate_runner_and_secrets(self):
        unsigned, sign = WORKFLOW.split("\n  sign:\n", 1)
        self.assertNotIn("secrets.", unsigned)
        self.assertNotIn("environment: nuvia-validation", unsigned)
        self.assertIn("needs: build-unsigned", sign)
        self.assertIn("environment: nuvia-validation", sign)
        self.assertIn("actions/download-artifact@", sign)
        self.assertIn("sha256sum --strict -c SHA256SUMS", sign)
        self.assertIn('"$tools/apksigner" sign', sign)
        self.assertNotIn("./gradlew", sign)
        self.assertNotIn("scripts/", sign)
        self.assertNotIn("actions/checkout@", sign)
        self.assertIn("nuvia-inline-upgrade-probe.py", sign)
        self.assertIn('gpg --homedir "$ring" --batch --import', sign)

    def test_ephemeral_upgrade_has_no_durable_credentials(self):
        workflow = (ROOT / ".github/workflows/dependency-verification.yml").read_text()
        self.assertNotIn("secrets.", workflow)
        self.assertNotIn("environment: nuvia-validation", workflow)
        self.assertIn("keytool -genkeypair", workflow)
        self.assertIn("scripts/test-validation-upgrade.sh", workflow)
        self.assertIn("validation-evidence/upgrade.txt", workflow)
        self.assertIn("tee ../validation-evidence/upgrade.txt", workflow)
        # Evidence stays in the job log; no APK, log archive or key is uploaded.
        self.assertNotIn("actions/upload-artifact@", workflow)
        self.assertIn("trap 'rm -rf \"$keydir\"' EXIT", workflow)
        self.assertIn("rm -rf nuvia-tv/validation-ephemeral", workflow)
        self.assertNotIn("path: nuvia-tv/validation-ephemeral", workflow)

    def test_unsigned_build_rejects_signing_environment(self):
        for name in ("NUVIA_KEYSTORE_BASE64", "NUVIA_KEYSTORE_PATH", "NUVIA_KEYSTORE_PASSWORD",
                     "NUVIA_KEY_ALIAS", "NUVIA_EXPECTED_CERT_SHA256"):
            env = {"PATH": os.environ["PATH"], name: "synthetic-fixture"}
            result = subprocess.run(["bash", str(ROOT / "scripts/build-validation-apks.sh")],
                                    env=env, capture_output=True, text=True)
            self.assertNotEqual(result.returncode, 0)
            self.assertIn("Signing environment prohibited", result.stderr)
        gradle = (ROOT / "app/build.gradle.kts").read_text()
        self.assertNotIn("NUVIA_KEYSTORE", gradle)
        self.assertNotIn("signingConfigs.create", gradle)

if __name__ == "__main__":
    unittest.main()
