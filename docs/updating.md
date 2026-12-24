# Updating FluidCamera

## The in-app updater

Copies installed from GitHub Releases update from inside the app: Settings › About and updates.

- **Automatic checks:** once a day by default, at a slightly random time (so not everyone asks
  GitHub at the same moment), and only when the phone is online. You can change it to weekly, or
  turn automatic checks off and use **Check for updates** yourself.
- **When an update is found:** FluidCamera tells you with a notification (the default), or
  downloads and checks it first and then asks you to install it.
- **Channel:** Stable, or Beta, which also offers GitHub pre-releases (versions like
  `0.2.0-beta.1`). Beta versions may have rough edges.
- **Update now** downloads the APK for your phone's processor (`FluidCamera-<abi>.apk`, or the
  universal `FluidCamera.apk` if there's none for it).

If background capture is running, FluidCamera asks you to stop it first, so the recording is saved.

### What it checks before installing

An update is installed only when every check passes:

1. It downloads over HTTPS from the release on github.com/Lin8x/FluidCamera.
2. The APK's SHA-256 must match the line for that file in the release's `SHA256SUMS`.
3. The APK must be FluidCamera (`io.github.lin8x.fluidcamera`).
4. It must be signed with the official FluidCamera certificate, the same one this copy is signed with.
5. Then it goes to Android's own installer, which checks the signature again and refuses anything
   that doesn't match the installed app.

If any check fails, the download is deleted and you see why. The update check sends nothing
about you: it's a plain request to GitHub's public API.

The in-app check relies on HTTPS, the checksum and the signing certificate. If you want to check
the GPG signature on `SHA256SUMS` too, do it by hand: see [verify.md](verify.md).

## On Linux

The .deb, the AppImage and the tarball update from Settings › About and updates. FluidCamera checks once a day when you open it, and installs nothing before both checks pass: `SHA256SUMS` must carry a valid signature from the FluidCamera release key (built into the app), and the download must match its line there. The .deb is then installed through your system, which asks for your password. The new version opens next time. Copies from another package manager are updated by it.

## On Windows

The same checks as on Linux. Then the installer runs quietly for your user, or the portable folder is swapped for the new version. An update that can't finish leaves the old version in place.

## F-Droid and Obtainium

FluidCamera notices how it was installed:

- **F-Droid:** F-Droid builds have no network permission and no updater. Updates come from the
  F-Droid app. (F-Droid isn't offering FluidCamera yet; see [installation.md](installation.md#f-droid).)
- **Obtainium:** About and updates says Obtainium handles updates and opens Obtainium for you.
- **Another app store:** the store handles updates.

## Updating by hand

Download the new APK from the [releases page](https://github.com/Lin8x/FluidCamera/releases)
and open it. It installs over the old version and keeps your settings and captures, as long as
both are signed with the same key.

## Going back to an older version

Android doesn't allow installing an older version over a newer one. To go back, move any private
background captures to the gallery, uninstall FluidCamera, and install the older APK.
