#!/usr/bin/env bash
# Static checks: Android lint (errors fail; settings in app/build.gradle.kts) and the scripts
# (bash -n, plus shellcheck when it's installed). No extra Kotlin linter: the code follows the
# official Kotlin style (gradle.properties) and Android lint covers the rest.
#
#   ./scripts/lint.sh             everything
#   ./scripts/lint.sh --scripts   only the scripts (no Gradle)
#   ./scripts/lint.sh linux       only the Linux app: cargo fmt, clippy, and qmllint for syntax errors
. "$(dirname "$0")/_lib.sh"
only_scripts=0; linux=1; have docker || [[ -n "${FLUIDCAMERA_NATIVE:-}" ]] || linux=0
case "${1:-}" in "") ;; linux) only_scripts=2 ;; --scripts) only_scripts=1 ;; -h|--help) usage; exit 0 ;; *) die "Unknown option: $1 (see --help)" ;; esac
fail=0

if (( ! only_scripts )); then
  step "Android lint"
  if run ./gradlew --console=plain -q lint; then ok "no lint errors (report: app/build/reports/lint-results-debug.html)"
  else warn "lint found errors: app/build/reports/lint-results-debug.html"; fail=1; fi
fi

if (( only_scripts != 1 && linux )); then
  step "Linux app"
  if in_linux "cargo fmt --check && cargo clippy --locked --workspace --all-targets --features testing -- -D warnings && qmllint --bare -I /none linux/qml/*.qml 2>&1 | { ! grep -E 'Error:.*(Expected|Unexpected|Syntax)'; }" >/tmp/fc-lint.$$ 2>&1; then ok "cargo fmt, clippy and QML syntax"
  else grep -vE '^ +(Compiling|Checking)|^warning: fluidcamera@' /tmp/fc-lint.$$ | tail -40; warn "the Linux app has problems"; fail=1; fi
  rm -f /tmp/fc-lint.$$
fi
(( only_scripts == 2 )) && { (( fail )) && die "Lint found problems."; ok "Lint passed"; exit 0; }

step "Scripts"
for f in scripts/*.sh packaging/linux/package.sh install.sh; do bash -n "$f" || { warn "syntax error in $f"; fail=1; }; done
ok "bash -n"
if have shellcheck; then
  if shellcheck -S warning -x scripts/*.sh; then ok "shellcheck"; else fail=1; fi
else warn "shellcheck not installed; skipped (CI runs it)"; fi
for f in scripts/*.sh; do [[ -x "$f" || "$f" == scripts/_lib.sh ]] || { warn "$f isn't executable: chmod +x $f"; fail=1; }; done

(( fail )) && die "Lint found problems."
ok "Lint passed"
