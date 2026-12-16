#!/usr/bin/env bash
#
# Renders a sample's store listing images with the agent skill's tools, the way an
# agent following references/store-launch.md would, and checks the listing:
#
#   scripts/store-assets-demo.sh wayline|bazaar
#
# Reads <sample>/store/storyboard.json and skins.conf, makes the skins with
# SkinTool.java into <sample>/store/skins, writes the screenshots and the feature
# graphic into <sample>/common/cn1-metadata (git-ignored there), the contact sheets
# and search previews into <sample>/store/previews, then runs ListingCopy.java.
# Needs JDK 17 or newer on PATH (or JAVA_HOME). Offline, headless, deterministic.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
SAMPLE="${1:-}"
if [ -z "$SAMPLE" ] || [ ! -f "$HERE/$SAMPLE/store/storyboard.json" ]; then
  echo "usage: $0 <sample>   (a directory under scripts/ with store/storyboard.json)" >&2
  exit 2
fi
JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"
TOOLS="$HERE/initializr/common/src/main/resources/skill/tools"
STORE="$HERE/$SAMPLE/store"

mkdir -p "$STORE/skins"
if [ -f "$STORE/skins.conf" ]; then
  grep -v '^#' "$STORE/skins.conf" | grep . | while read -r file opts; do
    # shellcheck disable=SC2086 # the options are a word list on purpose
    "$JAVA" -Djava.awt.headless=true "$TOOLS/SkinTool.java" --offline create "$STORE/skins/$file" $opts
  done
fi

cd "$STORE"
"$JAVA" -Djava.awt.headless=true "$TOOLS/PromoImage.java" storyboard storyboard.json
"$JAVA" "$TOOLS/ListingCopy.java" "$HERE/$SAMPLE/common/cn1-metadata"
