#!/usr/bin/env bash
# Checks the UI mockups in mockups/*/mockup.json against the app. Read-only.
#
#   ./scripts/mockup-status.sh          one line per mockup, then a summary line
#   ./scripts/mockup-status.sh --json   the same as JSON
#
# mockup.json fields: name, artifact (the Claude Artifact link), status (draft, approved,
# superseded), approved (date), approved_version, approved_commit, sources (paths or globs of the
# real code it stands for), superseded_by (for superseded ones).
# An approved mockup is:
#   stale    when any of its sources changed in a commit after approved_commit (those commits are
#            listed), or it was approved more than MOCKUP_MAX_DAYS (90) days ago, or
#            MOCKUP_MAX_MINORS (3) or more minor releases have been tagged since approved_version
#   current  otherwise
# "missing link" is added when it has no artifact link or no sources. Exits with 1 if any approved
# mockup is stale (CI shows that as a warning). See mockups/README.md.
. "$(dirname "$0")/_lib.sh"
json=0
case "${1:-}" in -h|--help) usage; exit 0 ;; --json) json=1 ;; "") ;; *) die "Unknown option: $1 (see --help)" ;; esac
have jq || die "Needs jq."
max_days="${MOCKUP_MAX_DAYS:-90}"; max_minors="${MOCKUP_MAX_MINORS:-3}"
now="$(date -u +%s)"
epoch() { date -u -d "$1" +%s 2>/dev/null || date -u -j -f %Y-%m-%d "$1" +%s 2>/dev/null || echo ""; }
has_head=0; git rev-parse -q --verify HEAD >/dev/null && has_head=1
mapfile -t tags < <(git tag -l 'v[0-9]*' 2>/dev/null | grep -E '^v[0-9]+\.[0-9]+\.[0-9]+$' || true)

out="[]"; n=0; n_current=0; n_stale=0; n_other=0
for f in mockups/*/mockup.json; do
  [[ -f "$f" ]] || continue
  n=$((n + 1))
  jq -e . "$f" >/dev/null 2>&1 || die "$f isn't valid JSON."
  folder="$(basename "$(dirname "$f")")"
  name="$(jq -r '.name // empty' "$f")"; [[ -n "$name" ]] || name="$folder"
  st="$(jq -r '.status // "draft"' "$f")"
  link="$(jq -r '.artifact // empty' "$f")"
  appr="$(jq -r '.approved // empty' "$f")"
  aver="$(jq -r '.approved_version // empty' "$f")"
  acommit="$(jq -r '.approved_commit // empty' "$f")"
  by="$(jq -r '.superseded_by // empty' "$f")"
  mapfile -t srcs < <(jq -r '.sources[]?' "$f")
  reasons=(); notes=(); commits=()
  [[ -z "$link" ]] && notes+=("missing link: no artifact")
  (( ${#srcs[@]} )) || notes+=("missing link: no sources listed")
  state="$st"
  if [[ "$st" == approved ]]; then
    if [[ -z "$acommit" ]]; then notes+=("approval commit not recorded yet")
    elif ! git rev-parse -q --verify "$acommit^{commit}" >/dev/null 2>&1; then reasons+=("approved_commit $acommit not found")
    elif (( ${#srcs[@]} && has_head )); then
      specs=(); for s in "${srcs[@]}"; do specs+=(":(glob)$s"); done
      mapfile -t commits < <(git log --format='%h %s' "$acommit..HEAD" -- "${specs[@]}")
      (( ${#commits[@]} )) && reasons+=("${#commits[@]} commit(s) changed its sources")
    fi
    if [[ -n "$appr" ]]; then
      e="$(epoch "$appr")"
      if [[ -n "$e" ]]; then
        days=$(( (now - e) / 86400 ))
        (( days > max_days )) && reasons+=("approved $days days ago")
      fi
    fi
    if [[ "$aver" =~ ([0-9]+)\.([0-9]+)\.[0-9]+ ]]; then
      am="${BASH_REMATCH[1]}"; an="${BASH_REMATCH[2]}"
      minors="$(for t in "${tags[@]}"; do IFS=. read -r ma mi _ <<<"${t#v}"; (( ma > am || (ma == am && mi > an) )) && echo "$ma.$mi" || true; done | sort -u | wc -l | tr -d ' ')"
      (( minors >= max_minors )) && reasons+=("$minors minor releases since $aver")
    fi
    if (( ${#reasons[@]} )); then state=stale; n_stale=$((n_stale + 1)); else state=current; n_current=$((n_current + 1)); fi
  else n_other=$((n_other + 1)); fi
  arr() { printf '%s\n' "$@" | jq -R . | jq -s 'map(select(length > 0))'; }
  out="$(jq --arg n "$name" --arg folder "mockups/$folder" --arg s "$state" --arg st "$st" --arg l "$link" --arg a "$appr" \
    --arg av "$aver" --arg ac "$acommit" --arg by "$by" --argjson r "$(arr "${reasons[@]}")" \
    --argjson no "$(arr "${notes[@]}")" --argjson c "$(arr "${commits[@]}")" \
    '. + [{name: $n, folder: $folder, state: $s, status: $st, artifact: $l, approved: $a, approved_version: $av,
           approved_commit: (if $ac == "" then null else $ac end), superseded_by: (if $by == "" then null else $by end),
           reasons: $r, notes: $no, changed_commits: $c}]' <<<"$out")"
  if (( ! json )); then
    case "$state" in current) c="$G" ;; stale) c="$R" ;; *) c="$Y" ;; esac
    extra=""
    [[ "$st" == approved ]] && extra="approved ${appr:-?} at ${aver:-?}${acommit:+ ($acommit)}"
    [[ "$st" == superseded ]] && extra="replaced by ${by:-?}"
    printf '%-14s %s%-10s%s %s\n' "$name" "$c" "$state" "$N" "$extra"
    [[ -n "$link" ]] && printf '    %s\n' "$link"
    for r in "${reasons[@]}"; do printf '    %s• %s%s\n' "$R" "$r" "$N"; done
    for c2 in "${commits[@]}"; do printf '      %s\n' "$c2"; done
    for x in "${notes[@]}"; do printf '    %s• %s%s\n' "$Y" "$x" "$N"; done
  fi
done
summary="$n mockup(s): $n_current current, $n_stale stale, $n_other draft or superseded"
if (( json )); then jq . <<<"$out"
else echo "$summary"; fi
(( n_stale == 0 ))
