#!/usr/bin/env bash
set -euo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/android-tools.sh"

tag="v$apk_version"
repo="repos/$GITHUB_REPOSITORY"
refs=$(gh api "$repo/git/matching-refs/tags/$tag" --jq '.[].ref')
if grep -Fxq "refs/tags/$tag" <<< "$refs"; then
  echo "Tag $tag already exists" >&2
  exit 1
fi

releases=$(gh api --paginate "$repo/releases?per_page=100" --jq '.[].tag_name')
if grep -Fxq "$tag" <<< "$releases"; then
  echo "Release or draft $tag already exists" >&2
  exit 1
fi
