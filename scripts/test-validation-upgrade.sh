#!/usr/bin/env bash
set -euo pipefail
[[ $# == 2 ]] || { echo "Usage: test-validation-upgrade.sh OLD.apk NEW.apk" >&2; exit 2; }
bash scripts/verify-validation-apks.sh "$1" "$2"
: "${NUVIA_UPGRADE_PROBE:?Path to reviewed product-level probe required}"
[[ -f "$NUVIA_UPGRADE_PROBE" && -r "$NUVIA_UPGRADE_PROBE" ]]
bash -n "$NUVIA_UPGRADE_PROBE"
: "${ANDROID_SERIAL:?Dedicated emulator serial required}"
[[ "$ANDROID_SERIAL" =~ ^emulator-[0-9]+$ ]]
export ANDROID_SERIAL
[[ "$(adb get-state | tr -d '\r')" == device ]]
[[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
# Listing must succeed independently of the absence assertion.
packages="$(adb shell pm list packages | tr -d '\r')"
if grep -Fxq 'package:io.nuvia.tv' <<< "$packages"; then
  echo "Use a fresh dedicated emulator; existing app will not be removed" >&2
  exit 1
fi
launch() {
  local result
  result="$(adb shell am start -W -n io.nuvia.tv/.MainActivity | tr -d '\r')"
  printf '%s\n' "$result"
  grep -Eq '^Status: ok[[:space:]]*$' <<< "$result"
  if grep -Eiq 'error:|exception|status: timeout' <<< "$result"; then return 1; fi
  adb shell pidof io.nuvia.tv >/dev/null
}
adb install "$1"
launch
bash "$NUVIA_UPGRADE_PROBE" seed
bash "$NUVIA_UPGRADE_PROBE" verify
adb shell am force-stop io.nuvia.tv
launch
bash "$NUVIA_UPGRADE_PROBE" verify
adb shell am force-stop io.nuvia.tv
adb install -r "$2"
launch
bash "$NUVIA_UPGRADE_PROBE" verify
adb shell pidof io.nuvia.tv >/dev/null
echo "Upgrade and product-level persistence probe passed"
