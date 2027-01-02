#!/usr/bin/env python3
"""Exercise real launcher favorites through Android accessibility and D-pad only."""
import os
import pathlib
import re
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
    return {n.get(attr, "").strip() for n in node.iter("node")
            if n.get("package") == PACKAGE for attr in ("text", "content-desc")} - {""}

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

def preflight(fresh=False):
    if not re.fullmatch(r"emulator-[0-9]+", SERIAL):
        raise RuntimeError("Dedicated emulator required")
    # Only a transient transport exception at fresh preflight is retried.
    # A non-emulator assertion still fails immediately.
    for attempt in range(12 if fresh else 1):
        try:
            state = adb("get-state").strip()
            qemu = adb("shell", "getprop", "ro.kernel.qemu").strip()
        except (subprocess.CalledProcessError, subprocess.TimeoutExpired):
            if not fresh or attempt == 11:
                raise
            time.sleep(2)
            continue
        if state != "device" or qemu != "1":
            raise RuntimeError("Emulator not available")
        break
    if fresh:
        packages = adb("shell", "pm", "list", "packages", "-u").splitlines()
        if "package:android" not in packages or any(
                not re.fullmatch(r"package:[A-Za-z0-9_.]+", line) for line in packages):
            raise RuntimeError("PackageManager listing incomplete or malformed")
        if "package:" + PACKAGE in packages:
            raise RuntimeError("Use a fresh emulator. Existing package or retained data detected")
    if not STATE.parent.is_dir():
        raise RuntimeError("Host evidence directory missing")

def app_title(root):
    # EngineCard merges title, app kind and optional badge into content-desc.
    values = focused_label(root)
    if "Favori" in values or any(v.endswith(", Favori") for v in values):
        raise RuntimeError("Unexpected pre-existing favorite")
    for value in values:
        for suffix in (", Application TV, TV", ", Application TV", ", Sans entrée TV"):
            if value.endswith(suffix):
                return value[:-len(suffix)]
    values -= {"Applications", "OK pour lancer · touche Menu : favori", "TV",
               "Application TV", "Sans entrée TV"}
    return next(iter(values)) if len(values) == 1 else None


def selected_card(root, title):
    values = focused_label(root)
    return (title in values and "Favori" in values) or any(
        f"{title}, {kind}, Favori" in values for kind in ("Application TV", "Sans entrée TV"))


def onboard():
    wait_for(lambda r: "Bienvenue sur Nuvia" in labels(r) and "Continuer" in labels(r))
    wait_for(lambda r: "Continuer" in focused_label(r))
    key(23)
    wait_for(lambda r: "Vos favoris" in labels(r))
    # Process death during setup must restore the step from the real DataStore.
    adb("shell", "am", "force-stop", PACKAGE)
    adb("shell", "am", "start", "-W", "-n", PACKAGE + "/.MainActivity")
    wait_for(lambda r: "Vos favoris" in labels(r))
    wait_for(lambda r: "Continuer" in focused_label(r))
    key(23)
    wait_for(lambda r: "Apparence" in labels(r) and "Continuer" in labels(r))
    wait_for(lambda r: "Continuer" in focused_label(r))
    key(23)
    # Emulator normally has no usable source. If present, explicitly advance Live.
    root = wait_for(lambda r: r if "Terminer" in labels(r) or "Live TV" in labels(r) else None)
    if "Terminer" not in labels(root):
        wait_for(lambda r: "Continuer" in focused_label(r))
        key(23)
    wait_for(lambda r: "Terminer" in focused_label(r))
    key(23)
    wait_for(lambda r: "Favoris" in labels(r) and "Terminer" not in labels(r))
    print("Initial setup reached Home and resumed after process death")

def seed():
    if STATE.exists():
        raise RuntimeError("Probe state already exists")
    wait_for(lambda r: "Aucun favori pour le moment." in labels(r) or
             "Applications" in focused_label(r))
    wait_for(lambda r: "Applications" in focused_label(r))
    key(23)
    wait_for(lambda r: "OK pour lancer · touche Menu : favori" in labels(r))
    title = wait_for(app_title)
    key(82)
    wait_for(lambda r: selected_card(r, title))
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
    if len(sys.argv) != 2 or sys.argv[1] not in ("preflight", "onboard", "seed", "verify"):
        raise SystemExit("Usage: validation-upgrade-probe.py preflight|onboard|seed|verify")
    preflight(fresh=sys.argv[1] == "preflight")
    if sys.argv[1] == "onboard":
        onboard()
    elif sys.argv[1] == "seed":
        seed()
    elif sys.argv[1] == "verify":
        verify()
