#!/usr/bin/env bash
# Shows or sets the version. VERSION is the one source of truth: the app's versionName and
# versionCode (1.2.3 -> 10203) come from it, and Cargo.toml (the Linux app) is kept equal to it.
#
#   ./scripts/version.sh             print it
#   ./scripts/version.sh 0.2.0       set it (x.y.z, or x.y.z-beta.N for a pre-release)
#   ./scripts/version.sh --bump      set it to the next version git-cliff works out from the
#                                    Conventional Commits since the last tag
#   ./scripts/version.sh --next      print that next version without changing anything
. "$(dirname "$0")/_lib.sh"
next() {
  have git-cliff || die "git-cliff is needed (cargo install --locked git-cliff)."
  local n; n="$(git cliff --bumped-version 2>/dev/null | tail -1 || true)"; n="${n#v}"
  [[ -n "$n" ]] || die "git-cliff couldn't work out the next version."
  echo "$n"
}
set_to() {
  [[ "$1" =~ ^[0-9]+\.[0-9]+\.[0-9]+(-beta\.[0-9]+)?$ ]] || die "Not a version: $1 (x.y.z or x.y.z-beta.N)"
  printf '%s\n' "$1" >VERSION
  # The Linux app's version, in the workspace and in the lock file.
  sed -i -E "s/^version = \"[^\"]+\" # kept equal/version = \"$1\" # kept equal/" Cargo.toml
  sed -i -E '/^name = "fluidcamera(-core)?"$/{n;s/^version = .*/version = "'"$1"'"/}' Cargo.lock
  ok "Version is now $1"
}
case "${1:-}" in
  -h|--help) usage ;;
  "") version; echo ;;
  --next) next ;;
  --bump) set_to "$(next)" ;;
  *) set_to "${1#v}" ;;
esac
