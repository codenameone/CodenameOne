#!/usr/bin/env bash
# Builds the sample ExtensionApplication and runs its end-to-end check in Chromium.
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
OUT=${1:-$(mktemp -d)}
EXT=$("$HERE/build.sh" "$OUT")
node "$HERE/test.mjs" "$EXT"
