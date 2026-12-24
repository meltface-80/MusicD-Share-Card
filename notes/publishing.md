# Building and publishing

`.github/workflows/build.yml` runs the gates, the core tests and the APK, and publishes
from `main` only. The steps with anything to go wrong are scripts, and each has a check that
runs it against throwaway repositories: `npm run release`.

## `dist/`

- One publisher, the default branch. When branches published too, every pull request
  conflicted on the same three files.
- `tools/publish.sh` writes the generated files on every run and copies the APK once. Taking
  "the APK is there" for "the manifest is right" left `main` pointing at a deleted branch.
- The manifest's notes name the build, not the push, or every push would be a commit.
- Two merges close together build side by side, and either may be done first. The newer
  version is published on top of the older one. The same or an older one stands down, which
  is not a failure. Seen: 1.0.36 was refused because 1.0.35 had been published during its build.
- With no signing key it fails and leaves what was published alone. It once fell back to a
  build no phone could install over the last one, and deleted the good one.
- Every push is built. One that changes no version publishes nothing new.

## Releases

- `tools/tag-release.sh` reads the version, the APK and its commit back from `main`, so a
  release holds the file the app downloads. A release that failed is made by the next build.
- The tag is on the commit that published. GitHub refuses a release on a commit that changes
  a workflow file, unless something already points at it.
- The text is that version's section of `CHANGELOG.md`. Without one the check fails.

## CI

- A kept copy never fails the work. Uploads are `continue-on-error`; the account's storage
  being full once failed a build that had passed everything.
- While the repository was private, merging started no build, and the app cannot read the
  manifest from one. Look at that first, then start the run by hand on `main`.
- A build of a pull request can start without the secrets. Run it again before looking for a
  cause in the code.

## Signing

One key for ever: Android answers "App not installed" to any other and gives no reason. The
first key was lost, so nothing before 1.0.31 can be updated over. The fingerprint is in
`tools/release-key.sha256`, and CI refuses a build signed with anything else.
`docs/signing.md` has the steps.

## Icons

- The Android icon is Mandarin's: its duck, copied from that app as it is at every size,
  on its brass. A smaller size made here from the largest was not the same picture.
- `make-icons.py` makes the page's icons and the project page's from the largest of those,
  and CI checks that they are what it makes.
