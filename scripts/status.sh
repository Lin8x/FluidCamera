#!/usr/bin/env bash
# Where FluidCamera stands. Read-only: it never changes anything (apart from git fetch).
#
#   ./scripts/status.sh              git fetch first, then everything below
#   ./scripts/status.sh --no-fetch   use what git already knows
#   ./scripts/status.sh --json       the same, as JSON
#   ./scripts/status.sh --offline    no network at all (local git only)
#
# Shows:
#   Local            branch (warns if not main), VERSION, latest tag, commit, uncommitted files,
#                    ahead/behind origin/main
#   main on GitHub   VERSION on origin/main and its latest commit
#   Latest release   version, date, stable or beta; whether every release file is attached, and
#                    separately the checksums and signature (the shared lists in scripts/_lib.sh);
#                    a newer pre-release if there is one
#   Waiting          commits on main since the latest tag, grouped by type; the next version
#                    (git cliff --bumped-version); drafts; running or failed release workflows
#   Mockups          the summary from mockup-status.sh
# and one summary line. GitHub details come from gh when signed in, otherwise from the public API
# (drafts are only visible with gh). If GitHub can't be reached it says so.
. "$(dirname "$0")/_lib.sh"
fetch=1; json=0; offline=0
for a in "$@"; do
  case "$a" in
    --no-fetch) fetch=0 ;; --json) json=1 ;; --offline) offline=1; fetch=0 ;;
    -h|--help) usage; exit 0 ;; *) die "Unknown option: $a (see --help)" ;;
  esac
done
have jq || die "status.sh needs jq."
say() { (( json )) || echo "$@"; }
arr() { printf '%s\n' "$@" | jq -R . | jq -s 'map(select(length > 0))'; }

# ---- local
fetched=true
if (( fetch )); then git fetch --quiet --tags origin 2>/dev/null || fetched=false; else fetched=false; fi
branch="$(git symbolic-ref --short -q HEAD || echo detached)"; ver="$(version)"
has_head=false; git rev-parse -q --verify HEAD >/dev/null && has_head=true
tag="$($has_head && git describe --tags --abbrev=0 --match 'v[0-9]*' 2>/dev/null || true)"
commit="$($has_head && git log -1 --format='%h %s' || echo "no commits yet")"
dirty="$(git status --porcelain | wc -l | tr -d ' ')"
ahead=0; behind=0; main_ver=""; main_commit=""; has_origin=false
if git rev-parse -q --verify origin/main >/dev/null; then
  has_origin=true
  $has_head && read -r ahead behind < <(git rev-list --left-right --count HEAD...origin/main)
  main_ver="$(git show origin/main:VERSION 2>/dev/null | tr -d ' \n' || true)"
  main_commit="$(git log -1 --format='%h %s (%cr)' origin/main)"
fi
ref=HEAD; $has_origin && ref=origin/main
pending=()
if $has_head || $has_origin; then mapfile -t pending < <(git log --format='%s' "${tag:+$tag..}$ref" 2>/dev/null || true); fi
declare -A groups=()
for s in "${pending[@]}"; do
  t="$(sed -nE 's/^([a-z]+)(\([^)]*\))?!?:.*/\1/p' <<<"$s")"; [[ -n "$t" ]] || t=other
  groups[$t]=$(( ${groups[$t]:-0} + 1 ))
done
groups_json="$(for k in "${!groups[@]}"; do printf '%s\t%s\n' "$k" "${groups[$k]}"; done | jq -Rn '[inputs | split("\t") | {(.[0]): (.[1] | tonumber)}] | add // {}')"
next=""; if have git-cliff && (( ${#pending[@]} )); then next="$(git cliff --bumped-version 2>/dev/null | tail -1 || true)"; fi

# ---- GitHub
src=none; reach=true; on_github=true
if (( ! offline )); then
  if have gh && gh auth status >/dev/null 2>&1; then src=gh; elif have curl; then src=public; else reach=false; fi
fi
api() {
  case "$src" in
    gh) gh api "repos/$REPO$1" 2>/dev/null ;;
    public) curl -fsSL -m 15 -H 'Accept: application/vnd.github+json' "https://api.github.com/repos/$REPO$1" 2>/dev/null ;;
    *) return 1 ;;
  esac
}
rels='[]'; runs='{"workflow_runs":[]}'
if (( offline )); then reach=false
elif $reach; then
  if ! api "" >/dev/null; then
    if curl -fsS -m 10 -o /dev/null https://api.github.com/ 2>/dev/null; then on_github=false; else reach=false; fi
  else
    rels="$(api '/releases?per_page=30')" || rels='[]'
    runs="$(api '/actions/workflows/release.yml/runs?per_page=10')" || runs='{"workflow_runs":[]}'
  fi
