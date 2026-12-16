#!/usr/bin/env bash
# Counts the third-party packages a new "hello world" project pulls in when it
# depends on one framework, using the ecosystem's own resolver.
#   count-deps.sh cargo actix-web
#   count-deps.sh npm express
#   count-deps.sh pip fastapi
# Prints "<ecosystem> <package> <version> <count>", the count excluding the
# project itself and the framework package. Needs the network.
set -euo pipefail
eco=$1; pkg=$2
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
