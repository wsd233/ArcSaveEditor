#!/usr/bin/env bash
set -euo pipefail
set +x
umask 077
: "${APK_SIGNING_KEY:?Add the APK_SIGNING_KEY repository secret before signing}"
bundle=$APK_SIGNING_KEY
unset APK_SIGNING_KEY
source "$(dirname "$0")/android-tools.sh"
if [[ $# != 2 || ! -f "$1" || -e "$2" ]]; then
  echo 'Usage: sign-apk.sh input.apk new-output.apk' >&2
  exit 1
fi
expected=83006d53c18cdf57d1be6ea45c71305b84b8cff5539844426424d228d52de3cc
signer="$build_tools/apksigner"
bundle=${bundle//$'\r'/}
bundle=${bundle//$'\n'/}
if [[ ! "$bundle" =~ ^[0-9a-f]{64}:[A-Za-z0-9+/]+=*$ ]]; then
  echo 'Invalid APK_SIGNING_KEY. Restore the complete original signing backup.' >&2
  exit 1
fi
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
printf '%s' "${bundle#*:}" | base64 --decode > "$work/milky.p12"
export APK_PASSWORD="${bundle%%:*}"
unset bundle
"$signer" sign --ks "$work/milky.p12" --ks-key-alias milky \
  --ks-pass env:APK_PASSWORD --key-pass env:APK_PASSWORD --v4-signing-enabled false \
  --out "$work/signed.apk" "$1"
unset APK_PASSWORD
report=$("$signer" verify --verbose --print-certs "$work/signed.apk")
actual=$(awk '/^Signer #[0-9]+ certificate SHA-256 digest:/ {print $NF}' <<< "$report")
if [[ "$actual" != "$expected" ]]; then
  echo 'Unexpected APK certificate. Restore the original signing key.' >&2
  exit 1
fi
echo "Verified APK certificate SHA-256: $actual"
mv "$work/signed.apk" "$2"
