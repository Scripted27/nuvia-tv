#!/usr/bin/env bash
set -euo pipefail
: "${NUVIA_EXPECTED_CERT_SHA256:?Expected independently verified certificate fingerprint required}"
: "${ANDROID_HOME:?}"
[[ $# == 2 ]] || { echo "Usage: verify-validation-apks.sh OLD.apk NEW.apk" >&2; exit 2; }
signer="$(find "$ANDROID_HOME/build-tools" -type f -name apksigner | sort -V | tail -n 1)"
test -x "$signer"
aapt="$(dirname "$signer")/aapt"
expected="$(printf '%s' "$NUVIA_EXPECTED_CERT_SHA256" | tr -d ':' | tr '[:upper:]' '[:lower:]')"
[[ "$expected" =~ ^[0-9a-f]{64}$ ]]
version() {
  local apk="$1" report cert badging
  report="$("$signer" verify --verbose --print-certs "$apk")"
  cert="$(printf '%s\n' "$report" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p')"
  [[ "$cert" == "$expected" ]]
  [[ "$(printf '%s\n' "$report" | grep -c '^Signer #[0-9]* certificate SHA-256 digest:')" == 1 ]]
  badging="$("$aapt" dump badging "$apk")"
  printf '%s\n' "$badging" | grep -q "^package: name='io.nuvia.tv'"
  printf '%s\n' "$badging" | sed -n "s/^package:.*versionCode='\([0-9]*\)'.*/\1/p"
}
old="$(version "$1")"
new="$(version "$2")"
[[ "$old" =~ ^[0-9]+$ && "$new" =~ ^[0-9]+$ ]]
(( new > old ))
sha256sum "$1" "$2"
printf 'Certificate verified: %s\nVersion upgrade: %s -> %s\n' "$expected" "$old" "$new"
