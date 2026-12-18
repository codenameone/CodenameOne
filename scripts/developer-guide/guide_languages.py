#!/usr/bin/env python3
"""The developer guide's languages (docs/developer-guide/languages.json), for scripts.

Usage:
  guide_languages.py ids                 every language id, the source first
  guide_languages.py get <id> <key>...   one value (site base, pdf, ...), e.g. get python site base
  guide_languages.py attributes <id>     the edition's asciidoctor arguments, NUL separated
  guide_languages.py twins               ids of the languages with snippet twins

Python callers import it: guide_languages.registry(), .selected(only, id).
"""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
REGISTRY = ROOT / "docs/developer-guide/languages.json"


def registry():
    return json.loads(REGISTRY.read_text(encoding="utf-8"))


def ids():
    r = registry()
    return [r["source"]] + [i for i in r["languages"] if i != r["source"]]


def language(lang_id):
    langs = registry()["languages"]
    if lang_id not in langs:
        raise SystemExit("%s is not a language in %s" % (lang_id, REGISTRY))
    return langs[lang_id]


def known_terms():
    out = []
    for i, l in registry()["languages"].items():
        out += [i] + l.get("traits", [])
    return set(out)


def selected(only, lang_id):
    """Whether an only=<terms> chapter or block renders in this language."""
    terms = [t.strip() for t in only.split(",") if t.strip()]
    unknown = set(terms) - known_terms()
    if unknown:
        raise ValueError("only=%s names %s, which is no language or trait in %s"
                         % (only, ", ".join(sorted(unknown)), REGISTRY))
    lang = language(lang_id)
    return any(t == lang_id or t in lang.get("traits", []) for t in terms)


def only_attribute(attrs):
    """The only= value of an include's attribute list (only=jvm, or
    only="jvm,python" for several), or None."""
    m = re.search(r'(?:^|,)\s*only=(?:"([^"]*)"|([^,\]]*))', attrs)
    return (m.group(1) if m.group(1) is not None else m.group(2)) if m else None


def attributes(lang_id):
    args = ["-r", str(ROOT / "scripts/developer-guide/guide_languages.rb"), "-a", "cn1-language=" + lang_id]
    for k, v in language(lang_id).get("attributes", {}).items():
        args += ["-a", "%s=%s" % (k, v)]
    return args


def render_command(lang_id):
    """The asciidoctor command line that renders this language's edition."""
    return [str(ROOT / "scripts/developer-guide/render-guide.sh"), lang_id, "asciidoctor"]


def main(argv):
    if argv[:1] == ["ids"]:
        print("\n".join(ids()))
    elif argv[:1] == ["twins"]:
        print("\n".join(i for i in ids() if "snippets" in language(i)))
    elif argv[:1] == ["get"] and len(argv) >= 3:
        v = language(argv[1])
        for k in argv[2:]:
            v = v[k]
        print(v)
    elif argv[:1] == ["attributes"] and len(argv) == 2:
        sys.stdout.write("\0".join(attributes(argv[1])) + "\0")
    else:
        print(__doc__, file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
