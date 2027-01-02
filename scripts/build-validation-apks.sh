#!/usr/bin/env bash
set -euo pipefail
: "${NUVIA_KEYSTORE_BASE64:?Missing signing secret}"
: "${NUVIA_KEYSTORE_PASSWORD:?Missing signing password}"
: "${NUVIA_KEY_ALIAS:?Missing signing alias}"
: "${NUVIA_EXPECTED_CERT_SHA256:?Missing independently verified fingerprint}"
test -s gradle/verification-metadata.xml
git ls-files --error-unmatch gradle/verification-metadata.xml >/dev/null
test -z "$(git status --porcelain -- gradle/verification-metadata.xml)"
umask 077
keydir="$(mktemp -d)"
trap 'rm -rf "$keydir"' EXIT
export NUVIA_KEYSTORE_PATH="$keydir/validation.p12"
printf '%s' "$NUVIA_KEYSTORE_BASE64" | base64 --decode > "$NUVIA_KEYSTORE_PATH"
unset NUVIA_KEYSTORE_BASE64
test -s "$NUVIA_KEYSTORE_PATH"
mkdir -p validation-output
for version in 1 2; do
  ./gradlew --dependency-verification strict --no-daemon --no-build-cache --no-configuration-cache -PandroidBuild=true -PnuviaValidationVersionCode="$version" :app:assembleRelease
  cp app/build/outputs/apk/release/app-release.apk "validation-output/nuvia-validation-$version.apk"
done
bash scripts/verify-validation-apks.sh validation-output/nuvia-validation-1.apk validation-output/nuvia-validation-2.apk
