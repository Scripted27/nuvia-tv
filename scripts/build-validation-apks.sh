#!/usr/bin/env bash
# Unprivileged build only: do not supply signing credentials or a keystore.
set -euo pipefail
for name in NUVIA_KEYSTORE_BASE64 NUVIA_KEYSTORE_PATH NUVIA_KEYSTORE_PASSWORD NUVIA_KEY_ALIAS NUVIA_EXPECTED_CERT_SHA256; do
  if [[ -v "$name" ]]; then echo "Signing environment prohibited in build" >&2; exit 1; fi
done
: "${ANDROID_HOME:?}"
test -s gradle/verification-metadata.xml
git ls-files --error-unmatch gradle/verification-metadata.xml >/dev/null
test -z "$(git status --porcelain -- gradle/verification-metadata.xml)"
tools="$ANDROID_HOME/build-tools/36.0.0"
test -x "$tools/apksigner"
test -x "$tools/aapt"
umask 077
mkdir -p validation-unsigned
for version in 1 2; do
  rm -rf app/build/outputs/apk/release
  ./gradlew --dependency-verification strict --no-daemon --no-build-cache --no-configuration-cache -PandroidBuild=true -PnuviaValidationVersionCode="$version" :app:assembleRelease
  mapfile -t apks < <(find app/build/outputs/apk/release -maxdepth 1 -type f -name '*.apk')
  [[ ${#apks[@]} == 1 ]]
  apk="${apks[0]}"
  test -s "$apk"
  badging="$("$tools/aapt" dump badging "$apk")"
  package_line="$(grep '^package:' <<< "$badging")"
  [[ "$package_line" != *$'\n'* ]]
  [[ "$package_line" == "package: name='io.nuvia.tv' versionCode='$version' versionName='0.1.0-alpha.validation.$version'"* ]]
  if "$tools/apksigner" verify "$apk" >/dev/null 2>&1; then echo "Unexpected signed build output" >&2; exit 1; fi
  cp "$apk" "validation-unsigned/nuvia-unsigned-$version.apk"
done
(cd validation-unsigned && sha256sum nuvia-unsigned-1.apk nuvia-unsigned-2.apk > SHA256SUMS && git rev-parse HEAD > source-commit.txt)
