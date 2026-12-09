#!/usr/bin/env bash
# Tidies whitespace without adding a formatter dependency: removes trailing spaces and makes sure
# every text file ends with exactly one newline, in the files git tracks (or would track).
# Kotlin follows the official Kotlin style (Android Studio: Code > Reformat Code); no formatter is
# enforced in the build so diffs stay small. ./scripts/lint.sh reports real problems.
#
#   ./scripts/format.sh           fix the files
#   ./scripts/format.sh --check   only list files that need fixing (exit 1 if any)
. "$(dirname "$0")/_lib.sh"
check=0
case "${1:-}" in "") ;; --check) check=1 ;; -h|--help) usage; exit 0 ;; *) die "Unknown option: $1 (see --help)" ;; esac
changed=0
while IFS= read -r -d '' f; do
  [[ -f "$f" ]] || continue
  case "$f" in *.kt|*.kts|*.xml|*.md|*.sh|*.yml|*.yaml|*.toml|*.json|*.txt|*.properties|*.pro|*.html|*.css|*.js|*.svg|VERSION|.gitignore) ;; *) continue ;; esac
  [[ "$f" == gradlew* ]] && continue
  bad=0
  grep -qE '[[:space:]]+$' "$f" && bad=1
  [[ -s "$f" && "$(tail -c1 "$f" | od -An -c | tr -d ' ')" != '\n' ]] && bad=1
  [[ -s "$f" && -z "$(tail -n1 "$f")" ]] && bad=1
  (( bad )) || continue
  changed=$((changed + 1))
  if (( check )); then echo "  $f"; continue; fi
  sed -i -E 's/[[:space:]]+$//' "$f"
  # One newline at the end, no blank lines after the last line.
  # (written back with cat so the file keeps its permissions)
  content="$(cat "$f")"; printf '%s\n' "$content" >"$f"
  echo "  fixed $f"
done < <(git ls-files -z --cached --others --exclude-standard)
if (( check )); then (( changed )) && die "$changed file(s) need ./scripts/format.sh"; ok "Whitespace is tidy"
else ok "$changed file(s) tidied"; fi
