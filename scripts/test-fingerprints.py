import importlib.util
import pathlib
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location("verify", pathlib.Path(__file__).with_name("verify-dependency-fingerprints.py"))
verify = importlib.util.module_from_spec(spec)
spec.loader.exec_module(verify)

class FingerprintTests(unittest.TestCase):
    def test_conflicting_repository_cannot_be_hidden(self):
        item = ("example", "sample", "1", "sample-1.jar", "a" * 64)
        with patch.object(verify, "fetch", side_effect=[b"b"*64, b"a"*64, b"a"*64]), patch.object(verify, "exists", return_value=False):
            self.assertEqual(verify.check(item)["status"], "divergent")

    def test_malformed_sidecar_recalculates(self):
        item = ("example", "sample", "1", "sample-1.jar", "a" * 64)
        with patch.object(verify, "fetch", return_value=b"not-a-sha"), patch.object(verify, "fetch_hash", return_value="a"*64), patch.object(verify, "exists", return_value=False):
            result = verify.check(item)
            self.assertEqual(result["status"], "confirmed")
            self.assertEqual(result["method"], "official-download-recalculated")

    def test_committed_metadata_and_policy_regressions(self):
        path = pathlib.Path(__file__).resolve().parents[1] / "gradle/verification-metadata.xml"
        root = verify.ET.parse(path).getroot()
        self.assertEqual(len(verify.read_pins(root)), 810)
        import copy
        for mutation in ("duplicate", "alternate", "exception", "path", "short", "component"):
            with self.subTest(mutation=mutation), self.assertRaises(ValueError):
                doc = copy.deepcopy(root)
                art = doc[1][0][0]
                if mutation == "duplicate":
                    doc[1][0].append(copy.deepcopy(art))
                elif mutation == "alternate":
                    verify.ET.SubElement(art[0], "also-trust", value="b"*64)
                elif mutation == "exception":
                    verify.ET.SubElement(doc[0], "trusted-artifacts")
                elif mutation == "path":
                    art.set("name", "../other.jar")
                elif mutation == "short":
                    art[0].set("value", "abc")
                else:
                    doc[1].append(copy.deepcopy(doc[1][0]))
                verify.read_pins(doc)

    def test_scoped_pgp_exception_and_publisher_key_cannot_expand(self):
        import copy
        root = verify.ET.parse(pathlib.Path(__file__).resolve().parents[1] / "gradle/verification-metadata.xml").getroot()
        for mutation in ("jdom-scope", "google-scope", "jdom-remove"):
            with self.subTest(mutation=mutation), self.assertRaises(ValueError):
                doc = copy.deepcopy(root)
                if mutation == "google-scope":
                    for node in doc[0][-1]:
                        if node.get("id") == "C3259D20DAEC4ACE6D57CC83340B090F727518D8":
                            node[0].set("version", "4.0")
                else:
                    jdom = next(c for c in doc[1] if c.get("name") == "jdom2")
                    if mutation == "jdom-scope": jdom[0][1][0].set("id", "0" * 16)
                    else: jdom[0].remove(jdom[0][1])
                verify.read_pins(doc)

    def test_repository_scope(self):
        for group in ("example", "org.jetbrains.kotlin.jvm", "org.jetbrains.kotlin.plugin.compose"):
            with patch.object(verify, "fetch", side_effect=OSError) as remote, patch.object(verify, "fetch_hash", side_effect=OSError):
                result = verify.check((group, "sample", "1", "sample-1.jar", "a"*64))
                self.assertEqual(result["status"], "unverifiable")
                self.assertTrue(remote.called)
                for call in remote.call_args_list:
                    self.assertEqual("plugins.gradle.org" in call.args[0], group != "example")

if __name__ == "__main__":
    unittest.main()
