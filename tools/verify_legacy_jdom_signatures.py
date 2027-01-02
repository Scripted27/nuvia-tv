#!/usr/bin/env python3
"""Verify historical JDOM signatures without promoting a keyserver key to global trust.
The two exact Maven artifacts retain their independent SHA-256 pins; a key
expired after signing is not treated as currently publisher-authenticated.
"""
import hashlib
import pathlib
import subprocess
import tempfile
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parent
FPR = "78DF98EF7F95578FD545B9A159A7C2A1BD98C013"
CREATED, EXPIRES = 1638826448, 1701898448
BASE = "https://repo.maven.apache.org/maven2/org/jdom/jdom2/2.0.6.1/"
PINS = {
    "jdom2-2.0.6.1.jar": "0b20f45e3a0fd8f0d12cdc5316b06776e902b1365db00118876f9175c60f302c",
    "jdom2-2.0.6.1.pom": "55795e1018b8ae647b937967cf810a99b08582c2374e7873c128734c8c914bf3",
}


def verify_status(status):
    lines = [line.split() for line in status.splitlines() if line.startswith("[GNUPG:] ")]
    if any(line[1] in {"BADSIG", "ERRSIG", "NO_PUBKEY", "REVKEYSIG", "KEYREVOKED"} for line in lines):
        raise ValueError("Invalid, revoked or unavailable signer")
    valid = [line for line in lines if line[1] == "VALIDSIG"]
    if len(valid) != 1 or valid[0][2] != FPR or not CREATED <= int(valid[0][4]) < EXPIRES:
        raise ValueError("Expected historical signature from exact reviewed fingerprint")


def fetch(name):
    with urllib.request.urlopen(BASE + name, timeout=45) as response:
        return response.read(2_000_000)


def main():
    with tempfile.TemporaryDirectory() as directory:
        root = pathlib.Path(directory)
        keyring = root / "jdom.gpg"
        command = ["gpg", "--homedir", directory, "--batch", "--no-autostart", "--no-auto-key-retrieve"]
        subprocess.run(command + ["--dearmor", "--output", str(keyring), str(ROOT / "keys/jdom-2.0.6.1-public.asc")], check=True)
        for name, digest in PINS.items():
            data = fetch(name)
            if hashlib.sha256(data).hexdigest() != digest:
                raise ValueError(f"SHA-256 mismatch: {name}")
            artifact = root / name
            signature = root / (name + ".asc")
            artifact.write_bytes(data)
            signature.write_bytes(fetch(name + ".asc"))
            result = subprocess.run(command + ["--no-default-keyring", "--keyring", str(keyring), "--status-fd", "1", "--verify", str(signature), str(artifact)], capture_output=True, text=True)
            verify_status(result.stdout)
            print(f"Historical signature and SHA-256 verified: {name}; signer expired after signing; publisher provenance remains unconfirmed")


if __name__ == "__main__":
    main()
