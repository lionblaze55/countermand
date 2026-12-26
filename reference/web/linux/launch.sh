#!/bin/sh
# Starts Countermand. Chromium's sandbox needs unprivileged user namespaces, which some distributions (Ubuntu 24.04
# among them) block for apps that aren't installed system-wide. The game only loads its own page, so in that case it
# runs without the sandbox instead of not starting at all.
here="$(dirname "$(readlink -f "$0")")"
if unshare -Ur true 2>/dev/null; then exec "$here/countermand" "$@"; else exec "$here/countermand" --no-sandbox "$@"; fi
