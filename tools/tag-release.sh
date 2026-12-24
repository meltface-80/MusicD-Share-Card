#!/bin/sh
# Gives the version the default branch is offering its own tag and release. Run
# by CI after dist/ is committed.
#
# Everything is read back from that branch and not from the build that is running,
# so the APK on the release is the one the app downloads, and a release that
# failed halfway is made by the next run. Its text is that version's section of
# CHANGELOG.md.
#
# The tag goes on the commit that published, not the one it was built from: GitHub
# refuses a release on a commit that changes a workflow, unless a branch or a tag
# is already there.
# https://github.blog/changelog/2023-11-02-github-actions-enforcing-workflow-scope-when-creating-a-release
#
# Needs GITHUB_REPOSITORY, GITHUB_REF_NAME and a gh that may write contents.
set -eu

fail() { printf '%s\n' "$*" >&2; exit 1; }

branch="${GITHUB_REF_NAME:?}"
repo="${GITHUB_REPOSITORY:?}"

git fetch -q origin "$branch"
manifest=$(git show FETCH_HEAD:dist/latest.json)

field() { printf '%s' "$manifest" | sed -n "s/^ *\"$1\": *\"\([^\"]*\)\".*/\1/p" | head -1; }

version=$(field version)
built=$(field notes | sed -n 's/^Built from \([0-9a-f]\{40\}\)\.$/\1/p')

# A tag is a name that came out of a file, so it is held to a shape.
printf '%s' "$version" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+$' \
  || fail "dist/latest.json names no version this can tag: '$version'"
[ -n "$built" ] || fail "dist/latest.json does not say which commit $version was built from"

# A release nobody can install over what they have is worse than none. The
# publish step refuses to make one; this refuses to announce one.
printf '%s' "$manifest" | grep -Eq '^ *"signed": *true,?$' \
  || fail "$version is not signed with the release key, so it gets no release"

tag="v$version"

# Asked of the API by tag, which does not count a draft: a run that died while
# uploading can leave one behind, and that is not a release anybody can see.
released() { gh api "repos/$repo/releases/tags/$tag" >/dev/null 2>&1; }

if released; then
  echo "$tag is already released. Nothing to do."
  exit 0
fi

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT

apk="musicd-share-card-$version.apk"
git show "FETCH_HEAD:dist/$apk" > "$work/$apk" || fail "main offers $version and dist/$apk is not there"

# The manifest is rewritten once per version, so the last commit to touch it is
# the one that published this version. Asked of the API because a runner's
# checkout has no history.
published=$(gh api "repos/$repo/commits?path=dist/latest.json&sha=$branch&per_page=1" --jq '.[0].sha')

# Not taken on trust. A list that is a moment behind the push would put this
# version's tag on the last one's source, and a tag is not moved afterwards.
there=$(gh api -H "Accept: application/vnd.github.raw+json" \
  "repos/$repo/contents/dist/latest.json?ref=$published")
[ "$there" = "$manifest" ] || fail "$published is not the commit that published $version. The next build of $branch will try again."

# What changed, in the words written for the people using it. Everything between
# this version's heading and the next one.
changes=$(git show FETCH_HEAD:CHANGELOG.md | awk -v v="$version" '
  /^## / { on = ($2 == v); next }
  on' | sed -e '/./,$!d')
[ -n "$changes" ] || fail "CHANGELOG.md says nothing about $version"

{
  printf '%s\n\n' "$changes"
  printf 'The app updates itself to this version from its own update bar. To install it by hand, download the APK below.\n\n'
  printf 'Built from %s.\n' "$built"
} > "$work/notes.md"

if gh release create "$tag" --repo "$repo" --target "$published" \
     --title "$version" --notes-file "$work/notes.md" --latest \
     "$work/$apk"; then
  echo "released $tag on $published"
  exit 0
fi

# Two runs a minute apart both find nothing and both try. Being second is not a
# failure, which is the rule the publish step already follows.
if released; then
  echo "another run released $tag first. Standing down."
  exit 0
fi
fail "$tag could not be released. dist/ is published regardless, and the next build of $branch will try again."
