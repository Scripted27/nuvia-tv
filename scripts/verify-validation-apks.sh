#!/usr/bin/env bash
set -euo pipefail
: "${NUVIA_EXPECTED_CERT_SHA256:?Expected independently verified certificate fingerprint required}"
: "${ANDROID_HOME:?}"
[[ $# == 2 ]] || { echo "Usage: verify-validation-apks.sh OLD.apk NEW.apk" >&2; exit 2; }
signer="$ANDROID_HOME/build-tools/36.0.0/apksigner"
test -x "$signer"
aapt="$(dirname "$signer")/aapt"
expected="$(printf '%s' "$NUVIA_EXPECTED_CERT_SHA256" | tr -d ':' | tr '[:upper:]' '[:lower:]')"
[[ "$expected" =~ ^[0-9a-f]{64}$ ]]
verify() {
  local apk="$1" code="$2" report cert badging package_line
  test -s "$apk" || return 1
  report="$("$signer" verify --verbose --print-certs "$apk")" || return 1
  grep -Fxq "Verified using v2 scheme (APK Signature Scheme v2): true" <<< "$report" || return 1
  cert="$(sed -n 's/^Signer #1 certificate SHA-256 digest: //p' <<< "$report")" || return 1
  [[ "$cert" == "$expected" ]] || return 1
  [[ "$(grep -c '^Signer #[0-9]* certificate SHA-256 digest:' <<< "$report")" == 1 ]] || return 1
  badging="$("$aapt" dump badging "$apk")" || return 1
  package_line="$(grep '^package:' <<< "$badging")" || return 1
  [[ "$package_line" != *$'\n'* ]] || return 1
  [[ "$package_line" == "package: name='io.nuvia.tv' versionCode='$code' versionName='0.1.0-alpha.validation.$code'"* ]] || return 1
}
verify "$1" 1 || { echo "Baseline APK identity verification failed" >&2; exit 1; }
verify "$2" 2 || { echo "Upgrade APK identity verification failed" >&2; exit 1; }
sha256sum "$1" "$2"
printf 'Certificate verified: %s\nVersion upgrade: 1 -> 2\n' "$expected"
