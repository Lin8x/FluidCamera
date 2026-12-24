#!/usr/bin/env bash
# Removes build output.
#
#   ./scripts/clean.sh         ./gradlew clean, dist/ and build/smoke/ (smoke test screenshots)
#   ./scripts/clean.sh --all   also Gradle's, Kotlin's and Rust's build folders (.gradle/, .kotlin/, target/)
#
# Never touches the signing keys, local.properties or bench results.
. "$(dirname "$0")/_lib.sh"
all=0
case "${1:-}" in "") ;; --all) all=1 ;; -h|--help) usage; exit 0 ;; *) die "Unknown option: $1 (see --help)" ;; esac
run ./gradlew --console=plain -q clean || warn "gradle clean failed; removing the build folders directly"
run rm -rf dist build/smoke app/build baselineprofile/build packaging/linux/out
if (( all )); then
  run rm -rf .gradle .kotlin build target
fi
ok "Clean"
