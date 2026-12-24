#!/usr/bin/env bash
# Runs the tests.
#
#   ./scripts/test.sh            JVM unit tests (./gradlew testDebugUnitTest) and the script checks
#   ./scripts/test.sh --device   also, on the connected phone or emulator:
#                                  - the instrumented tests (./gradlew :app:connectedDebugAndroidTest)
#                                  - a smoke test: builds the release APK, installs the one for the
#                                    device's processor, grants the camera permissions, opens
#                                    MainActivity, checks it is the resumed activity
#                                    (adb shell dumpsys activity activities) and saves a screenshot
#                                    in build/smoke/
#   ./scripts/test.sh linux      only the Linux app: the core's tests (made-up cameras and sound, on a D-Bus of
#                                their own) and the window tests: every shape from the mockup, resizing,
#                                keyboard, background capture, closing while recording. Screenshots of each
#                                shape go to build/shapes/
# With several devices attached: ANDROID_SERIAL=<serial> ./scripts/test.sh --device
. "$(dirname "$0")/_lib.sh"
device=0; linux=0
for a in "$@"; do
  case "$a" in --device) device=1 ;; linux) linux=1 ;; -h|--help) usage; exit 0 ;; *) die "Unknown option: $a (see --help)" ;; esac
done

if (( linux )); then
  step "Linux: core tests"
  log=target/linux-tests.log; mkdir -p target
  if in_linux 'dbus-run-session -- cargo test --locked --workspace' >"$log" 2>&1; then grep '^test result: ok. [1-9]' "$log"
  else tail -80 "$log"; die "core tests failed"; fi
  step "Linux: window tests"
  in_linux 'cargo build --locked -q -p fluidcamera --features testing 2>/dev/null && linux/tests/run.sh linux/tests/zoom_limits.py "${FC_TARGET:-target}/debug/fluidcamera" && linux/tests/run.sh linux/tests/window.py "${FC_TARGET:-target}/debug/fluidcamera" build/shapes' || die "window tests failed"
  ok "Linux tests passed"
  exit 0
fi

step "Unit tests"
run ./gradlew --console=plain -q testDebugUnitTest
t=0; f=0
for x in app/build/test-results/testDebugUnitTest/*.xml; do
  [[ -f "$x" ]] || continue
  t=$((t + $(sed -nE 's/.*<testsuite[^>]* tests="([0-9]+)".*/\1/p' "$x" | head -1)))
  f=$((f + $(sed -nE 's/.*<testsuite[^>]* failures="([0-9]+)".*/\1/p' "$x" | head -1)))
done
ok "unit tests passed ($t tests, $f failed)"

step "Script checks"
./scripts/lint.sh --scripts >/dev/null || die "the scripts have problems: ./scripts/lint.sh --scripts"
[[ "$(./scripts/version.sh)" =~ ^[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.]+)?$ ]] || die "VERSION isn't a version"
if have jq; then
  ./scripts/mockup-status.sh --json | jq -e 'type == "array"' >/dev/null || die "mockup-status.sh --json isn't valid JSON"
  ./scripts/status.sh --no-fetch --offline --json | jq -e '.local.version' >/dev/null || die "status.sh --json isn't valid JSON"
fi
ok "scripts"

(( device )) || exit 0

adb="$(adb_bin)"; [[ -x "$adb" ]] || die "adb not found; run ./scripts/setup.sh"
[[ "$("$adb" devices | awk 'NR>1 && $2=="device"' | wc -l)" -ge 1 ]] || die "No phone or emulator attached (needed for --device)."

step "Instrumented tests"
run ./gradlew --console=plain -q :app:connectedDebugAndroidTest
ok "instrumented tests passed"

step "Smoke test: release APK on $("$adb" shell getprop ro.product.model | tr -d '\r')"
run ./gradlew --console=plain -q :app:assembleRelease
abi="$("$adb" shell getprop ro.product.cpu.abi | tr -d '\r')"
apk="app/build/outputs/apk/release/app-$abi-release.apk"
[[ -f "$apk" ]] || apk=app/build/outputs/apk/release/app-universal-release.apk
[[ -f "$apk" ]] || die "No release APK in app/build/outputs/apk/release/"
if ! out="$("$adb" install -r "$apk" 2>&1)"; then
  echo "$out" >&2
  grep -q UPDATE_INCOMPATIBLE <<<"$out" && die "The phone has FluidCamera signed with another key. Uninstall it first (this deletes its data): $adb uninstall $APP_ID"
  die "adb install failed."
fi
ok "installed $(basename "$apk")"
for p in CAMERA RECORD_AUDIO POST_NOTIFICATIONS; do "$adb" shell pm grant "$APP_ID" "android.permission.$p" >/dev/null 2>&1 || true; done
"$adb" shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1 || true
"$adb" shell wm dismiss-keyguard >/dev/null 2>&1 || true
"$adb" shell am force-stop "$APP_ID"
run "$adb" shell am start -W -n "$APP_ID/.MainActivity" | sed -n 's/^\(TotalTime\|WaitTime\):/  &/p'
resumed=""
for _ in $(seq 1 20); do
  resumed="$("$adb" shell dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity|ResumedActivity:' | head -1 | tr -d '\r')"
  grep -q "$APP_ID/.MainActivity" <<<"$resumed" && break
  sleep 0.5
done
grep -q "$APP_ID/.MainActivity" <<<"$resumed" || die "MainActivity isn't the resumed activity (got: ${resumed:-nothing}). Crash log: $adb logcat -b crash -d"
ok "MainActivity is resumed"
sleep 2
mkdir -p build/smoke
shot="build/smoke/$(date +%Y%m%d-%H%M%S)-$abi.png"
"$adb" exec-out screencap -p >"$shot"
[[ -s "$shot" ]] && ok "screenshot: $shot" || warn "couldn't take a screenshot"
"$adb" shell pidof "$APP_ID" >/dev/null || die "The app stopped after starting. Crash log: $adb logcat -b crash -d"
ok "Smoke test passed"
