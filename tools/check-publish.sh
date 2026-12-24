#!/bin/sh
# Whether tools/publish.sh publishes what it should, and only the default branch
# runs it. The script is run here against a throwaway repository, with the
# signing key and without it.
#
# dist/latest.json, README.md and docs/index.html are generated from the branch's
# own name. When every branch wrote them, every pull request conflicted in all
# three, so there is one writer: this step, on the default branch.
set -eu

WORKFLOW="${1:-.github/workflows/build.yml}"
SCRIPT="${2:-tools/publish.sh}"
fail=0

say() { printf '%s\n' "$*"; }
bad() { printf 'FAIL %s\n' "$*"; fail=1; }

[ -f "$WORKFLOW" ] || { say "cannot find $WORKFLOW"; exit 1; }
[ -f "$SCRIPT" ] || { say "cannot find $SCRIPT"; exit 1; }

# A push, or a run somebody started by hand, on the repository's own default
# branch. A pull request builds code nobody has accepted, so it never publishes.
gate=$(awk '
  /- name: Publish the APK into dist\/$/ { step = 1; next }
  step && /^        (run|env):/          { exit }
  step                                   { print }
' "$WORKFLOW")

if [ -z "$gate" ]; then
  bad "there is no step named \"Publish the APK into dist/\" — if it was renamed,
     rename it here too rather than deleting this check"
else
  case "$gate" in
    *"github.ref_name == github.event.repository.default_branch"*)
      say "ok   the publish step runs only on the default branch" ;;
    *)
      bad "the publish step is not gated on the default branch. It generates
     dist/latest.json, README.md and docs/index.html from GITHUB_REF_NAME, so a
     second branch writing them means a conflict in all three on every pull
     request — which is exactly what this check was added after." ;;
  esac
  case "$gate" in
    *"(github.event_name == 'push' || github.event_name == 'workflow_dispatch')"*"&& github.ref_type"*)
      say "ok   and only on a push, or a run started by hand" ;;
    *)
      bad "the publish step must be gated on a push or a workflow_dispatch event,
     in brackets: && binds tighter than ||, so without them a push to any
     branch would publish" ;;
  esac
fi

if grep -A 12 -- '- name: Publish the APK into dist/$' "$WORKFLOW" | grep -q 'run: bash tools/publish.sh$'
then say "ok   and it runs tools/publish.sh"
else bad "the publish step does not run tools/publish.sh, which is what is tested here"; fi

# Any other commit in the workflow would be a second writer of tracked files.
commits=$(grep -n 'git commit\|git push' "$WORKFLOW" || true)
if [ -n "$commits" ]; then
  bad "the workflow commits or pushes outside tools/publish.sh:
$commits"
else
  say "ok   nothing else in the workflow commits"
fi

script=$(cd "$(dirname "$SCRIPT")" && pwd)/$(basename "$SCRIPT")
root=$(mktemp -d)
trap 'rm -rf "$root"' EXIT

meanwhile() { # version
  git clone -q "$root/origin.git" "$root/other"
  (
    cd "$root/other"
    git config user.name o; git config user.email o@o
    git rm -q 'dist/*.apk'; mkdir -p dist
    echo other > "dist/musicd-share-card-$1.apk"
    sed -i "s/1\.0\.1/$1/g" dist/latest.json README.md docs/index.html
    echo "merged since" > merged.txt
    git add -A; git commit -qm "Publish $1"; git push -q origin main
  )
}
publish() { # have_key [the version another run publishes while this one builds]
  rm -rf "$root/origin.git" "$root/work" "$root/other"
  git init -q --bare -b main "$root/origin.git"
  git clone -q "$root/origin.git" "$root/work" 2>/dev/null
  (
    cd "$root/work"
    git checkout -q -B main
    git config user.name t; git config user.email t@t
    mkdir -p app dist docs
    printf '        versionName = "1.0.2"\n' > app/build.gradle.kts
    printf 'old' > dist/musicd-share-card-1.0.1.apk
    printf '{\n  "version": "1.0.1",\n  "signed": true,\n  "notes": "Built from x."\n}\n' > dist/latest.json
    echo '[musicd-share-card-1.0.1.apk](dist/musicd-share-card-1.0.1.apk)' | tee README.md > docs/index.html
    git add -A; git commit -qm start; git push -q origin main
    if [ -n "${2:-}" ]; then meanwhile "$2"; fi
    echo new > app-signed.apk; mv app-signed.apk musicd-share-card-1.0.2.apk
    APK=musicd-share-card-1.0.2.apk HAVE_KEY="$1" GITHUB_REPOSITORY=o/r \
      GITHUB_REF_NAME=main GITHUB_SHA="$(git rev-parse HEAD)" bash "$script"
  ) > "$root/out" 2>&1
}
holds() { git -C "$root/origin.git" ls-tree --name-only -r main | grep '^dist/\|^merged' | tr '\n' ' '; }
offered() { git -C "$root/origin.git" show main:dist/latest.json | sed -n 's/^ *"version": "\(.*\)",$/\1/p'; }

if publish true && [ "$(offered)" = 1.0.2 ] \
   && git -C "$root/origin.git" show main:README.md | grep -q '1.0.2.apk' \
   && [ "$(git -C "$root/origin.git" ls-tree --name-only main dist/ | tr '\n' ' ')" = "dist/latest.json dist/musicd-share-card-1.0.2.apk " ]; then
  say "ok   a signed build is published, and it is the only APK there"
else
  bad "a signed build was not published:
$(cat "$root/out")"
fi
if publish false; then
  bad "an unsigned build passed the publish step. Without the signing key it must
     fail, because nobody with the app installed could install the result."
elif [ "$(offered)" != 1.0.1 ]; then
  bad "an unsigned build was published before the step failed"
else
  say "ok   an unsigned build is refused, and what was published stays"
fi

# 1.0.1 is out and this run is 1.0.2. Two merges close together build side by side.
if publish true 1.0.1.9 && [ "$(offered)" = 1.0.2 ] \
   && [ "$(holds)" = "dist/latest.json dist/musicd-share-card-1.0.2.apk merged.txt " ]; then
  say "ok   an older version published meanwhile makes way, and what was merged stays"
else
  bad "a version was not published because an older one was, a moment before:
$(cat "$root/out")"
fi
for newer in 1.0.2 1.0.10; do
  if publish true "$newer" && [ "$(offered)" = "$newer" ] \
     && [ "$(holds)" = "dist/latest.json dist/musicd-share-card-$newer.apk merged.txt " ]; then
    say "ok   $newer published meanwhile stays, and this run stands down"
  else
    bad "1.0.2 did not stand down for $newer:
$(cat "$root/out")"
  fi
done

if [ "$fail" -ne 0 ]; then
  printf '\npublish checks FAILED.\n'
  exit 1
fi
printf '\npublish checks passed.\n'
