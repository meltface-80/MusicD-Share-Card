#!/bin/sh
# DOES EVERY PUBLISHED VERSION GET A TAG, ONCE, WITH THE RIGHT APK ON IT.
#
# tools/tag-release.sh is run by CI and nowhere else, and what it makes is
# public the moment it is made. So it is driven here through each case against
# a throwaway repository, with a stand-in for `gh` that records what it was
# asked to do. The stand-in cannot say whether GitHub would accept it: the first
# real publish is the verification of that half.
set -eu

here=$(cd "$(dirname "$0")/.." && pwd)
SCRIPT="${1:-$here/tools/tag-release.sh}"
WORKFLOW="${2:-$here/.github/workflows/build.yml}"
root=$(mktemp -d)
trap 'rm -rf "$root"' EXIT
fail=0

ok()  { printf 'ok   %s\n' "$*"; }
bad() { printf 'FAIL %s\n' "$*"; fail=1; }
want() { if [ "$2" = "$3" ]; then ok "$1"; else bad "$1
     wanted: $2
     got:    $3"; fi; }

export GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@t GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@t
export GIT_CONFIG_GLOBAL=/dev/null GIT_CONFIG_SYSTEM=/dev/null

mkdir "$root/bin"
cat > "$root/bin/gh" <<'GH'
#!/bin/sh
# Published releases are files in $STATE/releases; what was created is copied
# to $STATE/made/<tag>.
case "$1 $2" in
  "api repos/o/r/releases/tags/"*)
    [ -f "$STATE/releases/${2##*/}" ] ;;
  "api repos/o/r/commits?path=dist/latest.json&sha=main&per_page=1")
    [ ! -f "$STATE/behind" ] || { git -C "$ORIGIN" log --format=%H -1 --skip=1 main -- dist/latest.json; exit; }
    git -C "$ORIGIN" log --format=%H -1 main -- dist/latest.json ;;
  "api -H")
    [ "$4" != "${4#repos/o/r/contents/dist/latest.json?ref=}" ] || exit 64
    git -C "$ORIGIN" show "${4##*ref=}:dist/latest.json" ;;
  "release create")
    tag=$3; shift 3
    # Somebody else got there between the question and this.
    if [ -f "$STATE/race" ]; then touch "$STATE/releases/$tag"; exit 1; fi
    [ ! -f "$STATE/refuse" ] || exit 1
    mkdir -p "$STATE/made/$tag"
    while [ $# -gt 0 ]; do
      case "$1" in
        --target)
          # GitHub's own rule since November 2023: not on a commit that changes
          # a workflow, unless a branch or a tag is already there.
          if [ "$2" != "$(git -C "$ORIGIN" rev-parse main)" ] \
             && git -C "$ORIGIN" show --format= --name-only "$2" | grep -q '^.github/workflows/'; then
            echo "HTTP 403: Resource not accessible by integration" >&2
            rm -rf "$STATE/made/$tag"; exit 1
          fi
          printf '%s' "$2" > "$STATE/made/$tag/target"; shift ;;
        --notes-file) cp "$2" "$STATE/made/$tag/notes"; shift ;;
        --repo|--title) shift ;;
        --*) ;;
        *) mkdir -p "$STATE/made/$tag/files"; cp "$1" "$STATE/made/$tag/files/" ;;
      esac
      shift
    done
    touch "$STATE/releases/$tag" ;;
  *) echo "the stand-in was asked something new: $*" >&2; exit 64 ;;
esac
GH
chmod +x "$root/bin/gh"

# A default branch offering one version after another, the second of them built
# from a commit that changes a workflow, and a runner's checkout of it that is
# behind and dirty, as a run that lost the race to publish would be.
fresh() { # version, signed
  rm -rf "$root/origin" "$root/work" "$root/state"
  mkdir -p "$root/state/releases"
  git init -q -b main "$root/origin"
  (
    cd "$root/origin"
    mkdir dist
    printf '{\n  "version": "1.0.29",\n  "notes": "Built from %040d."\n}\n' 0 > dist/latest.json
    git add dist; git commit -qm "Publish the last one"
    mkdir -p .github/workflows; echo new > .github/workflows/build.yml
    printf '# Changelog\n\n## %s\n\n- What this one does\n\n## 1.0.29\n\n- What the last one did\n' "$1" > CHANGELOG.md
    echo source > code; git add -A; git commit -qm "The change"
    built=$(git rev-parse HEAD); echo "$built" > "$root/built"
    printf 'apk %s' "$1" > "dist/musicd-share-card-$1.apk"
    printf '{\n  "version": "%s",\n  "url": "https://x/%s.apk",\n  "signed": %s,\n  "notes": "Built from %s."\n}\n' \
      "$1" "$1" "${2:-true}" "$built" > dist/latest.json
    git add dist; git commit -qm "Publish"; git rev-parse HEAD > "$root/published"
  )
  git clone -q "file://$root/origin" "$root/work"
  (cd "$root/work" && git reset -q --hard HEAD~1 && mkdir -p dist && echo stale > dist/latest.json)
}

