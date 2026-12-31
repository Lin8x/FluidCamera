<div align="center">

<img src="docs/images/logo.svg" width="112" height="112" alt="FluidCamera logo">

# FluidCamera

**A private, fast camera for Android, Linux and Windows**

A free and open source camera that keeps your photos to yourself.<br>No Google Play Services, no accounts, no tracking, and no network use except checking for updates.

<a href="https://github.com/Lin8x/FluidCamera/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/Lin8x/FluidCamera?label=release&color=3bb85f&style=for-the-badge"></a> <a href="LICENSE"><img alt="Free and open source" src="https://img.shields.io/badge/free-open%20source-7b4fe0?style=for-the-badge"></a> <img alt="No Google, no tracking" src="https://img.shields.io/badge/no%20Google-no%20tracking-ff2d55?style=for-the-badge"><br><a href="https://github.com/Lin8x/FluidCamera/releases"><img alt="Downloads" src="https://img.shields.io/github/downloads/Lin8x/FluidCamera/total?label=downloads&style=flat-square"></a> <a href="https://github.com/Lin8x/FluidCamera/actions/workflows/ci.yml"><img alt="CI" src="https://img.shields.io/github/actions/workflow/status/Lin8x/FluidCamera/ci.yml?branch=main&label=CI&style=flat-square"></a> <a href="LICENSE"><img alt="License: Apache-2.0" src="https://img.shields.io/github/license/Lin8x/FluidCamera?style=flat-square"></a>

<br>

<a href="#android"><img src="docs/images/get-android.svg" height="56" alt="Get it for Android"></a> <a href="#linux"><img src="docs/images/get-linux.svg" height="56" alt="Get it for Linux"></a> <a href="#windows"><img src="docs/images/get-windows.svg" height="56" alt="Get it for Windows"></a><br><a href="https://github.com/Lin8x/FluidCamera/releases"><img src="docs/images/get-releases.svg" height="56" alt="All releases and downloads"></a>

</div>

<br>

<p align="center">
  <img src="docs/images/card-1.webp" width="32%" alt="A camera that just takes the picture. Lenses, zoom and modes where you expect them.">
  <img src="docs/images/card-2.webp" width="32%" alt="Take photos while you film. The small white button saves one without stopping.">
  <img src="docs/images/card-3.webp" width="32%" alt="Your location stays out of it. Photos are saved without the place or the phone model.">
  <br><sub>The app on Android, with a painted view in place of the camera picture.</sub>
</p>

<p align="center">
  <img src="docs/images/linux-wide.png" width="640" alt="FluidCamera on Linux in a wide window: tools on the left, a made-up room in the picture, modes and the shutter on the right">
  <img src="docs/images/linux-narrow.png" width="200" alt="The same window made narrow: one column with the tools on top and the shutter at the bottom">
  <br><sub>FluidCamera on Linux, with a made-up picture instead of a camera.</sub>
</p>

