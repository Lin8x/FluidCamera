#!/usr/bin/env bash
# Writes the release metadata next to the APKs and Linux packages from ./scripts/build.sh release and
# ./scripts/build.sh linux, and the Windows packages from scripts/windows.ps1 (made on GitHub).
#
#   ./scripts/release-assets.sh dist          latest.json and SHA256SUMS
#   ./scripts/release-assets.sh dist --sign   also SHA256SUMS.asc, signed with the release key
#
# latest.json: version, tag, date, prerelease, release notes URL, the official APK certificate
# SHA-256, and name/size/sha256 for every APK and Linux and Windows package. SHA256SUMS: "<hash>  <name>" for every other release
# file (the APKs and latest.json), as sha256sum writes it.
# Signing key: in CI from RELEASE_GPG_PRIVATE_KEY and RELEASE_GPG_PASSPHRASE; otherwise from the
# encrypted key backup, opened into a private folder in memory that's wiped afterwards. The
# signature is then checked against docs/release-key.asc in a clean keyring, and every file in the
# shared list (RELEASE_FILES in scripts/_lib.sh) must be there.
. "$(dirname "$0")/_lib.sh"
dir=""; sign=0
for a in "$@"; do
  case "$a" in --sign) sign=1 ;; -h|--help) usage; exit 0 ;; -*) die "Unknown option: $a (see --help)" ;; *) dir="$a" ;; esac
done
[[ -n "$dir" && -d "$dir" ]] || die "Usage: release-assets.sh <dist-dir> [--sign]"
have jq || die "Needs jq."
v="$(version)"; tag="v$v"
fpr="$(tr -d ' \n' <docs/release-key.fingerprint)"
[[ "$fpr" =~ ^[0-9A-F]{40}$ ]] || die "docs/release-key.fingerprint isn't a fingerprint."
cert="$(tr -d ' \n' <docs/android-signing-certificate.sha256)"
sum() { if have sha256sum; then sha256sum "$1" | cut -d' ' -f1; else shasum -a 256 "$1" | cut -d' ' -f1; fi; }

apks=(); linux=(); windows=(); others=()
for f in "${RELEASE_FILES[@]}"; do
  case "$f" in *.apk) apks+=("$f") ;; FluidCamera-Linux-*) linux+=("$f") ;; FluidCamera-Windows-*) windows+=("$f") ;; esac
  [[ " ${RELEASE_SIGNATURE_FILES[*]} " == *" $f "* ]] || others+=("$f")
done
for f in "${apks[@]}"; do [[ -f "$dir/$f" ]] || die "$dir/$f is missing; run ./scripts/build.sh release first."; done
for f in "${linux[@]}"; do [[ -f "$dir/$f" ]] || die "$dir/$f is missing; run ./scripts/build.sh linux --official first."; done
for f in "${windows[@]}"; do [[ -f "$dir/$f" ]] || die "$dir/$f is missing; the Release workflow makes it on a Windows machine."; done

step "latest.json"
assets="$(for f in "${apks[@]}" "${linux[@]}" "${windows[@]}"; do
  jq -n --arg n "$f" --argjson s "$(wc -c <"$dir/$f" | tr -d ' ')" --arg h "$(sum "$dir/$f")" '{name: $n, size: $s, sha256: $h}'
done | jq -s .)"
jq -n --arg v "$v" --arg tag "$tag" --arg date "$(date -u +%Y-%m-%dT%H:%M:%SZ)" \
  --argjson pre "$([[ "$v" == *-* ]] && echo true || echo false)" \
  --arg notes "https://github.com/$REPO/releases/tag/$tag" \
  --arg dl "https://github.com/$REPO/releases/download/$tag/" \
  --arg cert "$cert" --argjson assets "$assets" \
  '{version: $v, tag: $tag, date: $date, prerelease: $pre, notes: $notes, download: $dl,
    apk_certificate_sha256: $cert, assets: $assets}' >"$dir/latest.json"
ok "$dir/latest.json ($v)"