run() {
  ( cd "$root/work" && STATE="$root/state" ORIGIN="$root/origin" PATH="$root/bin:$PATH" \
      GITHUB_REPOSITORY=o/r GITHUB_REF_NAME=main sh "$SCRIPT" ) > "$root/out" 2>&1 \
    && echo 0 || echo "$?"
}
made() { ls "$root/state/made" 2>/dev/null | tr '\n' ' '; }

fresh 1.0.30
want "a new version is released" 0 "$(run)"
want "under its own tag" "v1.0.30 " "$(made)"
M="$root/state/made/v1.0.30"
want "the tag is on the commit that published it" "$(cat "$root/published")" "$(cat "$M/target" 2>/dev/null || true)"
want "with the APK and nothing else" \
  "musicd-share-card-1.0.30.apk " \
  "$(ls "$M/files" 2>/dev/null | tr '\n' ' ')"
want "which are the published bytes" "apk 1.0.30" "$(cat "$M/files/musicd-share-card-1.0.30.apk" 2>/dev/null || true)"
want "and says what changed, as the changelog does" "- What this one does" "$(head -1 "$M/notes" 2>/dev/null || true)"
want "in this version and not the last" "" "$(grep 'last one' "$M/notes" 2>/dev/null || true)"
want "and what was compiled" "Built from $(cat "$root/built")." "$(tail -1 "$M/notes" 2>/dev/null || true)"

rm -rf "$root/state/made"
want "the next push changes nothing" 0 "$(run)"
want "and makes no second release" "" "$(made)"

fresh 1.0.30; touch "$root/state/race"
want "losing a race to another run is not a failure" 0 "$(run)"

fresh 1.0.30; touch "$root/state/refuse"
want "a refusal is a red build, not a silence" 1 "$(run)"
rm "$root/state/refuse"
want "and the next build makes it" "0 v1.0.30 " "$(run) $(made)"

fresh 1.0.30; touch "$root/state/refuse"; run > /dev/null; rm "$root/state/refuse"
( cd "$root/origin"; echo later > code; git commit -qam "Something for the next version" )
want "made late, it is still on its own commit and not on whatever main is by then" \
  "0 $(cat "$root/published")" "$(run) $(cat "$M/target" 2>/dev/null || true)"

fresh 1.0.30; touch "$root/state/behind"
want "a list that is behind the push never puts it on the last version" "1 " "$(run) $(made)"

fresh 1.0.30 false
want "an unsigned build is never released" "1 " "$(run) $(made)"

# A version nobody wrote up stops here rather than at the release.
version=$(sed -n 's/^ *versionName = "\(.*\)"$/\1/p' "$here/app/build.gradle.kts")
if grep -q "^## $version\( \|\$\)" "$here/CHANGELOG.md" 2>/dev/null; then
  ok "CHANGELOG.md has a section for $version"
else
  bad "CHANGELOG.md has no section for $version, which is what its release would say"
fi

# Its files exist and it would release cleanly, so only the shape stops it.
fresh 1.0-nightly
want "a version that is not one is never made into a tag" "1 " "$(run) $(made)"

# The step itself: after the publish, on the same terms, and allowed to write.
step=$(sed 's/#.*//' "$WORKFLOW" | awk '
  /^      - name: Publish the APK into dist\/ *$/ { published = NR }
  /^      - / { inside = 0 }
  /^      - name: Tag and release what was published *$/ { inside = 1; if (published) print "after-publish" }
  inside { print }')
gate() { sed 's/#.*//' "$WORKFLOW" | awk -v name="$1" '
  index($0, "- name: " name) { on = 1; next }
  on && /^        (run|env|uses):/ { exit }
  on' ; }
case "$step" in *after-publish*) ok "the workflow does it after publishing" ;;
  *) bad "no step named \"Tag and release what was published\" after the publish step" ;; esac
case "$step" in *"run: sh tools/tag-release.sh"*) ok "with this script" ;;
  *) bad "the release step does not run tools/tag-release.sh" ;; esac
case "$step" in *"GH_TOKEN:"*) ok "and a token for it" ;;
  *) bad "the release step has no GH_TOKEN, so gh would refuse to run" ;; esac
want "whenever publishing may run, and never otherwise" \
  "$(gate 'Publish the APK into dist/')" "$(gate 'Tag and release what was published')"

if [ "$fail" -ne 0 ]; then
  printf '\nrelease checks FAILED.\n'
  exit 1
fi
printf '\nrelease checks passed.\n'
