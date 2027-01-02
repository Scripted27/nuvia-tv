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
# A product-specific assertion must create and verify persisted user data.
: "${NUVIA_UPGRADE_PROBE:?Path to reviewed product-level probe required}"
test -f "$NUVIA_UPGRADE_PROBE"
bash "$NUVIA_UPGRADE_PROBE" seed
bash "$NUVIA_UPGRADE_PROBE" verify
adb shell am force-stop io.nuvia.tv
adb install -r "$2"
adb shell am start -W -n io.nuvia.tv/.MainActivity
bash "$NUVIA_UPGRADE_PROBE" verify
echo "Upgrade and product-level persistence probe passed"
