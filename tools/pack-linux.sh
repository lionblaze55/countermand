#!/usr/bin/env bash
# Builds the Linux download: countermand-<version>-linux-x64.tar.gz and its .sha256, in the current folder.
#
#   tools/pack-linux.sh
#
# The game is packed with the Java that builds it, which decides how old a system it runs on. Build with
# Temurin (as the release workflow does): a distribution's own Java only runs on that release or newer.
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
version=$(sed -n 's/^ *versionName = "\(.*\)"/\1/p' "$root/app/build.gradle.kts")
file="countermand-$version-linux-x64.tar.gz"
"$root/gradlew" -p "$root" --no-daemon :pc:createDistributable
tar czf "$file" -C "$root/pc/build/compose/binaries/main/app" countermand
sha256sum "$file" > "$file.sha256"
echo "Packed $file ($(du -h "$file" | cut -f1))"
