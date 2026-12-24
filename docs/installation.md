# Installing FluidCamera

FluidCamera runs on **Android 10 or newer** (without Google Play Services) on [Linux](#linux) and on [Windows 10 and 11](#windows).

## Direct download (GitHub Releases)

Every release has the same file names, so these links always point at the newest version:

| File | For |
|---|---|
| [FluidCamera-arm64-v8a.apk](https://github.com/Lin8x/FluidCamera/releases/latest/download/FluidCamera-arm64-v8a.apk) | Almost every phone from the last several years. **Pick this one if you're not sure.** |
| [FluidCamera-armeabi-v7a.apk](https://github.com/Lin8x/FluidCamera/releases/latest/download/FluidCamera-armeabi-v7a.apk) | Older or low-end phones with a 32-bit processor |
| [FluidCamera-x86_64.apk](https://github.com/Lin8x/FluidCamera/releases/latest/download/FluidCamera-x86_64.apk) | Emulators, and Chromebooks with Intel or AMD processors |
| [FluidCamera.apk](https://github.com/Lin8x/FluidCamera/releases/latest/download/FluidCamera.apk) | Universal: works on all of the above, but is bigger |

1. Download the APK on your phone.
2. Open it. The first time, Android asks you to allow your browser or file manager to install apps. Allow it, then go back.
3. Tap **Install**.

If Android says the app isn't compatible with your phone, take the universal `FluidCamera.apk`.
After that, FluidCamera's own updater always downloads the right file for your phone.

Other files in each release:

- `SHA256SUMS` and `SHA256SUMS.asc`: checksums and their signature, to [verify your download](verify.md)
- `latest.json`: the version, date and checksums in a form scripts can read

Older versions are on the [releases page](https://github.com/Lin8x/FluidCamera/releases).

## Obtainium

[Obtainium](https://github.com/ImranR98/Obtainium) installs apps straight from GitHub releases
and keeps them updated.

1. Install Obtainium.
2. Tap **Add App**, paste `https://github.com/Lin8x/FluidCamera` and tap **Add**.
3. Install FluidCamera from Obtainium's list.

FluidCamera's release layout already works with Obtainium: the APKs are named by processor type
(`FluidCamera-arm64-v8a.apk` and so on), so Obtainium picks the one for your phone without any
extra settings. Leave "Include pre-releases" off unless you want beta versions.

FluidCamera notices that Obtainium installed it and leaves updates to Obtainium (Settings › About
and updates says so).

## F-Droid

Coming soon. Everything F-Droid needs is in this repository:

- `metadata/io.github.lin8x.fluidcamera.yml`: the build recipe for F-Droid's list of apps (fdroiddata)
- `fastlane/metadata/android/en-US/`: the name, descriptions and changelogs F-Droid shows
- the `fdroid` build flag (`./gradlew assembleRelease -Pfdroid=true`): one APK with no network
  permission and no built-in updater, since F-Droid handles updates

Until FluidCamera is in F-Droid, use Obtainium or the direct download.

## Linux

See the [README](../README.md#linux) for which one to pick.

- **.deb:** `sudo apt install ./FluidCamera-Linux-amd64.deb`. Remove it with `sudo apt remove fluidcamera`.
- **AppImage:** make it executable (`chmod +x FluidCamera-Linux-amd64.AppImage`) and open it.
- **Tarball:** unpack it anywhere and run `FluidCamera/bin/fluidcamera`.
- **install.sh:** installs the tarball for your user with a menu entry, after checking its signature.

Removing FluidCamera never deletes captures. Settings are in `~/.config/fluidcamera`.

## Windows

See the [README](../README.md#windows) for which file to pick.

- **Installer (`FluidCamera-Windows-x64.exe`):** installs to `%LOCALAPPDATA%\Programs\FluidCamera` for you alone, with a Start menu entry. No administrator rights. For a silent install: `FluidCamera-Windows-x64.exe /VERYSILENT`.
- **Zip:** unpack it anywhere and open `FluidCamera.exe`. It needs nothing installed; delete the folder to remove it.
- **install.ps1:** downloads the installer, checks its checksum (and the release signature, if you have GnuPG or Git for Windows), and runs it. Run it again to update.

SmartScreen warns about an unknown publisher the first time, because there's no paid signing certificate. Choose **More info**, then **Run anyway**.

If the camera stays dark, check that Windows Settings › Privacy & security › Camera allows desktop apps to use it.

Removing FluidCamera never deletes captures. Settings are in `%APPDATA%\fluidcamera`.

## Moving between install types

Copies from GitHub, Obtainium and F-Droid's reproducible build are all signed with the same
official key, so they update each other. A copy you built yourself, or one F-Droid signs with its
own key, has a different signature: Android won't install one over the other. To switch, move any
private background captures to the gallery, uninstall, then install the other copy.

## Uninstalling

Long-press FluidCamera's icon and choose **Uninstall**, or open Android Settings › Apps ›
FluidCamera › Uninstall. Uninstalling deletes everything in FluidCamera's private storage,
including background captures you haven't moved. Photos and videos in the gallery
(`DCIM/FluidCamera`), on an SD card or in a folder you picked stay where they are.
