#!/usr/bin/env bash
# Ships a release from main.
#
#   ./scripts/release.sh                     next version from the commits (git cliff --bumped-version)
#   ./scripts/release.sh --version 0.2.0     a version you pick (0.2.0-beta.1 makes a pre-release)
#   ./scripts/release.sh --dry-run           print every step, change nothing
#
#  1. must be on main with a clean tree. From another (clean) branch it switches to main and
#     merges that branch in locally (fast-forward when possible). Uncommitted changes stop it.
#  2. git pull --ff-only. If main and origin/main have both changed it stops and explains; it
#     never forces anything.
#  3. ./scripts/test.sh and ./scripts/bench.sh. bench.sh needs a phone or emulator: if none is
#     attached it starts the AVD named by $FLUIDCAMERA_AVD (or your first one) without a window,
#     and shuts it down afterwards.
#  4. writes the version to VERSION
#  5. CHANGELOG.md with git-cliff, the release notes for just this version, and the F-Droid
#     changelog (fastlane/metadata/android/en-US/changelogs/<versionCode>.txt)
#     docs/release-notes/X.Y.Z.md, when there is one, goes on top of the release notes.
#  6. signed commit "chore(release): vX.Y.Z" on main, signed annotated tag, pushes main and the tag
#  7. if the signing secrets are on GitHub: watches the Release workflow for the tag (gh run
#     watch), then checks the published release with verify.sh --release.
#     Otherwise: build.sh release --official, release-assets.sh dist --sign, verify.sh dist,
#     gh release create (a pre-release for x.y.z-suffix), then verify.sh --release.
#  8. ./scripts/status.sh
# Tests, bench, signing and verification are never skipped; any failure stops the release.
. "$(dirname "$0")/_lib.sh"
want=""; dry=0
while [[ $# -gt 0 ]]; do
  case "$1" in
    --version) want="${2:?--version needs X.Y.Z}"; shift 2 ;;
    --dry-run|--dry) dry=1; shift ;;
    -h|--help) usage; exit 0 ;;
    *) die "Unknown option: $1 (see --help)" ;;
  esac
done
act() { if (( dry )); then echo "  ${D}would run:${N} $*"; else run "$@"; fi; }
# In a dry run a failed check is reported and the run goes on, so every step is shown.
blocked=0
stop() { if (( dry )); then warn "$*"; blocked=1; else die "$*"; fi; }
emu_pid=""; emu_serial=""; status_done=0; notes=""
cleanup() {
  if [[ -n "$emu_pid" ]]; then
    "$(adb_bin)" -s "$emu_serial" emu kill >/dev/null 2>&1 || kill "$emu_pid" 2>/dev/null || true
  fi
  (( dry )) && [[ -n "$notes" ]] && rm -f "$notes" "$notes.all"
  # A dry run always ends with status.sh, even when it stopped early.
  if (( dry && ! status_done )); then echo; step "Status"; ./scripts/status.sh || true; fi
}
trap cleanup EXIT
(( dry )) && warn "Dry run: nothing will be changed."

step "1. main, clean"
[[ -z "$(git status --porcelain)" ]] || stop "Uncommitted changes. Commit or stash them first (git status shows them)."
git rev-parse -q --verify HEAD >/dev/null || die "No commits yet. Commit the project first."
br="$(git symbolic-ref --short -q HEAD || true)"
[[ -n "$br" ]] || die "Not on a branch (detached HEAD). git switch main first."
if [[ "$br" != main ]]; then
  warn "On $br: merging it into main locally."
  act git switch main
  if (( dry )); then
    git merge-base --is-ancestor main "$br" && echo "  (fast-forward)" || echo "  (a merge commit; stops if there are conflicts)"
  elif ! git merge --ff-only "$br" 2>/dev/null; then
    git merge --no-edit -S "$br" || { git merge --abort 2>/dev/null || true; die "Merging $br into main had conflicts. Nothing was changed; merge it yourself, then run this again."; }
  fi
  ok "$br merged into main"
else ok "main, clean"; fi

