#!/usr/bin/env bash
# Renders one language edition of the developer guide: the tool
# (asciidoctor or asciidoctor-pdf) with the language extension and the
# edition's attributes from docs/developer-guide/languages.json, then the
# caller's own arguments.
#
# Usage: render-guide.sh <language> <asciidoctor|asciidoctor-pdf> [args...] <guide>
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
lang="$1"; tool="$2"; shift 2
edition=()
while IFS= read -r -d '' a; do edition+=("$a"); done \
  < <(python3 "${ROOT}/scripts/developer-guide/guide_languages.py" attributes "$lang")
exec "$tool" "${edition[@]}" "$@"
