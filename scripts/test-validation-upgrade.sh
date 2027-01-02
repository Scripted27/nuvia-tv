#!/usr/bin/env bash
set -euo pipefail
[[ $# == 2 ]] || { echo "Usage: test-validation-upgrade.sh OLD.apk NEW.apk" >&2; exit 2; }
bash scripts/verify-validation-apks.sh "$1" "$2"
: "${ANDROID_SERIAL:?Dedicated emulator serial required}"
[[ "$ANDROID_SERIAL" =~ ^emulator-[0-9]+$ ]]
[[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
if adb shell pm path io.nuvia.tv | grep -q '^package:'; then
  echo "Use a fresh dedicated emulator; existing app will not be removed" >&2
  exit 1
fi
adb install "$1"
adb shell am start -W -n io.nuvia.tv/.MainActivity
echo "Initial installation complete. Create and verify a real persisted favorite before upgrade."
echo "This script intentionally does not claim data retention without a product-level assertion."
