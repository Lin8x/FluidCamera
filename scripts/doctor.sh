#!/usr/bin/env bash
# Checks everything FluidCamera's scripts need and says how to fix what's missing. Changes nothing.
#
#   ./scripts/doctor.sh
#
# Looks at: the JDK, Android SDK (platform 37.2, build-tools, adb, emulator) and connected devices;
# jq, gpg, gh (signed in), git-cliff and shellcheck; that you are on main and up to date with
# origin/main; git commit and tag signing; the signing passphrase file (that it exists and is
# private, never its contents); the encrypted key backup; the public keys in docs/.
# Exits with 1 if something required is missing.
. "$(dirname "$0")/_lib.sh"
[[ "${1:-}" =~ ^(-h|--help)$ ]] && { usage; exit 0; }
bad=0; soft=0
need() { if eval "$2" >/dev/null 2>&1; then ok "$1"; else warn "$1: ${Y}$3${N}"; bad=$((bad + 1)); fi; }
nice() { if eval "$2" >/dev/null 2>&1; then ok "$1"; else warn "$1: $3"; soft=$((soft + 1)); fi; }
ver() { "$@" 2>&1 | head -1 | grep -oE '[0-9]+(\.[0-9]+)+' | head -1 || true; }

step "Build tools"
jv="$(java -version 2>&1 | awk -F'"' '/version/ {print $2; exit}' | cut -d. -f1 || true)"
need "Java ${jv:-missing} (17 or newer)" "[[ '${jv:-0}' =~ ^[0-9]+\$ ]] && (( ${jv:-0} >= 17 ))" "run ./scripts/setup.sh"
sdk="$(sdk_dir)"
need "Android SDK at $sdk" "[[ -d '$sdk/platforms' ]]" "run ./scripts/setup.sh (or set ANDROID_HOME)"
need "Android platform 37.2" "[[ -d '$sdk/platforms/android-37.2' ]]" "$sdk/cmdline-tools/latest/bin/sdkmanager 'platforms;android-37.2'"
need "build-tools $(basename "$(dirname "$(build_tool apksigner)")" 2>/dev/null) (apksigner, aapt2)" "[[ -x '$(build_tool apksigner)' ]]" "sdkmanager 'build-tools;36.0.0'"
need "Gradle wrapper" "[[ -x gradlew ]]" "git checkout gradlew && chmod +x gradlew"
need "local.properties" "[[ -f local.properties ]]" "run ./scripts/setup.sh (or set ANDROID_HOME)"
adb="$(adb_bin)"
need "adb $(ver "$adb" version)" "[[ -x '$adb' ]]" "sdkmanager platform-tools"
if [[ -x "$adb" ]]; then
  devs="$("$adb" devices 2>/dev/null | awk 'NR>1 && $2=="device" {print $1}' | paste -sd' ' -)"
  if [[ -n "$devs" ]]; then ok "device(s) connected: $devs"
  else
    avds="$("$sdk/emulator/emulator" -list-avds 2>/dev/null | paste -sd' ' - || true)"
    warn "no phone or emulator connected (dev.sh, test.sh --device and bench.sh need one)${avds:+; emulators you have: $avds}"
    soft=$((soft + 1))
  fi
fi
nice "Android emulator" "[[ -x '$sdk/emulator/emulator' ]]" "sdkmanager emulator (release.sh starts one for bench.sh when no phone is attached)"

step "Linux app"
nice "cargo $(ver cargo --version)" "have cargo" "install Rust: https://rustup.rs"
nice "docker" "docker info" "install Docker (build.sh linux and test.sh linux run in a container), or use FLUIDCAMERA_NATIVE=1"
nice "Qt and GStreamer developer packages (only for dev.sh linux)" "pkg-config --exists Qt6Quick gstreamer-app-1.0" "see packaging/linux/Dockerfile"
cams="$(ls /sys/class/video4linux 2>/dev/null | wc -l)"
if (( cams )); then ok "camera devices: $cams"; else warn "no webcam connected (tests use made-up ones)"; soft=$((soft + 1)); fi

step "Release tools"
nice "jq $(ver jq --version)" "have jq" "install jq (status.sh, release-assets.sh, mockup-status.sh)"
nice "gpg $(ver gpg --version)" "have gpg" "install GnuPG (signing and verify.sh)"
nice "gh $(ver gh --version)" "have gh" "install the GitHub CLI: https://cli.github.com"
nice "gh signed in" "gh auth status" "gh auth login"
nice "git-cliff $(ver git-cliff --version)" "have git-cliff" "cargo install --locked git-cliff (changelog, next version)"
nice "shellcheck" "have shellcheck" "install shellcheck (lint.sh uses it when present)"

