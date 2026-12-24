#!/usr/bin/env bash
# Signs the program with the release key, in Git Bash on GitHub's Windows machine: the app shows "Matches the official
# FluidCamera key" after checking this signature of itself, and package.ps1 puts it next to the program.
#   packaging/windows/sign.sh <fluidcamera.exe> <signature file>
# Takes the key from RELEASE_GPG_PRIVATE_KEY and RELEASE_GPG_PASSPHRASE. Neither is printed or put on a command line.
set -euo pipefail
exe="$1"; out="$2"; key="${RELEASE_KEY_FILE:-docs/release-key.asc}"
: "${RELEASE_GPG_PRIVATE_KEY:?is missing}" "${RELEASE_GPG_PASSPHRASE:?is missing}"
work="$(mktemp -d)"; chmod 700 "$work"; mkdir "$work/sign" "$work/check"; export GNUPGHOME="$work/sign"
trap 'gpgconf --homedir "$work/sign" --kill all >/dev/null 2>&1 || true; gpgconf --homedir "$work/check" --kill all >/dev/null 2>&1 || true; rm -rf "$work" || true' EXIT
with_key() { gpg --batch --quiet --yes --pinentry-mode loopback --passphrase-fd 3 "$@" 3< <(printf '%s' "$RELEASE_GPG_PASSPHRASE"); }
printf '%s\n' "$RELEASE_GPG_PRIVATE_KEY" | with_key --import
fpr="$(gpg --batch --with-colons --show-keys "$key" | awk -F: '$1 == "fpr" { print $10; exit }')"
with_key --local-user "$fpr" --armor --detach-sign --output "$out" "$exe"
# Checked the way everyone else does, with only the public key. In a folder of its own: Windows can't reuse the first
# one's name right after it is deleted.
export GNUPGHOME="$work/check"
gpg --batch --quiet --import "$key"
said="$(gpg --batch --status-fd 1 --verify "$out" "$exe" 2>/dev/null || true)"
grep -q "VALIDSIG .*$fpr" <<<"$said" || { echo "The signature doesn't check out." >&2; exit 1; }
echo "Signed with $fpr"
