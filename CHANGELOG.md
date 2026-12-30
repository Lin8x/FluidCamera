# Changelog

All notable changes to FluidCamera, generated from its Conventional Commits by
[git-cliff](https://git-cliff.org). Versions follow [Semantic Versioning](https://semver.org/).

## [0.7.1] - 2026-12-30


### Fixes

- The newest pinch step in a frame is applied after a direct zoom (53419de)
- Photos lost when leaving or switching right after the shutter; steadier Night (9cb7ce7)

### Docs

- bench: The 0.7.1 runs and the v0.7.0 vs main comparison (8861148)

### Build

- windows: Try the published downloads on Windows (bd0662d)
- bench: Accept the same Android frame-time number for 0.7.1 only (dbd0976)

## [0.7.0] - 2026-12-24


### Features

- windows: FluidCamera for Windows 10 and 11 (ebe11d9)

### Docs

- FluidCamera on Windows (3088cdb)
- mockups: The Windows wording is approved as part of the desktop design (aba4004)
- bench: The 43.2 ms Android run is part of the 0.7.0 record (b0ad85e)

### Build

- release: Windows packages in every release (30e56b7)
- windows: Signing works on Windows, and a cold build has time to finish (33edf0c)
- bench: Accept the same Android frame-time number for 0.7.0 only (26265b6)

## [0.6.0] - 2026-12-24


### Features

- linux: Shared Rust core with cameras, recording, scanning, lock and updates (2f1a297)
- linux: The Qt Quick window with every shape from the mockup (0cc03da)
- linux: Packages, installer, CI and docs for the Linux app (940e25a)
- Zoom into photos, and clearer zoom while shooting (e90971e)
- linux: Zoom into captures, and zoom that works everywhere while taking (2de5389)

### Fixes

- Android lint errors (free-space check off the main thread, opt-ins, resources) (346e85a)
- linux: Sound when playing captures in the AppImage and the tarball (d306be4)
- scripts: What shellcheck found (b5e7640)
- scripts: Portable copy flags in the Linux packaging (54920e3)
- Background zoom saves reliably; zoom never reaches the wrong camera (7570c60)
- Background pills build on the latest zoom; direct zoom cancels a queued one (f55d6a8)
- scripts: Bench.sh linux works in a fresh checkout (67eb07f)

### Performance

- Cheaper zoom and mode-switch frames (a062f52)

### Docs

- mockups: The approved Linux mockup (4e64d67)
- The Linux app is part of 0.6.0 (504d960)

### Build

- The Linux tests start D-Bus as GitHub's user; mockup status no longer stops silently (af5b63b)
- windows: Packaging scripts, and a workflow to try the port on Windows (ccb8e97)
- windows: Lint, test and package side by side, and close the downloads before deleting them (05d4ab0)
- windows: Install, try and remove the packages after building them (1236404)
- windows: License texts of the bundled libraries, and a check that tries the finished packages (a02d16e)
- release: A rehearsal that signs and verifies without publishing, and words on top of the notes (81dc830)
- windows: The packages find Qt's parts, text files keep their line endings, and failed runs keep their cache (6503fd7)
- release: Read the APK certificate from newer apksigner output (11eb8be)
- windows: Core and window tests side by side (ffd5849)
- bench: Accept one Android frame-time number for 0.6.0 only (97e88ea)

### Other

- Release data in the update test matches what the updater accepts (9498a0b)

## [0.5.0] - 2026-12-21


### Features

- Layouts follow the window's width and height (c31d749)

### Docs

- mockups: Camera mockup v11 with screen shapes (fcb6540)

## [0.4.7] - 2026-12-21


### Fixes

- Photos taken sideways were cropped; sound settings (a2c29d3)

## [0.4.6] - 2026-12-19


### Fixes

- Background recordings stopping after about 14 seconds (7d2d4b9)
- Nearly full phones keep recording; widget Preview and light work live (109b462)

## [0.4.5] - 2026-12-19


### Fixes

- Background capture says why it stops, and keeps the camera while starting (2ba4419)

## [0.4.4] - 2026-12-19


### Fixes

- Widget and tile starts work, no surprise background recordings (1a3db7d)

## [0.4.3] - 2026-12-17


### Fixes

- Background mode no longer overlaps the camera controls (c16ef32)

## [0.4.2] - 2026-12-15


### Features

- Scans get their own folders, and Open after saving (58e1bca)

### Fixes

- Themed colours on dark screens, and an obvious way to add pages (f21c38d)

### Docs

- mockups: + tile in the Document pages strip (v10.1) (b38984e)

## [0.4.1] - 2026-12-15


### Fixes

- Free-form corners in Document mode, no snapping, Crop keeps your edges (86afb8e)

## [0.4.0] - 2026-12-15


### Features

- Document mode for scanning pages, cards, passports, books and boards (12d99e9)

### Docs

- mockups: Camera mockup v10 with Document mode, approved (bcac606)

## [0.3.1] - 2026-12-13


### Features

- QR mode keeps scanning and shows the newest code (dabc108)
- Read QR codes in Photo mode, with a top-bar switch (85ad1e8)

### Docs

- mockups: QR reading in Photo mode (v9.1) (28aaf9f)

## [0.3.0] - 2026-12-12


### Features

- Photo gets its own quick options (791e374)
- On-device photo enhancement (8be3182)
- Photo frames and stickers (c8f2a2a)

### Fixes

- Sharp photos and a preview that shows exactly what's captured (44a923a)
- Widest zoom stop uses the camera's exact minimum (a30f5b3)
- Mini preview is always tiny, with a simple on/off switch (9012b88)
- Dual camera works on phones with a camera pair, in Photo too (b8b7ef3)
- Layouts that hold up on small screens and large text (4eea0d1)

### Docs

- mockups: Camera mockup v9 with photo frames, approved (af5b42b)

## [0.2.2] - 2026-12-12


### Features

- Update the FluidMessages way (892fbca)

## [0.2.1] - 2026-12-10


### Fixes

- Cut-off controls, settings that needed a restart, hidden mode secret (8fb119c)

## [0.2.0] - 2026-12-10


### Features

- Burst photos by holding the shutter (8fd4df2)
- Pro mode with RAW, and a QR code scanner (9cd5b48)
- Slow motion and timelapse video modes (d82d477)

## [0.1.3] - 2026-12-10


### Fixes

- Background mode name dialog opened by itself in Settings (e5eeaeb)

## [0.1.2] - 2026-12-09


### Features

- Photo and Background locks, hidden Background mode, preview options (119e692)

## [0.1.1] - 2026-12-09


### Features

- New app icon (17cdecf)

### Fixes

- Floating preview, viewfinder size and photo quality (fa45303)

## [0.1.0] - 2026-12-09


### Features

- FluidCamera 0.1.0 for Android (4158e9a)

