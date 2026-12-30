#!/usr/bin/env bash
: "${ANDROID_HOME:?Set ANDROID_HOME}"
properties="$(dirname "${BASH_SOURCE[0]}")/../../gradle.properties"
property() {
  sed -n "s/^[[:space:]]*$1[[:space:]]*[=:][[:space:]]*//p" "$properties" |
    sed 's/[[:space:]]*$//'
}

build_tools_version=$(property androidBuildToolsVersion)
if [[ ! "$build_tools_version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
  echo 'Invalid androidBuildToolsVersion in gradle.properties' >&2
  exit 1
fi
build_tools="$ANDROID_HOME/build-tools/$build_tools_version"

apk_version=$(property apkVersion)
part='(0|[1-9][0-9]{0,2})'
if [[ ! "$apk_version" =~ ^$part\.$part\.$part$ || "$apk_version" == 0.0.0 ]]; then
  echo 'Invalid apkVersion in gradle.properties' >&2
  exit 1
fi
IFS=. read -r major minor patch <<< "$apk_version"
apk_code=$((major * 1000000 + minor * 1000 + patch))

check_apk() {
  local badging package
  package="package: name='moe.wsd.arcsave' versionCode='$apk_code' versionName='$apk_version'"
  badging=$("$build_tools/aapt" dump badging "$1")
  if [[ "$badging" != "$package"* ]]; then
    echo "$1 must match $package" >&2
    exit 1
  fi
  [[ "$badging" == *"launchable-activity: name='moe.wsd.arcsave.MainActivity'"* ]]
}
