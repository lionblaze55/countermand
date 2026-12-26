#!/usr/bin/env bash
# Publishes the current version as a GitHub release, signed on this machine.
#
#   COUNTERMAND_KEYSTORE=/path/to/countermand.keystore tools/drop-release.sh
#
# 1. Signs the APK the Build workflow made from the current commit (tools/sign-apk.sh).
# 2. Force-pushes it to the apk-drop branch with its version and the commit it was built from.
# 3. The "Publish APK" workflow on that branch creates the release v<version> with the changelog
#    section as notes, then rebuilds the website.
#
# Run it after the version bump is pushed to main and its build has finished. A version that already has a
# release is skipped. See docs/Releasing.md.
set -euo pipefail
cd "$(dirname "$0")/.."
version=$(sed -n 's/^ *versionName = "\(.*\)"/\1/p' app/build.gradle.kts)
commit=$(git rev-parse HEAD)
grep -q "^## $version\$" CHANGELOG.md || { echo "CHANGELOG.md has no section for $version." >&2; exit 1; }
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
tools/sign-apk.sh "$work/release"
rm -f "$work/release/"*.sha256   # the workflow writes the checksum it publishes
echo "$version" > "$work/release/version.txt"
echo "$commit" > "$work/release/commit.txt"
mkdir -p "$work/.github/workflows"
cp tools/publish-apk.yml "$work/.github/workflows/publish-apk.yml"
remote=$(git remote get-url origin)
name=$(git config user.name); email=$(git config user.email)
(
  cd "$work"
  git init -q -b apk-drop
  git add -A
  git -c user.name="$name" -c user.email="$email" commit -q -m "Countermand $version (built from $commit)"
  git push -q -f "$remote" apk-drop:apk-drop
)
echo "Pushed Countermand $version to apk-drop; the Publish APK workflow will release it."
