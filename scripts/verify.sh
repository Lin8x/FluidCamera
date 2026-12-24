#!/usr/bin/env bash
# Checks that release files are the official ones.
#
#   ./scripts/verify.sh dist                       every file in a folder with SHA256SUMS(.asc)
#   ./scripts/verify.sh FluidCamera-arm64-v8a.apk  one file; SHA256SUMS and SHA256SUMS.asc are taken
#                                                  from its folder, or downloaded from the latest release
#   ./scripts/verify.sh --release v0.1.0           downloads that release from GitHub, then checks it
#
# 1. SHA256SUMS.asc must be a good signature by the key in docs/release-key.asc, whose fingerprint
#    must equal docs/release-key.fingerprint (checked in a temporary keyring; yours isn't touched);
# 2. the files must match SHA256SUMS (sha256sum -c);
# 3. every APK's signing certificate (apksigner verify --print-certs) must equal
#    docs/android-signing-certificate.sha256.
# Exits with 1 on any mismatch. Without the repo, follow docs/verify.md by hand.
. "$(dirname "$0")/_lib.sh"
target=""; rel=""
while [[ $# -gt 0 ]]; do
  case "$1" in
    --release) rel="${2:?--release needs a tag, like v0.1.0}"; shift 2 ;;
    -h|--help) usage; exit 0 ;;
    -*) die "Unknown option: $1 (see --help)" ;;
    *) target="$1"; shift ;;
  esac
done
have gpg || die "Install GnuPG (gpg) first."
fpr="$(tr -d ' \n' <docs/release-key.fingerprint)"
want_cert="$(tr -d ': \n' <docs/android-signing-certificate.sha256 | tr 'a-f' 'A-F')"
tmp="$(mktemp -d)"; trap 'gpgconf --homedir "$tmp/gnupg" --kill all >/dev/null 2>&1 || true; rm -rf "$tmp"' EXIT
fetch() { curl -fsSL --retry 3 -o "$2" "$1"; }

only=""
if [[ -n "$rel" ]]; then
  have curl || die "Needs curl to download the release."
  rel="v${rel#v}"; dir="$tmp/$rel"; mkdir -p "$dir"
  step "Downloading $rel from github.com/$REPO"
  for f in "${RELEASE_FILES[@]}"; do
    fetch "https://github.com/$REPO/releases/download/$rel/$f" "$dir/$f" || die "Couldn't download $f from $rel (is the release published?)."
  done
  ok "${#RELEASE_FILES[@]} files"
elif [[ -d "$target" ]]; then dir="$target"
elif [[ -f "$target" ]]; then
  dir="$(cd "$(dirname "$target")" && pwd)"; only="$(basename "$target")"
  if [[ ! -f "$dir/SHA256SUMS" || ! -f "$dir/SHA256SUMS.asc" ]]; then
    have curl || die "No SHA256SUMS next to $target, and no curl to download it."
    step "Downloading SHA256SUMS and SHA256SUMS.asc from the latest release"
    sd="$tmp/sums"; mkdir -p "$sd"
    for f in SHA256SUMS SHA256SUMS.asc; do fetch "https://github.com/$REPO/releases/latest/download/$f" "$sd/$f" || die "Couldn't download $f."; done
    cp "$target" "$sd/$only"; dir="$sd"
  fi
else die "Usage: verify.sh <file|dir> | --release vX.Y.Z (see --help)"; fi
[[ -f "$dir/SHA256SUMS" && -f "$dir/SHA256SUMS.asc" ]] || die "$dir has no SHA256SUMS and SHA256SUMS.asc."

step "Signature"
export GNUPGHOME="$tmp/gnupg"; mkdir -m 700 "$GNUPGHOME"
gpg --batch --quiet --import docs/release-key.asc 2>/dev/null || die "Couldn't read docs/release-key.asc."
keyfpr="$(gpg --batch --with-colons --fingerprint 2>/dev/null | awk -F: '/^fpr:/ {print $10; exit}')"
[[ "$keyfpr" == "$fpr" ]] || die "docs/release-key.asc ($keyfpr) doesn't match docs/release-key.fingerprint ($fpr)."
got="$(gpg --batch --status-fd 1 --verify "$dir/SHA256SUMS.asc" "$dir/SHA256SUMS" 2>/dev/null | awk '/VALIDSIG/ {print $NF; exit}')"
[[ "$got" == "$fpr" ]] || die "SHA256SUMS is NOT signed by the official FluidCamera key. Don't install these files."
ok "SHA256SUMS is signed by the FluidCamera release key $fpr"

step "Checksums"
if [[ -n "$only" ]]; then
  line="$(awk -v n="$only" '$2 == n || $2 == "*"n' "$dir/SHA256SUMS")"
  [[ -n "$line" ]] || die "$only isn't listed in SHA256SUMS (is it from a different release?)."
  (cd "$dir" && printf '%s\n' "$line" | sha256sum -c --quiet -) || die "$only does NOT match. Don't install it."
  ok "$only matches"
  files=("$only")
else
  (cd "$dir" && sha256sum -c --quiet SHA256SUMS) || die "A file does NOT match SHA256SUMS. Don't install it."
  mapfile -t files < <(awk '{sub(/^\*/, "", $2); print $2}' "$dir/SHA256SUMS")
  ok "${#files[@]} files match SHA256SUMS"
fi

apksigner="$(build_tool apksigner)"
for f in "${files[@]}"; do
  [[ "$f" == *.apk ]] || continue
  if [[ ! -x "$apksigner" ]]; then warn "apksigner not found (./scripts/setup.sh); skipped the APK certificate check"; break; fi
  cert="$("$apksigner" verify --print-certs "$dir/$f" 2>/dev/null | awk -F': ' '/certificate SHA-256 digest/ {print $NF; exit}' | tr -d ':' | tr 'a-f' 'A-F')"
  [[ -n "$cert" ]] || die "$f: the APK signature doesn't verify."
  [[ "$cert" == "$want_cert" ]] || die "$f is signed with $cert, not the official certificate."
  ok "$f: official signing certificate"
done
ok "Verified${rel:+ $rel}"
