#!/usr/bin/env bash
# Sets the Status of items on the project board: board-status.sh <status> <item id>...
# Needs GH_TOKEN with access to the project, PROJECT_OWNER and PROJECT_NUMBER.
set -euo pipefail

status=$1
shift

project=$(gh project view "$PROJECT_NUMBER" --owner "$PROJECT_OWNER" --format json --jq .id)
field=$(gh project field-list "$PROJECT_NUMBER" --owner "$PROJECT_OWNER" --format json --jq '.fields[] | select(.name == "Status")')
field_id=$(jq -r .id <<<"$field")
option_id=$(jq -r --arg status "$status" '.options[] | select(.name == $status) | .id' <<<"$field")
if [ -z "$option_id" ]; then
  echo "The board has no status \"$status\"" >&2
  exit 1
fi

for item in "$@"; do
  gh project item-edit --project-id "$project" --id "$item" --field-id "$field_id" --single-select-option-id "$option_id" >/dev/null
done
