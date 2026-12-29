#!/usr/bin/env bash
# Run the native StoreKitTest purchase XCTest for the generated Codename One
# iOS project. This script:
# 1) installs the in-repo StoreKitTest sources + Products.storekit into the
#    generated Xcode project (and links StoreKit/StoreKitTest),
# 2) auto-selects an available simulator destination,
# 3) executes `xcodebuild test` using the standard Xcode test runner.

set -euo pipefail

ri_log() { echo "[run-ios-purchase-tests] $1"; }

if [ $# -lt 1 ]; then
  ri_log "Usage: $0 <workspace_path> [app_scheme] [test_scheme]" >&2
  exit 2
fi

WORKSPACE_PATH="$1"
APP_SCHEME="${2:-}"
TEST_SCHEME="${3:-}"

if [ ! -d "$WORKSPACE_PATH" ]; then
  ri_log "Xcode workspace/project not found at $WORKSPACE_PATH" >&2
  exit 3
fi

XCODE_CONTAINER_FLAG="-workspace"
if [[ "$WORKSPACE_PATH" == *.xcodeproj ]]; then
  XCODE_CONTAINER_FLAG="-project"
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
cd "$REPO_ROOT"

if [ -z "$APP_SCHEME" ]; then
  if [[ "$WORKSPACE_PATH" == *.xcworkspace ]]; then
    APP_SCHEME="$(basename "$WORKSPACE_PATH" .xcworkspace)"
  else
    APP_SCHEME="$(basename "$WORKSPACE_PATH" .xcodeproj)"
  fi
fi
if [ -z "$TEST_SCHEME" ]; then
  TEST_SCHEME="${APP_SCHEME}Tests"
fi

PROJECT_DIR="$(cd "$(dirname "$WORKSPACE_PATH")" && pwd)"

ri_log "Injecting native StoreKitTest purchase tests into project at $PROJECT_DIR"
"$REPO_ROOT/scripts/ios/purchase-tests/install-native-purchase-tests.sh" "$PROJECT_DIR"
"$REPO_ROOT/scripts/ios/create-shared-scheme.py" "$PROJECT_DIR" "$APP_SCHEME"
"$REPO_ROOT/scripts/ios/create-shared-scheme.py" "$PROJECT_DIR" "$TEST_SCHEME"
"$REPO_ROOT/scripts/ios/purchase-tests/attach-storekit-config.py" "$PROJECT_DIR" \
  "$PROJECT_DIR/NativePurchaseTests/Products.storekit"

ri_log "Discovering simulator destination for test scheme $TEST_SCHEME"
# CN1_IAP_SIMULATOR_ID pins a simulator. Locally that keeps the run off a
# device another session is driving: StoreKitTest on a shared simulator fails
# with SKInternalErrorDomain Code=3 before the app is involved.
if [ -n "${CN1_IAP_SIMULATOR_ID:-}" ]; then
  DESTINATION="platform=iOS Simulator,id=${CN1_IAP_SIMULATOR_ID}"
else
DESTINATION="$(xcodebuild "$XCODE_CONTAINER_FLAG" "$WORKSPACE_PATH" -scheme "$TEST_SCHEME" -showdestinations 2>/dev/null \
  | sed -n 's/.*{ platform:iOS Simulator,.*id:\([^,}]*\).*/\1/p' \
  | grep -v "placeholder" \
  | head -n 1 \
  | sed 's#^#platform=iOS Simulator,id=#' || true)"
fi

if [ -z "$DESTINATION" ]; then
  ri_log "No concrete iOS Simulator destination from -showdestinations; querying simctl"
  EXISTING_ID="$(xcrun simctl list -j devices available 2>/dev/null \
    | python3 -c 'import json,sys
data=json.load(sys.stdin)
for runtime, devs in data.get("devices", {}).items():
    if "iOS" not in runtime:
        continue
    for d in devs:
        if d.get("isAvailable") and "iPhone" in d.get("name",""):
            print(d["udid"]); sys.exit(0)' 2>/dev/null || true)"
  if [ -n "$EXISTING_ID" ]; then
    ri_log "Reusing existing iPhone simulator $EXISTING_ID"
    DESTINATION="platform=iOS Simulator,id=$EXISTING_ID"
  else
    LATEST_RUNTIME="$(xcrun simctl list -j runtimes available 2>/dev/null \
      | python3 -c 'import json,sys
runtimes=[r for r in json.load(sys.stdin).get("runtimes",[]) if r.get("isAvailable") and r.get("identifier","").startswith("com.apple.CoreSimulator.SimRuntime.iOS-")]
runtimes.sort(key=lambda r: r.get("version",""), reverse=True)
print(runtimes[0]["identifier"] if runtimes else "")' 2>/dev/null || true)"
    LATEST_DEVICE_TYPE="$(xcrun simctl list -j devicetypes 2>/dev/null \
      | python3 -c 'import json,sys
types=[t["identifier"] for t in json.load(sys.stdin).get("devicetypes",[]) if "iPhone" in t.get("name","")]
types.sort(reverse=True)
print(types[0] if types else "")' 2>/dev/null || true)"
    if [ -n "$LATEST_RUNTIME" ] && [ -n "$LATEST_DEVICE_TYPE" ]; then
      ri_log "Creating throwaway simulator (device=$LATEST_DEVICE_TYPE runtime=$LATEST_RUNTIME)"
      NEW_ID="$(xcrun simctl create "cn1-purchase-tests" "$LATEST_DEVICE_TYPE" "$LATEST_RUNTIME" 2>/dev/null || true)"
      if [ -n "$NEW_ID" ]; then
        DESTINATION="platform=iOS Simulator,id=$NEW_ID"
      fi
    fi
  fi
fi

if [ -z "$DESTINATION" ]; then
  ri_log "Falling back to name-based destination (will fail if no iPhone 16 is installed)"
  DESTINATION="platform=iOS Simulator,name=iPhone 16"
fi

# The simulator is booted after build-for-testing below, not here: xcodebuild
# builds for a shut-down simulator by id. Booted during the cold build, it
# starved the xcode-27 runner the StoreKit 2 leg uses, as it did the UI tests'
# Metal leg (run-ios-ui-tests.sh): 445 of the app's 1,791 compile units in 49
# minutes, until the step's limit, on master's nightly and on pull requests
# alike. The diagnostics step after it then took 8 minutes just to start.
SIMULATOR_ID="$(printf "%s" "$DESTINATION" | sed -n 's/.*id=\([^,]*\).*/\1/p')"

ARTIFACTS_DIR="${ARTIFACTS_DIR:-$REPO_ROOT/artifacts}"
mkdir -p "$ARTIFACTS_DIR"
TEST_LOG="$ARTIFACTS_DIR/xcode-purchase-tests.log"

# Which StoreKit the app was built with: 1 (the default) or 2 (a build with
# ios.storeKit2=true). PurchaseStoreKitTests runs on both and checks the
# receipt it sees came from that StoreKit; PurchaseStoreKit2Tests drives the
# StoreKit 2 lifecycle and runs only on 2. The test process reads the value
# as CN1_IAP_STOREKIT: xcodebuild hands TEST_RUNNER_-prefixed variables to it.
CN1_IAP_STOREKIT="${CN1_IAP_STOREKIT:-1}"
case "$CN1_IAP_STOREKIT" in
  1) ONLY_TESTING=(-only-testing:"${TEST_SCHEME}/PurchaseStoreKitTests") ;;
  2) ONLY_TESTING=(-only-testing:"${TEST_SCHEME}/PurchaseStoreKitTests"
                   -only-testing:"${TEST_SCHEME}/PurchaseStoreKit2Tests") ;;
  *) ri_log "CN1_IAP_STOREKIT must be 1 or 2, not '$CN1_IAP_STOREKIT'" >&2; exit 2 ;;
