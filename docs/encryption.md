# Encryption

## Today (v0.1.0)

FluidCamera 0.1.0 **doesn't encrypt anything itself**, and doesn't claim to.

- Background captures saved to private storage (the default) live in FluidCamera's own app
  folder. Android's app sandbox keeps other apps out, and Android's file-based encryption protects
  it while the phone is locked after a restart, like all app data.
- Photos and videos in the gallery, on an SD card or in a folder you picked are ordinary files that
  other apps with storage access can read.
- FluidCamera stores no passwords, keys or accounts.
- Updates are protected by HTTPS, the SHA-256 checksums in each release, and the APK signing
  certificate (see [updating.md](updating.md) and [verify.md](verify.md)).

## On Linux

Captures aren't encrypted. The captures lock stores only an Argon2id hash of your PIN or password (256 MiB, random salt, `~/.config/fluidcamera/lock.json`) and hides captures inside FluidCamera; other apps can still open the files. A scan saved with a PDF password is encrypted with AES-256 as defined in PDF 2.0. Updates are checked against the release key's Ed25519 signature.

On Windows the same applies; the lock is in `%APPDATA%\fluidcamera\lock.json`.

## Planned: the vault

A vault for photos and videos, locked with a PIN or password, is planned. The plan, which may still
change before it ships:

- **Files:** XChaCha20-Poly1305 (authenticated encryption, so changed or damaged files are
  detected), through Google's [Tink](https://github.com/tink-crypto/tink-java) library, streamed so
  large videos never have to fit in memory.
- **Key from your PIN or password:** Argon2id, tuned to take about a second on your phone, so
  guessing is slow.
- **Device key:** a key in the Android Keystore (StrongBox where the phone has it) wraps the vault
  key, so the files can't be decrypted off the phone even with the PIN.
- **Format:** every file starts with a version header and a key ID, so future versions can still
  open older vaults.
- **Move to vault** from the Background captures screen, and saving background captures straight
  into the vault.
- Wrong-PIN backoff, and nothing about the vault's contents (names, thumbnails) stored unencrypted.

Until the vault ships, keep sensitive captures in private storage or move them somewhere you trust.

FluidCamera's code has not been independently audited. This page will say so plainly until a
third party has actually reviewed it.
