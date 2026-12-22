#!/usr/bin/env bash
# Builds cn1/BenchWeb.java with Codename One's JavaScript target (ParparVM -> JS),
# the same translator + port sources the hello-world JS bundle build uses
# (scripts/build-javascript-port-hellocodenameone.sh), then minifies with esbuild
# exactly as that script does. Needs maven/core, maven/java-runtime and maven/parparvm
# built (build them with -Dmaven.repo.local=$PWD/maven/.m2-repo).
# Output: build/cn1/dist/  (static site root)
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd); ROOT=$(cd "$HERE/../../.." && pwd)
W=$HERE/build/cn1-work; OUT=$HERE/build/cn1; rm -rf "$W" "$OUT"; mkdir -p "$W/stage" "$W/port" "$W/res" "$OUT"
BUNDLE=$ROOT/maven/parparvm/target/bundle
CORE=$ROOT/maven/core/target/codenameone-core-8.0-SNAPSHOT.jar
RT=$ROOT/maven/java-runtime/target/java-runtime-8.0-SNAPSHOT.jar
for f in "$BUNDLE/parparvm-compiler.jar" "$BUNDLE/parparvm-java-api.jar" "$CORE" "$RT"; do [ -e "$f" ] || { echo "missing $f" >&2; exit 3; }; done
(cd "$W/stage" && jar xf "$CORE" && jar xf "$RT" && jar xf "$BUNDLE/parparvm-java-api.jar")
mkdir -p "$W/app"
javac -source 8 -target 8 -nowarn -cp "$W/stage" -d "$W/app" "$HERE/cn1/BenchWeb.java" 2>&1 | grep -v "^warning\|^Note" || true
cp -R "$W/app"/. "$W/stage"/
cat > "$W/Main.java" <<'JEOF'
import com.codename1.impl.html5.ParparVMBootstrap;
public final class Main { public static void main(String[] a) { ParparVMBootstrap.bootstrap(new BenchWeb()); } }
JEOF
find "$ROOT/Ports/JavaScriptPort/src/main/java" -name '*.java' ! -name Stub.java | sort > "$W/src.txt"; echo "$W/Main.java" >> "$W/src.txt"
javac -source 8 -target 8 -nowarn -cp "$W/stage" -d "$W/port" @"$W/src.txt" 2>&1 | grep -v "^warning\|^Note" || true
cp -R "$W/port"/. "$W/stage"/
cp "$HERE/shared/records.json" "$W/res/"
java -cp "$BUNDLE/parparvm-compiler.jar" -Dcodename1.javascriptport.webapp="$ROOT/Ports/JavaScriptPort/src/main/webapp" \
  com.codename1.tools.translator.ByteCodeTranslator javascript "$W/stage" "$W/out" Main com.bench BenchWeb 1.0 ios none >"$W/translate.log" 2>&1 || { tail -20 "$W/translate.log"; exit 5; }
D=$(find "$W/out/dist" -name worker.js -print -quit | xargs dirname)
mkdir -p "$D/assets"; cp "$W/res/records.json" "$D/assets/records.json"
if [ -f "$ROOT/Ports/JavaScriptPort/src/main/webapp/assets/theme.res" ]; then :; fi
for js in "$D"/*.js; do case $(basename "$js") in browser_bridge.js|port.js|worker.js|sw.js|*_native_handlers.js) continue;; esac
  npx --yes esbuild --minify-syntax --minify-whitespace --log-level=error --allow-overwrite --target=es2020 "$js" --outfile="$js" >/dev/null 2>&1 || echo "esbuild failed $js"; done
python3 "$ROOT/scripts/strip-dead-code-after-return.py" "$D" >/dev/null 2>&1 || true
rm -rf "$OUT/dist"; mv "$D" "$OUT/dist"; du -sh "$OUT/dist"; ls "$OUT/dist" | head -30
