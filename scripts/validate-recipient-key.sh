#!/usr/bin/env bash
# Validate only an owner-pinned public encryption key. Never sign here.
set -euo pipefail
[[ $# == 1 && -d "$1" ]] || exit 2
ring="$1"
: "${PUBLIC_KEY:?Owner public encryption key required}"
: "${FINGERPRINT:?Owner public fingerprint required}"
[[ "$FINGERPRINT" =~ ^[0-9A-F]{40}$ ]]
# Do not pass an accidentally configured private-key block to GnuPG.
[[ $(grep -cFx -- '-----BEGIN PGP PUBLIC KEY BLOCK-----' <<< "$PUBLIC_KEY") == 1 ]]
[[ $(grep -cFx -- '-----END PGP PUBLIC KEY BLOCK-----' <<< "$PUBLIC_KEY") == 1 ]]
if grep -Eq -- '-----((BEGIN|END) PGP (PRIVATE|SECRET) KEY BLOCK)-----' <<< "$PUBLIC_KEY"; then
  exit 1
fi
# Require one public primary key with the exact independently supplied pin.
# Inspect before importing; reject secret-key packet types without printing packet data.
packets="$(printf '%s' "$PUBLIC_KEY" | gpg --homedir "$ring" --batch --list-packets 2>/dev/null)"
if grep -Eq '^:secret (sub )?key packet:' <<< "$packets"; then exit 1; fi
printf '%s' "$PUBLIC_KEY" | gpg --homedir "$ring" --batch --import >/dev/null 2>&1
actual="$(gpg --homedir "$ring" --batch --with-colons --list-keys | awk -F: '$1=="pub"{next_fpr=1;next} $1=="fpr" && next_fpr {print $10;next_fpr=0}')"
[[ "$actual" == "$FINGERPRINT" ]]
# Prove current encryption capability (e.g. not expired or revoked).
printf 'test' | gpg --homedir "$ring" --batch --trust-model always --recipient "$FINGERPRINT" --encrypt >/dev/null
