#!/usr/bin/env bash
# Fails unless every Play "What's new" file (distribution/whatsnew/whatsnew-<locale>) names the
# current versionName on its first line and fits Play's 500-character limit. Run by release.yml
# before uploading a draft and by whatsnew-check.yml on pull requests, so a release never goes to
# the Play Console with last version's notes.
set -euo pipefail
cd "$(dirname "$0")/.."
version=$(sed -n 's/^ *versionName = "\(.*\)"/\1/p' app/build.gradle.kts)
[ -n "$version" ] || { echo "versionName not found in app/build.gradle.kts"; exit 1; }
status=0
for f in distribution/whatsnew/whatsnew-*; do
  if ! head -n 1 "$f" | grep -qF "$version"; then
    echo "::error file=$f::first line must name version $version (e.g. 'Co nowego w $version:'). Update the notes for this release."
    status=1
  fi
  chars=$(python3 -c 'import sys; print(len(open(sys.argv[1], encoding="utf-8").read()))' "$f")
  if [ "$chars" -gt 500 ]; then
    echo "::error file=$f::$chars characters; Play allows 500."
    status=1
  fi
done
[ "$status" -eq 0 ] && echo "What's new notes OK for $version"
exit "$status"
