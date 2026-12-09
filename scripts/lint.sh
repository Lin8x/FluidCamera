#!/usr/bin/env bash
# Static checks: Android lint (errors fail; settings in app/build.gradle.kts) and the scripts
# (bash -n, plus shellcheck when it's installed). No extra Kotlin linter: the code follows the
# official Kotlin style (gradle.properties) and Android lint covers the rest.
#
#   ./scripts/lint.sh             everything
#   ./scripts/lint.sh --scripts   only the scripts (no Gradle)
. "$(dirname "$0")/_lib.sh"
only_scripts=0
case "${1:-}" in "") ;; --scripts) only_scripts=1 ;; -h|--help) usage; exit 0 ;; *) die "Unknown option: $1 (see --help)" ;; esac
fail=0

if (( ! only_scripts )); then
  step "Android lint"
  if run ./gradlew --console=plain -q lint; then ok "no lint errors (report: app/build/reports/lint-results-debug.html)"
  else warn "lint found errors: app/build/reports/lint-results-debug.html"; fail=1; fi
fi

step "Scripts"
for f in scripts/*.sh; do bash -n "$f" || { warn "syntax error in $f"; fail=1; }; done
ok "bash -n"
if have shellcheck; then
  if shellcheck -S warning -x scripts/*.sh; then ok "shellcheck"; else fail=1; fi
else warn "shellcheck not installed; skipped (CI runs it)"; fi
for f in scripts/*.sh; do [[ -x "$f" || "$f" == scripts/_lib.sh ]] || { warn "$f isn't executable: chmod +x $f"; fail=1; }; done

(( fail )) && die "Lint found problems."
ok "Lint passed"
