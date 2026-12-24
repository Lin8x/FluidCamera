#!/usr/bin/env bash
# Measures FluidCamera's performance on a connected phone or emulator and checks it against the targets.
#
#   ./scripts/bench.sh            all of it (Android is the only platform)
#   ./scripts/bench.sh android    the same
#   ./scripts/bench.sh linux      the Linux app with a made-up 1080p camera: start to live picture, processor use, memory,
#                                 package sizes. On this computer's own screen if it has Qt (a window opens for half a
#                                 minute), otherwise in the build container without a GPU. Saves bench/results/linux.json
#   ./scripts/bench.sh profile    regenerate the Baseline Profile (app/src/release/generated/baselineProfiles)
#   ./scripts/bench.sh --no-run   only re-check the numbers already in bench/results/latest.json
#
# Measures with Jetpack Macrobenchmark (baselineprofile/): cold and warm start to the first frame, frame timing
# (CPU time per frame, P50 and P90) while zooming and switching modes, memory (private RSS) after a session, plus the size
# of each release APK. Saves bench/results/latest.json and fails if any number is more than 20% worse than its
# target in bench/targets.json or than the last release (bench/results/v<version>.json, saved by release.sh).
# Emulator numbers are a guide only: real phones start faster and draw with the GPU.
. "$(dirname "$0")/_lib.sh"
mode="${1:-android}"
case "$mode" in -h|--help) usage; exit 0 ;; android|linux|profile|--no-run) ;; *) die "Unknown option $mode (see --help)" ;; esac
have jq || die "bench.sh needs jq."
if [[ "$mode" == linux ]]; then
  out=bench/results/linux.json
  step "Building"
  in_linux 'cargo build --locked -q --release -p fluidcamera --features testing 2>/dev/null && mkdir -p packaging/linux/out && cp "${FC_TARGET:-target}/release/fluidcamera" packaging/linux/out/fluidcamera-bench' || die "the build failed"
  exe="$ROOT/packaging/linux/out/fluidcamera-bench"
  step "Measuring"
  if [[ -n "${DISPLAY:-}" && -z "${CI:-}" ]] && ! ldd "$exe" | grep -q 'not found'; then where="screen"; res="$(python3 linux/tests/bench.py "$exe")"
  else where="container, no GPU"; res="$(in_linux "linux/tests/run.sh linux/tests/bench.py /src/packaging/linux/out/fluidcamera-bench" | tail -1)"; fi
  size() { [[ -f "$1" ]] && stat -c %s "$1" | awk '{printf "%.1f", $1 / 1048576}' || echo null; }
  jq -n --argjson r "$res" --arg v "$(version)" --arg c "$(git rev-parse --short HEAD)" --arg w "$where" --argjson deb "$(size dist/FluidCamera-Linux-amd64.deb)" --argjson app "$(size dist/FluidCamera-Linux-amd64.AppImage)" \
    '{version: $v, commit: $c, date: (now | todate), where: $w} + $r + {deb_mb: $deb, appimage_mb: $app}' >"$out"
  fail=0
  for k in $(jq -r '.linux | keys_unsorted[]' bench/targets.json); do
    v="$(jq -r ".$k // empty" "$out")"; t="$(jq -r ".linux.$k" bench/targets.json)"
    [[ -n "$v" ]] || { warn "$k: not measured"; continue; }
    # Without a GPU the processor draws the picture, so only the start and the idle use can be compared.
    if [[ "$where" != screen && "$k" =~ preview|recording|memory ]]; then warn "$k = $v (drawn without a GPU, not compared)"; continue; fi
    if awk -v v="$v" -v t="$t" 'BEGIN{exit !(v > t * 1.2)}'; then echo "${R}✗${N} $k = $v (target $t)"; fail=1; else ok "$k = $v (target $t)"; fi
  done
  (( fail == 0 )) || die "Performance got worse. See docs/performance.md."
  ok "Within the limits. Saved $out"
  exit 0
fi
out=bench/results/latest.json

if [[ "$mode" == profile ]]; then
  "$(adb_bin)" get-state >/dev/null 2>&1 || die "Connect a phone or start an emulator first."
  run ./gradlew --no-daemon -q :app:generateBaselineProfile
  ok "Baseline Profile updated: app/src/release/generated/baselineProfiles/. Commit it."
  exit 0
fi

