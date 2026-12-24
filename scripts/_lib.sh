#!/usr/bin/env bash
# Shared helpers for the scripts in this folder. Sourced, not run.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"
if [[ -t 1 && -z "${NO_COLOR:-}" ]]; then
  B=$'\e[1m'; D=$'\e[2m'; R=$'\e[31m'; G=$'\e[32m'; Y=$'\e[33m'; C=$'\e[34m'; N=$'\e[0m'
else
  B=; D=; R=; G=; Y=; C=; N=
fi
REPO="Lin8x/FluidCamera"
APP_ID="io.github.lin8x.fluidcamera"
BACKUP_DIR="$HOME/Lin8x-signing-backup/fluidcamera"
export REPO APP_ID BACKUP_DIR
step() { echo "${C}›${N} ${B}$*${N}"; }
ok()   { echo "${G}✓${N} $*"; }
warn() { echo "${Y}•${N} $*"; }
die()  { echo "${R}✗${N} $*" >&2; exit 1; }
run()  { echo "${D}\$ $*${N}"; "$@"; }
have() { command -v "$1" >/dev/null 2>&1; }
# Prints the comment block at the top of the calling script (its usage text).
usage() { awk 'NR == 1 { next } !/^#/ { exit } { sub(/^# ?/, ""); print }' "$0"; }
# The one version: the VERSION file. scripts/version.sh changes it.
version() { tr -d ' \n' <VERSION; }
# The Android SDK: ANDROID_HOME, ANDROID_SDK_ROOT, local.properties, then ~/Android/Sdk.
sdk_dir() {
  local d="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
  [[ -z "$d" && -f local.properties ]] && d="$(sed -n 's/^sdk\.dir=//p' local.properties)"
  [[ -z "$d" ]] && d="$HOME/Android/Sdk"
  echo "$d"
}
build_tool() { local d; d="$(sdk_dir)"; ls -d "$d"/build-tools/*/ 2>/dev/null | sort -V | tail -1 | sed "s#/\$#/$1#"; }
adb_bin() { if have adb; then command -v adb; else echo "$(sdk_dir)/platform-tools/adb"; fi; }

# The maintainer's signing passphrase (Lin8x standard): LIN8X_SIGNING_PASSPHRASE, or the file
# ~/.config/lin8x/signing-passphrase (mode 600). It is only ever handed over on file descriptor 3,
# never printed, logged or put on a command line.
PASS_FILE="${LIN8X_SIGNING_PASSPHRASE_FILE:-$HOME/.config/lin8x/signing-passphrase}"
have_passphrase() { [[ -n "${LIN8X_SIGNING_PASSPHRASE:-}" || -r "$PASS_FILE" ]]; }
# Runs "$@" with the passphrase readable on file descriptor 3 (for gpg --passphrase-fd 3).
with_passphrase() {
  if [[ -n "${LIN8X_SIGNING_PASSPHRASE:-}" ]]; then "$@" 3< <(printf '%s' "$LIN8X_SIGNING_PASSPHRASE")
  else "$@" 3<"$PASS_FILE"; fi
}
# A private folder in memory where possible, wiped when the script ends. Sets WORK.
private_workdir() {
  local base="${XDG_RUNTIME_DIR:-}"
  [[ -d "$base" && -w "$base" ]] || base="$(dirname "$(mktemp -u)")"
  WORK="$(mktemp -d "$base/fluidcamera.XXXXXXXX")"; chmod 700 "$WORK"
  trap 'gpgconf --homedir "$WORK/gnupg" --kill all >/dev/null 2>&1 || true; if have shred; then find "$WORK" -type f -exec shred -u {} + 2>/dev/null || true; fi; rm -rf "$WORK"' EXIT INT TERM
}
# The newest encrypted key backup.
latest_backup() { ls -t "$BACKUP_DIR"/fluidcamera-signing-*.tar.gpg 2>/dev/null | head -n1; }
# Opens the newest key backup into $WORK/keys (needs private_workdir first).
open_backup() {
  local b; b="$(latest_backup)"; [[ -n "$b" ]] || die "No key backup in $BACKUP_DIR. Run ./scripts/keys.sh"
  have_passphrase || die "The signing passphrase is missing: create $PASS_FILE (mode 600)."
  mkdir -p "$WORK/keys"; chmod 700 "$WORK/keys"
  with_passphrase gpg --batch --quiet --pinentry-mode loopback --passphrase-fd 3 --no-symkey-cache --decrypt "$b" \
    | tar -C "$WORK/keys" -xf - || die "Couldn't open $b with the signing passphrase."
}
# The list of files every release has (shared by release.sh, release-assets.sh and status.sh).
RELEASE_FILES=(FluidCamera.apk FluidCamera-arm64-v8a.apk FluidCamera-armeabi-v7a.apk FluidCamera-x86_64.apk
  FluidCamera-Linux-amd64.deb FluidCamera-Linux-amd64.AppImage FluidCamera-Linux-amd64.tar.gz
  FluidCamera-Windows-x64.exe FluidCamera-Windows-x64.zip latest.json SHA256SUMS SHA256SUMS.asc)
RELEASE_SIGNATURE_FILES=(SHA256SUMS SHA256SUMS.asc)
for f in "${RELEASE_SIGNATURE_FILES[@]}"; do [[ " ${RELEASE_FILES[*]} " == *" $f "* ]] || die "RELEASE_FILES has no $f."; done; unset f

# ---- Linux ----
# Rust and Qt work happens in a container (packaging/linux/Dockerfile), so nothing has to be installed and release
# files are always built on the same system. FLUIDCAMERA_NATIVE=1 uses this computer's own tools instead.
LINUX_BASE="${LINUX_BASE:-ubuntu:24.04}"
linux_image() { echo "fluidcamera-build:${LINUX_BASE##*:}"; }
in_linux() { # in_linux <command…>: runs it in the repository, as this user
  if [[ -n "${FLUIDCAMERA_NATIVE:-}" ]]; then bash -c "$*"; return; fi
  have docker || die "This needs Docker, or FLUIDCAMERA_NATIVE=1 with the packages from packaging/linux/Dockerfile."
  local img; img="$(linux_image)"
  if ! docker image inspect "$img" >/dev/null 2>&1 || [[ "$(docker image inspect -f '{{index .Config.Labels "from"}}' "$img")" != "$(sha256sum packaging/linux/Dockerfile | cut -c1-16)" ]]; then
    step "Building the build container (once, a few minutes)"
    docker build -q --build-arg BASE="$LINUX_BASE" --label "from=$(sha256sum packaging/linux/Dockerfile | cut -c1-16)" -t "$img" packaging/linux >/dev/null
  fi
  local cargo="${CARGO_HOME:-$HOME/.cargo}" rust="${RUSTUP_HOME:-$HOME/.rustup}" t="target/linux-${LINUX_BASE##*:}"
  [[ -x "$cargo/bin/cargo" ]] || die "Rust isn't installed: https://rustup.rs"
  mkdir -p "$t" "$cargo/registry"
  # D-Bus only starts for a user it can look up.
  printf 'root:x:0:0:root:/root:/bin/sh\nbuild:x:%s:%s::/tmp/home:/bin/sh\n' "$(id -u)" "$(id -g)" >"$t/passwd"
  docker run --rm --init --shm-size=1g -u "$(id -u):$(id -g)" -e HOME=/tmp/home -e CARGO_HOME=/tmp/cargo -e RUSTUP_HOME=/rustup \
    -e PATH=/cargo-bin:/usr/lib/qt6/bin:/usr/bin:/bin -e CARGO_TARGET_DIR="/src/$t" -e CARGO_TERM_COLOR=never -e FC_TARGET="/src/$t" \
    -v "$ROOT:/src" -v "$ROOT/$t/passwd:/etc/passwd:ro" -v "$cargo/registry:/tmp/cargo/registry" -v "$cargo/bin:/cargo-bin:ro" -v "$rust:/rustup:ro" -w /src "$img" bash -c "$*"
}
