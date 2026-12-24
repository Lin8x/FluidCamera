# Mockups

Every new or reworked screen starts here, as a clickable HTML mockup, before any app code is written.

| Mockup | What it covers | Status | Link |
|---|---|---|---|
| [camera](camera/) | Viewfinder, Photo and Video modes, zoom, review, background capture, widget, settings, photo frames (v9) | approved 2026-12-12 | [open](https://claude.ai/artifact/UNe6bcqZnqTyZaC3r6zHmQ) |
| [linux](linux/) | The Linux window in every shape, background capture, captures, scanning, settings, lock (v1) | approved 2026-12-23 | [open](https://claude.ai/artifact/PvEpEFVeRat13uHSJE5QSG) |

Open a mockup's `index.html` in a browser to click through it. Mockups use made-up data, simulate
the app, and are never shipped. The camera mockup also shows features planned for later versions
(vault, Pro mode, panorama and others); the app only shows what works.

## The process

1. **Mockup first.** A plain web page (`index.html`, one stylesheet, `app.js`, no framework) that
   simulates the screens, navigation, states and touch interactions. It's published as a Claude
   Artifact so it can be clicked through and shared.
2. **Review until approved.** Feedback goes into the mockup and it's republished to the same link,
   until the maintainer approves it.
3. **Record the approval** in the folder's `mockup.json` (see below), together with screenshots.
4. **Build the real screens** to match, and list their source files in `mockup.json`.
5. **Keep it current.** When the real UI changes, update the mockup (and republish it), or mark it
   `superseded` and point to its replacement.

## mockup.json

| Field | Meaning |
|---|---|
| `name` | Short name, usually the folder name |
| `title` | What it covers |
| `artifact` | The Claude Artifact link |
| `status` | `draft`, `approved` or `superseded` |
| `approved` | Approval date (YYYY-MM-DD) |
| `approved_version` | The app version it was approved at |
| `approved_commit` | The commit it was approved at (set when the approval is committed) |
| `sources` | Paths or globs (`**` works) of the real code it stands for |
| `superseded_by` | For superseded mockups: the folder that replaces it |
| `notes` | Short notes on decisions made during review |

## Is a mockup still current?

Run this before using a mockup as a reference:

```sh
./scripts/mockup-status.sh          # one line per mockup and a summary
./scripts/mockup-status.sh --json
```

An approved mockup is **stale** when any of its `sources` changed in a commit after
`approved_commit` (the commits are listed), when it was approved more than 90 days ago, or when 3
or more minor versions have been released since `approved_version`. It also flags a missing
artifact link or an empty `sources` list. If a mockup is stale, trust the real app over the mockup,
and update the mockup. CI runs the check on every push and warns (without failing) when one is
stale; `./scripts/status.sh` shows the summary.
