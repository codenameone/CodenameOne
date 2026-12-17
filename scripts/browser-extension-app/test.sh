#!/usr/bin/env bash
# Builds this directory's ExtensionApplication with the Maven plugin (a local JavaScript build,
# as a user's project is built) and runs the end-to-end check in Chromium.
#
#   scripts/browser-extension-app/test.sh [work-dir]
#
# Needs the Codename One snapshots installed (setup-workspace.sh); MAVEN_REPO_LOCAL names the
# local repository they went into, when it is not ~/.m2/repository.
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
WORK=${1:-$(mktemp -d)}
REPO_ARG=()
if [ -n "${MAVEN_REPO_LOCAL:-}" ]; then
  REPO_ARG=("-Dmaven.repo.local=$MAVEN_REPO_LOCAL")
fi
(cd "$HERE" && mvn -B -q package -DskipTests "${REPO_ARG[@]}" \
    -Dcodename1.platform=javascript -Dcodename1.buildTarget=local-javascript)
ZIP="$HERE/javascript/target/NotesExt-extension.zip"
[ -f "$ZIP" ] || { echo "The build wrote no extension: $ZIP" >&2; exit 1; }
EXT="$WORK/extension"
rm -rf "${EXT:?}" && mkdir -p "$EXT"
(cd "$EXT" && unzip -q "$ZIP")
node "$HERE/test.mjs" "$EXT"
