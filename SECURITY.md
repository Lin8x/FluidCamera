# Security

## Reporting a vulnerability

Please report security problems privately, not in a public issue:

- through [GitHub's private vulnerability reporting](https://github.com/Lin8x/FluidCamera/security/advisories/new), or
- by email to **lin8x.github@gmail.com**. You can encrypt it to the release key below if you like.

Include what you found, how to reproduce it, the FluidCamera version (Settings › About) and your
phone and Android version. You'll get an answer within a week. Fixes go into a new release as soon
as possible, with credit if you'd like it.

## Supported versions

| Version | Security fixes |
|---|---|
| 0.1.x (latest) | Yes |
| Anything older than the latest release | No: please update |

Only the latest release gets fixes. The in-app updater (Settings › About and updates) gets it for you.

## Official keys

Every release's `SHA256SUMS` is signed with the FluidCamera release key, and every APK is signed
with the same Android certificate. Check them before installing (see [docs/verify.md](docs/verify.md)).

- OpenPGP release key: `FluidCamera Releases <lin8x.github@gmail.com>`, Ed25519, in
  [docs/release-key.asc](docs/release-key.asc) and on keys.openpgp.org.
  Fingerprint:

  ```
  D461 FE37 0E59 85DA D833  1679 9208 8D35 3DEC 9656
  ```

- Android signing certificate, SHA-256:

  ```
  B3:2B:0A:2F:FE:75:D9:F6:B5:D4:E5:9E:36:B3:3E:18:47:D7:01:BF:23:AD:F1:83:A5:C5:64:8D:E3:55:8C:E6
  ```

If a key ever has to change, the new key is signed by the old one, a signed notice is published,
and the old fingerprint stays listed here as retired. No key has been retired so far.

## What FluidCamera does to stay safe

- No Google Play Services, accounts, ads, analytics or crash reports. The only network use is the
  update check against GitHub Releases, which sends no personal data. F-Droid builds have no
  network permission at all.
- No location permission: FluidCamera can't save where a photo was taken. Phone make, model and
  serial number are removed from photos by default.
- Background captures go to FluidCamera's private storage by default, protected by Android's app
  sandbox. They are **not** encrypted yet; see [docs/encryption.md](docs/encryption.md).
- Background capture always shows Android's camera or microphone indicator and a notification.
  FluidCamera never tries to hide them.
- Updates are installed only if the APK's SHA-256 matches the release's `SHA256SUMS` and it is
  signed with the official certificate. Android's installer then checks the signature again.
  On Linux and Windows, `SHA256SUMS` must also carry a valid signature from the release key.
- The Windows program and installer have no Authenticode signature, so SmartScreen warns about an
  unknown publisher. Check them against the signed `SHA256SUMS` instead.
- FluidCamera has not been independently audited.