if [[ "$mode" != --no-run ]]; then
  "$(adb_bin)" get-state >/dev/null 2>&1 || die "Connect a phone or start an emulator first (benchmarks run on a device)."
  step "Building the release APKs"
  run ./gradlew --no-daemon -q :app:assembleRelease
  step "Running Macrobenchmark (a few minutes)"
  rm -rf baselineprofile/build/outputs/connected_android_test_additional_output
  run ./gradlew --no-daemon -q :baselineprofile:connectedBenchmarkReleaseAndroidTest \
    -Pandroid.testInstrumentationRunnerArguments.class=io.github.lin8x.fluidcamera.baselineprofile.Benchmarks
  json="$(find baselineprofile/build/outputs/connected_android_test_additional_output -name '*benchmarkData.json' | head -n1)"
  [[ -n "$json" ]] || die "Macrobenchmark wrote no results."
  device="$("$(adb_bin)" shell getprop ro.product.model | tr -d '\r') (API $("$(adb_bin)" shell getprop ro.build.version.sdk | tr -d '\r'))"
  emu=false; [[ "$("$(adb_bin)" shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]] && emu=true
  apk_mb="$(for f in app/build/outputs/apk/release/app-{arm64-v8a,armeabi-v7a,x86_64}-release.apk; do stat -c %s "$f"; done | sort -n | tail -1 | awk '{printf "%.2f", $1/1048576}')"
  uni_mb="$(stat -c %s app/build/outputs/apk/release/app-universal-release.apk | awk '{printf "%.2f", $1/1048576}')"
  jq --arg device "$device" --argjson emu "$emu" --argjson apk "$apk_mb" --argjson uni "$uni_mb" --arg v "$(version)" --arg commit "$(git rev-parse --short HEAD 2>/dev/null || echo none)" '
    def b(n): .benchmarks[] | select(.name == n) | .metrics;
    def med(m; k): (m[k].median // null);
    {version: $v, commit: $commit, date: (now | todate), device: $device, emulator: $emu,
     cold_start_ms: (med(b("coldStartup"); "timeToInitialDisplayMs") | round),
     warm_start_ms: (med(b("warmStartup"); "timeToInitialDisplayMs") | round),
     frame_cpu_p50_ms: ((.benchmarks[] | select(.name == "everydayFrames") | .sampledMetrics.frameDurationCpuMs.P50) // null | if . then (. * 10 | round) / 10 else . end),
     frame_cpu_p90_ms: ((.benchmarks[] | select(.name == "everydayFrames") | .sampledMetrics.frameDurationCpuMs.P90) // null | if . then (. * 10 | round) / 10 else . end),
     frame_cpu_p99_ms: ((.benchmarks[] | select(.name == "everydayFrames") | .sampledMetrics.frameDurationCpuMs.P99) // null | if . then (. * 10 | round) / 10 else . end),
     memory_mb: ((b("everydayFrames").memoryRssAnonLastKb.median // 0) / 1024 | (. * 10 | round) / 10),
     memory_rss_total_mb: ((b("everydayFrames").memoryRssAnonLastKb.median // 0) + (b("everydayFrames").memoryRssFileLastKb.median // 0)) / 1024 | (. * 10 | round) / 10,
     apk_mb_per_abi: $apk, apk_mb_universal: $uni}' "$json" > "$out"
fi

[[ -f "$out" ]] || die "No results yet: run ./scripts/bench.sh"
step "Results ($(jq -r .device "$out")$(jq -r 'if .emulator then ", emulator" else "" end' "$out"))"
# An exception the maintainer accepted for one release: bench/exceptions/<version>.json names one number, the
# highest value accepted for it, and who accepted it when. It counts only while release.sh makes exactly that version.
exc="bench/exceptions/${FLUIDCAMERA_RELEASING:-none}.json"
last="$(ls bench/results/v*.json 2>/dev/null | sort -V | tail -1 || true)"
fail=0
for k in cold_start_ms warm_start_ms frame_cpu_p50_ms frame_cpu_p90_ms memory_mb apk_mb_per_abi; do
  v="$(jq -r ".$k // empty" "$out")"; t="$(jq -r ".$k" bench/targets.json)"
  [[ -n "$v" ]] || { warn "$k: not measured"; continue; }
  limit="$(awk -v t="$t" 'BEGIN{print t*1.2}')"
  prev=""; [[ -n "$last" ]] && prev="$(jq -r ".$k // empty" "$last")"
  line="$k = $v (target $t${prev:+, last release $prev})"
  if awk -v v="$v" -v l="$limit" 'BEGIN{exit !(v>l)}' && [[ -f "$exc" && "$(jq -r .metric "$exc")" == "$k" ]] \
    && awk -v v="$v" -v c="$(jq -r .accepted_up_to "$exc")" 'BEGIN{exit !(v<=c)}'; then
    warn "$line: OVER THE LIMIT, accepted for $FLUIDCAMERA_RELEASING only, up to $(jq -r .accepted_up_to "$exc") ($exc)"
  elif awk -v v="$v" -v l="$limit" 'BEGIN{exit !(v>l)}'; then echo "${R}✗${N} $line: more than 20% over the target"; fail=1
  elif [[ -n "$prev" ]] && awk -v v="$v" -v p="$prev" 'BEGIN{exit !(v>p*1.2)}'; then echo "${R}✗${N} $line: more than 20% worse than the last release"; fail=1
  else ok "$line"; fi
done
(( fail == 0 )) || die "Performance got worse. See docs/performance.md."
ok "Within the limits. Saved $out"
