#!/usr/bin/env bash
# Builds the device runtime app for the iOS simulator, installs it, and pushes a
# program to it.
#
# Everything here is local: an interp-host build is an ordinary ios-source build
# with cn1.interpHost=true, compiled by the local Xcode for iphonesimulator with
# signing off. No build server and no certificate is involved, which is the
# point -- this is the loop a framework developer iterates in.
#
# Usage: run-device-runtime-ios.sh [--skip-build] [program.java]
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APP="$ROOT/scripts/cn1-device-runtime"
WORK="${CN1_DEVRUNTIME_WORK:-${TMPDIR:-/tmp}/cn1-devruntime-ios}"
mkdir -p "$WORK"

SKIP_BUILD=0
PROGRAM=""
while [ $# -gt 0 ]; do
    case "$1" in
        --skip-build) SKIP_BUILD=1 ;;
        *) PROGRAM="$1" ;;
    esac
    shift
done

# A booted simulator is not enough to identify one: `booted` resolves to
# whichever device simctl lists first, and a booted Apple Watch will happily
# take an install that then never appears on the phone. Pin the UDID.
SIM_UDID="${CN1_SIM_UDID:-}"
if [ -z "$SIM_UDID" ]; then
    SIM_UDID="$(xcrun simctl list devices available -j \
        | python3 -c '
import json,sys
d=json.load(sys.stdin)["devices"]
for runtime, devices in d.items():
    if "iOS" not in runtime:
        continue
    for dev in devices:
        if dev.get("state") == "Booted" and "iPhone" in dev["name"]:
            print(dev["udid"]); raise SystemExit
for runtime, devices in d.items():
    if "iOS" not in runtime:
        continue
    for dev in devices:
        if "iPhone" in dev["name"]:
            print(dev["udid"]); raise SystemExit
')"
fi
if [ -z "$SIM_UDID" ]; then
    echo "no iPhone simulator available; install one in Xcode > Settings > Components" >&2
    exit 1
fi
echo "simulator: $SIM_UDID"

# The simulator shares the host's loopback, so an `adb forward tcp:18234` left
# over from an Android run owns the port the iOS app wants and quietly wins the
# race. The push then reaches the Android emulator and fails with whatever that
# app makes of the bundle -- an error that says nothing about the real problem.
if command -v adb >/dev/null 2>&1 && adb forward --list 2>/dev/null | grep -q "tcp:18234"; then
    echo "clearing an adb forward that holds tcp:18234"
    adb forward --remove tcp:18234 >/dev/null 2>&1 || true
fi
# Both runtimes dial out to the same host port, so a device runtime still
# running on the emulator answers the push meant for the simulator and reports
# a perfectly good result for the wrong device. That mistake has been made here
# twice; stopping the Android app costs nothing and makes it impossible.
if command -v adb >/dev/null 2>&1 && [ -n "$(adb devices | sed -n '2p')" ]; then
    adb shell am force-stop com.codenameone.devruntime >/dev/null 2>&1 || true
fi
xcrun simctl bootstatus "$SIM_UDID" -b >/dev/null 2>&1 || xcrun simctl boot "$SIM_UDID" || true

MVN_ARGS=()
[ -n "${SETTINGS_LOCAL:-}" ] && MVN_ARGS+=(-s "$SETTINGS_LOCAL")
[ -n "${M2_LOCAL:-}" ] && MVN_ARGS+=(-Dmaven.repo.local="$M2_LOCAL")
# The app's pom pins a released Codename One for the store build. This loop is
# for iterating on THIS checkout, which the refresh below installs as the
# snapshot, so build against that -- otherwise the app translates with the
# released port and every framework edit here is silently ignored.
CN1_LOCAL_VERSION="$(sed -n 's:.*<version>\(.*-SNAPSHOT\)</version>.*:\1:p' "$ROOT/maven/pom.xml" | head -1)"
MVN_ARGS+=(-Dcn1.version="$CN1_LOCAL_VERSION" -Dcn1.plugin.version="$CN1_LOCAL_VERSION")

SRC_DIR="$APP/ios/target/cn1-device-runtime-ios-1.0-SNAPSHOT-ios-source"

