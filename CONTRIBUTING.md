# Contributing to FluidCamera

Thanks for helping. Bug reports, ideas, testing on your phone, translations and code are all welcome.

FluidCamera is an Android camera app written in Kotlin with Jetpack Compose (Material 3) and
CameraX, and a Linux and Windows app in Rust with a Qt Quick window (`core/` and `linux/`, see
[docs/building.md](docs/building.md#the-linux-app)). The approved Android design is the clickable mockup in [mockups/camera/](mockups/camera/): open
its `index.html` in a browser to see how the screens should look and behave.

## Issues

Open an issue for bugs and ideas. For bugs, say which phone and Android version you have, the
FluidCamera version (Settings › About) and how you installed it. Please don't attach private photos.
Security problems go to [SECURITY.md](SECURITY.md), not public issues.

## Pull requests

Outside pull requests are welcome. They are reviewed, then merged locally into `main` by the
maintainer (so your pull request is closed rather than merged on GitHub; your commits and
authorship are kept). Keep them small and focused, and say what you tested.

## Getting started

```bash
./scripts/setup.sh     # JDK 17, Android SDK, release tools
./scripts/doctor.sh    # checks everything and suggests fixes
./scripts/dev.sh       # build, install and open the debug app on your phone or emulator
./scripts/test.sh      # unit tests (add --device for the on-device tests and smoke test)
./scripts/lint.sh      # Android lint and script checks
```

Android Studio works too: open the folder and run the `app` configuration. Compose Live Edit
updates the UI on the phone as you type. See [docs/building.md](docs/building.md).

## Commits

- Use [Conventional Commits](https://www.conventionalcommits.org/): `feat:`, `fix:`, `perf:`,
  `docs:`, `build:`, `ci:`, `test:`, `refactor:`, `chore:`. The changelog and the next version are
  worked out from them, so never edit `CHANGELOG.md` by hand.
- Sign your commits if you can (`git config commit.gpgsign true`); SSH and GPG signatures both work.
- Every commit on `main` should build and pass the tests.

## Rules of the project

- No Google Play Services, ads, analytics, accounts or crash-reporting services. No network use
  other than the update check.
- No location permission. Don't add anything that saves where a photo was taken without a new,
  explicit opt-in that's off by default.
- Never hide Android's camera or microphone indicators or the background capture notification.
- Ship only what works well. Unfinished features stay out of the UI.
- New or reworked screens start as a mockup that's approved first (see [mockups/README.md](mockups/README.md)).
- Keep it fast and small: see the targets in [docs/performance.md](docs/performance.md) and run
  `./scripts/bench.sh` for changes that could affect them.
- Release file names, the app ID and the signing keys never change.

## Translations

FluidCamera ships in English for now, with everything ready for translations. See
[docs/translating.md](docs/translating.md).

## License

By contributing you agree that your contribution is licensed under the
[Apache License 2.0](LICENSE), like the rest of the project.
