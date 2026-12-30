#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
if ! revision=$(git rev-parse --verify --quiet 'HEAD^{commit}'); then
  echo 'Create the first Git commit before packaging a release' >&2
  exit 1
fi

check_source() {
  local changes
  changes=$(git status --porcelain --untracked-files=normal)
  if [[ -n "$changes" || "$(git rev-parse HEAD)" != "$revision" ]]; then
    echo 'The source archive must match the APK. Commit your changes before packaging.' >&2
    exit 1
  fi
}

check_source
source .github/scripts/android-tools.sh
gradle :app:assembleRelease -PsplitApks
check_source
dir=app/build/outputs/apk/release
for abi in arm64-v8a universal; do
  check_apk "$dir/app-$abi-release-unsigned.apk"
done
out="out/$apk_version"
mkdir -p "$out"
base=ArcSaveEditor-$apk_version
cp "$dir/app-arm64-v8a-release-unsigned.apk" "$out/$base-arm64-unsigned.apk"
cp "$dir/app-universal-release-unsigned.apk" "$out/$base-universal-unsigned.apk"
cp app/build/outputs/mapping/release/mapping.txt "$out/release-mapping.txt"
git archive --add-file="$out/release-mapping.txt" -o "$out/$base-source.zip" "$revision"
if [[ -n "${GITHUB_OUTPUT:-}" ]]; then
  echo "directory=$out" >> "$GITHUB_OUTPUT"
fi
