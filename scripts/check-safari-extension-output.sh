#!/usr/bin/env bash
# Fails unless a generated iOS or native macOS project carries the Safari web extension that
# scripts/hellocodenameone's HelloExtension makes it build: the extension's sources and
# resources, its Info.plist naming Safari's extension point, and its target in the Xcode project.
# Usage: check-safari-extension-output.sh <generated-project-dir> <main-class-name>
set -euo pipefail
PROJECT_DIR="${1:?generated project directory}"
MAIN="${2:?main class name}"
fail() { echo "check-safari-extension-output: $1 (project: $PROJECT_DIR)" >&2; exit 1; }

SRC="$(find "$PROJECT_DIR" -maxdepth 3 -type d -name "${MAIN}-safari" | head -1)"
[ -n "$SRC" ] || fail "no ${MAIN}-safari directory: the Safari extension was not built"
grep -q "com.apple.Safari.web-extension" "$SRC/Info.plist" \
  || fail "$SRC/Info.plist does not name com.apple.Safari.web-extension"
for f in SafariWebExtensionHandler.m Resources/manifest.json; do
  [ -f "$SRC/$f" ] || fail "missing $SRC/$f"
done
grep -q '"background"' "$SRC/Resources/manifest.json" || fail "manifest.json declares no background"

PBX="$(find "$PROJECT_DIR" -maxdepth 3 -name project.pbxproj -path "*${MAIN}.xcodeproj/*" | head -1)"
[ -n "$PBX" ] || PBX="$(find "$PROJECT_DIR" -maxdepth 3 -name project.pbxproj | head -1)"
[ -n "$PBX" ] || fail "no project.pbxproj"
grep -q "${MAIN}SafariExtension" "$PBX" || fail "$PBX has no ${MAIN}SafariExtension target"
grep -q "\.SafariExtension;" "$PBX" || fail "$PBX sets no .SafariExtension bundle identifier"
echo "check-safari-extension-output: ${MAIN}SafariExtension present in $PROJECT_DIR"
