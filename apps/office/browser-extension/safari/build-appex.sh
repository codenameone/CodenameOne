#!/bin/bash
# Builds the Quantum Office Safari web extension as an app extension and places it in the
# app bundle's Contents/PlugIns, signed with its own (sandbox) entitlements. Run it after
# the app bundle is built and signed with --deep, then sign the app again WITHOUT --deep so
# the appex keeps its own signature:
#
#   build-appex.sh <Quantum Office.app> <signing identity, or - for ad hoc>
#   codesign --force --options runtime --timestamp --entitlements <app.plist> --sign <id> <app>
#
# The extension's scripts are the repository's: google-drive-ops.js from the app's
# resources (never a second copy) and src/background.js.
set -euo pipefail
APP="$1"
IDENTITY="${2:--}"
HERE="$(cd "$(dirname "$0")" && pwd)"
EXT="$(cd "$HERE/.." && pwd)"
OPS="$EXT/../common/src/main/resources/google-drive-ops.js"
HOST_ID=$(/usr/libexec/PlistBuddy -c "Print :CFBundleIdentifier" "$APP/Contents/Info.plist")
VERSION=$(/usr/libexec/PlistBuddy -c "Print :CFBundleShortVersionString" "$APP/Contents/Info.plist" 2>/dev/null || echo 1.0)
NAME=QuantumOfficeSafari
APPEX="$APP/Contents/PlugIns/$NAME.appex"
rm -rf "$APPEX"
mkdir -p "$APPEX/Contents/MacOS" "$APPEX/Contents/Resources"
cp "$HERE/manifest.json" "$EXT/src/background.js" "$EXT/src/popup.html" "$EXT/src/popup.js" "$OPS" "$APPEX/Contents/Resources/"
cat > "$APPEX/Contents/Info.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>CFBundleDevelopmentRegion</key><string>en</string>
    <key>CFBundleDisplayName</key><string>Quantum Office</string>
    <key>CFBundleExecutable</key><string>$NAME</string>
    <key>CFBundleIdentifier</key><string>$HOST_ID.safari-extension</string>
    <key>CFBundleInfoDictionaryVersion</key><string>6.0</string>
    <key>CFBundleName</key><string>Quantum Office</string>
    <key>CFBundlePackageType</key><string>XPC!</string>
    <key>CFBundleShortVersionString</key><string>$VERSION</string>
    <key>CFBundleVersion</key><string>$VERSION</string>
    <key>LSMinimumSystemVersion</key><string>12.0</string>
    <key>NSHumanReadableDescription</key><string>Lets Quantum Office open and save your Google Drive files with the Google account you are signed in to in Safari.</string>
    <key>NSExtension</key>
    <dict>
        <key>NSExtensionPointIdentifier</key><string>com.apple.Safari.web-extension</string>
        <key>NSExtensionPrincipalClass</key><string>SafariWebExtensionHandler</string>
    </dict>
</dict>
</plist>
PLIST
xcrun clang -fobjc-arc -fapplication-extension -mmacosx-version-min=12.0 -arch arm64 -arch x86_64 \
    -framework Foundation -e _NSExtensionMain -o "$APPEX/Contents/MacOS/$NAME" "$HERE/SafariWebExtensionHandler.m"
codesign --force --options runtime --timestamp --entitlements "$HERE/appex.entitlements" --sign "$IDENTITY" "$APPEX"
echo "$APPEX"
