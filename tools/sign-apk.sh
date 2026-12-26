#!/usr/bin/env bash
# Signs the APK that the Build workflow made from the current commit.
#
#   COUNTERMAND_KEYSTORE=/path/to/countermand.keystore tools/sign-apk.sh [output folder]
#
# The workflow leaves an unsigned APK on the ci-apk branch. This fetches it, checks that it was built from
# the commit checked out here, signs it with the release key and verifies the result. The key never goes
# to GitHub. Needs apksigner (Android build tools) and a pushed, built commit.
# Optional: COUNTERMAND_KEY_ALIAS (default "countermand"), COUNTERMAND_KEYSTORE_PASSWORD (asked for if unset).
set -euo pipefail
cd "$(dirname "$0")/.."
: "${COUNTERMAND_KEYSTORE:?Set COUNTERMAND_KEYSTORE to the keystore file}"
out=${1:-release}
version=$(sed -n 's/^ *versionName = "\(.*\)"/\1/p' app/build.gradle.kts)
git fetch -q origin "+refs/heads/ci-apk:refs/remotes/origin/ci-apk"
built=$(git show origin/ci-apk:commit.txt)
if [ "$built" != "$(git rev-parse HEAD)" ]; then
  echo "The APK on ci-apk was built from $built, not from this commit. Wait for the Build workflow, or push first." >&2
  exit 1
fi
mkdir -p "$out"
apk="$out/countermand-$version.apk"
git show origin/ci-apk:countermand-unsigned.apk > "$apk"
pass=()
[ -n "${COUNTERMAND_KEYSTORE_PASSWORD:-}" ] && pass=(--ks-pass "env:COUNTERMAND_KEYSTORE_PASSWORD" --key-pass "env:COUNTERMAND_KEYSTORE_PASSWORD")
apksigner sign --ks "$COUNTERMAND_KEYSTORE" --ks-key-alias "${COUNTERMAND_KEY_ALIAS:-countermand}" "${pass[@]}" "$apk"
rm -f "$apk.idsig"
apksigner verify --print-certs "$apk" | grep "SHA-256"
( cd "$out" && sha256sum "$(basename "$apk")" > "$(basename "$apk").sha256" )
echo "Signed $apk"
