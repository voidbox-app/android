#!/usr/bin/env bash
# Updates the project board after a release: board-release.sh <version> <released commit>
# Items the build contains go to Beta for a pre-release, to Done under the milestone <version> for a
# regular release; the rest stay. An issue is in the build when the merge commit of a pull request
# that closes it is an ancestor of the released commit.
# Needs a clone with full history, GH_TOKEN for the repository, PROJECT_TOKEN for the project,
# GITHUB_REPOSITORY, PROJECT_OWNER and PROJECT_NUMBER. DRY_RUN=1 prints the changes without making them.
set -euo pipefail

version=$1
commit=$2
case "$version" in
  *-*) target=Beta ;;
  *) target=Done ;;
esac

warn() {
  echo "::warning::$*"
}

# a read or write that failed: the rest goes on, the script exits 1 at the end
failed=false
fail() {
  warn "$*"
  failed=true
}

finish() {
  if [ "$failed" = "true" ]; then
    echo "::error::The board was not fully updated for $version, see the warnings above"
    exit 1
  fi
  exit 0
}

# change <description> <command>...: every call that writes goes through here
change() {
  if [ -n "${DRY_RUN:-}" ]; then
    echo "would: $1"
    return
  fi
  echo "$1"
  shift
  "$@" >/dev/null
}

set_status() {
  GH_TOKEN="$PROJECT_TOKEN" "$(dirname "$0")/board-status.sh" "$target" "$1"
}

read_board() {
  GH_TOKEN="$PROJECT_TOKEN" gh project item-list "$PROJECT_NUMBER" --owner "$PROJECT_OWNER" --limit 1000 --format json
}

if [ "$(git rev-parse --is-shallow-repository)" = "true" ] || ! git cat-file -e "$commit^{commit}"; then
  echo "::error::The board needs the full history of $commit"
  exit 1
fi

statuses=$(GH_TOKEN="$PROJECT_TOKEN" gh project field-list "$PROJECT_NUMBER" --owner "$PROJECT_OWNER" --format json \
  --jq '.fields[] | select(.name == "Status") | .options[].name')
echo "Voidbox $version at $(git rev-parse --short "$commit"), target status: $target"
echo "statuses on the board: $(paste -sd, - <<<"$statuses")"
if ! grep -qx "$target" <<<"$statuses"; then
  echo "::error::The board has no status \"$target\""
  if [ -z "${DRY_RUN:-}" ]; then exit 1; fi
fi

