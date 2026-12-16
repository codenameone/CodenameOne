#!/usr/bin/env bash
# Counts the third-party packages a new "hello world" project pulls in when it
# depends on one framework, using the ecosystem's own resolver.
#   count-deps.sh cargo actix-web
#   count-deps.sh npm express
#   count-deps.sh pip fastapi
#   count-deps.sh dir <maven|go|npm|pip|nuget> <project dir> [<label>]   (an existing project's own manifest; used by backend-bench/grid)
# Prints "<ecosystem> <package> <version> <count>", the count excluding the
# project itself and the framework package. Needs the network.
set -euo pipefail
eco=$1; pkg=$2
if [ "$eco" = dir ]; then
  # Counts the third-party packages a real project resolves at runtime, from its own manifest (not a hello project).
  # maven: runtime-scope artifacts (dependency:list, local repo via MAVEN_REPO_LOCAL); go: modules of `go list -deps` other than
  # the main module; npm: `npm ls --omit=dev --all` unique packages; pip: dist-info dirs under <dir>/site; nuget: PackageReference
  # entries (the shared framework is not counted); every count excludes the project itself.
  kind=$pkg; dir=$(cd "$3" && pwd); cd "$dir"
  case $kind in
    maven) n=$(mvn -B -q dependency:list -DincludeScope=runtime -DoutputFile=/dev/stdout ${MAVEN_REPO_LOCAL:+-Dmaven.repo.local=$MAVEN_REPO_LOCAL} 2>/dev/null | grep -cE '^ +[^ ]+:[^ ]+:(jar|pom):') ;;
    go) n=$(go list -deps -f '{{with .Module}}{{.Path}}{{end}}' ./... | sort -u | grep -v '^$' | grep -vx "$(go list -m)" | wc -l) ;;
    npm) n=$(npm ls --omit=dev --all --parseable 2>/dev/null | sort -u | grep -c node_modules) ;;
    pip) n=$(ls -d site/*.dist-info 2>/dev/null | wc -l); n=$((n - 1)) ;;
    nuget) n=$(grep -c 'PackageReference' *.csproj || true) ;;
    *) echo "unknown kind $kind" >&2; exit 2 ;;
  esac
  echo "dir ${4:-$kind} $n"; exit 0
fi
work=$(mktemp -d); trap 'rm -rf "$work"' EXIT
cd "$work"
case $eco in
  cargo)
    cargo new -q hello && cd hello && cargo add -q "$pkg"
    ver=$(awk -v p="$pkg" '$0=="name = \""p"\""{getline; gsub(/version = |"/,""); print; exit}' Cargo.lock)
    n=$(cargo tree --prefix none -e normal | sed 's/ (\*)//' | sort -u | wc -l)
    n=$((n - 2)) ;;
  npm)
    npm init -y >/dev/null && npm install --silent --omit=dev "$pkg" >/dev/null
    ver=$(node -p "require('$pkg/package.json').version")
    n=$(($(ls -d node_modules/*/ node_modules/@*/*/ 2>/dev/null | grep -v '/@[^/]*/$' | wc -l) - 1)) ;;
  pip)
    python3 -m venv v && v/bin/pip install -q "$pkg"
    ver=$(v/bin/pip show "$pkg" | awk '/^Version/{print $2}')
    n=$(($(v/bin/pip list --format=freeze | grep -viE '^(pip|setuptools)==' | wc -l) - 1)) ;;
  *) echo "unknown ecosystem $eco" >&2; exit 2 ;;
esac
echo "$eco $pkg $ver $n"
