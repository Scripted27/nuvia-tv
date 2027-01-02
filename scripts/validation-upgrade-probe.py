#!/usr/bin/env python3
"""Exercise real launcher favorites through Android accessibility and D-pad only."""
import os
import pathlib
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PACKAGE = "io.nuvia.tv"
STATE = pathlib.Path(os.environ["NUVIA_PROBE_STATE"])
SERIAL = os.environ["ANDROID_SERIAL"]

def adb(*args):
    return subprocess.check_output(["adb", "-s", SERIAL, *args], text=True, timeout=40)

def key(code):
    adb("shell", "input", "keyevent", str(code))

def snapshot():
    adb("shell", "uiautomator", "dump", "/sdcard/nuvia-probe.xml")
    try:
        root = ET.fromstring(adb("shell", "cat", "/sdcard/nuvia-probe.xml"))
    finally:
        adb("shell", "rm", "-f", "/sdcard/nuvia-probe.xml")
    if not any(n.get("package") == PACKAGE for n in root.iter("node")):
        raise RuntimeError("Nuvia UI is not visible")
    return root

def labels(node):
    return {n.get("text", "").strip() for n in node.iter("node")} - {""}

def wait_for(predicate):
    for _ in range(15):
        root = snapshot()
        result = predicate(root)
        if result:
            return result
        time.sleep(1)
    raise RuntimeError("Expected product UI assertion not reached")

def focused_label(root):
    for n in root.iter("node"):
        if n.get("focused") == "true" and n.get("package") == PACKAGE:
            return labels(n)
    return set()

def preflight():
    if not SERIAL.startswith("emulator-"):
        raise RuntimeError("Dedicated emulator required")
    if adb("get-state").strip() != "device" or adb("shell", "getprop", "ro.kernel.qemu").strip() != "1":
        raise RuntimeError("Emulator not available")
    if not STATE.parent.is_dir():
        raise RuntimeError("Host evidence directory missing")

def seed():
    if STATE.exists():
        raise RuntimeError("Probe state already exists")
    wait_for(lambda r: "Aucun favori pour le moment." in labels(r) or
             "Applications" in focused_label(r))
    wait_for(lambda r: "Applications" in focused_label(r))
    key(23)
    wait_for(lambda r: "OK pour lancer · touche Menu : favori" in labels(r))
    # The first focused app tile must expose its real title through accessibility.
    def app_title(root):
        values = focused_label(root)
        if "Favori" in values:
            raise RuntimeError("Unexpected pre-existing favorite")
        values -= {"Applications", "OK pour lancer · touche Menu : favori", "TV", "Application TV", "Application Android", "Application", "Sans entrée TV"}
        return next(iter(values)) if len(values) == 1 else None
    title = wait_for(app_title)
    key(82)
    wait_for(lambda r: title in focused_label(r) and "Favori" in focused_label(r))
    key(4)
    wait_for(lambda r: title in labels(r) and "Votre premier favori" in labels(r))
    STATE.write_text(title, encoding="utf-8")
    print("Real app favorite created and confirmed in Home")

def verify():
    title = STATE.read_text(encoding="utf-8")
    if not title:
        raise RuntimeError("Missing seeded favorite")
    wait_for(lambda r: title in labels(r) and "Votre premier favori" in labels(r))
    print("Real favorite persisted and is visible in Home")

if __name__ == "__main__":
    if len(sys.argv) != 2 or sys.argv[1] not in ("preflight", "seed", "verify"):
        raise SystemExit("Usage: validation-upgrade-probe.py preflight|seed|verify")
    preflight()
    if sys.argv[1] == "seed":
        seed()
    elif sys.argv[1] == "verify":
        verify()