if [ "$SKIP_BUILD" = 0 ]; then
    # Two artifacts repackage things you might reasonably think live elsewhere,
    # and both have cost a full hour-long cycle to a change that "did nothing":
    #
    #   parparvm  carries the translator the build actually runs, so installing
    #             vm/ByteCodeTranslator alone leaves the old one in place.
    #   ios       bundles iOSPort.jar, which embeds a copy of the core classes,
    #             so a change to com.codename1.impl.interp is invisible until this is
    #             rebuilt -- core alone is not enough.
    #
    # Rebuilding all three here costs a minute and removes the whole category.
    echo "=== refreshing core, translator and iOS port ==="
    # Built one POM at a time rather than as `-pl core,parparvm,ios` from the
    # aggregator: the aggregator reactor reads every module, and the archetype
    # modules need archetype-packaging, which an offline build against a local
    # repository does not have. Pointing at a module reads only its parent chain.
    for module in core parparvm ios; do
        (cd "$ROOT/maven" && mvn -q ${MVN_ARGS[@]+"${MVN_ARGS[@]}"} \
            -f "$module/pom.xml" install -DskipTests) || {
            echo "could not rebuild $module" >&2
            exit 1
        }
    done

    echo "=== translating (interp host) ==="
    # The generated Xcode project is not regenerated in place: the build copies
    # into it and leaves whatever is already there. A native source or a
    # translator header that changed since the last run would silently keep its
    # old contents and fail to compile against the new Java side, which reads as
    # "my edit had no effect" rather than as a stale copy.
    rm -rf "$SRC_DIR" "$APP/ios/target/codenameone"
    # The ios module lives behind a profile keyed on codename1.platform, and the
    # translator needs JDK 17 for javac while the framework itself was built
    # with 8; both are the project's normal arrangement, not something this
    # script invents.
    (cd "$APP" && JAVA_HOME="${JAVA17_HOME:-$JAVA_HOME}" \
        PATH="${JAVA17_HOME:-$JAVA_HOME}/bin:$PATH" \
        mvn ${CN1_DEVRUNTIME_OFFLINE:+-o} ${MVN_ARGS[@]+"${MVN_ARGS[@]}"} package -DskipTests \
        -Dcodename1.platform=ios \
        -Dcodename1.buildTarget=ios-source \
        -Dcodename1.arg.ios.interpHost=true \
        ${CN1_REVIEW_RECORDING:+-Dinstant.reviewRecording=true} \
        -Dmaven.compiler.fork=true \
        -Dmaven.compiler.executable="${JAVA17_HOME:-$JAVA_HOME}/bin/javac" \
        -Dopen=false 2>&1 | tee "$WORK/translate.log" | grep -E "BUILD|ERROR" | head -20)
    # The pipeline above ends in head, so its status says nothing about Maven.
    grep -q "BUILD SUCCESS" "$WORK/translate.log" || {
        echo "translation failed; see $WORK/translate.log" >&2
        exit 1
    }

    echo "=== xcodebuild ==="
    # The builder names the project after the main class, so find it rather
    # than spell it: the name changed once already.
    # A workspace exists only when the build needed CocoaPods.
    WS="$(cd "$SRC_DIR" && ls -d *.xcworkspace 2>/dev/null | head -1 || true)"
    if [ -n "$WS" ]; then
        APP_NAME="${WS%.xcworkspace}"
        CONTAINER=(-workspace "$WS")
    else
        PROJ="$(cd "$SRC_DIR" && ls -d *.xcodeproj | head -1)"
        APP_NAME="${PROJ%.xcodeproj}"
        CONTAINER=(-project "$PROJ")
    fi
    (cd "$SRC_DIR" && xcodebuild "${CONTAINER[@]}" \
        -scheme "$APP_NAME" -sdk iphonesimulator -configuration Debug \
        -destination "platform=iOS Simulator,id=$SIM_UDID" \
        -derivedDataPath "$WORK/dd" \
        CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO build \
        > "$WORK/xcodebuild.log" 2>&1) || {
        echo "xcodebuild failed; last errors:" >&2
        grep -E "error:" "$WORK/xcodebuild.log" | head -20 >&2
        exit 1
    }
    echo "BUILD SUCCEEDED"
fi

