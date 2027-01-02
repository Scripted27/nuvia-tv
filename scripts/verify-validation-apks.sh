#!/usr/bin/env bash
set -euo pipefail
: "${NUVIA_EXPECTED_CERT_SHA256:?Expected independently verified certificate fingerprint required}"
: "${ANDROID_HOME:?}"
[[ $# == 2 ]] || { echo "Usage: verify-validation-apks.sh OLD.apk NEW.apk" >&2; exit 2; }
signer="$ANDROID_HOME/build-tools/36.0.0/apksigner"
test -x "$signer"
aapt="$(dirname "$signer")/aapt"
test -x "$aapt"
expected="$(printf '%s' "$NUVIA_EXPECTED_CERT_SHA256" | tr -d ':' | tr '[:upper:]' '[:lower:]')"
[[ "$expected" =~ ^[0-9a-f]{64}$ ]]
reject() { printf 'APK validation failed: %s\n' "$1" >&2; return 1; }
version() {
  local apk="$1" report cert count badging code
  report="$("$signer" verify --verbose --print-certs "$apk")" || { reject 'apksigner'; return 1; }
  grep -Fxq 'Verified using v2 scheme (APK Signature Scheme v2): true' <<< "$report" || { reject 'v2 signature'; return 1; }
  cert="$(sed -n 's/^Signer #1 certificate SHA-256 digest: //p' <<< "$report")" || return 1
  [[ "$cert" == "$expected" ]] || { reject 'certificate mismatch'; return 1; }
  count="$(grep -c '^Signer #[0-9]* certificate SHA-256 digest:' <<< "$report")" || return 1
  [[ "$count" == 1 ]] || { reject 'signer count'; return 1; }
  badging="$("$aapt" dump badging "$apk")" || { reject 'aapt'; return 1; }
  grep -q "^package: name='io.nuvia.tv' " <<< "$badging" || { reject 'package mismatch'; return 1; }
  code="$(sed -n "s/^package:.*versionCode='\\([0-9]*\\)'.*/\\1/p" <<< "$badging")" || return 1
  [[ "$code" =~ ^[1-9][0-9]{0,9}$ ]] || { reject 'invalid version code'; return 1; }
  (( code <= 2147483647 )) || { reject 'version code out of range'; return 1; }
  printf '%s\n' "$code"
}
old="$(version "$1")" || exit 1
new="$(version "$2")" || exit 1
(( new > old )) || { reject 'non-increasing version'; exit 1; }
sha256sum "$1" "$2"
printf 'Certificate verified: %s\nVersion upgrade: %s -> %s\n' "$expected" "$old" "$new"