esac
export TEST_RUNNER_CN1_IAP_STOREKIT="$CN1_IAP_STOREKIT"

# Runs one xcodebuild test invocation under a deadline. Nothing inside a run
# bounds it: the test's own waits are bounded, but a test host that never
# launches, a runner that never connects or an app that deadlocks leaves
# xcodebuild waiting until the job limit, and GitHub keeps no log of a
# cancelled job. On the deadline this samples every live process, saves the
# simulator log (capture-hang-diagnostics.sh) and kills the run, so the step
# fails with evidence. Usage: run_bounded <seconds> <label> <log> -- cmd...
run_bounded() {
  local limit="$1" label="$2" log="$3"
  shift 4
  "$@" > "$log" 2>&1 &
  local pid=$! start
  start=$(date +%s)
  while kill -0 "$pid" 2>/dev/null; do
    if [ $(( $(date +%s) - start )) -ge "$limit" ]; then
      ri_log "$label exceeded ${limit}s; capturing diagnostics and killing it"
      # Capture under its own deadline: a wedged CoreSimulatorService blocks
      # simctl (scripts/ci/boot-ios-simulator.sh), and the run must still be
      # killed and answer 124.
      SIM_UDID="$(printf '%s' "$DESTINATION" | sed -n 's/.*id=\([0-9A-Fa-f-]*\).*/\1/p')" \
        "$REPO_ROOT/scripts/ios/purchase-tests/capture-hang-diagnostics.sh" "$ARTIFACTS_DIR" "$label" &
      local diag=$! waited=0
      while kill -0 "$diag" 2>/dev/null && [ "$waited" -lt 180 ]; do
        sleep 5
        waited=$((waited + 5))
      done
      if kill -0 "$diag" 2>/dev/null; then
        ri_log "diagnostic capture exceeded 180s; abandoning it"
        pkill -KILL -P "$diag" 2>/dev/null || true
        kill -KILL "$diag" 2>/dev/null || true
      fi
      wait "$diag" 2>/dev/null || true
      pkill -TERM -P "$pid" 2>/dev/null || true
      kill -TERM "$pid" 2>/dev/null || true
      sleep 10
      kill -KILL "$pid" 2>/dev/null || true
      wait "$pid" 2>/dev/null || true
      tail -n 60 "$log" || true
      return 124
    fi
    sleep 15
  done
  wait "$pid"
}

