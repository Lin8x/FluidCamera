# Building FluidCamera

## What you need

- **JDK 17 or newer** (the build targets Java 17)
- **The Android SDK** with platform 37.2 (`platforms;android-37.2`), build-tools 36.0.0 and
  platform-tools
- Linux or macOS for the scripts (Windows works through WSL, or with Android Studio and `gradlew.bat`)

`./scripts/setup.sh` gets all of it without sudo: it uses your JDK if it's new enough (otherwise
it downloads Temurin 17 into `~/.local/jdk-17`), installs the SDK packages, writes
`local.properties`, and checks the release tools (jq, gpg, gh, git-cliff).
`./scripts/doctor.sh` then checks everything and suggests fixes.

Android Studio works too: open the folder and run the `app` configuration.

## Builds

```sh
./scripts/build.sh                    # debug: dist/FluidCamera-debug.apk
./scripts/build.sh release            # dist/FluidCamera.apk and FluidCamera-<abi>.apk
./scripts/build.sh fdroid             # dist/FluidCamera-fdroid.apk, built the way F-Droid builds it
./scripts/build.sh release --official # maintainer only: signed with the official key
```

Release builds make one APK per processor type (`arm64-v8a`, `armeabi-v7a`, `x86_64`) plus a
universal one, with R8 and resource shrinking and the Baseline Profile. Without the official key
they're signed with your debug key: they install fine, but can't update an official copy, and
About says the copy isn't official. `build.sh` checks every APK with `apksigner` and prints the sizes.

The plain Gradle commands work too:

```sh
./gradlew assembleDebug
./gradlew assembleRelease            # app/build/outputs/apk/release/app-<abi>-release.apk
./gradlew assembleRelease -Pfdroid=true
```

### Signing

Release builds are signed with the official key when `ANDROID_KEYSTORE_PATH` is set, together with
`ANDROID_KEYSTORE_PASSWORD` or `ANDROID_KEYSTORE_PASSWORD_FILE` (and optionally
`ANDROID_KEY_ALIAS`, default `fluidcamera`). The Release workflow sets these from GitHub secrets.
On the maintainer's machine, `--official` opens the encrypted key backup into a private folder in
memory for the build and wipes it afterwards.

## The F-Droid build

`-Pfdroid=true` makes the build F-Droid wants:

- a single APK (no per-processor split; F-Droid makes its own)
- no `INTERNET`, `ACCESS_NETWORK_STATE` or `REQUEST_INSTALL_PACKAGES` permission
  (`app/src/fdroid/AndroidManifest.xml`)
- no in-app updater: About says updates come from F-Droid
- no Google Play dependency metadata in the APK

The F-Droid recipe is `metadata/io.github.lin8x.fluidcamera.yml`; the store texts are in
`fastlane/metadata/android/en-US/`.

## Reproducible builds

The goal is that anyone can rebuild a release and get the same APK contents as the official one
(only the signature differs). What helps:

- the version comes only from `VERSION`; nothing depends on the build time or machine
- dependency versions are pinned in the build files; the Gradle wrapper is pinned and checked in
- the dependency metadata block AGP normally adds is turned off (`dependenciesInfo`)
- build with the same JDK major version (17) and the same build-tools as the release workflow

To compare, build the tag (`git checkout v0.1.0 && ./scripts/build.sh release`), then compare
your APK with the official one using `apksigner verify --print-certs` (different) and a tool like
[diffoscope](https://diffoscope.org/) or `unzip -l` on both (the contents should match apart from
`META-INF` signature files). Reproducibility hasn't been fully verified yet; reports are welcome.

## Tests and checks

```sh
./scripts/test.sh            # unit tests and script checks
./scripts/test.sh --device   # plus on-device tests and a smoke test (phone or emulator)
./scripts/lint.sh            # Android lint, bash -n and shellcheck
./scripts/bench.sh           # performance, see performance.md
```

## The Linux app

The Linux app is two Rust crates in one workspace, apart from the Android build:

- `core/`: cameras, recording, photos, scanning, the lock and updates, on GStreamer. It has no user interface and talks JSON, so other platforms can use it later.
- `linux/`: the Qt Quick window (`qml/`), a small C++ part for the GPU preview and the clipboard (`cpp/`), and [cxx-qt](https://github.com/KDAB/cxx-qt) between them. Window sizes are named once, in `linux/qml/Layout.js`.

You need Docker and [Rust](https://rustup.rs). Everything else is in the container from `packaging/linux/Dockerfile`:

```sh
./scripts/build.sh linux     # dist/FluidCamera-Linux-amd64.deb, .AppImage and .tar.gz
./scripts/test.sh linux      # core tests, and the real window driven through every shape
./scripts/lint.sh linux      # cargo fmt, clippy, QML syntax
./scripts/bench.sh linux     # speed, memory and size
./scripts/dev.sh linux --demo   # run it here with made-up cameras (needs Qt and GStreamer developer packages)
```

Packages are built on Ubuntu 24.04 (Qt 6.4, GStreamer 1.24) so they run there and on newer systems. Tests use made-up cameras from `FLUIDCAMERA_TEST_CAMERAS` (see `core/src/devices.rs`); no real camera is opened.

The preview takes frames from GStreamer's `appsink` and converts the colours in a shader (`linux/shaders/`). Without a working GPU the picture is drawn by the processor instead.

## The Windows app

The same two crates, with Windows' own cameras, notifications and shortcuts in `core/src/windows.rs`. Build it on Windows with Visual Studio's Build Tools, Rust, Python 3, [Inno Setup](https://jrsoftware.org/isinfo.php), and Qt 6 for MSVC with its Qt Shader Tools module, from an "x64 Native Tools" prompt:

```powershell
scripts\windows.ps1 build     # dist\FluidCamera-Windows-x64.exe and .zip
scripts\windows.ps1 core      # core tests
scripts\windows.ps1 window    # the real window driven through every shape
scripts\windows.ps1 lint      # clippy
```

GStreamer comes from its official packages on PyPI, pinned by checksum in `packaging/windows/gstreamer.txt`; `packaging/windows/gstreamer.py` keeps only the parts the app uses. The Windows workflow on GitHub runs the same script.

## Other scripts

| Script | Does |
|---|---|
| `dev.sh` | installs and opens the debug app; `--logcat` follows its log |
| `format.sh` | trims trailing whitespace and fixes file endings |
| `clean.sh` | removes build output (`--all` also Gradle's caches) |
| `version.sh` | prints or sets `VERSION`; `--bump` takes the next version from the commits |
| `status.sh` | where everything stands: local, main on GitHub, the latest release |
| `mockup-status.sh` | whether the UI mockups still match the app |
| `verify.sh` | checks release files against the official keys |
| `update-deps.sh` | updates dependencies, tests them and commits what passes |
| `release.sh` | the maintainer's release flow |

Every script prints its help with `-h`.
