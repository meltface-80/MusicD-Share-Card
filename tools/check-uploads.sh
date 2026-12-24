#!/bin/sh
# Whether a refused upload can fail a build. The account's artifact storage once
# filled up, and a run that had passed everything went red and built no APK.
# Nothing reads an artifact back, so every upload is allowed to fail.
set -eu

WORKFLOW="${1:-.github/workflows/build.yml}"
fail=0

say() { printf '%s\n' "$*"; }
bad() { printf 'FAIL %s\n' "$*"; fail=1; }

[ -f "$WORKFLOW" ] || { say "cannot find $WORKFLOW"; exit 1; }

# Read per STEP, since the key may sit above or below the line it belongs to.
uploads=$(sed 's/#.*//' "$WORKFLOW" | awk '
  function done_step() { if (up) { print (safe ? "safe" : "FATAL line " at) } up = 0; safe = 0 }
  /^      - / { done_step() }
  /^  [a-z]/ { done_step() }
  /uses: *actions\/upload-artifact/ { up = 1; at = NR }
  /^ +(- )?continue-on-error: *true *$/ { safe = 1 }
  END { done_step() }')

if [ -z "$uploads" ]; then
  bad "no artifact uploads in $WORKFLOW at all. If they were removed on purpose
     this check has nothing left to protect and should go with them."
else
  offenders=$(printf '%s\n' "$uploads" | grep FATAL || true)
  if [ -n "$offenders" ]; then
    bad "an artifact upload can fail the build:
$offenders
     Add continue-on-error: true to that step. A full storage quota must be a
     warning; the build it was keeping a copy of has already succeeded."
  else
    say "ok   all $(printf '%s\n' "$uploads" | wc -l | tr -d ' ') artifact upload(s) are non-fatal"
  fi
fi

if [ "$fail" -ne 0 ]; then
  printf '\nupload checks FAILED.\n'
  exit 1
fi
printf '\nupload checks passed.\n'
