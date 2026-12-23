#!/usr/bin/env bash
# Opens the Code Visualizer on this checkout (or on the directory given with --root).
#
#   scripts/code-visualizer.sh [--base REF] [--root DIR] [--pr NUMBER] [--mcp-port PORT]
#
# --base compares the working tree with REF (default: master); --mcp-port serves the
# visualizer's MCP tools on that loopback port so an assistant can drive it.
# --pr reviews a GitHub pull request instead of this checkout: it fetches the PR's head
# (a read, nothing is pushed), checks it out in a worktree under the app's target
# directory, compares it with its merge base on master, and scans the directory that
# holds all its Java changes (--root, relative to the worktree, overrides that).
# Builds the app into this checkout's own Maven repository on first use.
set -euo pipefail
here="$(cd "$(dirname "$0")/.." && pwd)"
root="$here"
base="master"
port=""
pr=""
root_given=""
while [ $# -gt 0 ]; do
  case "$1" in
    --base|--root|--pr|--mcp-port)
      if [ $# -lt 2 ]; then echo "$1 needs a value" >&2; exit 2; fi ;;
  esac
  case "$1" in
    --base) base="$2"; shift 2 ;;
    --root) root="$2"; root_given=1; shift 2 ;;
    --pr) pr="$2"; shift 2 ;;
    --mcp-port) port="$2"; shift 2 ;;
    *) echo "unknown argument: $1" >&2; exit 2 ;;
  esac
done
repo="$here/.m2-repo"
app="$here/scripts/code-visualizer"
if [ -n "$pr" ]; then
  ref="refs/code-visualizer/pr$pr"
  git -C "$here" fetch -q origin "+pull/$pr/head:$ref"
  wt="$app/javase/target/pr-worktrees/pr$pr"
  git -C "$here" worktree prune
  if [ -d "$wt/.git" ] || [ -f "$wt/.git" ]; then
    git -C "$wt" checkout -q --detach "$ref"
  else
    mkdir -p "$(dirname "$wt")"
    git -C "$here" worktree add -q --detach "$wt" "$ref"
  fi
  master_ref="origin/master"
  git -C "$here" rev-parse -q --verify "$master_ref" >/dev/null || master_ref="master"
  base="$(git -C "$here" merge-base "$ref" "$master_ref")"
  if [ -n "$root_given" ]; then
    case "$root" in /*) ;; *) root="$wt/$root" ;; esac
  else
    # The deepest directory that holds every Java file the PR changes.
    common="$(git -C "$wt" diff --name-only "$base" HEAD -- '*.java' | awk -F/ '
      NR == 1 { n = NF - 1; for (i = 1; i <= n; i++) p[i] = $i; next }
      { m = 0; for (i = 1; i <= n && i < NF; i++) { if ($i != p[i]) break; m = i } n = m }
      END { s = ""; for (i = 1; i <= n; i++) s = s (i > 1 ? "/" : "") p[i]; print s }')"
    root="$wt${common:+/$common}"
  fi
  echo "Reviewing PR #$pr: $(git -C "$wt" log -1 --format=%s) -- base ${base:0:10}, root ${root#$wt}"
fi
# The version follows the release (update-version.sh), so read it from the pom.
version="$(sed -n 's:.*<version>\(.*\)</version>.*:\1:p' "$app/pom.xml" | head -1)"
jar="$app/javase/target/codenameone-code-visualizer-$version.jar"
# Build on first use, and again whenever the analyzer or the app has a source newer than
# the jar: running a stale build is how an edit seems to "not work".
# code-model reads Java through the in-tree compiler (maven/javac), so an edit there counts too.
model_src="$here/maven/code-model/src/main"
screens_src="$here/maven/ui-model/src/main"
javac_src="$here/vm/JavaCompiler/src"
if [ ! -f "$jar" ]; then
  ( source "$here/tools/env.sh" >/dev/null
    cd "$here/maven" && mvn -q -B -Plocal-dev-javase -Dmaven.repo.local="$repo" -DskipTests \
      -pl code-model,ui-model,javase -am install
    cd "$app" && mvn -q -B -Pexecutable-jar -Dmaven.repo.local="$repo" -DskipTests install )
elif [ -n "$(find "$model_src" "$screens_src" "$javac_src" "$app/common/src" "$app/javase/src" -newer "$jar" -type f | head -1)" ]; then
  ( source "$here/tools/env.sh" >/dev/null
    cd "$here/maven" && mvn -q -B -Dmaven.repo.local="$repo" -DskipTests -pl code-model,ui-model -am install
    cd "$app" && mvn -q -B -Pexecutable-jar -Dmaven.repo.local="$repo" -DskipTests install )
fi
java_bin="java"
if [ -n "${JAVA17_HOME:-}" ]; then java_bin="$JAVA17_HOME/bin/java"; fi
cp="$jar:$(cd "$app/javase" && mvn -q -B -Pexecutable-jar -Dmaven.repo.local="$repo" \
  dependency:build-classpath -Dmdep.outputFile=/dev/stdout)"
args=(-Dcodevisualizer.root="$root" -Dcodevisualizer.base="$base")
[ -n "$port" ] && args+=(-Dcodevisualizer.mcp.port="$port")
# The trackpad pinch reaches the app through com.apple.eawt.event, which JDK 9 and later
# keep closed unless it is exported; without this, pinching does nothing.
if [ "$(uname)" = "Darwin" ]; then
  args+=(--add-exports=java.desktop/com.apple.eawt.event=ALL-UNNAMED --add-exports=java.desktop/com.apple.eawt=ALL-UNNAMED)
fi
exec "$java_bin" "${args[@]}" -cp "$cp" com.codename1.codevisualizer.CodeVisualizerLauncher
