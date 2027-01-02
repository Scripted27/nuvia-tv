import unittest
from verify_legacy_jdom_signatures import verify_status, FPR

class HistoricalSignatureTests(unittest.TestCase):
    def valid(self, timestamp=1638828392, fingerprint=FPR):
        return f"[GNUPG:] VALIDSIG {fingerprint} 2021-12-06 {timestamp} 0 4 0 1 10 00 {fingerprint}"

    def test_exact_historical_signature(self):
        verify_status("[GNUPG:] EXPKEYSIG 59A7C2A1BD98C013 Jason Hunter\n" + self.valid())

    def test_unreviewed_signer_expired_at_sign_or_revoked(self):
        for status in (self.valid(fingerprint="0" * 40), self.valid(timestamp=1701898448),
                       self.valid() + "\n[GNUPG:] REVKEYSIG 59A7C2A1BD98C013", "[GNUPG:] NO_PUBKEY 59A7C2A1BD98C013"):
            with self.subTest(status=status), self.assertRaises(ValueError):
                verify_status(status)

if __name__ == "__main__":
    unittest.main()
