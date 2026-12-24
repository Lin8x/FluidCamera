# Performance

A camera has to be quick: the moment is gone if the app is slow to open or the shutter lags.
These are FluidCamera's limits. They're measured, not wishes.

## Targets

| What | Target |
|---|---|
| Cold start (tap the icon → live viewfinder) | under about 1 second on a mid-range phone |
| Warm start (from the background) | almost instant |
| Smoothness | a steady 60 fps, or the screen's rate (90/120 Hz); no dropped frames while zooming, switching modes or scrolling the review screen |
| UI thread | no single piece of work over about 16 ms |
| Idle | about 0% CPU and no GPU work when nothing on screen changes; no timers, animations or polling in the background |
| Memory | under about 100 MB in normal use; still works on 1–2 GB phones |
| APK size | under about 15 MB per processor type |
| Battery | no wake locks except during background capture you started; update checks only through WorkManager, on a network |

## How it gets there

- Compose with stable, immutable state; lazy lists in the review screen; images decoded at the
  size they're shown.
- A Baseline Profile (the `baselineprofile` module) so the app's startup code is compiled ahead
  of time; R8 code shrinking and resource shrinking in release builds.
- Saving photos, writing EXIF, cropping zoom and file moves run off the UI thread.
- StrictMode in debug builds flags disk or network work on the UI thread.

## Measuring: `./scripts/bench.sh`

`./scripts/bench.sh` runs on a connected phone or emulator. It uses Jetpack Macrobenchmark (in
`baselineprofile/`) to measure:

- cold and warm startup (time to the first frame and to the live viewfinder)
- frame timing while zooming and switching modes, and in the review screen
- memory (PSS) after start and after a short session
- the size of each release APK

It compares every number with the targets above and with the last release's numbers, saves them,
and fails if any is more than 20% worse. CI runs it on an x86_64 emulator (API 34) on every push to
`main`, and `./scripts/release.sh` runs it before every release. `./scripts/bench.sh profile`
regenerates the Baseline Profile.

Emulator numbers are useful for spotting regressions, not as absolute values: real phones,
especially camera startup, differ a lot. The table below uses a real mid-range phone.

## Latest numbers

Measured with `./scripts/bench.sh` on 2026-12-09, on the Android emulator (API 36, x86_64, software
rendering). Emulator numbers are a guide: real phones start faster and draw with the GPU. No real phone
has been measured yet.

| Measurement | Target | v0.1.0 (emulator) |
|---|---|---|
| Cold start to first frame (median of 8) | < ~1 s | 618 ms |
| Warm start (median of 8) | almost instant | 57 ms |
| CPU time per frame, zooming and switching modes (P50 / P90) | < 16.7 ms | 7.7 ms / 14.1 ms |
| Memory, app's own (private RSS) after a session | < ~100 MB | 51 MB (159 MB including shared system libraries) |
| APK size, each processor type | < ~15 MB | 4.1 MB (universal 4.3 MB) |
| APK size, universal | n/a | TBD | n/a |

### Accepted exceptions

A release can go out with one number over its limit only if the maintainer accepts it for that version, in `bench/exceptions/<version>.json`. The number is still measured, reported as over the limit and capped, and every other limit applies. So far: 0.6.0 and 0.7.0 (`frame_cpu_p90_ms`, up to 41 ms on the emulator).

## Linux

Measured with `./scripts/bench.sh linux` on 2026-12-23: Kubuntu 26.04, Ryzen 5 9600X with its built-in graphics, a made-up 1080p camera at 30 frames a second. No real webcam has been measured yet.

| Measurement | Target | Result |
|---|---|---|
| Start to live picture (median of 5, made-up camera) | < 1 s | 0.2 s |
| Memory of its own with the camera on | < 100 MB | 97 MB (about 175 MB while recording) |
| Processor, camera on | < 15 % of one core | 7.5 % |
| Processor, recording 1080p (VP8, no hardware encoder) | < 60 % of one core | 22 % |
| Processor, camera off | about 0 % | 0 % |
| Package size | < 20 MB | 3.4 MB (.deb); 47 MB (AppImage, brings its own Qt) |

A real webcam adds the time it takes to open, often half a second or more.

## Windows

From the package test on GitHub's Windows Server 2025 machine on 2026-12-24, with a made-up 720p camera. It has no graphics card, so the processor draws everything there; a real PC needs less. No real PC has been measured yet.

| Measurement | Target | Result |
|---|---|---|
| Start to window | < 1 s | 0.3 s; 1 to 3 s the first time after installing |
| Memory while recording in the background | < 100 MB | 200 MB, including what stands in for the graphics card's memory |
| Installer size | < 20 MB | 29 MB (brings its own Qt, GStreamer and FFmpeg; 103 MB installed) |

## Checking it yourself

- Startup: `adb shell am start -W -n io.github.lin8x.fluidcamera/.MainActivity` prints `TotalTime`
  (force-stop the app first for a cold start).
- Memory: `adb shell dumpsys meminfo io.github.lin8x.fluidcamera`.
- Frames: Developer options › Profile HWUI rendering, or `adb shell dumpsys gfxinfo io.github.lin8x.fluidcamera`.
