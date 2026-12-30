#!/usr/bin/env bash
set -euo pipefail
source "$(dirname "${BASH_SOURCE[0]}")/android-tools.sh"

repo="repos/$GITHUB_REPOSITORY"
head=$(gh api "$repo/commits/main" --jq .sha)
if [[ "$head" != "$GITHUB_SHA" ]]; then
  echo 'Skipping an older main commit'
  exit 0
fi

base="ArcSaveEditor-$apk_version"
build="$base-ci-$GITHUB_RUN_NUMBER"
title="CI #$GITHUB_RUN_NUMBER"
files=()
for abi in arm64 universal; do
  file="dist/$build-$abi.apk"
  mv "dist/$base-$abi.apk" "$file"
  files+=("$file")
done
releases=$(gh api --paginate "$repo/releases?per_page=100" \
  --jq '.[] | select(.tag_name == "ci") | [.prerelease, .draft, .name] | @tsv')
if [[ -z "$releases" ]]; then
  refs=$(gh api "$repo/git/matching-refs/tags/ci" --jq '.[].ref')
  if grep -Fxq 'refs/tags/ci' <<< "$refs"; then
    echo 'The ci tag already exists without a prerelease' >&2
    exit 1
  fi
  gh release create ci "${files[@]}" --repo "$GITHUB_REPOSITORY" --target "$GITHUB_SHA" \
    --prerelease --latest=false --title "$title" --notes "$GITHUB_SHA"
  exit 0
fi

pattern=$'^true\tfalse\tCI #([1-9][0-9]*)$'
if [[ ! "$releases" =~ $pattern ]]; then
  echo 'Unexpected ci release' >&2
  exit 1
fi
published=${BASH_REMATCH[1]}
if (( published > GITHUB_RUN_NUMBER )); then
  echo 'Skipping an older CI run'
  exit 0
fi

# 重跑时只补传缺失的安装包
release="$repo/releases/tags/ci"
assets=$(gh api "$release" --jq '.assets[] | [.state, .name] | @tsv')
missing=()
for file in "${files[@]}"; do
  name=${file##*/}
  if grep -Fxq $'uploaded\t'"$name" <<< "$assets"; then
    continue
  fi
  if grep -Fxq $'starter\t'"$name" <<< "$assets"; then
    gh release delete-asset ci "$name" --repo "$GITHUB_REPOSITORY" --yes
  fi
  missing+=("$file")
done
if (( ${#missing[@]} )); then
  gh release upload ci "${missing[@]}" --repo "$GITHUB_REPOSITORY"
fi

tag_sha() {
  gh api "$repo/git/ref/tags/ci" --jq .object.sha
}

move_tag() {
  gh api --method PATCH "$repo/git/refs/tags/ci" -f sha="$1" -F force=true
}

# 请求超时时发布可能已成功，仅在标题仍为旧构建时回退标签
restore_tag() {
  local current sha
  if ! current=$(gh api "$release" --jq .name) || ! sha=$(tag_sha); then
    echo 'Cannot verify CI release state. Rerun the workflow to reconcile the tag.' >&2
    return 1
  fi
  if [[ "$current" == "CI #$published" && "$sha" == "$GITHUB_SHA" ]]; then
    move_tag "$previous_sha"
  fi
}

previous_sha=$(tag_sha)
if [[ "$previous_sha" != "$GITHUB_SHA" ]]; then
  if (( published != GITHUB_RUN_NUMBER )); then
    trap restore_tag EXIT
    trap 'exit 1' INT TERM HUP
  fi
  move_tag "$GITHUB_SHA"
fi
if (( published != GITHUB_RUN_NUMBER )); then
  gh release edit ci --repo "$GITHUB_REPOSITORY" --title "$title" --notes "$GITHUB_SHA" \
    --prerelease --latest=false
fi
trap - EXIT INT TERM HUP

# 发布成功后只清理更早的构建
while IFS=$'\t' read -r _ name; do
  if [[ "$name" =~ ^ArcSaveEditor-[0-9]+\.[0-9]+\.[0-9]+-ci-([1-9][0-9]*)-(arm64|universal)\.apk$ ]] &&
     (( BASH_REMATCH[1] < GITHUB_RUN_NUMBER )); then
    gh release delete-asset ci "$name" --repo "$GITHUB_REPOSITORY" --yes
  fi
done <<< "$assets"
