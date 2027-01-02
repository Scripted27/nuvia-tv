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
# The verifier has already required exact codes and names for both files.
old_version=1
new_version=2
stop_and_check() {
  local processes
  adb shell am force-stop io.nuvia.tv
  processes="$(adb shell ps -A -o NAME | tr -d '\r')"
  grep -Eq '^[[:space:]]*NAME[[:space:]]*$' <<< "$processes"
  grep -Eq '^[[:space:]]*system_server[[:space:]]*$' <<< "$processes"
  if grep -Eq '^[[:space:]]*io\.nuvia\.tv(:[^[:space:]]+)?[[:space:]]*$' <<< "$processes"; then
    echo "Nuvia process still running" >&2
    return 1
  fi
}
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
python3 "$probe" onboard
python3 "$probe" seed
python3 "$probe" verify
stop_and_check
launch
python3 "$probe" verify
stop_and_check
adb install -r "$2"
assert_version "$new_version"
launch
python3 "$probe" verify
adb shell pidof io.nuvia.tv >/dev/null
echo "Upgrade and product-level persistence probe passed"
