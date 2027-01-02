"""Offline checks for ADB safety and real Compose accessibility labels."""
import importlib.util
import os
import subprocess
from pathlib import Path
import unittest
from unittest.mock import patch
import xml.etree.ElementTree as ET

spec = importlib.util.spec_from_file_location("probe", Path(__file__).with_name("validation-upgrade-probe.py"))
probe = importlib.util.module_from_spec(spec)
with patch.dict(os.environ, ANDROID_SERIAL="emulator-5556", NUVIA_PROBE_STATE="./fixture"):
    spec.loader.exec_module(probe)


class ProbeTests(unittest.TestCase):
    def test_only_confirmed_empty_emulator(self):
        for serial, qemu, packages in [
            ("phone", "1", "package:android"),
            ("emulator-5556", "0", "package:android"),
            ("emulator-5556", "1", ""),
            ("emulator-5556", "1", "package:android\nError: package manager failed"),
            ("emulator-5556", "1", "package:android\npackage:io.nuvia.tv"),
            ("emulator-5556", "1", "package:other"),
        ]:
            with self.subTest(serial=serial, packages=packages), patch.object(probe, "SERIAL", serial), \
                 patch.object(probe, "adb", side_effect=["device", qemu, packages]), self.assertRaises(RuntimeError):
                probe.preflight(fresh=True)
        with patch.object(probe, "adb", side_effect=["device", "1", "package:android\npackage:io.nuvia.tv.test"]):
            probe.preflight(fresh=True)
        with patch.object(probe, "adb", side_effect=["device", "1", OSError("offline")]), self.assertRaises(OSError):
            probe.preflight(fresh=True)

    def test_fresh_preflight_retries_transient_adb_transport_only(self):
        with patch.object(probe, "adb", side_effect=[
            subprocess.CalledProcessError(1, ["adb"]), "device", "1", "package:android"
        ]) as adb, patch.object(probe.time, "sleep"):
            probe.preflight(fresh=True)
            self.assertEqual(adb.call_count, 4)

    def test_focused_card_preserves_commas_and_package_scope(self):
        root = ET.fromstring('<hierarchy><node package="other" text="Favori" />'
                            '<node package="io.nuvia.tv" focused="true" '
                            'content-desc="Radio, France, Application TV, TV"/></hierarchy>')
        self.assertEqual(probe.app_title(root), "Radio, France")
        self.assertNotIn("Favori", probe.labels(root))
        root[1].set("content-desc", "Radio, France, Application TV, Favori")
        self.assertTrue(probe.selected_card(root, "Radio, France"))
        self.assertFalse(probe.selected_card(root, "France"))
        with self.assertRaises(RuntimeError):
            probe.app_title(root)


if __name__ == "__main__":
    unittest.main()