step "2. Up to date with GitHub"
if git fetch --quiet origin 2>/dev/null && git rev-parse -q --verify origin/main >/dev/null; then
  if (( dry )); then
    if git merge-base --is-ancestor origin/main HEAD; then ok "nothing to pull"
    elif git merge-base --is-ancestor HEAD origin/main; then ok "would fast-forward to origin/main"
    else stop "main and origin/main have both changed, so git pull --ff-only would fail. Rebase or merge yourself (git pull --rebase), then run this again."; fi
  else
    git pull --ff-only --quiet origin main || die "git pull --ff-only failed: main and origin/main have both changed. Rebase or merge yourself (git pull --rebase), check the result, then run this again. Nothing was forced."
    ok "up to date with origin/main"
  fi
else
  git ls-remote --exit-code origin >/dev/null 2>&1 && warn "origin has no main yet; this release pushes it." \
    || die "Can't reach origin ($(git remote get-url origin 2>/dev/null || echo 'no remote')). Check your network and SSH key."
fi

step "Checking what the release needs"
problems=()
have git-cliff || problems+=("git-cliff is missing (cargo install --locked git-cliff)")
have jq || problems+=("jq is missing")
have gpg || problems+=("gpg is missing")
have gh && gh auth status >/dev/null 2>&1 || problems+=("gh isn't signed in (gh auth login)")
[[ -n "$(git config user.signingkey)" ]] || problems+=("no signing key for the commit and tag (git config user.signingkey)")
[[ -x scripts/bench.sh ]] || problems+=("scripts/bench.sh is missing; releases always run it")
for f in docs/release-key.asc docs/release-key.fingerprint docs/android-signing-certificate.sha256; do [[ -s "$f" ]] || problems+=("$f is missing (./scripts/keys.sh)"); done
secrets="$(gh secret list --repo "$REPO" --json name --jq '.[].name' 2>/dev/null || true)"
ci=1
for s in RELEASE_GPG_PRIVATE_KEY RELEASE_GPG_PASSPHRASE ANDROID_KEYSTORE_B64 ANDROID_KEYSTORE_PASSWORD ANDROID_KEY_ALIAS; do
  grep -qx "$s" <<<"$secrets" || ci=0
done
if (( ci )); then ok "signing secrets are on GitHub: the Release workflow builds and signs"
else
  warn "signing secrets aren't on GitHub (./scripts/keys.sh --publish): building and signing here"
  have_passphrase || problems+=("the signing passphrase is missing: create $PASS_FILE (mode 600)")
  [[ -n "$(latest_backup)" ]] || problems+=("no key backup in $BACKUP_DIR")
