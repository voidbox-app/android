#!/usr/bin/env bash
# Prints the CHANGELOG.md section of a version: release-notes.sh <version>
# Fails when the version has no section or the section is empty.
set -euo pipefail

version=$1
changelog=CHANGELOG.md

# Lines after "## <version> – <date>" up to the next "## " heading, without
# leading and trailing blank lines.
notes=$(awk -v heading="## $version – " '
  /^## / { if (found) exit; if (index($0, heading) == 1) { found = 1; next } }
  # GitHub keeps every newline, so a wrapped line is joined to the line before it.
  found && /^[ \t]+[^ \t]/ && n > 0 && lines[n] !~ /^[ \t]*$/ {
    line = $0; sub(/^[ \t]+/, "", line); sub(/[ \t]+$/, "", line)
    sub(/[ \t]+$/, "", lines[n]); lines[n] = lines[n] " " line; next
  }
  found { lines[++n] = $0 }
  END {
    first = 1; while (first <= n && lines[first] ~ /^[ \t]*$/) first++
    last = n; while (last >= first && lines[last] ~ /^[ \t]*$/) last--
    for (i = first; i <= last; i++) print lines[i]
  }
' "$changelog")

if [ -z "$notes" ]; then
  echo "$changelog has no release notes for $version (expected a heading \"## $version – <date>\")" >&2
  exit 1
fi
printf '%s\n' "$notes"
