#!/usr/bin/env bash
# Makes the throw-away key and signature that core/src/updates.rs tests with. Nothing real is signed by it,
# and its private half is deleted as soon as the signature is made.
set -euo pipefail
cd "$(dirname "$0")"
GNUPGHOME="$(mktemp -d)"; export GNUPGHOME
trap 'gpgconf --kill all; rm -rf "$GNUPGHOME"' EXIT
printf 'made-up checksums for a test\n' >signed.txt
gpg --batch --quiet --passphrase '' --quick-gen-key 'FluidCamera test, not a real key' ed25519 sign never
gpg --batch --armor --export >foreign-key.asc
gpg --batch --with-colons --fingerprint | awk -F: '/^fpr/ {print $10; exit}' >foreign-key.fingerprint
rm -f foreign.asc
gpg --batch --quiet --armor --detach-sign --output foreign.asc signed.txt
