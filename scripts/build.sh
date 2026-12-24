#!/usr/bin/env bash
# Builds FluidCamera into dist/ with the release file names.
#
#   ./scripts/build.sh [debug]               dist/FluidCamera-debug.apk (universal, debug key)
#   ./scripts/build.sh release               dist/FluidCamera.apk (universal) and
#                                            dist/FluidCamera-{arm64-v8a,armeabi-v7a,x86_64}.apk
#   ./scripts/build.sh release --official    the same, signed with the official key from the
#                                            encrypted backup (opened into a private folder in
#                                            memory, wiped when the build ends)
#   ./scripts/build.sh fdroid                dist/FluidCamera-fdroid.apk: one APK built the way
#                                            F-Droid builds it (-Pfdroid=true: no INTERNET
#                                            permission, no updater)
#   ./scripts/build.sh linux                 dist/FluidCamera-Linux-<arch>.deb, .AppImage and .tar.gz, built in a
#                                            container (add --official to sign the program with the release key)
#
# In CI (ANDROID_KEYSTORE_PATH already set, plus ANDROID_KEYSTORE_PASSWORD or
# ANDROID_KEYSTORE_PASSWORD_FILE) a release build is signed with that keystore; --official isn't needed.
# Without a keystore, release builds are signed with the debug key (they install, but aren't official).
# Every APK is checked with apksigner; official builds must match docs/android-signing-certificate.sha256.
. "$(dirname "$0")/_lib.sh"
kind=debug; official=0
for a in "$@"; do
  case "$a" in
    debug|release|fdroid|linux) kind="$a" ;;
    --official) official=1 ;;
    -h|--help) usage; exit 0 ;;
    *) die "Unknown option: $a (see --help)" ;;
  esac
done
(( official )) && [[ "$kind" != release && "$kind" != linux ]] && die "--official goes with release and linux builds only."
v="$(version)"

if [[ "$kind" == linux ]]; then
  step "Linux build $v"
  mkdir -p dist
  in_linux 'cargo build --locked --release -p fluidcamera && mkdir -p packaging/linux/out && cp "${FC_TARGET:-target}/release/fluidcamera" packaging/linux/out/'
  sig=""
  if (( official )); then
    # The app shows "Matches the official FluidCamera key" after checking this signature of itself.
    private_workdir
    mkdir -m 700 "$WORK/gnupg"; key="$WORK/key.asc"; pass="$WORK/pass"
    if [[ -n "${RELEASE_GPG_PRIVATE_KEY:-}" ]]; then printf '%s\n' "$RELEASE_GPG_PRIVATE_KEY" >"$key"; printf '%s' "${RELEASE_GPG_PASSPHRASE:-}" >"$pass"
    else open_backup; key="$WORK/keys/release-key-SECRET.asc"; pass="$WORK/keys/gpg-passphrase.txt"; fi
    sig=packaging/linux/out/fluidcamera.asc; rm -f "$sig"
    sign() { gpg --homedir "$WORK/gnupg" --batch --quiet --yes --pinentry-mode loopback --passphrase-file "$pass" "$@"; }
    sign --import "$key" 2>/dev/null || die "Couldn't import the release key."
    sign --local-user "$(tr -d ' \n' <docs/release-key.fingerprint)" --armor --detach-sign --output "$sig" packaging/linux/out/fluidcamera || die "Signing failed."
    ok "the program is signed with the release key"
  fi
  rm -f dist/FluidCamera-Linux-*
  in_linux "packaging/linux/package.sh packaging/linux/out/fluidcamera dist $sig" | grep Linux
  ok "linux build $v done"
  exit 0
fi

if (( official )) && [[ -z "${ANDROID_KEYSTORE_PATH:-}" ]]; then
  step "Opening the official signing key"
  private_workdir
  open_backup
  [[ -f "$WORK/keys/android-release.p12" ]] || die "The backup has no android-release.p12."
  export ANDROID_KEYSTORE_PATH="$WORK/keys/android-release.p12"
  export ANDROID_KEYSTORE_PASSWORD_FILE="$WORK/keys/android-keystore-password.txt"
  unset ANDROID_KEYSTORE_PASSWORD
  ok "keystore ready (in memory, wiped afterwards)"
fi
[[ -n "${ANDROID_KEYSTORE_PATH:-}" ]] && official=1
if (( official )); then
  [[ -f "$ANDROID_KEYSTORE_PATH" ]] || die "ANDROID_KEYSTORE_PATH points at a missing file."
  [[ -n "${ANDROID_KEYSTORE_PASSWORD:-}" || -f "${ANDROID_KEYSTORE_PASSWORD_FILE:-/nonexistent}" ]] || die "Set ANDROID_KEYSTORE_PASSWORD or ANDROID_KEYSTORE_PASSWORD_FILE."
fi

mkdir -p dist
rm -f dist/FluidCamera*.apk
case "$kind" in
  debug)
    step "Debug build $v"
    run ./gradlew --console=plain -q :app:assembleDebug
    cp app/build/outputs/apk/debug/app-universal-debug.apk dist/FluidCamera-debug.apk 2>/dev/null \
      || cp "$(ls app/build/outputs/apk/debug/*.apk | head -1)" dist/FluidCamera-debug.apk ;;
  release)
    step "Release build $v$( (( official )) && echo ", official key")"
    rm -rf app/build/outputs/apk/release
    run ./gradlew --console=plain -q :app:assembleRelease
    o=app/build/outputs/apk/release
    cp "$o/app-universal-release.apk" dist/FluidCamera.apk
    for abi in arm64-v8a armeabi-v7a x86_64; do cp "$o/app-$abi-release.apk" "dist/FluidCamera-$abi.apk"; done ;;
  fdroid)
    step "F-Droid style build $v"
    rm -rf app/build/outputs/apk/release
    run ./gradlew --console=plain -q :app:assembleRelease -Pfdroid=true
    f="$(ls app/build/outputs/apk/release/*.apk | head -1)"; [[ -n "$f" ]] || die "No APK was built."
    cp "$f" dist/FluidCamera-fdroid.apk ;;
esac

step "Checking signatures"
apksigner="$(build_tool apksigner)"; [[ -x "$apksigner" ]] || die "apksigner not found; run ./scripts/setup.sh"
want="$(tr -d ': \n' <docs/android-signing-certificate.sha256 | tr 'a-f' 'A-F')"
for f in dist/FluidCamera*.apk; do
  certs="$("$apksigner" verify --print-certs "$f" 2>&1)" || { echo "$certs" >&2; die "$f: signature doesn't verify"; }
  got="$(awk -F': ' '/certificate SHA-256 digest/ {print $NF; exit}' <<<"$certs" | tr -d ':' | tr 'a-f' 'A-F')"
  if (( official )); then
    [[ "$got" == "$want" ]] || die "$f is signed with $got, not the official certificate ($want)."
    ok "$(basename "$f"): official certificate"
  else
    [[ "$got" == "$want" ]] && ok "$(basename "$f"): official certificate" || ok "$(basename "$f"): verifies (debug key, not official)"
  fi
done

step "dist/"
for f in dist/FluidCamera*.apk; do
  printf '  %-32s %6.1f MB\n' "$(basename "$f")" "$(awk -v b="$(wc -c <"$f")" 'BEGIN {print b / 1048576}')"
done
ok "$kind build $v done"
