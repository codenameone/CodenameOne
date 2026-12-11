#!/usr/bin/env bash
# Runs Quantum Office's scripted user journey (apps/office Journey.java) on each file and
# judges the reports: no exception or error dialog, a title that does not read "Not saved
# yet", the file in Recent, and for a deck a full-screen show whose keys move it, whose
# Escape ends it, whose controls appear on a pointer move and whose narration plays.
#
#   scripts/office-native-journey.sh [--out DIR] [--timeout S] <app> <file...>
#
# <app> is a native bundle (Quantum Office.app, its binary is run directly so the
# environment reaches it), or the simulator: a jar or a file holding a class path, run with
# com.codename1.impl.javase.Simulator (CI runs that under xvfb).
#
# A file is opened where it is and only read: open, present, Get Info. Prefix it with
# `rw:` to also rename, save and reopen it -- on a scratch copy in DIR, never the original.
# Exits non-zero when any check fails or a run leaves no report.
set -u
export LC_ALL=C
OUT="${TMPDIR:-/tmp}/office-journey-$$"
TIMEOUT=300
while [ $# -gt 0 ]; do
  case "$1" in
    --out) OUT="$2"; shift 2 ;;
    --timeout) TIMEOUT="$2"; shift 2 ;;
    *) break ;;
  esac
done
if [ $# -lt 2 ]; then
  sed -n '2,15p' "$0"; exit 2
fi
APP="$1"; shift
mkdir -p "$OUT"
OUT="$(cd "$OUT" && pwd)"

# A native bundle runs as a copy under its own bundle identifier. The keychain service of
# SecureStorage is the bundle identifier, and an item another build wrote (every local build
# is signed anew) is readable only after macOS asks for the login password: the first save
# then waits on that system prompt, inside SecItemCopyMatching on the EDT, until the timeout.
# A journey identifier of its own, emptied before each run, never meets an item it did not
# write, and leaves the real application's keychain items alone.
if [ -d "$APP" ]; then
  rm -rf "$OUT/app"; mkdir -p "$OUT/app"
  cp -Rc "$APP" "$OUT/app/" 2>/dev/null || cp -R "$APP" "$OUT/app/"
  APP="$OUT/app/$(basename "$APP")"
  plist="$APP/Contents/Info.plist"
  JID="$(/usr/libexec/PlistBuddy -c 'Print :CFBundleIdentifier' "$plist").journey"
  /usr/libexec/PlistBuddy -c "Set :CFBundleIdentifier $JID" "$plist"
  codesign --force --deep --sign - "$APP" >/dev/null 2>&1
  while security delete-generic-password -s "$JID" >/dev/null 2>&1; do :; done
  # Every launch restores the main window's saved frame and saves it again on quit, so
  # the size one launch leaves must be the size the next one leaves: a chrome change that
  # moved the frame once made the window 32pt shorter on every launch.
  defaults delete "$JID" "NSWindow Frame CN1MainWindow" >/dev/null 2>&1
fi
saved_size() { # width x height of the saved main window frame, empty when none
  [ -n "${JID:-}" ] || return 0
  defaults read "$JID" "NSWindow Frame CN1MainWindow" 2>/dev/null | awk '{print $3 "x" $4}'
}

launch() { # $1 script; runs the app until it quits or the timeout passes
  local script="$1" pid
  if [ -d "$APP" ]; then
    local bin
    bin="$(find "$APP/Contents/MacOS" -maxdepth 1 -type f -perm -u+x | head -1)"
    CN1_OFFICE_JOURNEY="$script" "$bin" >"$script.log" 2>&1 &
    pid=$!
    # A process started from a shell is not the active application, and macOS no longer
    # lets it activate itself while someone works in another app, so no window of it
    # could become key and the window-focused check judged the launch, not the show.
    # Bring it forward the way the Dock does (System Events, by pid) once its window exists.
    ( sleep 6; osascript -e "tell application \"System Events\" to set frontmost of (first process whose unix id is $pid) to true" \
        >>"$script.log" 2>&1 ) &
  else
    local cp="$APP"
    [ "${APP%.jar}" = "$APP" ] && cp="$(cat "$APP")"
    CN1_OFFICE_JOURNEY="$script" java -cp "$cp" com.codename1.impl.javase.Simulator \
      com.codenameone.office.OfficeApp >"$script.log" 2>&1 &
    pid=$!
  fi
  local waited=0
  while kill -0 "$pid" 2>/dev/null; do
    if [ "$waited" -ge "$TIMEOUT" ]; then
      echo "timeout after ${TIMEOUT}s" >>"$script.log"
      kill "$pid" 2>/dev/null; sleep 2; kill -9 "$pid" 2>/dev/null
      break
    fi
    sleep 1; waited=$((waited + 1))
  done
  wait "$pid" 2>/dev/null
}

FAILED=0
ROWS=""
n=0
PREV_SIZE=""
for spec in "$@"; do
  n=$((n + 1))
  rw=0; file="$spec"
  if [ "${spec#rw:}" != "$spec" ]; then rw=1; file="${spec#rw:}"; fi
  dir="$OUT/$n"; mkdir -p "$dir"
  base="$(basename "$file")"; ext="${base##*.}"
  if [ "$rw" = 1 ]; then
    mkdir -p "$dir/work"; cp -R "$file" "$dir/work/"; file="$dir/work/$base"
  fi
  script="$dir/journey.txt"
  {
    echo "out $dir"
    echo "deadline $((TIMEOUT - 20))"
    echo "open $file"
    echo "shot opened"
    echo "present"
    echo "narration"
    echo "key right"; echo "key right"; echo "key left"; echo "key space"
    echo "pointer"
    echo "key escape"
    echo "info"
    if [ "$rw" = 1 ]; then
      echo "rename journey-renamed-$n"
      echo "save"
      echo "reopen"
      echo "state"
    fi
    echo "quit"
  } >"$script"
  launch "$script"
  report="$dir/report.txt"
  label="$(printf '%.38s' "$base")"
  size="$(saved_size)"
  if [ -n "${JID:-}" ]; then
    h="${size#*x}"; h="${h%%.*}"
    if [ -z "$size" ] || [ "${h:-0}" -lt 400 ]; then
      FAILED=1; v=FAIL
    elif [ -n "$PREV_SIZE" ] && [ "$size" != "$PREV_SIZE" ]; then
      FAILED=1; v=FAIL
    else
      v=PASS
    fi
    ROWS="$ROWS$(printf '%-38s  %-20s %-4s %s' "$label" "window-size-kept" "$v" "${PREV_SIZE:-first} -> ${size:-none}")\n"
    PREV_SIZE="$size"
  fi
  if [ ! -s "$report" ]; then
    FAILED=1
    ROWS="$ROWS$(printf '%-38s  %-20s %s' "$label" "report" "FAIL no report ($(tail -1 "$script.log" 2>/dev/null))")\n"
    continue
  fi
  while IFS=$'\t' read -r kind name verdict detail; do
    [ "$kind" = "CHECK" ] || continue
    [ "$verdict" = "FAIL" ] && FAILED=1
    [ "$name" = "dialogs" ] && [ "$detail" = "[]" ] && continue
    ROWS="$ROWS$(printf '%-38s  %-20s %-4s %.90s' "$label" "$name" "$verdict" "$detail")\n"
  done <"$report"
done

printf '%-38s  %-20s %-4s %s\n' "file" "check" "" "detail"
printf "%b" "$ROWS" | sed '/^$/d'
echo "reports and pictures: $OUT"
exit $FAILED
