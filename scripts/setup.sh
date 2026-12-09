#!/usr/bin/env bash
# Gets a machine ready to build FluidCamera, without sudo where it can:
#   - a JDK 17 or newer (uses yours if new enough, otherwise Eclipse Temurin 17 into ~/.local/jdk-17)
#   - the Android SDK (where sdk_dir points: ANDROID_HOME, local.properties or ~/Android/Sdk) with
#     the command-line tools, platform 37.2, build-tools 36.0.0 and platform-tools, and writes
#     local.properties pointing at it
#   - jq, gpg, gh and git-cliff for the release scripts: installed through your package manager
#     when it doesn't need sudo (Homebrew), otherwise it prints the command to run
#
#   ./scripts/setup.sh
. "$(dirname "$0")/_lib.sh"
[[ "${1:-}" =~ ^(-h|--help)$ ]] && { usage; exit 0; }
os="$(uname -s | tr '[:upper:]' '[:lower:]')"; arch="$(uname -m)"
[[ "$os" == linux || "$os" == darwin ]] || die "setup.sh supports Linux and macOS."
have curl || die "curl is needed to download the tools."
tmp="$(mktemp -d)"; trap 'rm -rf "$tmp"' EXIT

step "JDK 17+"
jv="$(java -version 2>&1 | awk -F'"' '/version/ {print $2; exit}' | cut -d. -f1 || true)"
if [[ "$jv" =~ ^[0-9]+$ ]] && (( jv >= 17 )); then ok "Java $jv"
else
  dest="$HOME/.local/jdk-17"; mkdir -p "$dest"
  a=x64; [[ "$arch" == aarch64 || "$arch" == arm64 ]] && a=aarch64
  o=linux; [[ "$os" == darwin ]] && o=mac
  run curl -fL# "https://api.adoptium.net/v3/binary/latest/17/ga/$o/$a/jdk/hotspot/normal/eclipse" -o "$tmp/jdk.tgz"
  tar -xzf "$tmp/jdk.tgz" -C "$dest" --strip-components=1
  [[ "$os" == darwin && -d "$dest/Contents/Home" ]] && dest="$dest/Contents/Home"
  export JAVA_HOME="$dest" PATH="$dest/bin:$PATH"
  ok "JDK 17 in $dest. Add to your shell profile: export JAVA_HOME=$dest PATH=\$JAVA_HOME/bin:\$PATH"
fi

step "Android SDK"
sdk="$(sdk_dir)"; mkdir -p "$sdk"
sm="$sdk/cmdline-tools/latest/bin/sdkmanager"
if [[ ! -x "$sm" ]]; then
  have unzip || die "unzip is needed to unpack the Android command-line tools."
  o=linux; [[ "$os" == darwin ]] && o=mac
  url="$(curl -fsSL https://developer.android.com/studio | grep -oE "https://dl.google.com/android/repository/commandlinetools-$o-[0-9]+_latest.zip" | head -1 || true)"
  [[ -n "$url" ]] || die "Couldn't find the Android command-line tools download. Get them from https://developer.android.com/studio#command-tools and unpack into $sdk/cmdline-tools/latest"
  run curl -fL# "$url" -o "$tmp/cmdline.zip"
  unzip -q "$tmp/cmdline.zip" -d "$tmp"
  mkdir -p "$sdk/cmdline-tools"; rm -rf "$sdk/cmdline-tools/latest"; mv "$tmp/cmdline-tools" "$sdk/cmdline-tools/latest"
fi
yes | "$sm" --sdk_root="$sdk" --licenses >/dev/null 2>&1 || true
run "$sm" --sdk_root="$sdk" "platform-tools" "platforms;android-37.2" "build-tools;36.0.0" >/dev/null
printf 'sdk.dir=%s\n' "$sdk" >local.properties
ok "Android SDK in $sdk (local.properties written)"
warn "For bench.sh and test.sh --device without a phone, also install an emulator image, e.g.:"
echo "    $sm --sdk_root=$sdk emulator 'system-images;android-34;default;x86_64'"
echo "    $sdk/cmdline-tools/latest/bin/avdmanager create avd -n fluidcamera_api34 -k 'system-images;android-34;default;x86_64'"

step "Release tools (jq, gpg, gh, git-cliff)"
pm=""
if have brew; then pm="brew install"
elif have apt-get; then pm="sudo apt-get install -y"
elif have dnf; then pm="sudo dnf install -y"
elif have pacman; then pm="sudo pacman -S --needed"
elif have zypper; then pm="sudo zypper install -y"; fi
missing=()
have jq || missing+=(jq)
have gpg || missing+=(gnupg)
have gh || missing+=(gh)
if (( ${#missing[@]} )); then
  if [[ "$pm" == "brew install" ]]; then run brew install "${missing[@]}"
  elif [[ -n "$pm" ]]; then warn "Missing: ${missing[*]}. Install them with:"; echo "    $pm ${missing[*]}"
  else warn "Missing: ${missing[*]}. Install them with your package manager."; fi
else ok "jq, gpg and gh"; fi
if have git-cliff; then ok "git-cliff $(git-cliff --version 2>/dev/null | awk '{print $2}')"
elif have brew; then run brew install git-cliff
elif have cargo; then run cargo install --locked git-cliff
else
  warn "git-cliff is missing (changelog and next version). Either install Rust and run: cargo install --locked git-cliff"
  echo "    or download a release binary from https://github.com/orhun/git-cliff/releases and put it on your PATH."
fi
have shellcheck && ok "shellcheck" || warn "shellcheck not found (optional; lint.sh uses it when present)"

ok "Setup done. Next: ./scripts/doctor.sh, then ./scripts/build.sh"
