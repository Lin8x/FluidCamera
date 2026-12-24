#!/usr/bin/env bash
# Installs or updates FluidCamera for this user only, without root:
#   curl -fsSL https://raw.githubusercontent.com/Lin8x/FluidCamera/main/install.sh | bash
#   … | bash -s -- --uninstall     removes it again (captures and settings stay)
# It downloads the newest release's .tar.gz, checks the release's signature and the file's checksum, and unpacks it
# into ~/.local/share/FluidCamera-app with a menu entry. Running it again updates.
set -euo pipefail
repo="Lin8x/FluidCamera"; id="io.github.lin8x.fluidcamera"; key="D461FE370E5985DAD833167992088D353DEC9656"
share="${XDG_DATA_HOME:-$HOME/.local/share}"; app="$share/FluidCamera-app"; bin="$HOME/.local/bin"
say() { printf '%s\n' "$*"; }
die() { printf 'FluidCamera: %s\n' "$*" >&2; exit 1; }
if [[ "${1:-}" == --uninstall ]]; then
  rm -rf "$app" "$bin/fluidcamera" "$share/applications/$id.desktop" "$share/icons/hicolor/scalable/apps/$id.svg"
  say "FluidCamera is removed. Your captures and settings are still there."; exit 0
fi
[[ "$(uname -s)" == Linux ]] || die "this installer is for Linux"
case "$(uname -m)" in x86_64) arch=amd64 ;; *) die "there is no build for $(uname -m) yet" ;; esac
for t in curl gpg sha256sum tar; do command -v "$t" >/dev/null || die "please install $t first"; done
tmp="$(mktemp -d)"; trap 'gpgconf --homedir "$tmp/gpg" --kill all 2>/dev/null || true; rm -rf "$tmp"' EXIT
base="${FLUIDCAMERA_BASE:-https://github.com/$repo/releases/latest/download}"; file="FluidCamera-Linux-$arch.tar.gz"
get() { curl -fsSL --proto '=https,file' "$1" -o "$2" || die "couldn't download $1"; }
say "Downloading FluidCamera…"
get "$base/SHA256SUMS" "$tmp/SHA256SUMS"; get "$base/SHA256SUMS.asc" "$tmp/SHA256SUMS.asc"; get "$base/$file" "$tmp/$file"
get "${FLUIDCAMERA_KEY:-https://raw.githubusercontent.com/$repo/main/docs/release-key.asc}" "$tmp/key.asc"
mkdir -m 700 "$tmp/gpg"
gpg --homedir "$tmp/gpg" --batch --quiet --import "$tmp/key.asc" 2>/dev/null || die "the release key can't be read"
got="$(gpg --homedir "$tmp/gpg" --batch --status-fd 1 --verify "$tmp/SHA256SUMS.asc" "$tmp/SHA256SUMS" 2>/dev/null | awk '/VALIDSIG/ {print $NF; exit}')" || true
[[ "$got" == "${FLUIDCAMERA_FINGERPRINT:-$key}" ]] || die "the signature isn't from the FluidCamera release key. Nothing was installed."
(cd "$tmp" && grep -E "  $file\$" SHA256SUMS | sha256sum -c --status) || die "the download doesn't match its checksum. Nothing was installed."
mkdir -p "$tmp/new" "$share/applications" "$share/icons/hicolor/scalable/apps" "$bin"
tar -xzf "$tmp/$file" -C "$tmp/new" --strip-components=1 --no-same-owner
rm -rf "$app.old"; [[ ! -e "$app" ]] || mv "$app" "$app.old"
mv "$tmp/new" "$app"; rm -rf "$app.old"
ln -sf "$app/bin/fluidcamera" "$bin/fluidcamera"
sed "s|^Exec=fluidcamera|Exec=\"$app/bin/fluidcamera\"|" "$app/share/applications/$id.desktop" >"$share/applications/$id.desktop"
cp "$app/share/icons/hicolor/scalable/apps/$id.svg" "$share/icons/hicolor/scalable/apps/"
say "Done: FluidCamera $("$app/bin/fluidcamera" --version | cut -d' ' -f2) is in your app menu."
