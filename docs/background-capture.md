# Background capture

Background video and Background photo keep the camera (or just the microphone) running after you
leave the camera screen: with the screen off, in another app, or with FluidCamera closed.

## Starting and stopping

- In the camera: Photo › Background or Video › Background, then the shutter.
- The home screen widget: the Video or Photo row's start/stop button. Its three quick controls
  change that mode's defaults (video: camera and zoom, quality, microphone; photo: camera and zoom,
  floating preview, light), and the gear opens the settings. While background video runs, the
  Photo row offers **Take photo**.
- The two quick settings tiles (Background video, Background photo): tap to start, tap again to stop.
- Optional: long-press volume down on the camera screen starts background video (Settings › Volume
  keys). It works while the camera screen is open, not with the screen off.
- The notification also has a **Take photo** button.
- To stop: the notification's Stop button, the tile, the widget, or the camera screen.

## How it works

Background capture runs as an Android **foreground service** of type camera (and microphone when
it records sound). Android requires two things for that, and FluidCamera keeps both:

- **A notification** that stays while it runs. It shows what's running and has a Stop button.
- **The privacy indicator** (the green camera or microphone dot) that Android shows whenever the
  camera or microphone is in use. FluidCamera never tries to hide either one.

### Why the screen flickers when you start from the widget or a tile

Since Android 14, an app may only start using the camera in the background if it started from a
screen the user can see. So when you start from the widget or a tile, FluidCamera opens a brief,
invisible screen, starts the service from it and closes it right away. You may see the status bar
change for a moment. Nothing is recorded before the notification appears.

### Each mode's defaults

Each mode keeps its own saved defaults, which you change in the mode itself, in Settings or with
the widget:

- **Camera:** rear or front at any zoom (up to 200× for photos; video up to the camera's own
  maximum), or audio only (video). Dual camera adds the front camera as a picture-in-picture on
  phones that support two cameras at once.
- **Quality and microphone.**
- **Light:** off, flash (photos) or torch.
- **Save to:** see below.
- **Video:** loop recording and split files.
- **Photo:** a photo every N seconds, or one each time you press volume up.
- **Stop after** a set time, when the battery gets low, or when storage gets low.
- **Feedback:** a short vibration or sound when it starts and stops.
- **Floating preview** (see below).

## Taking photos with volume up

While background capture runs, volume up takes a photo: in Background photo's "each volume-up
press" mode, and during background video. FluidCamera listens through a media session, the same
way music apps get the volume keys. On most phones that also works with the screen off; some phone
makers don't pass the volume keys to apps while the screen is off. Volume down still changes the
volume as usual.

## The floating preview

A small preview you can drag anywhere, on top of other apps. Tap it to open FluidCamera. It needs
Android's **Display over other apps** permission; FluidCamera asks for it only when you turn the
preview on. Without that permission, background capture still works, just without the preview.

## Where files go

| Save to | Where | Visible to other apps |
|---|---|---|
| Private (default) | FluidCamera's own storage | No |
| Phone gallery | `DCIM/FluidCamera` | Yes |
| SD card | `DCIM/FluidCamera` on the card, when the phone has one | Yes |
| A folder you pick | Any folder, picked with Android's folder picker | Depends on the folder |

Private captures are listed in **Background captures**, where you can play them, **Move to
gallery** one at a time, or **Move all**. Deleting a private capture deletes it right away (it
doesn't go to Android's trash). Uninstalling FluidCamera deletes private captures too, so move the
ones you want to keep first. Private storage is protected by Android's app sandbox but isn't
encrypted yet ([encryption.md](encryption.md)).

## Loop recording and split files

- **Split files** starts a new file every N minutes (you pick how many), so one problem never
  costs you the whole recording and files stay easy to share.
- **Loop recording** keeps only the newest part, for example the last 30 minutes. It records in
  pieces (your split length, or 5 minutes) and deletes the oldest piece when a new one would go
  past the limit.

Android's video recorder has to close one file and open the next, so there is a **short gap**
between files (usually well under a second). Nothing else is lost.

## Battery and heat

Recording with the screen off uses much less battery than with it on, but the camera still works
hard. Long recordings warm the phone up; Android may stop the camera if the phone gets too hot.
The "stop at low battery" and "stop at low storage" options end the recording cleanly first.

## On Linux

Background capture runs with the window minimised. There is no service and no tray icon: closing the window quits FluidCamera, and asks first if something is recording.

- **Start and stop:** in the window, from the taskbar icon's menu, with `fluidcamera --bg-video` or `--bg-photos`, or with a global shortcut (Settings › Shortcuts, where the desktop supports it).
- **Always visible:** a notification stays while it runs, with Stop and Take photo. On X11 there is also a mini preview; Wayland doesn't let apps keep a window above others.
- **Loop recording** keeps the newest half hour, in files of five minutes.
- **It stops and saves by itself** at 100 MB free (after a warning at 1 GB), after the time you set, when the camera is unplugged, and when the computer goes to sleep. The computer is kept awake while recording; closing a laptop's lid still puts it to sleep.
- A recording cut off by a crash still plays: files are written in short pieces.

## On Windows

As on Linux, with the window minimised and no tray icon. The notification has Stop and Take photo, a mini preview stays above other windows, and the global shortcuts (Settings › Shortcuts) work from any app. Windows shows only one notification for a while in its corner; after that it is in the notification centre.

## Limits

- Some phone makers stop background apps aggressively. If recordings stop on their own, allow
  FluidCamera to run without battery restrictions (Android Settings › Apps › FluidCamera › Battery).
- Android gives the camera to one app at a time. If another app (a video call, for example) takes
  it, background capture can't continue.
- Schedules and auto-start (when a Bluetooth device connects or on the charger) are planned, not in
  this version.

Please check the laws where you live before recording other people.
