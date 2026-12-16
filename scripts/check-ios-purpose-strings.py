#!/usr/bin/env python3
"""Fail when a built iOS app calls an API whose purpose string it lacks.

App Store Connect rejects an upload (ITMS-90683, "Missing purpose string in
Info.plist") when a binary REFERENCES an API that needs a usage description and
the bundle's Info.plist has none -- whether or not the call can ever run. The
build is green, the simulator is green, and the email arrives after upload.
Codename One Instant 7.0.289 shipped exactly this: the permission natives named
requestAlwaysAuthorization in every app with a location string, and only an app
with the location background mode sets NSLocationAlwaysAndWhenInUseUsageDescription.

Source checks (StoreAudit, the builder's hint logic) reason about what the app
SHOULD contain. This reads what it DOES contain: the Objective-C selectors each
Mach-O in the bundle references (__objc_methname), against the keys in the
Info.plist of the bundle that binary belongs to.

Only selectors that map to exactly one key are listed. requestAccessForMediaType:
(camera OR microphone) and requestAccessForEntityType: (contacts, or EventKit)
name no single key from the selector alone, so they are out of scope rather than
guessed at.

  scripts/check-ios-purpose-strings.py --binary <Release-iphoneos/App.app> [...]
"""
import argparse
import plistlib
import subprocess
import sys
from pathlib import Path

# selector -> the Info.plist key App Store Connect requires when it is referenced.
REQUIRED = {
    "requestAlwaysAuthorization": "NSLocationAlwaysAndWhenInUseUsageDescription",
    "requestWhenInUseAuthorization": "NSLocationWhenInUseUsageDescription",
    "requestFullAccessToEventsWithCompletion:": "NSCalendarsFullAccessUsageDescription",
    "requestWriteOnlyAccessToEventsWithCompletion:": "NSCalendarsWriteOnlyAccessUsageDescription",
    "requestFullAccessToRemindersWithCompletion:": "NSRemindersFullAccessUsageDescription",
    "requestAuthorizationForAccessLevel:handler:": "NSPhotoLibraryUsageDescription",
    "requestRecordPermission:": "NSMicrophoneUsageDescription",
    "requestAuthorizationToShareTypes:readTypes:completion:": "NSHealthShareUsageDescription",
}


def selectors(binary):
    """Selector names the Mach-O references, every slice."""
    out = subprocess.run(["xcrun", "otool", "-v", "-s", "__TEXT", "__objc_methname", str(binary)],
                         capture_output=True, text=True)
    if out.returncode != 0:
        raise SystemExit(f"FAILED: otool could not read {binary}: {out.stderr.strip()}")
    names = set()
    for line in out.stdout.splitlines():
        parts = line.split(None, 1)
        if len(parts) == 2 and all(c in "0123456789abcdefABCDEF" for c in parts[0]):
            names.add(parts[1].strip())
    return names


def bundles(app):
    """(bundle dir, executable) for the app and every bundle nested in it."""
    for plist in sorted([app / "Info.plist"] + list(app.rglob("*.appex/Info.plist"))
                        + list(app.rglob("*.app/Info.plist"))):
        if not plist.is_file():
            continue
        info = plistlib.loads(plist.read_bytes())
        exe = info.get("CFBundleExecutable")
        if exe and (plist.parent / exe).is_file():
            yield plist.parent, info, plist.parent / exe


def check(app):
    problems = []
    for bundle, info, exe in bundles(app):
        for sel in sorted(selectors(exe) & REQUIRED.keys()):
            key = REQUIRED[sel]
            if not str(info.get(key, "")).strip():
                problems.append(f"{bundle.name}: {exe.name} references {sel} but Info.plist has no {key}")
    return problems


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--binary", action="append", required=True, help="a built .app (repeatable)")
    args = ap.parse_args()
    problems = []
    for app in args.binary:
        path = Path(app)
        if not (path / "Info.plist").is_file():
            raise SystemExit(f"FAILED: {app} is not an .app bundle")
        problems += check(path)
    for p in problems:
        print("FAILED: " + p)
    if problems:
        print("App Store Connect rejects this upload (ITMS-90683). Set the purpose string, "
              "or stop referencing the API (see the location macro CN1_REQUEST_LOCATION_AUTH).")
        return 1
    print("purpose strings: every referenced API has its Info.plist key")
    return 0


if __name__ == "__main__":
    sys.exit(main())