fi
latest="$(jq -c '[.[] | select(.draft == false)] | first // {}' <<<"$rels")"
stable="$(jq -c '[.[] | select(.draft == false and .prerelease == false)] | first // {}' <<<"$rels")"
newer_pre="$(jq -c --argjson s "$stable" '[.[] | select(.draft == false and .prerelease == true and (.published_at > ($s.published_at // "")))] | first // {}' <<<"$rels")"
drafts="$(jq '[.[] | select(.draft)] | length' <<<"$rels")"
rel_tag="$(jq -r '.tag_name // ""' <<<"$latest")"
mapfile -t attached < <(jq -r '.assets[]?.name' <<<"$latest")
miss_files=(); miss_sigs=(); n_files=0
if [[ -n "$rel_tag" ]]; then
  for a in "${RELEASE_FILES[@]}"; do
    [[ " ${RELEASE_SIGNATURE_FILES[*]} " == *" $a "* ]] && continue
    n_files=$((n_files + 1))
    [[ " ${attached[*]} " == *" $a "* ]] || miss_files+=("$a")
  done
  for a in "${RELEASE_SIGNATURE_FILES[@]}"; do [[ " ${attached[*]} " == *" $a "* ]] || miss_sigs+=("$a"); done
fi
wf_running="$(jq '[.workflow_runs[]? | select(.status != "completed")] | length' <<<"$runs")"
wf_failed="$(jq '[.workflow_runs[:5][]? | select(.conclusion == "failure")] | length' <<<"$runs")"
running_tags="$(jq -r '[.workflow_runs[]? | select(.status != "completed") | .head_branch] | join(", ")' <<<"$runs")"

# ---- mockups
mock_summary="$(./scripts/mockup-status.sh 2>/dev/null | tail -1 || true)"
mock_stale=false; ./scripts/mockup-status.sh >/dev/null 2>&1 || mock_stale=true

