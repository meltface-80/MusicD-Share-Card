#!/usr/bin/env bash
# Puts the signed APK into dist/ on the default branch, with the manifest the app
# reads and the download links that name it. Run by CI, on that branch only:
# these files are generated, and a second branch writing them would conflict with
# the first in every pull request.
#
# Needs APK, HAVE_KEY, GITHUB_SHA, GITHUB_REPOSITORY and GITHUB_REF_NAME.
set -euo pipefail

# Only the signed APK is ever offered: no phone with the app could install another.
if [ "$HAVE_KEY" != "true" ]; then
  echo "::error::SHARECARD_KEYSTORE_BASE64 is not set, so this build is unsigned and" \
       "nothing was published. Put both signing secrets back (docs/signing.md), then" \
       "run this workflow again on the default branch." >&2
  exit 1
fi
version=$(grep -oP 'versionName = "\K[^"]+' app/build.gradle.kts)

git config user.name  "github-actions[bot]"
git config user.email "41898282+github-actions[bot]@users.noreply.github.com"

# Commits the APK and what names it on top of whatever is checked out, and leaves
# "no" in $committed when all of that is there already. It is not to be called from
# an `if`: that turns -e off inside it, and a failed commit would pass for "no".
commit_version() {
  # The APK is copied once per version: git keeps every copy for ever. The files
  # made from it are written every time, so they are right whatever a merge did.
  local copied=no notes previous sha
  if [ ! -f "dist/$APK" ]; then
    # mkdir after this, because removing the last file removes the folder too.
    git rm -q --ignore-unmatch 'dist/musicd-share-card-*.apk'
    mkdir -p dist
    cp "$APK" "dist/$APK"
    copied=yes
  fi

  # The commit the APK was built from, which is not always this one. Naming this one
  # would make a new commit for every push.
  notes="Built from ${GITHUB_SHA}."
  if [ "$copied" = "no" ] && [ -f dist/latest.json ]; then
    previous=$(grep -oP '"notes":\s*"\K[^"]*' dist/latest.json || true)
    if [ -n "$previous" ]; then notes="$previous"; fi
  fi
  # Of the committed copy, which is what the address names. That address is on
  # raw.githubusercontent.com because the app reads the manifest there, and refuses
  # an APK from any other host.
  sha=$(sha256sum "dist/$APK" | cut -d' ' -f1)
  cat > dist/latest.json <<JSON
{
  "version": "$version",
  "url": "https://raw.githubusercontent.com/${GITHUB_REPOSITORY}/${GITHUB_REF_NAME}/dist/$APK",
  "sha256": "$sha",
  "signed": true,
  "notes": "$notes"
}
JSON
  sed -i -E "s#musicd-share-card-[0-9][0-9A-Za-z._-]*\.apk#$APK#g" README.md docs/index.html
  sed -i -E "s#>v[0-9]+\.[0-9]+\.[0-9]+</span>#>v${version}</span>#" docs/index.html
  git add -A dist README.md docs/index.html
  committed=no
  if git diff --cached --quiet; then return 0; fi
  git commit -q -m "Publish $APK" -m "Built from ${GITHUB_SHA}."
  committed=yes
}

# What the branch offers now, or nothing.
offered() {
  git show "origin/$GITHUB_REF_NAME:dist/latest.json" 2>/dev/null |
    grep -oP '"version":\s*"\K[^"]*' || true
}

commit_version
if [ "$committed" = "no" ]; then
  echo "dist/ and the links already say $version on ${GITHUB_REF_NAME} — nothing to publish."
  exit 0
fi

# The branch may have moved, and what moved it may be another run publishing. An
# older version makes way for this one: two merges close together both publish. The
# same one or a newer means that this run is not needed, which is not a failure.
for attempt in 1 2 3; do
  if git push -q origin "HEAD:$GITHUB_REF_NAME"; then
    echo "published $APK to ${GITHUB_REF_NAME}"
    exit 0
  fi
  echo "the branch moved; publishing on top of it (attempt $attempt)"
  git fetch -q origin "$GITHUB_REF_NAME"
  theirs=$(offered)
  if [ "$(printf '%s\n' "$theirs" "$version" | sort -V | tail -1)" = "$theirs" ]; then
    echo "another run published $theirs to ${GITHUB_REF_NAME} first — standing down."
    exit 0
  fi
  git reset -q --hard "origin/$GITHUB_REF_NAME"
  commit_version
done
echo "could not publish after three attempts" >&2
exit 1
