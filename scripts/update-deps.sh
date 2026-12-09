#!/usr/bin/env bash
# Updates the Gradle plugins and libraries to their newest stable versions, locally on main
# (no Dependabot or Renovate).
#
#   ./scripts/update-deps.sh           update, test, bench, commit "build(deps): update dependencies"
#   ./scripts/update-deps.sh --check   only list what has a newer stable version
#
# Reads build.gradle.kts, app/build.gradle.kts and baselineprofile/build.gradle.kts: plugin
# versions (id("x") version "y"), "group:artifact:version" strings, and shared version values
# (val camerax = "1.7.0"). Newest versions come from maven-metadata.xml on Google Maven, then
# Maven Central, then the Gradle plugin portal; alpha, beta, rc, dev, eap and milestone versions
# are ignored. After updating it runs ./scripts/test.sh and ./scripts/bench.sh (needs a phone or
# emulator). If they fail it restores the files (git checkout), tries each update on its own to
# find the one that breaks, says which, keeps the others if they pass together, and commits
# only what passes.
. "$(dirname "$0")/_lib.sh"
check=0
case "${1:-}" in "") ;; --check) check=1 ;; -h|--help) usage; exit 0 ;; *) die "Unknown option: $1 (see --help)" ;; esac
have curl || die "Needs curl."
have python3 || die "Needs python3 (for exact text replacement)."
files=(build.gradle.kts app/build.gradle.kts baselineprofile/build.gradle.kts)

stable() { grep -viE '(alpha|beta|rc|dev|eap|snapshot|preview|-m[0-9]|\.m[0-9]|-pr[0-9]?)' || true; }
newest() { # group artifact -> newest stable version, or nothing
  local g="$1" a="$2" p r xml
  p="${g//.//}/$a/maven-metadata.xml"
  for r in https://dl.google.com/android/maven2 https://repo1.maven.org/maven2 https://plugins.gradle.org/m2; do
    xml="$(curl -fsSL -m 20 "$r/$p" 2>/dev/null)" || continue
    grep -oE '<version>[^<]+</version>' <<<"$xml" | sed -E 's#</?version>##g' | stable | sort -V | tail -1
    return
  done
}
newer() { [[ "$1" != "$2" && "$(printf '%s\n%s\n' "$1" "$2" | sort -V | tail -1)" == "$2" ]]; }

# Each update: file<TAB>old text<TAB>new text<TAB>label
updates=()
step "Looking for newer stable versions"
for f in "${files[@]}"; do
  [[ -f "$f" ]] || continue
  # Plugins
  while IFS=$'\t' read -r id cur; do
    [[ -n "$id" ]] || continue
    n="$(newest "$id" "$id.gradle.plugin")"
    if [[ -z "$n" ]]; then warn "$id: couldn't look it up"; continue; fi
    if newer "$cur" "$n"; then updates+=("$f"$'\t'"id(\"$id\") version \"$cur\""$'\t'"id(\"$id\") version \"$n\""$'\t'"plugin $id $cur → $n")
    else echo "  ${D}$id $cur (newest)${N}"; fi
  done < <(sed -nE 's/.*id\("([^"]+)"\) version "([^"]+)".*/\1\t\2/p' "$f")
  # group:artifact:version literals
  while IFS=$'\t' read -r g a cur; do
    [[ -n "$g" ]] || continue
    n="$(newest "$g" "$a")"
    if [[ -z "$n" ]]; then warn "$g:$a: couldn't look it up"; continue; fi
    if newer "$cur" "$n"; then updates+=("$f"$'\t'"\"$g:$a:$cur\""$'\t'"\"$g:$a:$n\""$'\t'"$g:$a $cur → $n")
    else echo "  ${D}$g:$a $cur (newest)${N}"; fi
  done < <(grep -oE '"[A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+:[0-9][^"$]*"' "$f" | tr -d '"' | awk -F: '{print $1"\t"$2"\t"$3}' | sort -u)
  # Shared version values: val name = "x" used as "group:artifact:$name"
  while IFS=$'\t' read -r var cur; do
    [[ -n "$var" ]] || continue
    ga="$(grep -oE "\"[A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+:\\\$$var\"" "$f" | head -1 | tr -d '"')"
    [[ -n "$ga" ]] || continue
    g="${ga%%:*}"; a="${ga#*:}"; a="${a%%:*}"
    n="$(newest "$g" "$a")"
    if [[ -z "$n" ]]; then warn "$var ($g:$a): couldn't look it up"; continue; fi
    if newer "$cur" "$n"; then updates+=("$f"$'\t'"val $var = \"$cur\""$'\t'"val $var = \"$n\""$'\t'"$var ($g) $cur → $n")
    else echo "  ${D}$var ($g) $cur (newest)${N}"; fi
  done < <(sed -nE 's/^[[:space:]]*val ([A-Za-z_][A-Za-z0-9_]*) = "([0-9][^"]*)".*/\1\t\2/p' "$f")
done

if (( ${#updates[@]} == 0 )); then ok "Everything is on its newest stable version."; exit 0; fi
step "${#updates[@]} update(s)"
for u in "${updates[@]}"; do echo "  ${u##*$'\t'}"; done
(( check )) && exit 0

[[ "$(git symbolic-ref --short -q HEAD)" == main ]] || die "Run this on main (git switch main)."
[[ -z "$(git status --porcelain -- "${files[@]}")" ]] || die "The build files have uncommitted changes. Commit or stash them first."
[[ -z "$(git status --porcelain)" ]] || warn "Other uncommitted changes exist; only the build files will be committed."
[[ -x scripts/bench.sh ]] || die "scripts/bench.sh is missing; updates are always benchmarked."

apply() { # apply the given updates
  local u f old new
  for u in "$@"; do
    IFS=$'\t' read -r f old new _ <<<"$u"
    python3 - "$f" "$old" "$new" <<'PY'
import sys
p, old, new = sys.argv[1:4]
s = open(p, encoding="utf-8").read()
if old not in s: sys.exit(f"{p}: {old} not found")
open(p, "w", encoding="utf-8").write(s.replace(old, new))
PY
  done
}
restore() { git checkout -- "${files[@]}"; }
passes() { ./scripts/test.sh && ./scripts/bench.sh; }

step "Trying all updates together"
apply "${updates[@]}"
if passes; then good=("${updates[@]}")
else
  warn "Tests or benchmarks failed. Restoring the build files and trying each update on its own."
  restore
  good=(); bad=()
  for u in "${updates[@]}"; do
    step "Trying ${u##*$'\t'}"
    apply "$u"
    if passes; then good+=("$u"); else bad+=("$u"); fi
    restore
  done
  for u in "${bad[@]}"; do warn "breaks the build, tests or benchmarks: ${u##*$'\t'}"; done
  if (( ${#good[@]} == 0 )); then die "No update passes on its own. The build files are unchanged."; fi
  step "Trying the ${#good[@]} update(s) that passed, together"
  apply "${good[@]}"
  passes || { restore; die "The passing updates fail together. The build files are unchanged; update them one at a time."; }
fi

step "Committing"
git add -- "${files[@]}"
msg="build(deps): update dependencies"$'\n\n'"$(for u in "${good[@]}"; do echo "- ${u##*$'\t'}"; done)"
run git commit -S -m "$msg"
ok "Committed on main (${#good[@]} update(s)). Push with: git push origin main"
