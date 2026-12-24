#!/usr/bin/env bash
# FluidCamera's release signing keys. Made once and kept forever.
#
#   ./scripts/keys.sh             make the keys if there are none yet (local only, no network)
#   ./scripts/keys.sh --publish   store them as GitHub Actions secrets and upload the public key
#                                 to keys.openpgp.org (reads the newest backup)
#   ./scripts/keys.sh --check     show which secrets GitHub has
#
# Making the keys (in a private folder in memory, wiped afterwards):
#   - the OpenPGP release key "FluidCamera Releases <lin8x.github@gmail.com>" (Ed25519, signing,
#     expires in 3 years; extend it with gpg --quick-set-expire) and its revocation certificate
#   - the Android release keystore (PKCS12, RSA 4096, alias "fluidcamera", valid 30 years)
#   Each key gets its own random password. Everything goes into one encrypted backup in
#   ~/Lin8x-signing-backup/fluidcamera/, encrypted (AES-256) with the maintainer's signing
#   passphrase from ~/.config/lin8x/signing-passphrase (or LIN8X_SIGNING_PASSPHRASE), passed to
#   GnuPG on a file descriptor only. The public halves go to docs/release-key.asc,
#   docs/release-key.fingerprint and docs/android-signing-certificate.sha256 (commit them).
#
# GitHub secrets (--publish): RELEASE_GPG_PRIVATE_KEY, RELEASE_GPG_PASSPHRASE,
# ANDROID_KEYSTORE_B64, ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_ALIAS. Values go through stdin.
. "$(dirname "$0")/_lib.sh"
set +x
umask 077
UID_STR="FluidCamera Releases <lin8x.github@gmail.com>"
EMAIL="lin8x.github@gmail.com"
ALIAS="fluidcamera"
mode="make"
case "${1:-}" in "") ;; --publish) mode=publish ;; --check) mode=check ;; -h|--help) usage; exit 0 ;; *) die "Unknown option $1 (see --help)" ;; esac

if [[ $mode == check ]]; then
  names="$(gh secret list --repo "$REPO" --json name -q '.[].name' 2>/dev/null)" || die "gh can't read $REPO's secrets."
  for s in RELEASE_GPG_PRIVATE_KEY RELEASE_GPG_PASSPHRASE ANDROID_KEYSTORE_B64 ANDROID_KEYSTORE_PASSWORD ANDROID_KEY_ALIAS; do
    grep -qx "$s" <<<"$names" && ok "$s" || warn "$s missing"
  done
  exit 0
fi

for c in gpg keytool tar base64; do have "$c" || die "Missing $c (see ./scripts/doctor.sh)."; done
have_passphrase || die "The signing passphrase is missing. Create $PASS_FILE (mode 600) with the passphrase, then run this again."
private_workdir
export GNUPGHOME="$WORK/gnupg"; mkdir -m 700 "$GNUPGHOME"

if [[ $mode == make ]]; then
  [[ -z "$(latest_backup)" ]] || die "Keys already exist ($(latest_backup)). They are kept forever; nothing to do."
  [[ ! -e docs/release-key.asc ]] || die "docs/release-key.asc already exists, so the keys were made before."
  out="$WORK/out"; mkdir -m 700 "$out"
  gen() { head -c 32 /dev/urandom | base64 | tr -d '/+=\n' | head -c 40; }
  gen >"$out/gpg-passphrase.txt"; gen >"$out/android-keystore-password.txt"

  step "Making the OpenPGP release key"
  gpg --batch --quiet --pinentry-mode loopback --passphrase-file "$out/gpg-passphrase.txt" \
    --quick-gen-key "$UID_STR" ed25519 sign 3y
  FPR="$(gpg --batch --with-colons --list-secret-keys | awk -F: '/^fpr:/ {print $10; exit}')"
  [[ "$FPR" =~ ^[0-9A-F]{40}$ ]] || die "Couldn't read the new key's fingerprint."
  gpg --batch --armor --export "$FPR" >"$out/release-key.asc"
  gpg --batch --pinentry-mode loopback --passphrase-file "$out/gpg-passphrase.txt" \
    --armor --export-secret-keys "$FPR" >"$out/release-key-SECRET.asc"
  cp "$GNUPGHOME/openpgp-revocs.d/$FPR.rev" "$out/release-key-revocation.rev"
  ok "Release key $FPR"

  step "Making the Android release keystore"
  keytool -genkeypair -noprompt -storetype PKCS12 -keystore "$out/android-release.p12" \
    -alias "$ALIAS" -keyalg RSA -keysize 4096 -validity 10950 -dname "CN=Lin8x, O=FluidCamera" \
    -storepass:file "$out/android-keystore-password.txt" >/dev/null 2>&1 || die "keytool couldn't make the keystore."
  CERT="$(keytool -list -v -keystore "$out/android-release.p12" -alias "$ALIAS" \
    -storepass:file "$out/android-keystore-password.txt" 2>/dev/null | awk '/SHA256:/ {print $2; exit}')"
  [[ "$CERT" =~ ^([0-9A-F]{2}:){31}[0-9A-F]{2}$ ]] || die "Couldn't read the keystore's certificate."
  ok "Android certificate SHA-256 $CERT"

  cat >"$out/README.txt" <<TXT