# Products also holds embedded targets (an App Clip, extensions); the app is
# the bundle whose identifier is the runtime's own.
APP_BUNDLE=""
for b in "$WORK"/dd/Build/Products/Debug-iphonesimulator/*.app; do
    if [ "$(/usr/libexec/PlistBuddy -c "Print CFBundleIdentifier" "$b/Info.plist" 2>/dev/null)" = com.codenameone.devruntime ]; then
        APP_BUNDLE="$b"
    fi
done
[ -d "$APP_BUNDLE" ] || { echo "no app bundle at $APP_BUNDLE" >&2; exit 1; }

echo "=== installing ==="
# A clean install by default, so every run starts from the same state.
# CN1_DEVRUNTIME_KEEP_DATA=1 installs over the old copy instead, keeping its
# projects and the computers it is paired with.
if [ -z "${CN1_DEVRUNTIME_KEEP_DATA:-}" ]; then
    xcrun simctl uninstall "$SIM_UDID" com.codenameone.devruntime >/dev/null 2>&1 || true
fi
xcrun simctl install "$SIM_UDID" "$APP_BUNDLE"
if [ -n "${CN1_DEVRUNTIME_IDE_AUTORUN:-}" ]; then
    # The on-device IDE compiles and runs its starter project at launch when
    # this marker is in the app's home (Documents), and deletes it.
    # CN1_DEVRUNTIME_IDE_AUTORUN=python runs the Python starter instead.
    DATA="$(xcrun simctl get_app_container "$SIM_UDID" com.codenameone.devruntime data)"
    MARKER=cn1ide-autorun
    [ "$CN1_DEVRUNTIME_IDE_AUTORUN" = python ] && MARKER=cn1ide-autorun-python
    # =toggle shows the Java editor, switches to Python, then runs it.
    [ "$CN1_DEVRUNTIME_IDE_AUTORUN" = toggle ] && MARKER=cn1ide-autorun-toggle
    mkdir -p "$DATA/Documents" && touch "$DATA/Documents/$MARKER"
fi

# Starts "Try a sample push" at launch; it still stops at the pairing prompt.
if [ -n "${CN1_DEVRUNTIME_SAMPLE_PUSH:-}" ]; then
    DATA="$(xcrun simctl get_app_container "$SIM_UDID" com.codenameone.devruntime data)"
    mkdir -p "$DATA/Documents" && touch "$DATA/Documents/cn1-sample-push-autorun"
fi
echo "=== launching ==="
xcrun simctl launch --console-pty "$SIM_UDID" com.codenameone.devruntime \
    > "$WORK/console.log" 2>&1 &
CONSOLE_PID=$!
trap 'kill $CONSOLE_PID 2>/dev/null || true' EXIT

# The listener binds during Lifecycle.init, after the framework has started; ten
# seconds is generous on a warm simulator and still fails fast on a cold one.
for _ in $(seq 1 20); do
    if grep -q "CN1SS:DEVRUNTIME" "$WORK/console.log" 2>/dev/null; then
        break
    fi
    sleep 1
done
if ! grep "CN1SS:DEVRUNTIME" "$WORK/console.log"; then
    # --console-pty wants a terminal and gives nothing without one, so fall back
    # to the unified log, where NSLog output lands either way.
    xcrun simctl spawn "$SIM_UDID" log show --last 3m --style compact \
        --predicate 'eventMessage CONTAINS "CN1SS:"' > "$WORK/unified.log" 2>/dev/null || true
    grep "CN1SS:DEVRUNTIME" "$WORK/unified.log" || {
        echo "the app never reported its device runtime status:" >&2
        tail -30 "$WORK/console.log" >&2
        exit 1
    }
fi

if [ -n "$PROGRAM" ]; then
    echo "=== pushing $PROGRAM ==="
    # The simulator shares the host's loopback, so the app's outbound dial
    # reaches this listener directly -- no port forwarding, unlike Android,
    # which needs `adb reverse` to see the host at 127.0.0.1.
    "$ROOT/scripts/cn1-push.sh" "$PROGRAM" 18234
    sleep 2
    tail -20 "$WORK/console.log"
fi

if [ -n "${CN1_DEVRUNTIME_IDE_AUTORUN:-}" ]; then
    echo "=== waiting for the on-device IDE to compile and run ==="
    for _ in $(seq 1 60); do
        grep -q "CN1SS:IDE run" "$WORK/console.log" 2>/dev/null && break
        sleep 1
    done
    xcrun simctl spawn "$SIM_UDID" log show --last 5m --style compact \
        --predicate 'eventMessage CONTAINS "CN1SS:IDE"' > "$WORK/ide.log" 2>/dev/null || true
    grep -h "CN1SS:IDE" "$WORK/console.log" "$WORK/ide.log" 2>/dev/null | sort -u
    xcrun simctl io "$SIM_UDID" screenshot "$WORK/ide-run.png" >/dev/null 2>&1 || true
    grep -qh "CN1SS:IDE run ok" "$WORK/console.log" "$WORK/ide.log" 2>/dev/null || {
        echo "the on-device IDE did not run its project" >&2
        exit 1
    }
fi