# The issues a pull request closes come from the message of its merge commit. Its description and the
# links GitHub makes from it count only when they are the merged ones: an author can edit them later,
# and a pull request whose commits arrive with another one counts as merged too. The description is
# read because GitHub makes no links for a pull request into a branch other than the default one.
prs=$(gh api graphql --paginate -f owner="${GITHUB_REPOSITORY%/*}" -f name="${GITHUB_REPOSITORY#*/}" -f query='
  query($owner: String!, $name: String!, $endCursor: String) {
    repository(owner: $owner, name: $name) {
      pullRequests(states: MERGED, first: 100, after: $endCursor) {
        nodes {
          number mergedAt lastEditedAt body
          mergeCommit { oid message }
          closingIssuesReferences(first: 50) { nodes { number repository { nameWithOwner } } }
        }
        pageInfo { hasNextPage endCursor }
      }
    }
  }' --jq '.data.repository.pullRequests.nodes[]' |
  jq -c --arg repo "$GITHUB_REPOSITORY" '
    select(.mergeCommit != null) |
    "(#\(.number))" as $own |
    {
      number,
      fix: "\(.mergedAt)=\(.mergeCommit.oid)",
      closes: (
        (if (.mergeCommit.message | split("\n")[0] | endswith($own)) and (.lastEditedAt // "") <= .mergedAt
          then [.closingIssuesReferences.nodes[] | select(.repository.nameWithOwner == $repo) | .number] else [] end) +
        [
          .mergeCommit.message,
          (select((.mergeCommit.message | split("\n")[0] | endswith($own)) and (.lastEditedAt // "") <= .mergedAt) | .body) |
          scan("(?i)\\b(?:close[sd]?|fix(?:e[sd])?|resolve[sd]?)\\b:?\\s+#([0-9]+)") | .[0] | tonumber
        ]
      )
    }')

# One line per open card: item id, type, number, label, status, the pull requests that fix it.
items=$(read_board | jq -r --arg repo "$GITHUB_REPOSITORY" --slurpfile prs <(printf '%s' "$prs") '
  .items[] | select(.status != "Done" and .status != "Not planned") |
  .content as $content | ($content.repository == $repo) as $ours |
  [
    .id,
    $content.type,
    $content.number // 0,
    if $ours then "#\($content.number)" else "\"\(.title)\"" end,
    .status // "no status",
    ([
      $prs[] | select($ours) |
      select(if $content.type == "PullRequest" then .number == $content.number else any(.closes[]; . == $content.number) end) |
      .fix
    ] | join(" "))
  ] | @tsv')

moves=()
while IFS=$'\t' read -r id type number label status fixes; do
  if [ -z "$id" ]; then continue; fi
  state=""
  reopened=""
  if [ -n "$fixes" ] && [ "$type" = "Issue" ]; then
    issue=$(gh api graphql -f owner="${GITHUB_REPOSITORY%/*}" -f name="${GITHUB_REPOSITORY#*/}" -F number="$number" -f query='
      query($owner: String!, $name: String!, $number: Int!) {
        repository(owner: $owner, name: $name) {
          issue(number: $number) {
            state
            timelineItems(last: 1, itemTypes: [REOPENED_EVENT]) { nodes { ... on ReopenedEvent { createdAt } } }
          }
        }
      }' --jq '.data.repository.issue | "\(.state) \(.timelineItems.nodes[0].createdAt // "")"') || {
      fail "$label ($status) could not be read, left as it is"
      continue
    }
    state=${issue%% *}
    reopened=${issue#* }
  fi

  fixed=false
  contained=false
  for fix in $fixes; do
    # a pull request merged before the issue was reopened did not fix it
    if [[ "${fix%%=*}" < "$reopened" ]]; then continue; fi
    fixed=true
    if git merge-base --is-ancestor "${fix#*=}" "$commit" 2>/dev/null; then contained=true; fi
  done

  if [ "$fixed" = "false" ]; then
    reason="has no merged pull request to judge by"
    if [ -n "$fixes" ]; then reason="was reopened after its last merged pull request"; fi
    case "$status" in
      "To release" | Beta) warn "$label ($status) $reason, left as it is" ;;
    esac
  elif [ "$contained" = "false" ]; then
    echo "$label is not in this build, stays in $status"
  elif [ "$status" = "$target" ] && [ "$state" != "OPEN" ]; then
    echo "$label is already in $target"
  else
    moves+=("$id $number $label $state")
  fi
done <<<"$items"

if [ "${#moves[@]}" -eq 0 ]; then
  echo "nothing to move"
  finish
fi

if [ "$target" = "Done" ]; then
  milestone=$(gh api "repos/$GITHUB_REPOSITORY/milestones?state=all&per_page=100" --paginate \
    --jq ".[] | select(.title == \"$version\") | .number")
  if [ -z "$milestone" ]; then
    if [ -n "${DRY_RUN:-}" ]; then
      echo "would: create the milestone $version"
      milestone=new
    else
      milestone=$(gh api "repos/$GITHUB_REPOSITORY/milestones" -f title="$version" --jq .number)
    fi
  fi
fi

ready=()
closed=false
for move in "${moves[@]}"; do
  read -r id number label state <<<"$move"
  if [ "$target" = "Done" ]; then
    change "set the milestone $version on $label" \
      gh api -X PATCH "repos/$GITHUB_REPOSITORY/issues/$number" -F milestone="$milestone" || {
      fail "The milestone of $label was not set, its status is left as it is"
      continue
    }
  fi
  if [ "$state" = "OPEN" ]; then
    change "close $label as completed" \
      gh api -X PATCH "repos/$GITHUB_REPOSITORY/issues/$number" -f state=closed -f state_reason=completed || {
      fail "$label was not closed, its status is left as it is"
      continue
    }
    closed=true
  fi
  ready+=("$id $label")
done

# The board's own "Item closed" rule moves a closed issue to To release a moment later;
# the status is set after it and checked once more.
if [ "$closed" = "true" ] && [ -z "${DRY_RUN:-}" ]; then sleep 20; fi

for move in ${ready[@]+"${ready[@]}"}; do
  read -r id label <<<"$move"
  change "move $label to $target" set_status "$id" || fail "$label was not moved to $target"
done

if [ "$closed" = "true" ] && [ -z "${DRY_RUN:-}" ]; then
  sleep 20
  if board=$(read_board); then
    for move in ${ready[@]+"${ready[@]}"}; do
      read -r id label <<<"$move"
      status=$(jq -r --arg id "$id" '.items[] | select(.id == $id) | .status' <<<"$board")
      if [ "$status" != "$target" ]; then
        change "move $label to $target again, it was in $status" set_status "$id" || fail "$label was not moved to $target"
      fi
    done
  else
    fail "The board could not be read again to check the statuses"
  fi
fi

if [ "$target" = "Done" ] && [ "$failed" = "false" ]; then
  change "close the milestone $version" \
    gh api -X PATCH "repos/$GITHUB_REPOSITORY/milestones/$milestone" -f state=closed || fail "The milestone $version was not closed"
fi

finish