fi
if (( ${#problems[@]} )); then
  for p in "${problems[@]}"; do warn "$p"; done
  blocked=1
  (( dry )) || die "Fix the above first (./scripts/doctor.sh helps)."
fi

step "3. Tests and benchmarks"
act ./scripts/test.sh
adb="$(adb_bin)"
if ! "$adb" devices 2>/dev/null | awk 'NR>1 && $2=="device"' | grep -q .; then
  emu="$(sdk_dir)/emulator/emulator"
  [[ -x "$emu" ]] || die "bench.sh needs a phone or emulator, and the Android emulator isn't installed (sdkmanager emulator)."
  avd="${FLUIDCAMERA_AVD:-$("$emu" -list-avds 2>/dev/null | head -1)}"
  [[ -n "$avd" ]] || die "bench.sh needs a phone or emulator: plug in a phone, or create an AVD (see ./scripts/setup.sh)."
  if (( dry )); then echo "  ${D}would start:${N} emulator -avd $avd -no-window -no-audio -no-boot-anim"
  else
    step "Starting the $avd emulator (no window)"
    port=5584; emu_serial="emulator-$port"
    mkdir -p build
    "$emu" -avd "$avd" -port "$port" -no-window -no-audio -no-boot-anim -no-snapshot-save >build/emulator.log 2>&1 &
    emu_pid=$!
    "$adb" -s "$emu_serial" wait-for-device
    for _ in $(seq 1 150); do [[ "$("$adb" -s "$emu_serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]] && break; sleep 2; done
    [[ "$("$adb" -s "$emu_serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]] || die "The emulator didn't finish booting (build/emulator.log)."
    export ANDROID_SERIAL="$emu_serial"
    ok "$avd is running"
  fi
fi
FLUIDCAMERA_RELEASING="${want#v}" act ./scripts/bench.sh
act ./scripts/test.sh linux
act ./scripts/bench.sh linux

step "4. Version"
cur="$(version)"
if [[ -n "$want" ]]; then new="${want#v}"
else
  have git-cliff || die "git-cliff is needed to work out the version."
  new="$(git cliff --bumped-version 2>/dev/null | tail -1 || true)"; new="${new#v}"
fi
[[ "$new" =~ ^[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.]+)?$ ]] || die "Not a release version: '$new'"
tag="v$new"
git rev-parse -q --verify "refs/tags/$tag" >/dev/null && stop "Tag $tag already exists."
pre=0; [[ "$new" == *-* ]] && pre=1
ok "$tag (VERSION is $cur)$( (( pre )) && echo ', a pre-release')"
act ./scripts/version.sh "$new"

step "5. Changelog and release notes"
if (( dry )); then notes="$(mktemp)"; else mkdir -p build; notes="build/release-notes-$tag.md"; fi
git cliff --unreleased --tag "$tag" --strip header >"$notes" 2>/dev/null || die "git-cliff couldn't write the release notes."
# A few words in front of the list of commits, written by hand for releases that need them.
if [[ -f "docs/release-notes/$new.md" ]]; then cat "docs/release-notes/$new.md" "$notes" >"$notes.all" && mv "$notes.all" "$notes"; fi
sed 's/^/    /' "$notes" | head -40
act git cliff --tag "$tag" -o CHANGELOG.md
IFS=. read -r ma mi pa <<<"${new%%-*}"; code=$((ma * 10000 + mi * 100 + pa))
fl="fastlane/metadata/android/en-US/changelogs/$code.txt"
if [[ -f "$fl" ]]; then ok "$fl is already there"
elif (( dry )); then echo "  ${D}would write:${N} $fl"
else
  sed -E '/^#/d; s/ \([0-9a-f]{7}\)$//; s/\*\*//g; /^$/d' "$notes" | head -c 480 >"$fl"; echo >>"$fl"
  ok "$fl"
fi

step "6. Commit, tag and push"
act git add VERSION Cargo.toml Cargo.lock CHANGELOG.md "$fl"
act git commit -S -m "chore(release): $tag"
act git tag -s "$tag" -m "FluidCamera $new"
act git push --atomic origin main "refs/tags/$tag"

step "7. Build, sign and publish"
if (( ci )); then
  if (( dry )); then echo "  ${D}would watch:${N} the Release workflow for $tag (gh run watch), then ./scripts/verify.sh --release $tag"
  else
    id=""
    for _ in $(seq 1 60); do
      id="$(gh run list --repo "$REPO" --workflow release.yml --branch "$tag" --json databaseId --jq '.[0].databaseId' 2>/dev/null || true)"
      [[ -n "$id" ]] && break; sleep 5
    done
    [[ -n "$id" ]] || die "The Release workflow for $tag didn't start. Look at https://github.com/$REPO/actions"
    gh run watch "$id" --repo "$REPO" --exit-status --interval 20 || die "The Release workflow failed: gh run view $id --repo $REPO --log-failed"
    ./scripts/verify.sh --release "$tag"
  fi
else
  act ./scripts/build.sh release --official
  act ./scripts/build.sh linux --official
  act ./packaging/linux/try.sh dist
  act ./scripts/release-assets.sh dist --sign
  act ./scripts/verify.sh dist
  files=(); for f in "${RELEASE_FILES[@]}"; do files+=("dist/$f"); done
  flags=(--repo "$REPO" --title "FluidCamera $new" --notes-file "$notes" --verify-tag)
  (( pre )) && flags+=(--prerelease)
  act gh release create "$tag" "${flags[@]}" "${files[@]}"
  act ./scripts/verify.sh --release "$tag"
fi
if (( dry )); then
  (( blocked )) && warn "Dry run finished: $tag can't be released until the warnings above are fixed. Nothing changed." \
    || ok "Dry run finished: would release $tag. Nothing changed."
else ok "Released $tag: https://github.com/$REPO/releases/tag/$tag"; fi

step "8. Status"
status_done=1
./scripts/status.sh
