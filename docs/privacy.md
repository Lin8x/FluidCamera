# Privacy

FluidCamera collects nothing. This page lists exactly what it touches.

## Permissions

| Permission | Why |
|---|---|
| Camera | Taking photos and videos |
| Microphone | Sound in videos (you can turn it off for background video) |
| Notifications | The background capture notification, and update notices |
| Foreground service (camera, microphone) | Background capture with the screen off or the app closed |
| Display over other apps (optional) | The floating preview during background capture; asked for only when you turn it on |
| Vibrate | Haptic ticks on the zoom dial, and start/stop vibration |
| Internet, network state | The update check only. **F-Droid builds don't have these.** |
| Install apps | Handing a verified update to Android's installer. **F-Droid builds don't have this.** |

FluidCamera does **not** have the location permission, so it can't know or save where you are.
It doesn't read your photo library: the review screen only shows what FluidCamera took.

## Photo and video details (metadata)

- **Location:** never saved. Settings › Location in photos and videos says so. (An opt-in may come
  later; it will stay off unless you turn it on.)
- **Phone make, model and serial number:** removed from photos by default, together with the lens
  make, model and serial, the image's unique ID and the maker's private notes (Settings › Leave out
  phone model and serial number). Turn it off if you want them kept.
- What stays: the date and time, and the camera settings (exposure, focal length and so on), which
  photo apps use to sort and show your photos. Photo details in the review screen show what's saved.

## Where files go

- **Normal photos and videos:** the phone gallery, in `DCIM/FluidCamera`, like any camera app.
- **Background captures:** FluidCamera's private storage by default. Your gallery and other apps
  can't see them. You can move them to the gallery from the Background captures screen, or choose
  another place in each background mode's settings (gallery, SD card, or any folder you pick).
  Private storage is protected by Android's app sandbox but isn't encrypted yet
  (see [encryption.md](encryption.md)).
- **Deleting:** photos and videos in the gallery go to Android's trash (Android 11 and newer), so
  you can still restore them for a while. Private background captures are deleted right away.

## Network

The only connections FluidCamera makes are the update check to `api.github.com` and, when you
update, the download from GitHub (`github.com` and GitHub's download servers). It sends no
personal data, no IDs and no usage statistics. There are no accounts, ads, analytics or crash reports, and no Google Play Services. Turn off
automatic checks in Settings › About and updates, or use an F-Droid build, and FluidCamera never
goes online unless you tap Check for updates (F-Droid builds can't go online at all).

## Edit and share

Edit opens the photo in the editor app you choose; Share hands it to the app you choose. Those apps
get the photo (with whatever details it carries) and follow their own privacy rules.

## On Linux

- Photos, scans and videos go to `FluidCamera` in your Pictures and Videos folders; background captures go to `~/.local/share/fluidcamera/background`. They are ordinary files: any app you run can open them, also when the captures lock is on. The lock only hides them inside FluidCamera.
- The camera is off whenever its picture can't be seen and nothing records, for example while the window is minimised.
- The camera's and computer's names stay out of photos unless you turn that off. Location is never saved.
- Scanned pages wait in memory-backed storage only you can read, and are deleted when you save or quit.
- The only network use is the update check. Copies from your system's package manager don't check at all.

## On Windows

The same as on Linux, except:

- Background captures and settings are in your AppData folder. If OneDrive backs up your Pictures or Videos folder, it also uploads what FluidCamera saves there: that is OneDrive's setting, and you can pick another folder in Settings.
- Scanned pages wait in FluidCamera's folder in AppData, on the disk, and are deleted when you save or quit.
- Windows shows its own camera indicator or camera light where the PC has one.
- Reading text from scans uses Windows' built-in text recognition, on your PC.

## Backups

FluidCamera opts out of Android's cloud backup and device-to-device transfer: its settings and
private background captures stay on this phone. Photos and videos you saved to the gallery are
backed up by whatever backs up your gallery.

## Nothing hidden

While the camera or microphone is in use, Android shows its privacy indicator, and background
capture always shows a notification. FluidCamera never tries to hide them. Please check the laws
where you live before recording other people.