# ---- summary
rv="${rel_tag#v}"
if [[ -n "$rel_tag" && "$ver" == "$rv" && "${main_ver:-$ver}" == "$rv" && ${#pending[@]} -eq 0 && "$dirty" == 0 && "$ahead" == 0 && "$behind" == 0 ]]; then
  summary="Up to date: local = main = release $rv"
elif [[ -n "$rel_tag" ]]; then
  summary="main is ${#pending[@]} commit(s) ahead of release $rv${next:+ → next would be ${next#v}}"
else
  summary="No release yet: ${#pending[@]} commit(s) on $($has_origin && echo main || echo "$branch")${next:+ → first would be ${next#v}}"
fi
[[ -n "$rel_tag" && ( ${#miss_files[@]} -gt 0 || ${#miss_sigs[@]} -gt 0 ) ]] && summary="$summary · release $rv is missing files"
[[ "$branch" != main ]] && summary="$summary · on $branch, not main"
(( dirty )) && summary="$summary · $dirty uncommitted"
(( ahead )) && summary="$summary · $ahead unpushed"
(( behind )) && summary="$summary · $behind to pull"
(( wf_running )) && summary="$summary · release workflow running"
$mock_stale && summary="$summary · stale mockup"
(( offline )) && summary="$summary · offline"
(( ! offline )) && ! $reach && summary="$summary · GitHub unreachable"
$reach && ! $on_github && summary="$summary · $REPO isn't on GitHub yet"

if (( json )); then
  jq -n --arg branch "$branch" --arg ver "$ver" --arg tag "$tag" --arg commit "$commit" --argjson dirty "$dirty" \
    --argjson ahead "$ahead" --argjson behind "$behind" --arg mv "$main_ver" --arg mc "$main_commit" --argjson fetched "$fetched" \
    --argjson reach "$reach" --argjson on "$on_github" --arg src "$src" --argjson latest "$latest" --argjson pre "$newer_pre" \
    --argjson mf "$(arr "${miss_files[@]}")" --argjson ms "$(arr "${miss_sigs[@]}")" \
    --argjson waiting "${#pending[@]}" --argjson groups "$groups_json" --arg next "$next" --argjson drafts "$drafts" \
    --argjson running "$wf_running" --argjson failed "$wf_failed" --arg mock "$mock_summary" --argjson mstale "$mock_stale" \
    --arg summary "$summary" '{
      local: {branch: $branch, version: $ver, latest_tag: $tag, commit: $commit, uncommitted: $dirty, ahead: $ahead, behind: $behind, fetched: $fetched},
      main: {version: $mv, commit: $mc},
      github: {reachable: $reach, repo_exists: $on, source: $src},
      release: {version: ($latest.tag_name // null), date: ($latest.published_at // null),
                channel: (if $latest.prerelease then "beta" elif $latest.tag_name then "stable" else null end),
                missing_files: $mf, missing_signatures: $ms, newer_prerelease: ($pre.tag_name // null)},
      waiting: {commits: $waiting, by_type: $groups, next_version: $next, drafts: $drafts,
                release_runs_running: $running, release_runs_failed: $failed},
      mockups: {summary: $mock, stale: $mstale},
      summary: $summary}'
  exit 0
fi

step "Local"
[[ "$branch" == main ]] && say "  branch     main" || warn "branch $branch (releases come from main: git switch main)"
say "  version    $ver (VERSION)"
say "  last tag   ${tag:-none}"
say "  commit     $commit"
say "  changes    $dirty uncommitted file(s)"
if $has_origin; then say "  vs main    $ahead ahead (unpushed), $behind behind (unpulled)$($fetched || echo "  (not fetched; as git last saw it)")"
else say "  vs main    origin/main unknown (nothing pushed yet, or not fetched)"; fi
step "main on GitHub"
say "  version    ${main_ver:-unknown}"
say "  commit     ${main_commit:-unknown}"
step "Latest release"
if (( offline )); then say "  (skipped: --offline)"
elif ! $reach; then warn "GitHub can't be reached right now, so release details are unknown."
elif ! $on_github; then say "  github.com/$REPO doesn't exist yet (or is private and gh isn't signed in)"
elif [[ -z "$rel_tag" ]]; then say "  none yet"
else
  say "  $rel_tag  $(jq -r '.published_at' <<<"$latest")  $(jq -r 'if .prerelease then "beta" else "stable" end' <<<"$latest")"
  (( ${#miss_files[@]} )) && warn "missing ${#miss_files[@]} file(s): ${miss_files[*]}" || ok "all $n_files release files attached"
  (( ${#miss_sigs[@]} )) && warn "missing checksums/signature: ${miss_sigs[*]}" || ok "${RELEASE_SIGNATURE_FILES[*]} attached"
  [[ -n "$(jq -r '.tag_name // ""' <<<"$newer_pre")" ]] && say "  newer pre-release: $(jq -r .tag_name <<<"$newer_pre")"
fi
[[ "$src" == public ]] && say "  ${D}(public API: drafts are only visible with gh signed in)${N}"
step "Waiting to be released"
say "  ${#pending[@]} commit(s) since ${tag:-the start}$( (( ${#pending[@]} )) && printf ': ' && for k in "${!groups[@]}"; do printf '%s %s  ' "${groups[$k]}" "$k"; done)"
if (( ${#pending[@]} )); then say "  next version ${next:-unknown (install git-cliff)}"; fi
if $reach && $on_github && (( ! offline )); then
  say "  $drafts draft(s); release workflow: $wf_running running${running_tags:+ ($running_tags)}, $wf_failed failed of the last 5"
fi
step "Mockups"
say "  ${mock_summary:-no mockups}  (./scripts/mockup-status.sh)"
echo
echo "${B}$summary${N}"