# Compile once, as a step of its own. A bare "xcodebuild test" builds the whole
# translated app first (about 1,800 compile units: 11 minutes on one hosted
# runner, 20 on the next), and that compile used to be hidden inside the
# StoreKit 2 warm-up below, whose log and exit code are thrown away: the
# warm-up read as "slow", and a compile error was reported only by the run
# after it. The test runs that follow find everything up to date.
BUILD_LOG="$ARTIFACTS_DIR/xcode-purchase-tests-build.log"
ri_log "Building app and tests (build-for-testing, log: $BUILD_LOG)"
BUILD_START=$(date +%s)
set +e
xcodebuild \
  "$XCODE_CONTAINER_FLAG" "$WORKSPACE_PATH" \
  -scheme "$TEST_SCHEME" \
  -destination "$DESTINATION" \
  build-for-testing > "$BUILD_LOG" 2>&1
BUILD_RC=$?
set -e
ri_log "build-for-testing exit code: $BUILD_RC after $(( $(date +%s) - BUILD_START ))s"
if [ "$BUILD_RC" -ne 0 ]; then
  grep -E "error:|\*\* " "$BUILD_LOG" | tail -n 40 || true
  exit "$BUILD_RC"
fi

if [ -n "$SIMULATOR_ID" ]; then
  ri_log "Booting simulator $SIMULATOR_ID"
  xcrun simctl boot "$SIMULATOR_ID" >/dev/null 2>&1 || true
  xcrun simctl bootstatus "$SIMULATOR_ID" -b >/dev/null 2>&1 || true
fi

# On a simulator that has never run StoreKit 2, the app's first launch
# settles on the sandbox although the scheme names the local configuration
# ("environment: Sandbox" in the log): every product comes back empty and no
# transaction arrives. The second launch on the same simulator reads the
# configuration. CI always starts from a fresh simulator, so one warm-up run
# is thrown away first; its outcome and log are discarded on purpose, and the
# run after it is the one that counts. StoreKit 1 does not touch the store
# until the app calls it and needs none.
# xcodebuild refuses a -resultBundlePath that already exists, so a second
# local run into the same ARTIFACTS_DIR would fail before its tests start.
rm -rf "$ARTIFACTS_DIR/warmup.xcresult" "$ARTIFACTS_DIR/test.xcresult"
if [ "$CN1_IAP_STOREKIT" = 2 ]; then
  ri_log "Warm-up run so StoreKit 2 settles on the local configuration (result ignored)"
  # One that was killed (124) may never have launched the app, and the run that
  # counts would be the first launch: seen on a runner where xcodebuild hung for
  # the whole limit and the app then asked the sandbox. So it gets a second try.
  for WARMUP_TRY in 1 2; do
    rm -rf "$ARTIFACTS_DIR/warmup.xcresult"
    WARMUP_START=$(date +%s)
    set +e
    run_bounded "${CN1_IAP_WARMUP_TIMEOUT_SEC:-600}" warmup \
      "$ARTIFACTS_DIR/xcode-purchase-tests-warmup.log" -- \
      xcodebuild \
      "$XCODE_CONTAINER_FLAG" "$WORKSPACE_PATH" \
      -scheme "$TEST_SCHEME" \
      -destination "$DESTINATION" \
      -resultBundlePath "$ARTIFACTS_DIR/warmup.xcresult" \
      -only-testing:"${TEST_SCHEME}/PurchaseStoreKit2Tests" \
      test
    WARMUP_RC=$?
    set -e
    ri_log "Warm-up $WARMUP_TRY exit code: $WARMUP_RC (ignored) after $(( $(date +%s) - WARMUP_START ))s"
    [ "$WARMUP_RC" -eq 124 ] || break
  done
fi

ri_log "Running xcodebuild test (scheme=$TEST_SCHEME, destination=$DESTINATION, StoreKit $CN1_IAP_STOREKIT)"
set +e
run_bounded "${CN1_IAP_TEST_TIMEOUT_SEC:-900}" test "$TEST_LOG" -- \
  xcodebuild \
  "$XCODE_CONTAINER_FLAG" "$WORKSPACE_PATH" \
  -scheme "$TEST_SCHEME" \
  -destination "$DESTINATION" \
  -resultBundlePath "$ARTIFACTS_DIR/test.xcresult" \
  "${ONLY_TESTING[@]}" \
  test
RC=$?
grep -E "Test Case|error:|failed|passed|\*\* " "$TEST_LOG" | tail -n 80 || true
set -e

ri_log "xcodebuild test exit code: $RC"
exit "$RC"
