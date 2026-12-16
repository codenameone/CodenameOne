#!/usr/bin/env bash
# Web benchmark: Codename One JavaScript target vs React (Vite), Angular, Blazor WebAssembly.
#   scripts/compare/web-bench/run.sh [rounds]     (default 5; headless Chrome, no GUI)
# Needs: node/npm, Google Chrome (CHROME=... to override), JDK, built maven/core,
# maven/java-runtime, maven/parparvm (mvn -Dmaven.repo.local=$PWD/maven/.m2-repo), curl.
# .NET 9 SDK is downloaded into ./.dotnet on first use. Kotlin/Wasm Compose is not built (see RESULTS.md).
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd); cd "$HERE"; ROUNDS=${1:-5}
export DOTNET_CLI_HOME=$HERE/build/dotnethome DOTNET_NOLOGO=1 DOTNET_CLI_TELEMETRY_OPTOUT=1
mkdir -p build; npm install --silent
[ -d build/cn1/dist ] || ./build-cn1.sh
[ -d react/dist ] || (cd react && npm install --silent && npx vite build)
[ -d angular/dist/bench/browser ] || (cd angular && npm install --silent && npx ng build)
if [ ! -x .dotnet/dotnet ]; then curl -sSL https://dot.net/v1/dotnet-install.sh -o build/dotnet-install.sh; bash build/dotnet-install.sh --channel 9.0 --install-dir "$HERE/.dotnet" --no-path; fi
[ -d build/blazor-pub/wwwroot ] || (cd blazor && ../.dotnet/dotnet publish -c Release -o ../build/blazor-pub)
: > runs.jsonl
node bench.mjs "$ROUNDS" runs.jsonl cn1=build/cn1/dist react=react/dist angular=angular/dist/bench/browser blazor=build/blazor-pub/wwwroot
python3 aggregate.py runs.jsonl results.json RESULTS.md