FluidCamera signing keys, made $(date -u +%F) by scripts/keys.sh.

OpenPGP release key: $UID_STR
  fingerprint  $FPR
  secret key   release-key-SECRET.asc       (its passphrase: gpg-passphrase.txt)
  revocation   release-key-revocation.rev   (gpg --import it to revoke the key if it's lost or leaked)
Android release keystore: android-release.p12, alias $ALIAS
  certificate SHA-256  $CERT
  password     android-keystore-password.txt (store and key)

GitHub Actions secrets in $REPO (./scripts/keys.sh --publish): RELEASE_GPG_PRIVATE_KEY,
RELEASE_GPG_PASSPHRASE, ANDROID_KEYSTORE_B64, ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_ALIAS.
Open the backup: gpg --decrypt <file> | tar -xf -   (passphrase: ~/.config/lin8x/signing-passphrase)
TXT

  step "Writing the encrypted backup"
  mkdir -p "$BACKUP_DIR"; chmod 700 "$(dirname "$BACKUP_DIR")" "$BACKUP_DIR"
  backup="$BACKUP_DIR/fluidcamera-signing-$(date -u +%Y%m%d)-${FPR: -16}.tar.gpg"
  tar -C "$out" -cf - . | with_passphrase gpg --batch --quiet --pinentry-mode loopback --passphrase-fd 3 \
    --symmetric --cipher-algo AES256 --s2k-mode 3 --s2k-digest-algo SHA512 --s2k-count 65011712 \
    --no-symkey-cache --output "$backup"
  chmod 600 "$backup"
  with_passphrase gpg --batch --quiet --pinentry-mode loopback --passphrase-fd 3 --no-symkey-cache \
    --decrypt "$backup" 2>/dev/null | tar -tf - | grep -q release-key-revocation.rev || die "The backup didn't open again."
  sed -n '1,9p' "$out/README.txt" >"$BACKUP_DIR/README-$(date -u +%Y%m%d)-${FPR: -16}.txt"
  ok "Backup in $backup"

  cp "$out/release-key.asc" docs/release-key.asc
  printf '%s\n' "$FPR" >docs/release-key.fingerprint
  printf '%s\n' "$CERT" >docs/android-signing-certificate.sha256
  chmod 644 docs/release-key.asc docs/release-key.fingerprint docs/android-signing-certificate.sha256
  ok "Public key in docs/release-key.asc. Commit it, then run ./scripts/keys.sh --publish"
  exit 0
fi

# --publish
for c in gh curl jq; do have "$c" || die "Missing $c."; done
gh auth status >/dev/null 2>&1 || die "Sign in to GitHub first: gh auth login"
open_backup
k="$WORK/keys"
step "Storing the GitHub Actions secrets in $REPO"
put() { gh secret set "$1" --repo "$REPO" <"$2" >/dev/null || die "Couldn't set the secret $1."; ok "$1"; }
put RELEASE_GPG_PRIVATE_KEY "$k/release-key-SECRET.asc"
put RELEASE_GPG_PASSPHRASE "$k/gpg-passphrase.txt"
base64 <"$k/android-release.p12" | tr -d '\n' >"$k/android-release.p12.b64"
put ANDROID_KEYSTORE_B64 "$k/android-release.p12.b64"
put ANDROID_KEYSTORE_PASSWORD "$k/android-keystore-password.txt"
printf '%s' "$ALIAS" >"$k/alias.txt"; put ANDROID_KEY_ALIAS "$k/alias.txt"

step "Uploading the public key to keys.openpgp.org"
token="$(jq -n --rawfile k "$k/release-key.asc" '{keytext: $k}' |
  curl -fsS -H 'Content-Type: application/json' --data @- https://keys.openpgp.org/vks/v1/upload | jq -r .token)" || token=""
if [[ -n "$token" && "$token" != null ]]; then
  jq -n --arg t "$token" --arg a "$EMAIL" '{token: $t, addresses: [$a]}' |
    curl -fsS -H 'Content-Type: application/json' --data @- https://keys.openpgp.org/vks/v1/request-verify >/dev/null &&
    ok "Uploaded; keys.openpgp.org emailed $EMAIL a link to confirm the address (click it once)" ||
    warn "Uploaded, but asking for the confirmation email failed; do it at https://keys.openpgp.org/upload"
else
  warn "Upload failed; upload docs/release-key.asc at https://keys.openpgp.org/upload"
fi
