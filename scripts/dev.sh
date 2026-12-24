#!/usr/bin/env bash
# Day-to-day loop: builds the debug app, installs it on the connected phone or emulator and opens it.
#
#   ./scripts/dev.sh            ./gradlew installDebug, then start MainActivity
#   ./scripts/dev.sh --logcat   the same, then follow the app's log (Ctrl+C stops the log)
#   ./scripts/dev.sh linux      build and run the Linux app on this computer (needs the packages from
#                               packaging/linux/Dockerfile, a Rust toolchain, and a webcam or --demo)
#   ./scripts/dev.sh linux --demo   the same with two made-up cameras
#
# There is no command-line hot reload for Android. For instant UI changes, open the project in
# Android Studio and use Compose Live Edit (Run the app, then edit a @Composable: it updates on the
# phone as you type) and the Compose previews. Run this script again for everything else.
# With several devices attached, pick one: ANDROID_SERIAL=<serial> ./scripts/dev.sh
. "$(dirname "$0")/_lib.sh"
if [[ "${1:-}" == linux ]]; then
  pkg-config --exists Qt6Quick gstreamer-app-1.0 2>/dev/null || die "Qt or GStreamer developer packages are missing; see packaging/linux/Dockerfile"
  if [[ "${2:-}" == --demo ]]; then
    export FLUIDCAMERA_TEST_CAMERAS="Laptop webcam|Built in · 1080p at 30|$ROOT/linux/tests/scene-room.png|1920x1080@30;Desk camera|USB · 4K at 30, 1080p at 120|$ROOT/linux/tests/scene-desk.png|3840x2160@30,1920x1080@120"
  fi
  run cargo run -p fluidcamera
  exit 0
fi
logcat=0
for a in "$@"; do
  case "$a" in --logcat) logcat=1 ;; -h|--help) usage; exit 0 ;; *) die "Unknown option: $a (see --help)" ;; esac
done
adb="$(adb_bin)"; [[ -x "$adb" ]] || die "adb not found; run ./scripts/setup.sh"
n="$("$adb" devices | awk 'NR>1 && $2=="device"' | wc -l | tr -d ' ')"
(( n >= 1 )) || die "No phone or emulator. Plug in a phone with USB debugging on, or start an emulator: $(sdk_dir)/emulator/emulator -avd <name>"
(( n == 1 )) || [[ -n "${ANDROID_SERIAL:-}" ]] || die "$n devices attached. Pick one: ANDROID_SERIAL=<serial> ./scripts/dev.sh  ($("$adb" devices | awk 'NR>1 && $2=="device" {print $1}' | paste -sd' ' -))"

step "Building and installing the debug app"
run ./gradlew --console=plain -q installDebug
run "$adb" shell am start -W -n "$APP_ID/.MainActivity" >/dev/null
ok "FluidCamera is open on $("$adb" shell getprop ro.product.model | tr -d '\r')"
if (( logcat )); then
  pid=""
  for _ in 1 2 3 4 5 6 7 8 9 10; do pid="$("$adb" shell pidof "$APP_ID" 2>/dev/null | tr -d '\r')"; [[ -n "$pid" ]] && break; sleep 0.5; done
  [[ -n "$pid" ]] || die "The app isn't running (it may have crashed): $adb logcat -b crash -d"
  step "Log of pid $pid. Ctrl+C to stop."
  exec "$adb" logcat --pid="$pid" -v color
fi