step "Git"
br="$(git symbolic-ref --short -q HEAD || echo detached)"
if [[ "$br" == main ]]; then ok "on main"; else warn "on $br, not main: git switch main"; bad=$((bad + 1)); fi
[[ -z "$(git status --porcelain)" ]] && ok "no uncommitted changes" || { warn "uncommitted changes (release.sh needs a clean tree)"; soft=$((soft + 1)); }
if git remote get-url origin >/dev/null 2>&1; then
  if git fetch --quiet origin 2>/dev/null; then
    if git rev-parse -q --verify origin/main >/dev/null && git rev-parse -q --verify HEAD >/dev/null; then
      read -r ahead behind < <(git rev-list --left-right --count HEAD...origin/main)
      if (( behind )); then warn "$behind commit(s) behind origin/main: git pull --ff-only"; bad=$((bad + 1))
      else ok "up to date with origin/main$( (( ahead )) && echo " ($ahead commit(s) to push)")"; fi
    else warn "origin/main doesn't exist yet (nothing pushed): git push -u origin main"; soft=$((soft + 1)); fi
  else warn "couldn't reach origin (offline, or no SSH key for GitHub)"; soft=$((soft + 1)); fi
else warn "no origin remote: git remote add origin git@github.com:$REPO.git"; bad=$((bad + 1)); fi
sk="$(git config user.signingkey || true)"; fmt="$(git config gpg.format || echo openpgp)"
if [[ -n "$sk" ]]; then ok "commit and tag signing key set ($fmt)"
else warn "no signing key: git config --global gpg.format ssh && git config --global user.signingkey ~/.ssh/id_ed25519.pub"; bad=$((bad + 1)); fi
[[ "$(git config commit.gpgsign || true)" == true ]] && ok "commits are signed by default" || { warn "commits aren't signed by default: git config commit.gpgsign true"; soft=$((soft + 1)); }
if [[ "$fmt" == ssh ]]; then
  nice "allowed signers file (to check SSH signatures)" "[[ -n \"\$(git config gpg.ssh.allowedSignersFile)\" ]]" "git config --global gpg.ssh.allowedSignersFile ~/.ssh/allowed_signers"
fi

step "Signing keys"
# The passphrase file is checked (exists, private), never read.
if [[ -n "${LIN8X_SIGNING_PASSPHRASE:-}" ]]; then ok "signing passphrase (LIN8X_SIGNING_PASSPHRASE is set)"
elif [[ -f "$PASS_FILE" ]]; then
  m="$(stat -c %a "$PASS_FILE" 2>/dev/null || stat -f %Lp "$PASS_FILE")"
  if [[ "$m" == 600 || "$m" == 400 ]]; then ok "signing passphrase file $PASS_FILE (mode $m)"
  else warn "$PASS_FILE can be read by others (mode $m): chmod 600 \"$PASS_FILE\""; bad=$((bad + 1)); fi
else warn "no signing passphrase file: create $PASS_FILE yourself (mode 600). Local signed builds need it."; bad=$((bad + 1)); fi
b="$(latest_backup)"
if [[ -n "$b" ]]; then ok "key backup $(basename "$b")"; else warn "no key backup in $BACKUP_DIR: run ./scripts/keys.sh"; bad=$((bad + 1)); fi
for f in docs/release-key.asc docs/release-key.fingerprint docs/android-signing-certificate.sha256; do
  need "$f" "[[ -s '$f' ]]" "run ./scripts/keys.sh (it writes the public halves)"
done
if [[ -s docs/release-key.fingerprint ]]; then
  [[ "$(tr -d ' \n' <docs/release-key.fingerprint)" =~ ^[0-9A-F]{40}$ ]] && ok "fingerprint looks right" || { warn "docs/release-key.fingerprint isn't a 40-digit fingerprint"; bad=$((bad + 1)); }
fi
if have gh && gh auth status >/dev/null 2>&1; then
  secrets="$(gh secret list --repo "$REPO" --json name --jq '.[].name' 2>/dev/null || true)"
  miss=()
  for s in RELEASE_GPG_PRIVATE_KEY RELEASE_GPG_PASSPHRASE ANDROID_KEYSTORE_B64 ANDROID_KEYSTORE_PASSWORD ANDROID_KEY_ALIAS; do
    grep -qx "$s" <<<"$secrets" || miss+=("$s")
  done
  if (( ${#miss[@]} )); then warn "GitHub secrets missing: ${miss[*]}. release.sh builds and signs locally until ./scripts/keys.sh --publish stores them."; soft=$((soft + 1))
  else ok "all 5 signing secrets are on GitHub (the Release workflow signs)"; fi
fi

echo
(( bad )) && die "$bad problem(s) to fix, $soft optional item(s)."
ok "Ready ($soft optional item(s) missing)."
