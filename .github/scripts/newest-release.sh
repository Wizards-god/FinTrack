#!/usr/bin/env bash
# Prints the newest Android release as "<build number> <commit>", from the android-build-N tags on
# GitHub (used by .github/workflows/release.yml). Prints nothing if there is no such tag yet, and exits
# with an error if GitHub can't be asked, so a caller never mistakes "couldn't ask" for "no releases".
#
# git ls-remote lists each tag as "<commit><tab>refs/tags/android-build-N". An annotated tag is listed
# twice, the second time with ^{} and the commit it points at, which is the one wanted here.
set -euo pipefail

refs=$(git ls-remote --tags origin 'refs/tags/android-build-*')

echo "$refs" | awk '
  # Only tags that are exactly android-build-<digits>, with or without ^{}.
  match($2, /^refs\/tags\/android-build-[0-9]+(\^\{\})?$/) {
    number = $2
    sub(/^refs\/tags\/android-build-/, "", number)
    peeled = (number ~ /\^\{\}$/)
    sub(/\^\{\}$/, "", number)
    number += 0
    # For each number keep the commit, preferring the ^{} line (the commit an annotated tag points at).
    if (!(number in commit) || peeled) commit[number] = $1
  }
  END {
    newest = -1
    for (n in commit) if (n + 0 > newest) newest = n + 0
    if (newest >= 0) print newest, commit[newest]
  }
'
