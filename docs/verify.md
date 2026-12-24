# Verifying downloads

Each release has:

- `SHA256SUMS`: the SHA-256 checksum of every other file in the release
- `SHA256SUMS.asc`: a signature of `SHA256SUMS` made with the FluidCamera release key
- APKs signed with FluidCamera's Android certificate, which never changes

Checking the signature proves `SHA256SUMS` came from FluidCamera; checking the checksums proves
your files are the ones it lists; checking the APK certificate proves who signed the app.

## The official keys

**Release key** (OpenPGP, Ed25519): `FluidCamera Releases <lin8x.github@gmail.com>`

```
D461 FE37 0E59 85DA D833  1679 9208 8D35 3DEC 9656
```

The public key is [release-key.asc](release-key.asc) in this repository and on
[keys.openpgp.org](https://keys.openpgp.org/search?q=D461FE370E5985DAD833167992088D353DEC9656).

**APK signing certificate** (SHA-256):

```
B3:2B:0A:2F:FE:75:D9:F6:B5:D4:E5:9E:36:B3:3E:18:47:D7:01:BF:23:AD:F1:83:A5:C5:64:8D:E3:55:8C:E6
```

These are also in [SECURITY.md](../SECURITY.md), the README, and FluidCamera's About screen.

## On a computer (Linux, macOS, and Git Bash or WSL on Windows)

Put the files you downloaded, `SHA256SUMS` and `SHA256SUMS.asc` in one folder, and open a terminal
there.

1. Import the release key (from the repository, or from keys.openpgp.org):

   ```sh
   curl -fsSLO https://raw.githubusercontent.com/Lin8x/FluidCamera/main/docs/release-key.asc
   gpg --import release-key.asc
   ```

   or

   ```sh
   gpg --keyserver hkps://keys.openpgp.org --recv-keys D461FE370E5985DAD833167992088D353DEC9656
   ```

2. Check the fingerprint. It must match the one above exactly:

   ```sh
   gpg --fingerprint "FluidCamera Releases"
   ```

3. Check the signature. Look for `Good signature from "FluidCamera Releases <lin8x.github@gmail.com>"`
   and the same fingerprint. (A warning that the key "is not certified with a trusted signature"
   is normal; the fingerprint check in step 2 is what counts.)

   ```sh
   gpg --verify SHA256SUMS.asc SHA256SUMS
   ```

4. Check your files. Each one you downloaded must say `OK`:

   ```sh
   sha256sum -c --ignore-missing SHA256SUMS
   ```

   On macOS: `shasum -a 256 -c --ignore-missing SHA256SUMS`.

5. Check the APK's signing certificate with `apksigner` (in the Android SDK's `build-tools`):

   ```sh
   apksigner verify --print-certs FluidCamera-arm64-v8a.apk
   ```

   The line `Signer #1 certificate SHA-256 digest:` must show the certificate above (apksigner
   prints it in lowercase without colons:
   `b32b0a2ffe75d9f6b5d4e59e36b33e1847d701bf23adf183a5c5648de3558ce6`).

If any step fails, don't install the file, and please [tell us](../SECURITY.md).

With a clone of the repository, `./scripts/verify.sh <file or folder>` does all of this, and
`./scripts/verify.sh --release v0.1.0` downloads a release and checks it.

## On the phone

- **FluidCamera itself:** Settings › About and updates shows "Matches the official FluidCamera
  key", or a warning if your copy is signed with another key.
- **[AppVerifier](https://github.com/soupslurpr/AppVerifier):** share or paste this into it, and it
  checks the installed app:

  ```
  io.github.lin8x.fluidcamera
  B3:2B:0A:2F:FE:75:D9:F6:B5:D4:E5:9E:36:B3:3E:18:47:D7:01:BF:23:AD:F1:83:A5:C5:64:8D:E3:55:8C:E6
  ```

- **Updates** from inside FluidCamera are checked automatically: the APK's SHA-256 against
  `SHA256SUMS` and its certificate against the official one, before Android's installer sees it.

## If a key ever changes (rotation)

The keys are meant to last. If one ever has to change (for example if it were lost or leaked):

- the new OpenPGP key is signed by the old one, so you can check the hand-over
- a notice signed with the old key (and the new one) is published in the release notes and in
  this repository
- the old fingerprint stays listed here and in SECURITY.md, marked as retired, with the date
- if the key was compromised, its revocation certificate is published, and the notice says which
  releases are affected

The Android certificate is even harder to change, because Android only updates an app with the same
signature. A change would use Android's APK Signature Scheme v3 key rotation, so installed copies
keep updating, and would be announced the same way.

No key has been retired so far.
