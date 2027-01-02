"""Offline regression for the public recipient gate. GPG is mocked; no keys or secrets used."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

SCRIPT = Path(__file__).with_name("validate-recipient-key.sh").resolve()
PIN = "A" * 40
ARMOR = "-----BEGIN PGP PUBLIC KEY BLOCK-----\nfixture\n-----END PGP PUBLIC KEY BLOCK-----"

class RecipientTests(unittest.TestCase):
    def test_fail_closed(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            gpg = root / "gpg"
            gpg.write_text("""#!/bin/bash
case " $* " in
  *" --list-packets "*) cat >/dev/null; echo "${PACKETS:-:public key packet:}"; exit "${PACKET_EXIT:-0}";;
  *" --import "*) cat >/dev/null; touch "$MARKER"; exit "${IMPORT_EXIT:-0}";;
  *" --list-keys "*) printf 'pub:::::::::\\nfpr:::::::::%s:\\n' "${ACTUAL:-$FINGERPRINT}"; if [[ ${MULTIPLE:-0} == 1 ]]; then printf 'pub:::::::::\\nfpr:::::::::%s:\\n' "$FINGERPRINT"; fi;;
  *" --encrypt "*) cat >/dev/null; exit "${ENC_EXIT:-0}";;
  *) exit 99;;
esac
""")
            gpg.chmod(0o700)
            marker = root / "imported"
            env = dict(os.environ, PATH=f"{root}:{os.environ['PATH']}", PUBLIC_KEY=ARMOR,
                       FINGERPRINT=PIN, MARKER=str(marker))
            cases = [
                ({}, True, True),
                ({"FINGERPRINT": "bad"}, False, False),
                ({"PUBLIC_KEY": ""}, False, False),
                ({"PUBLIC_KEY": ARMOR + "\n-----BEGIN PGP PRIVATE KEY BLOCK-----"}, False, False),
                ({"PUBLIC_KEY": ARMOR + "\n" + ARMOR}, False, False),
                ({"PACKETS": ":secret key packet:"}, False, False),
                ({"PACKETS": ":secret sub key packet:"}, False, False),
                ({"PACKET_EXIT": "1"}, False, False),
                ({"IMPORT_EXIT": "1"}, False, True),
                ({"ACTUAL": "B"*40}, False, True),
                ({"MULTIPLE": "1"}, False, True),
                ({"ENC_EXIT": "1"}, False, True),
            ]
            for extra, success, imported in cases:
                with self.subTest(extra=extra):
                    marker.unlink(missing_ok=True)
                    result = subprocess.run(["bash", str(SCRIPT), tmp], env=env | extra,
                                            capture_output=True)
                    self.assertEqual(result.returncode == 0, success, result.stderr)
                    self.assertEqual(marker.exists(), imported)

if __name__ == "__main__":
    unittest.main()
