#!/bin/bash
# Signs the Quantum Office Firefox extension for unlisted (self) distribution with
# Mozilla's add-ons service. Release Firefox installs only a signed .xpi; the build ships
# the unsigned one (common/target/classes/quantum-office-firefox.xpi).
#
# Needs AMO API credentials (https://addons.mozilla.org/developers/addon/api/key/):
#   AMO_JWT_ISSUER=user:... AMO_JWT_SECRET=... scripts/sign-firefox-extension.sh [out-dir]
# and web-ext (npx fetches it). Signing uploads the extension to Mozilla, which is why
# nothing in the build runs this script: a person runs it on purpose.
set -euo pipefail
: "${AMO_JWT_ISSUER:?set AMO_JWT_ISSUER to the AMO API key (JWT issuer)}"
: "${AMO_JWT_SECRET:?set AMO_JWT_SECRET to the AMO API secret}"
HERE="$(cd "$(dirname "$0")/.." && pwd)"
OUT="${1:-$HERE/common/target/firefox-signed}"
SRC="$(mktemp -d)"
trap 'rm -rf "$SRC"' EXIT
cp "$HERE/browser-extension/firefox/manifest.json" "$HERE/browser-extension/src/background.js" \
   "$HERE/common/src/main/resources/google-drive-ops.js" "$SRC/"
mkdir -p "$OUT"
npx --yes web-ext sign --channel unlisted --source-dir "$SRC" --artifacts-dir "$OUT" \
    --api-key "$AMO_JWT_ISSUER" --api-secret "$AMO_JWT_SECRET"
echo "Signed extension in $OUT; copy it over common/src/main/resources is NOT automatic --"
echo "replace the unsigned xpi in the build (common/pom.xml, firefox-extension) to ship it."