**Contents:** [Overview](#overview) · [Features](#features) · [Installation](#installation) ([Android](#android) · [Obtainium](#obtainium) · [F-Droid](#f-droid) · [Linux](#linux) · [Windows](#windows)) · [Updating](#updating-and-uninstalling) · [Verifying downloads](#verifying-downloads) · [Security and privacy](#security-and-privacy) · [Why I made this](#why-i-made-this) · [Building from source](#building-from-source) · [Documentation](#documentation) · [Contributing](#contributing) · [Security](#security) · [License](#license)

<br>

# Overview


A photo can carry more than the picture. Many cameras also save the spot where you stood and the phone you were holding, and that goes along with the photo to whoever you send it to.

FluidCamera saves the picture and leaves the rest out. It's still a full camera, with the lenses, zoom and video modes you'd expect.

It runs on Android 10 and newer, without Google Play Services, on Linux desktops, and on Windows 10 and 11.

<br>

# Features


<p align="center">
  <img src="docs/images/how-it-works.svg" width="600" alt="A phone takes a photo. Two labels, the place and the phone model, drop off before the photo is sent to a friend.">
</p>

This list is for Android. [Linux](#features-on-linux) and [Windows](#features-on-windows) have their own lists.

<table>
<tr>
<td width="50%" valign="top"><h3>📷 Take a photo right away</h3>It opens ready to shoot.</td>
<td width="50%" valign="top"><h3>🎥 Film and take photos</h3>Both at the same time.</td>
</tr>
<tr>
<td width="50%" valign="top"><h3>🔍 Zoom in close</h3>Up to 200× for photos.</td>
<td width="50%" valign="top"><h3>🌙 Record with the screen off</h3>Your phone always shows that it's on.</td>
</tr>
<tr>
<td width="50%" valign="top"><h3>🎛️ Take full control</h3>Set focus, light and speed by hand.</td>
<td width="50%" valign="top"><h3>🔳 Scan a code</h3>It's read on your phone.</td>
</tr>
<tr>
<td width="50%" valign="top"><h3>📍 Keep your place private</h3>Your location is never saved.</td>
<td width="50%" valign="top"><h3>🚫 No ads, no account</h3>It only goes online to look for updates.</td>
</tr>
</table>

<details>
<summary><b>See every feature</b></summary>
<br>

- **Fast.** It opens straight to the viewfinder, the shutter fires right away, and zoom moves like a real dial, with small haptic ticks.
- **Private.** It has no location permission, removes your phone's make, model and serial number from photos, and never sends anything anywhere. The only time it goes online is to check GitHub for updates (and F-Droid builds don't even do that).
- **Background capture.** It can keep recording video, or keep taking photos, with the screen off or the app closed. Android's camera indicator and notification always show while it does.
- **Open.** Apache-2.0, built from this repository, with signed releases you can check yourself.

**Taking photos and videos**
- Photo and Video switches above the shutter, each with its own sub-modes:
  - Photo: Normal, plus Night and Portrait on phones whose maker provides them (CameraX Extensions)
  - Video: Normal
  - Background, under both (see below)
- Take photos while recording video: the small button beside the shutter, or volume up
- Zoom from the widest lens (for example .5×) up to 200× for photos, with pinch, a drag dial with haptic ticks, and lens buttons. Past the camera's own maximum, FluidCamera crops. Video zooms up to the camera's own maximum.
- Flash off, auto or on, and a separate torch, with brightness control on Android 13+ phones that support it
- Dual camera: the front camera as a picture-in-picture inside your video, on phones that support recording from two cameras at once (hidden on phones that don't)
- Timer (3 s or 10 s), aspect ratio (4:3, 16:9, 1:1), tap to focus and a grid

**Background capture**
- Background video and Background photo keep running as a camera or microphone foreground service, with the screen off or the app closed
- Each has saved defaults:
  - camera: rear, front or (video) audio only, at any zoom, plus dual camera
  - quality, microphone, torch or flash
  - save to: FluidCamera's private storage (the default, hidden from the gallery), the gallery, an SD card, or any folder you pick
  - loop recording and split files (video); a photo every N seconds or on each volume-up press (photo)
  - stop after a set time, at low battery or at low storage
  - vibration or a sound when it starts and stops
  - a small floating preview you can drag around over other apps
- A Background captures screen, with Move to gallery and Move all
- Home screen widget: a Video row and a Photo row, each with start/stop and three quick controls, plus a settings button. It shows Take photo while background video runs.
- Two quick settings tiles
- An optional setting: long-press volume down on the camera screen to start background video

**Modes and tools**
- Burst: hold the shutter
- Pro: manual ISO, shutter speed, focus, white balance and exposure, with RAW (DNG) next to the JPEG where the camera offers it
- Slow motion at the fastest rate your phone records (often 240 or 120 fps), and Timelapse (one frame every 0.5 to 5 seconds)
- A QR code and barcode scanner (Photo > More), read entirely on your phone
- Night and Portrait where your phone's camera offers them

**Privacy**
- Location is never saved: FluidCamera doesn't have the location permission at all
- Phone make, model and serial number are removed from photos by default
- No Google Play Services, no network use except update checks, no accounts, ads, analytics or crash reports

**After you take it**
- A review screen: swipe through FluidCamera's photos and videos, share, see details, or delete (to the system trash)
- Edit hands the photo to your editor app, with a default editor you choose in Settings

**Updates and trust**
- In-app updates from GitHub Releases, like FluidMessages: FluidCamera checks once a day when you open it (stable or beta), asks once per new version with what's new, downloads it with a progress bar, checks the download against the signed SHA256SUMS, GitHub's checksum and the official signing certificate, then Android asks you to confirm. It never interrupts a recording or background capture
- Installed through F-Droid or Obtainium? It hands updates to that app instead
- About shows whether your copy is signed with the official FluidCamera key

**Languages**
- English for now, with everything ready for translations ([docs/translating.md](docs/translating.md))

### Features on Linux

- Any webcam or capture card, found as you plug it in, with its sizes and speeds; two cameras at once, picture-in-picture or side by side
- Photos, night photos (8 shots joined into one), bursts, videos with sound, timelapse, and slow motion on cameras with 120 frames a second or more; zoom to 200×, timer, grid, four shapes, photo frames, and your own PNG frames
- Take photos while recording, and pause a recording
- Screen light: the window around the picture turns white to light your face
- Background video and photos with the window minimised, always with a notification (Stop, Take photo) and, on X11, a mini preview. Loop recording, stop after a set time, a warning at 1 GB free and a clean stop at 100 MB
- Document scanning: finds the page, straightens and cleans it, saves a PDF (with a password if you like) or images, and copies the text if Tesseract is installed
- QR codes, brightness, contrast and warmth, and Pro (exposure, gain, focus) on cameras that offer those controls
- Zoom into captures up to 10×, photos, scans and playing videos alike: scroll, pinch, double-click, `+` and `-` or the buttons, and drag to look around
- Captures: copy, open in your editor, show in folder, move to the trash; an optional PIN or password for showing them in FluidCamera (the files stay ordinary files that other apps can open)
- A layout for every window size, from phone-shaped to ultrawide, keyboard shortcuts, global shortcuts through your desktop, and quick actions on the taskbar icon
- No tray icon and nothing left running: closing the window quits, and asks first if you're recording

Not on Linux yet: Portrait, a share menu, Flatpak, Snap, .rpm and AUR packages, and ARM builds.

### Features on Windows

The same app as on Linux, with what Windows brings:

- Everything in the list above except Pro (exposure, gain and focus) and the options for Wayland and X11
- Toast notifications with Stop and Take photo, and quick actions on the taskbar button's right-click menu
- Optional global shortcuts: `Ctrl`+`Alt`+`Shift` with `P` (photo), `R` (record), `B` (background video) or `M` (mute). Turn them on in Settings › Shortcuts
- Text from scans through Windows' own text recognition, with nothing to install
- Videos in H.264, made by your graphics chip where it can

Not on Windows yet: Portrait, a share menu, .msi, winget, Scoop and Chocolatey packages, and native ARM builds.

### Coming later

Not in this version, and not shown in the app yet:

- an encrypted vault with a PIN or password, and Move to vault
- motion photos, GIFs and boomerangs, and panorama
- document scanning and text recognition (OCR)
- on-device AI enhancement (multi-frame HDR, night stacking, denoise), fully offline
- hyperlapse, a histogram and focus peaking in Pro
- schedules and auto-start for background capture (when a Bluetooth device connects, or on the charger)
- side-by-side dual camera, and dual camera as two separate files
- location in photos as an opt-in setting
- more languages

</details>

<br>

# Installation

<a href="#android"><img src="docs/images/get-android.svg" height="60" alt="Get it for Android"></a> <a href="#linux"><img src="docs/images/get-linux.svg" height="60" alt="Get it for Linux"></a> <a href="#windows"><img src="docs/images/get-windows.svg" height="60" alt="Get it for Windows"></a> <a href="https://github.com/Lin8x/FluidCamera/releases"><img src="docs/images/get-releases.svg" height="60" alt="All releases and downloads"></a>

<a href="#f-droid"><img src="docs/images/store-fdroid.svg" height="56" alt="Coming soon to F-Droid"></a> <a href="#obtainium"><img src="docs/images/store-obtainium.svg" height="56" alt="Get it with Obtainium"></a>

## Android

<a href="https://github.com/Lin8x/FluidCamera/releases/latest/download/FluidCamera-arm64-v8a.apk"><img src="docs/images/get-github.svg" height="56" alt="Download the APK from GitHub"></a>

Download the APK for your phone and open it. Android asks once to allow installing apps from your browser or file manager.

| APK | For |
|---|---|
| [FluidCamera-arm64-v8a.apk](https://github.com/Lin8x/FluidCamera/releases/latest/download/FluidCamera-arm64-v8a.apk) | **Almost every phone** made in the last several years. Pick this one if you're not sure. |
| [FluidCamera-armeabi-v7a.apk](https://github.com/Lin8x/FluidCamera/releases/latest/download/FluidCamera-armeabi-v7a.apk) | Older or low-end phones with a 32-bit processor |
| [FluidCamera-x86_64.apk](https://github.com/Lin8x/FluidCamera/releases/latest/download/FluidCamera-x86_64.apk) | Emulators and Chromebooks with Intel or AMD processors |
| [FluidCamera.apk](https://github.com/Lin8x/FluidCamera/releases/latest/download/FluidCamera.apk) | Universal: works everywhere, but bigger |

Not sure? Take arm64-v8a. If Android says the app isn't compatible with your phone, take the universal `FluidCamera.apk` instead. FluidCamera's own updater picks the right one from then on.

- **System requirements:** Android 10 or newer. No Google Play Services needed. Night and Portrait need a phone whose maker provides them to apps; dual camera needs a phone that can use two cameras at once.
- **Size and speed:** about 4 MB to download; opens in about 0.6 s and uses about 51 MB of its own memory on the Android emulator ([docs/performance.md](docs/performance.md)).
- Want to check the download first? See [Verifying downloads](#verifying-downloads).

### Obtainium

[Obtainium](https://github.com/ImranR98/Obtainium) installs and updates apps straight from their GitHub releases.

1. Install Obtainium.
2. Tap **Add App** and paste `https://github.com/Lin8x/FluidCamera`.
3. Tap **Add**. Obtainium picks the right APK for your phone and tells you when there's an update.

Turn on "Include pre-releases" in Obtainium only if you want beta versions.

### F-Droid

Coming soon. FluidCamera is ready for F-Droid (its metadata is in this repository, and F-Droid builds have no network permission and leave updates to F-Droid), but it isn't in the F-Droid repository yet. Until then, use [Obtainium](#obtainium) or the [direct download](#android).

## Linux

> New in 0.6.0. The Linux app has been tested with simulated cameras only, not yet with a real webcam. Please [report problems](https://github.com/Lin8x/FluidCamera/issues).

| Download | For |
|---|---|
| [FluidCamera-Linux-amd64.deb](https://github.com/Lin8x/FluidCamera/releases/latest/download/FluidCamera-Linux-amd64.deb) | Ubuntu 24.04 and newer, Kubuntu, Debian 13 and others based on them. **Pick this one if it fits.** 3 MB; uses your system's Qt and GStreamer |
| [FluidCamera-Linux-amd64.AppImage](https://github.com/Lin8x/FluidCamera/releases/latest/download/FluidCamera-Linux-amd64.AppImage) | Other distributions, in one file. 47 MB; brings its own Qt |
| [FluidCamera-Linux-amd64.tar.gz](https://github.com/Lin8x/FluidCamera/releases/latest/download/FluidCamera-Linux-amd64.tar.gz) | The same as a folder you can put anywhere. 50 MB |

Or install for your user only, without root, with one command. It checks the signature and the checksum first; run it again to update, or add `-s -- --uninstall` after `bash` to remove it:

```sh
curl -fsSL https://raw.githubusercontent.com/Lin8x/FluidCamera/main/install.sh | bash
```

- The AppImage and the tarball record sound as Opus instead of AAC, which some older players can't play.
- **System requirements:** a 64-bit Intel or AMD processor, glibc 2.39 or newer (Ubuntu 24.04, Debian 13, Fedora 40), X11 or Wayland, and a webcam.
- **Size and speed:** shows the live picture about 0.2 s after starting and uses about 97 MB of memory, 8 % of one processor core with the camera on, and none when idle ([docs/performance.md](docs/performance.md)).

## Windows

> The Windows version is new. It is tested on GitHub's Windows machines with made-up cameras, and hasn't been tried on a real PC with a real webcam yet. Please [tell us](https://github.com/Lin8x/FluidCamera/issues) how it goes.

| Download | For |
|---|---|
| [FluidCamera-Windows-x64.exe](https://github.com/Lin8x/FluidCamera/releases/latest/download/FluidCamera-Windows-x64.exe) | Installs for you alone, without administrator rights. **Pick this one if you're not sure.** 29 MB |
| [FluidCamera-Windows-x64.zip](https://github.com/Lin8x/FluidCamera/releases/latest/download/FluidCamera-Windows-x64.zip) | Unpack it anywhere, for example on a USB stick, and open `FluidCamera.exe`. 40 MB |

**Windows will warn you the first time.** SmartScreen shows "Windows protected your PC" with an unknown publisher, because FluidCamera has no paid signing certificate (they cost hundreds of dollars a year). Choose **More info**, then **Run anyway**. To be sure the file is the real one, [check its signature and checksum](#verifying-downloads) first, or let this PowerShell command download it, check it and install it:

```powershell
irm https://raw.githubusercontent.com/Lin8x/FluidCamera/main/install.ps1 | iex
```

- **System requirements:** Windows 10 version 1809 or newer, or Windows 11, with a 64-bit Intel or AMD processor, and a webcam. PCs with an ARM processor can run it through Windows 11's emulation, which hasn't been tried. Windows N editions need Microsoft's free Media Feature Pack.
- **Uninstalling:** Windows Settings › Apps › Installed apps › FluidCamera. Your photos and videos stay.

<br>

# Updating and uninstalling

- **Updating:** FluidCamera checks GitHub once a day and tells you when there's a new version (Settings › About and updates). Tap **Update now**: it downloads the APK for your phone, checks its SHA-256 and signing certificate, and hands it to Android's installer. You can switch to "download, then ask", pick the beta channel, check weekly, or turn automatic checks off. Installed through F-Droid or Obtainium? Those apps handle updates. See [docs/updating.md](docs/updating.md).
- **On Linux and Windows:** FluidCamera checks once a day when you open it. Settings › About and updates installs a new version after checking its signature and checksum.
- **Uninstalling:** long-press FluidCamera's icon and choose **Uninstall**, or go to Android Settings › Apps › FluidCamera › Uninstall. This also deletes background captures still in FluidCamera's private storage, so move the ones you want to keep to the gallery first. Photos and videos saved to the gallery, an SD card or a folder you picked stay where they are.

<br>

# Verifying downloads

Every release has a `SHA256SUMS` file, signed with FluidCamera's release key as `SHA256SUMS.asc`, and every APK is signed with the same Android certificate.

- **Release key** (OpenPGP, Ed25519): `FluidCamera Releases <lin8x.github@gmail.com>`, in [docs/release-key.asc](docs/release-key.asc) and on keys.openpgp.org

  ```
  D461 FE37 0E59 85DA D833  1679 9208 8D35 3DEC 9656
  ```

- **APK signing certificate** (SHA-256):

  ```
  B3:2B:0A:2F:FE:75:D9:F6:B5:D4:E5:9E:36:B3:3E:18:47:D7:01:BF:23:AD:F1:83:A5:C5:64:8D:E3:55:8C:E6
  ```

Quick check on a computer, in the folder with your downloads:

```sh
gpg --import release-key.asc
gpg --verify SHA256SUMS.asc SHA256SUMS
sha256sum -c --ignore-missing SHA256SUMS
```

On the phone, [AppVerifier](https://github.com/soupslurpr/AppVerifier) can compare the installed app with the certificate above, and FluidCamera's About screen says whether your copy matches. Step-by-step instructions: [docs/verify.md](docs/verify.md).

<br>

# Security and privacy

- **No location.** FluidCamera doesn't have the location permission, so it can't save where a photo was taken.
- **Less metadata.** Your phone's make, model and serial number are removed from photos by default.
- **No network** except the update check against GitHub Releases, which sends no personal data. No accounts, ads, analytics or crash reports. F-Droid builds have no network permission at all.
- **Private background captures.** Background video and photos go to FluidCamera's private storage by default, so they don't show up in your gallery or in other apps. Android's app sandbox protects that storage. It is **not encrypted** yet: the encrypted vault is [coming later](#coming-later) ([docs/encryption.md](docs/encryption.md)).
- **Nothing hidden.** While background capture runs, Android's camera or microphone indicator and FluidCamera's notification always show. FluidCamera never tries to hide them.

More in [docs/privacy.md](docs/privacy.md) and [docs/background-capture.md](docs/background-capture.md).

<br>

# Why I made this

I wanted a camera that took the picture and didn't ask for anything else, without giving up the things that make a camera app good to use.

In 2022 a man told Tim Cook that he couldn't send his mum certain videos, because he had an iPhone and she didn't, and asked if Apple would fix it. Cook's answer was ["Buy your mom an iPhone."](https://www.npr.org/2022/09/08/1121756012/iphone-android-text-message-green-blue-tim-cook) Apple had already talked about this in private. Years before, one of its executives [wrote in an email](https://www.theverge.com/2021/4/9/22375128/apple-imessage-android-eddy-cue-emails-epic-deposition) that putting iMessage on Android would make it easier for iPhone families to give their kids Android phones. The green bubble was a decision, and it sells iPhones.

Samsung does its own version of this. It ran ads making fun of Apple for taking away the headphone jack, and when it took away its own, it [quietly took the ads down](https://appleinsider.com/articles/19/08/08/samsung-removes-ads-mocking-apple-after-removing-headphone-jack).

After a while you see it everywhere. Your phone or your app won't do some ordinary thing, and you assume it must be hard. Usually it isn't. Somebody worked out that they'd make more money if you couldn't. That bothers me, because tech is the one place where a person with an idea can make almost anything, and most people only ever get to see the fences. You should have some of that freedom too.

So I want there to be free, open source versions of the apps we use every day. They should be safe, with all the code out in the open so anyone can check it. You should be able to back them up, and they should feel good enough that you'd put them on your mum's phone. I build them with AI because that's the quickest way for me to get an app to that point, keep it free, and still add the things people ask for. If something is missing or broken, [tell me](https://github.com/Lin8x/FluidCamera/issues).

If you'd like to help me keep going, you can [support me on PayPal](https://paypal.me/parprogrammer) (@parprogrammer). The apps stay free either way.

<br>

# Building from source

You need a JDK 17 or newer and the Android SDK. The setup script gets both:

```sh
git clone https://github.com/Lin8x/FluidCamera.git
cd FluidCamera
./scripts/setup.sh
./scripts/build.sh release
```

The APKs land in `dist/`, signed with your debug key (so they can't update an official install). For Linux: `./scripts/build.sh linux` (needs Docker and Rust). For Windows: `scripts\windows.ps1 build`, on Windows. `./scripts/dev.sh` installs and opens a debug build on a connected phone. See [docs/building.md](docs/building.md), including the F-Droid build.

<br>

# Documentation

- [Installation](docs/installation.md): which APK, Obtainium, F-Droid, Linux, Windows
- [Updating](docs/updating.md): the in-app updater, channels and what it checks
- [Verifying downloads](docs/verify.md): GPG, checksums and the APK certificate
- [Privacy](docs/privacy.md): what FluidCamera stores, removes and never touches
- [Background capture](docs/background-capture.md): how it works and Android's limits
- [Performance](docs/performance.md): targets and how they're measured
- [Building](docs/building.md): from source, release builds and the F-Droid build
- [Translating](docs/translating.md): adding a language
- [Encryption](docs/encryption.md): what's encrypted today (nothing yet) and the vault plan
- [Mockups](mockups/README.md): the approved designs
- [Changelog](CHANGELOG.md)

<br>

# Contributing

Issues are welcome: bugs, ideas and reports from your phone all help. Outside pull requests are reviewed and merged locally into `main`. See [CONTRIBUTING.md](CONTRIBUTING.md) and the [code of conduct](CODE_OF_CONDUCT.md).

<br>

# Security

Please report security problems privately. See [SECURITY.md](SECURITY.md).

<br>

# License

[Apache License 2.0](LICENSE). Copyright 2026 Lin8x. See [NOTICE](NOTICE).