step "SHA256SUMS"
(cd "$dir" && for f in "${others[@]}"; do [[ -f "$f" ]] || { echo "missing $f" >&2; exit 1; }; done && \
  if have sha256sum; then sha256sum "${others[@]}"; else shasum -a 256 "${others[@]}"; fi) >"$dir/SHA256SUMS.tmp" \
  || { rm -f "$dir/SHA256SUMS.tmp"; die "Can't write SHA256SUMS: a file is missing."; }
mv "$dir/SHA256SUMS.tmp" "$dir/SHA256SUMS"
ok "$dir/SHA256SUMS ($(wc -l <"$dir/SHA256SUMS" | tr -d ' ') files)"

if (( ! sign )); then
  warn "Not signed (add --sign). SHA256SUMS.asc is missing, so this isn't a complete release yet."
  exit 0
fi

step "Signing SHA256SUMS"
have gpg || die "Needs gpg."
rm -f "$dir/SHA256SUMS.asc"
private_workdir
export GNUPGHOME="$WORK/gnupg"; mkdir -m 700 "$GNUPGHOME"
if [[ -n "${RELEASE_GPG_PRIVATE_KEY:-}" ]]; then
  [[ -n "${RELEASE_GPG_PASSPHRASE:-}" ]] || die "RELEASE_GPG_PRIVATE_KEY is set but RELEASE_GPG_PASSPHRASE isn't."
  printf '%s\n' "$RELEASE_GPG_PRIVATE_KEY" | gpg --batch --quiet --pinentry-mode loopback --passphrase-fd 3 --import 3< <(printf '%s' "$RELEASE_GPG_PASSPHRASE") 2>/dev/null \
    || die "Couldn't import RELEASE_GPG_PRIVATE_KEY."
  gpg --batch --quiet --yes --pinentry-mode loopback --passphrase-fd 3 --local-user "$fpr" \
    --armor --detach-sign --output "$dir/SHA256SUMS.asc" "$dir/SHA256SUMS" 3< <(printf '%s' "$RELEASE_GPG_PASSPHRASE") \
    || die "Signing failed (wrong RELEASE_GPG_PASSPHRASE?)."
  ok "signed with the key from the environment"
else
  open_backup
  k="$WORK/keys"
  [[ -f "$k/release-key-SECRET.asc" && -f "$k/gpg-passphrase.txt" ]] || die "The backup is missing the release key or its passphrase."
  gpg --batch --quiet --pinentry-mode loopback --passphrase-file "$k/gpg-passphrase.txt" --import "$k/release-key-SECRET.asc" 2>/dev/null \
    || die "Couldn't import the release key from the backup."
  gpg --batch --quiet --yes --pinentry-mode loopback --passphrase-file "$k/gpg-passphrase.txt" --local-user "$fpr" \
    --armor --detach-sign --output "$dir/SHA256SUMS.asc" "$dir/SHA256SUMS" || die "Signing failed."
  ok "signed with the key from the backup"
fi
gpgconf --homedir "$GNUPGHOME" --kill all >/dev/null 2>&1 || true

step "Checking the signature against docs/release-key.asc"
check="$WORK/check"; mkdir -m 700 "$check"
GNUPGHOME="$check" gpg --batch --quiet --import docs/release-key.asc 2>/dev/null
got="$(GNUPGHOME="$check" gpg --batch --status-fd 1 --verify "$dir/SHA256SUMS.asc" "$dir/SHA256SUMS" 2>/dev/null | awk '/VALIDSIG/ {print $NF; exit}')"
gpgconf --homedir "$check" --kill all >/dev/null 2>&1 || true
[[ "$got" == "$fpr" ]] || die "SHA256SUMS.asc doesn't verify with the published key $fpr."
ok "good signature from $fpr"

missing=()
for f in "${RELEASE_FILES[@]}"; do [[ -s "$dir/$f" ]] || missing+=("$f"); done
(( ${#missing[@]} )) && die "Missing release files: ${missing[*]}"
ok "all ${#RELEASE_FILES[@]} release files are in $dir"
