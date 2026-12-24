#!/bin/sh
# GIVE THE VERSION MAIN IS OFFERING ITS OWN TAG AND RELEASE.
#
# Run by the publish job once dist/ is committed. Asked for as "this needs to
# create release tags for newer versions": until now a release existed only if
# somebody pushed a tag by hand, and nobody ever had.
#
# WHAT IS PUBLISHED IS WHAT IS TAGGED. Everything here is read back off the
# default branch rather than taken from the build that is running: the version,
# the files, and the commit that published them. So the APK on the release is
# byte for byte the one the app downloads, with the hash the manifest names.
#
# THE TAG IS ON THE "PUBLISH" COMMIT, NOT ON THE ONE IT WAS BUILT FROM, and that
# is GitHub's rule rather than a preference. A release may not be created on a
# commit that changes a workflow file unless a branch or a tag already points at
# it, and once the publish commit is on top of a merge nothing points at the
# merge. The very change that added this script would have been refused. The
# publish commit touches dist/ and two pages, never a workflow, and it is the
# source of that version with its own files and links beside it. The notes say
# which commit was compiled.
# https://github.blog/changelog/2023-11-02-github-actions-enforcing-workflow-scope-when-creating-a-release
#
# IT ASKS WHETHER THE RELEASE IS THERE, NOT WHETHER THIS RUN PUBLISHED. Every
# push to main lands here and nearly all of them change no version. And a
# release that failed halfway is made by the next run instead of being lost.
#
# Only versions from here on. The older ones have no tag and are not invented:
# their files are in git's history, and a tag dated today says otherwise.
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

files=0
for name in $(git ls-tree --name-only FETCH_HEAD dist/ | sed 's#^dist/##'); do
  case "$name" in
    "musicd-share-card-$version.apk" | "musicd-share-card-$version-debug.apk" | \
    "musicd-share-card-server-$version.zip")
      git show "FETCH_HEAD:dist/$name" > "$work/$name"
      files=$((files + 1)) ;;
  esac
done
[ "$files" -gt 0 ] || fail "main offers $version and dist/ holds no files for it"

# The manifest is rewritten once per version, so the last commit to touch it is
# the one that published this version and the one before that is where the last
# version ended. Asked of the API because a runner's checkout has no history.
publishes=$(gh api "repos/$repo/commits?path=dist/latest.json&sha=$branch&per_page=2" --jq '.[].sha')
published=$(printf '%s\n' "$publishes" | sed -n 1p)
previous=$(printf '%s\n' "$publishes" | sed -n 2p)

# Not taken on trust. A list that is a moment behind the push would put this
# version's tag on the last one's source, and a tag is not moved afterwards.
there=$(gh api -H "Accept: application/vnd.github.raw+json" \
  "repos/$repo/contents/dist/latest.json?ref=$published")
[ "$there" = "$manifest" ] || fail "$published is not the commit that published $version. The next build of $branch will try again."

# What changed, as the commits say it. Pull request titles would be the usual
# source and here they are mostly branch names. A list that cannot be had costs
# the list and never the release.
changes=""
if [ -n "$previous" ]; then
  changes=$(gh api "repos/$repo/compare/$previous...$built" \
    --jq '.commits[] | select(.parents | length == 1) | "- " + (.commit.message | split("\n")[0])' \
    2>/dev/null || true)
fi

{
  if [ -n "$changes" ]; then printf '%s\n\n' "$changes"; fi
  printf 'The app updates itself to this version from its own update bar. To install it by hand, download the `.apk` below.\n\n'
  printf 'Built from %s.\n' "$built"
} > "$work/notes.md"

if gh release create "$tag" --repo "$repo" --target "$published" \
     --title "$version" --notes-file "$work/notes.md" --latest \
     "$work"/musicd-share-card-*; then
  echo "released $tag on $published with $files file(s)"
  exit 0
fi

# Two runs a minute apart both find nothing and both try. Being second is not a
# failure, which is the rule the publish step already follows.
if released; then
  echo "another run released $tag first. Standing down."
  exit 0
fi
fail "$tag could not be released. dist/ is published regardless, and the next build of $branch will try again."
