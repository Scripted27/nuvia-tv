#!/usr/bin/env bash
set -euo pipefail
[[ $# == 2 ]] || { echo "Usage: test-validation-upgrade.sh OLD.apk NEW.apk" >&2; exit 2; }
bash scripts/verify-validation-apks.sh "$1" "$2"
probe="$(dirname "$0")/validation-upgrade-probe.py"
test -r "$probe"
command -v python3 >/dev/null
command -v adb >/dev/null
umask 077
state_dir="$(mktemp -d)"
trap 'rm -rf "$state_dir"' EXIT
export NUVIA_PROBE_STATE="$state_dir/favorite"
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
aapt="$ANDROID_HOME/build-tools/36.0.0/aapt"
apk_version() {
  local badging
  badging="$("$aapt" dump badging "$1")"
  printf '%s\n' "$badging" | sed -n "s/^package:.*versionCode='\([0-9]*\)'.*/\1/p"
}
old_version="$(apk_version "$1")"
new_version="$(apk_version "$2")"
[[ "$old_version" =~ ^[0-9]+$ && "$new_version" =~ ^[0-9]+$ ]]
assert_version() {
  local report actual
  report="$(adb shell dumpsys package io.nuvia.tv | tr -d '\r')"
  actual="$(printf '%s\n' "$report" | sed -n 's/^[[:space:]]*versionCode=\([0-9][0-9]*\).*/\1/p')"
  [[ "$actual" == "$1" ]] || { echo "Installed version mismatch" >&2; return 1; }
}
launch() {
  local result
  result="$(adb shell am start -W -n io.nuvia.tv/.MainActivity | tr -d '\r')"
  printf '%s\n' "$result"
  grep -Eq '^Status: ok[[:space:]]*$' <<< "$result"
  if grep -Eiq 'error:|exception|status: timeout' <<< "$result"; then return 1; fi
  adb shell pidof io.nuvia.tv >/dev/null
}
python3 "$probe" preflight
adb install "$1"
assert_version "$old_version"
launch
python3 "$probe" seed
python3 "$probe" verify
adb shell am force-stop io.nuvia.tv
if adb shell pidof io.nuvia.tv; then echo "Process did not stop" >&2; exit 1; fi
launch
python3 "$probe" verify
adb shell am force-stop io.nuvia.tv
adb install -r "$2"
assert_version "$new_version"
launch
python3 "$probe" verify
adb shell pidof io.nuvia.tv >/dev/null
echo "Upgrade and product-level persistence probe passed"
