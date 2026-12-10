#!/usr/bin/env python3
#
# Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
# DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
#
# This code is free software; you can redistribute it and/or modify it
# under the terms of the GNU General Public License version 2 only, as
# published by the Free Software Foundation.  Codename One designates this
# particular file as subject to the "Classpath" exception as provided
# by Oracle in the LICENSE file that accompanied this code.
#
# This code is distributed in the hope that it will be useful, but WITHOUT
# ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
# FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
# version 2 for more details (a copy is included in the LICENSE file that
# accompanied this code).
#
# Please contact Codename One through http://www.codenameone.com/ if you
# need additional information or have any questions.
"""Render the Codename One capability index for agents.

Agents miss existing Codename One functionality because they search for the
words THEY know ("toast", "SharedPreferences", "axios", "RecyclerView") and the
framework uses others (ToastBar, Preferences, Rest, InfiniteContainer). The
index is one grep-able line per capability: every public core type, every
`cn1:` Maven goal and every skill tool, each with its purpose and the synonyms
developers from other stacks would type.

Two halves:
  * generated -- read from the sources (type docs, package-info, @Mojo names,
    tool headers), so it never goes stale silently;
  * curated   -- scripts/capability-index/aliases.txt, the synonyms. Every
    target named there must resolve to a generated entry, or the run fails.

The output is COMMITTED inside the skill directory, because the skill ships
raw (archetype resource copy, Initializr zip, tools/UpdateSkills.java pulls it
from GitHub). `--check` fails when the committed file differs from a fresh
render, or when the behavioural self-test (scripts/capability-index/queries.txt)
does not find what an agent would search for.

Usage:
    scripts/gen-capability-index.py           # rewrite the index
    scripts/gen-capability-index.py --check   # CI: stale / broken alias / query miss
"""
import html
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CORE = os.path.join(ROOT, "CodenameOne", "src")
PLUGIN = os.path.join(ROOT, "maven", "codenameone-maven-plugin", "src", "main", "java")
SKILL = os.path.join(ROOT, "scripts", "initializr", "common", "src", "main", "resources", "skill")
TOOLS = os.path.join(SKILL, "tools")
OUT = os.path.join(SKILL, "references", "capability-index.md")
ALIASES = os.path.join(ROOT, "scripts", "capability-index", "aliases.txt")
QUERIES = os.path.join(ROOT, "scripts", "capability-index", "queries.txt")

# Internal packages: implementation detail, never something an app should use.
EXCLUDED_PREFIXES = ("com.codename1.impl", "com.codename1.testing.junit.internal")

# Modifiers in any order (`final public class Deflater` exists), `public` required.
TYPE_RE = re.compile(
    r"^(?=(?:\w+\s+)*?public\s)(?:(?:public|abstract|final|static|sealed|non-sealed|strictfp)\s+)+"
    r"(class|interface|enum|@interface|record)\s+([A-Za-z_][A-Za-z0-9_]*)")
MOJO_RE = re.compile(r'@Mojo\s*\(\s*name\s*=\s*"([^"]+)"')
MAX_PURPOSE = 220


def read(path):
    with open(path, encoding="utf-8", errors="replace") as f:
        return f.read()


def clean_doc(lines):
    """Joins doc-comment lines into plain text and returns its first sentence."""
    text = " ".join(l.strip() for l in lines)
    text = re.sub(r"\{@(?:link|linkplain|code)\s+([^}]*)\}", r"\1", text)
    text = re.sub(r"<[^>]+>", "", text)
    text = re.sub(r"\[([^\]]+)\]\[[^\]]*\]", r"\1", text)   # [label][ref]
    text = re.sub(r"\[([^\]]+)\]\([^)]*\)", r"\1", text)     # [label](url)
    text = re.sub(r"\[([^\]]+)\]", r"\1", text)              # [Ref]
    text = re.sub(r"\*\*|__", "", text)
    text = html.unescape(text).replace("`", "").replace("|", "/")
    text = re.sub(r"\s+", " ", text).strip()
    m = re.match(r"(.+?[.!?])(\s|$)", text)
    if m:
        text = m.group(1)
    if len(text) > MAX_PURPOSE:
        text = text[:MAX_PURPOSE - 3].rstrip() + "..."
    return text


def doc_before(lines, idx):
    """First sentence of the /// or /** */ comment above line idx (annotations skipped)."""
    i = idx - 1
    while i >= 0 and (lines[i].strip().startswith("@") or lines[i].strip() == ""):
        if lines[i].strip() == "" and i < idx - 1 and not lines[i + 1].strip().startswith("@"):
            break
        i -= 1
    if i < 0:
        return ""
    s = lines[i].strip()
    collected = []
    if s.startswith("///"):
        while i >= 0 and lines[i].strip().startswith("///"):
            collected.insert(0, lines[i].strip()[3:])
            i -= 1
    elif s.endswith("*/"):
        while i >= 0:
            t = lines[i].strip()
            collected.insert(0, t.lstrip("/*").rstrip("*/").lstrip("*").strip())
            if t.startswith("/**") or t.startswith("/*"):
                break
            i -= 1
    else:
        return ""
    body = []
    for c in collected:
        if c.strip().startswith("@") or c.strip().startswith("```") or c.strip().startswith("#"):
            if body:
                break
            continue
        body.append(c)
        if c.strip() == "" and any(b.strip() for b in body):
            break
    return clean_doc(body)


def is_deprecated(lines, idx):
    """@Deprecated or an @deprecated tag in the annotations/comment above line idx."""
    i = idx - 1
    while i >= 0:
        t = lines[i].strip()
        if t.startswith("@Deprecated") or "@deprecated" in t:
            return True
        if not (t.startswith("@") or t.startswith("///") or t.startswith("*")
                or t.startswith("/*") or t == ""):
            return False
        if t == "" and i < idx - 1:
            return False
        i -= 1
    return False


def package_doc(pkg_dir):
    p = os.path.join(pkg_dir, "package-info.java")
    if not os.path.exists(p):
        return ""
    lines = read(p).splitlines()
    for i, l in enumerate(lines):
        if l.startswith("package "):
            return doc_before(lines, i)
    return ""


def core_entries():
    entries = {}
    packages = {}
    for dirpath, _, files in os.walk(CORE):
        rel = os.path.relpath(dirpath, CORE)
        if rel == ".":
            continue
        pkg = rel.replace(os.sep, ".")
        if not pkg.startswith("com.codename1") or pkg.startswith(EXCLUDED_PREFIXES):
            continue
        has_public = False
        for fn in sorted(files):
            if not fn.endswith(".java") or fn == "package-info.java":
                continue
            lines = read(os.path.join(dirpath, fn)).splitlines()
            for i, line in enumerate(lines):
                m = TYPE_RE.match(line)
                if m and m.group(2) == fn[:-5]:
                    fq = pkg + "." + m.group(2)
                    kind = m.group(1).replace("@interface", "annotation")
                    purpose = doc_before(lines, i)
                    if is_deprecated(lines, i):
                        purpose = "(deprecated) " + purpose
                    entries[fq] = {"name": m.group(2), "kind": kind,
                                   "target": fq, "purpose": purpose, "deprecated": is_deprecated(lines, i),
                                   "lines": lines}
                    has_public = True
                    break
        if has_public:
            packages[pkg] = {"name": pkg, "kind": "package", "target": pkg,
                             "purpose": package_doc(dirpath)}
    return entries, packages


def goal_entries():
    entries = {}
    for dirpath, _, files in os.walk(PLUGIN):
        for fn in files:
            if not fn.endswith(".java"):
                continue
            lines = read(os.path.join(dirpath, fn)).splitlines()
            for i, line in enumerate(lines):
                m = MOJO_RE.search(line)
                if m:
                    goal = "cn1:" + m.group(1)
                    # The doc sits above the @Mojo annotation (or the class line).
                    j = i
                    while j > 0 and lines[j - 1].strip().startswith("@"):
                        j -= 1
                    purpose = doc_before(lines, j)
                    if not purpose:
                        for k in range(i, min(i + 6, len(lines))):
                            if TYPE_RE.match(lines[k]) or " class " in lines[k]:
                                purpose = doc_before(lines, k)
                                break
                    entries[goal] = {"name": goal, "kind": "maven goal", "target": goal,
                                     "purpose": purpose}
                    break
    return entries


def tool_entries():
    entries = {}
    if not os.path.isdir(TOOLS):
        return entries
    for fn in sorted(os.listdir(TOOLS)):
        if not fn.endswith(".java"):
            continue
        lines = read(os.path.join(TOOLS, fn)).splitlines()
        purpose = ""
        for i, line in enumerate(lines):
            if re.match(r"^(public\s+)?(final\s+)?class\s+" + re.escape(fn[:-5]) + r"\b", line):
                purpose = doc_before(lines, i)
                break
        if not purpose:
            # Tools often document themselves in a header block above the imports.
            for i, line in enumerate(lines):
                if line.strip().startswith("///") and (i == 0 or not lines[i - 1].strip().startswith("///")):
                    j = i
                    while j < len(lines) and lines[j].strip().startswith("///"):
                        j += 1
                    purpose = doc_before(lines, j)
                    break
        key = "tools/" + fn
        entries[key] = {"name": fn[:-5], "kind": "skill tool", "target": key,
                        "purpose": purpose}
    return entries


def resolve_member(target, known):
    """`com.x.Type#method`: an entry for a public method, documented from its source."""
    owner, _, member = target.partition("#")
    e = known.get(owner)
    if not e or "lines" not in e:
        return None
    pat = re.compile(r"^\s*public\s+[^=;(]*\b" + re.escape(member) + r"\s*\(")
    for i, line in enumerate(e["lines"]):
        if pat.match(line):
            return {"name": e["name"] + "." + member, "kind": "method",
                    "target": target, "purpose": doc_before(e["lines"], i)}
    return None


def load_aliases(known, members):
    """aliases.txt: `target | alias, alias, ... | optional reference doc | optional purpose`.

    The purpose column is only for entries whose source carries no doc comment
    (several goals); it is an error when the source already documents one."""
    aliases, errors = {}, []
    for n, raw in enumerate(read(ALIASES).splitlines(), 1):
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        parts = [p.strip() for p in line.split("|")]
        if len(parts) < 2:
            errors.append("%s:%d: expected `target | aliases [| reference]`" % (ALIASES, n))
            continue
        target = parts[0]
        if "#" in target and target not in known:
            m = resolve_member(target, known)
            if m:
                known[target] = members[target] = m
        if target not in known:
            errors.append("%s:%d: target `%s` is not a public core type, Type#publicMethod, "
                          "package, cn1: goal or skill tool" % (ALIASES, n, target))
            continue
        ref = parts[2] if len(parts) > 2 else ""
        if ref and not os.path.exists(os.path.join(SKILL, ref)):
            errors.append("%s:%d: reference `%s` does not exist in the skill" % (ALIASES, n, ref))
        # A deprecated type may carry only `legacy ... (use X)` aliases: a plain
        # synonym there makes a search return the deprecated class beside its
        # replacement, which is the confusion this index exists to remove.
        if known[target].get("deprecated") and any(
                al.strip() and not al.strip().lower().startswith("legacy")
                for al in parts[1].split(",")):
            errors.append("%s:%d: `%s` is deprecated; move the synonyms to its replacement "
                          "and leave one `legacy ... (use X)` alias" % (ALIASES, n, target))
        a = aliases.setdefault(target, {"aliases": [], "ref": "", "purpose": ""})
        if len(parts) > 3 and parts[3]:
            if known[target]["purpose"]:
                errors.append("%s:%d: `%s` is documented in its source; drop the purpose column"
                              % (ALIASES, n, target))
            a["purpose"] = parts[3]
        for al in parts[1].split(","):
            al = al.strip()
            if al and al not in a["aliases"]:
                a["aliases"].append(al)
        if ref:
            a["ref"] = ref
    return aliases, errors


HEADER = """# Codename One capability index

**Before concluding Codename One lacks something, grep this file** -- for the
word you would use AND its synonyms (`grep -i -E 'toast|snackbar' capability-index.md`).
Every public API type, package, `cn1:` Maven goal and skill tool is one line:

`name | also known as | where (import / goal / tool) | what it does | see`

The "also known as" column holds the names other stacks use (Android, iOS,
React/web, Flutter, Swing, Spring). Lines are generated from the sources by
`scripts/gen-capability-index.py`; synonyms live in
`scripts/capability-index/aliases.txt`. Do not edit this file by hand.

Also read `references/component-catalog.md` for pub.dev / npm package names.
Not here: build hints (`references/build-hints.md`), CSS properties
(`references/css.md`), the supported JDK subset (`references/java-api-subset.md`).
"""


def render(sections, aliases):
    out = [HEADER]
    for title, entries in sections:
        out.append("\n## %s\n" % title)
        for key in sorted(entries, key=lambda k: (entries[k]["name"].lower(), k)):
            e = entries[key]
            a = aliases.get(key, {"aliases": [], "ref": "", "purpose": ""})
            out.append("%s | %s | %s | %s | %s" % (
                e["name"], ", ".join(a["aliases"]), e["target"],
                e["purpose"] or a["purpose"] or "(" + e["kind"] + ")", a["ref"]))
    return "\n".join(out) + "\n"


def self_test(text):
    """queries.txt: `search words -> expected target`. Each must hit a line naming it."""
    errors = []
    rows = [l.lower().split(" | ") for l in text.splitlines() if l.count(" | ") >= 4]
    for n, raw in enumerate(read(QUERIES).splitlines(), 1):
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        query, _, expected = line.partition("->")
        query, expected = query.strip().lower(), expected.strip().lower()
        # The query must hit the name or synonym column of the row whose
        # target column IS the expected target -- not a mention elsewhere.
        if not any(r[2] == expected and (query in r[0] or query in r[1]) for r in rows):
            errors.append("%s:%d: grep -i '%s' finds no line naming %s"
                          % (QUERIES, n, query, expected))
    return errors


def main():
    check = "--check" in sys.argv[1:]
    types, packages = core_entries()
    goals, tools = goal_entries(), tool_entries()
    known = {}
    for d in (types, packages, goals, tools):
        known.update(d)
    members = {}
    aliases, errors = load_aliases(known, members)
    text = render([("Tools and Maven goals", dict(goals, **tools)),
                   ("Methods that are a capability of their own", members),
                   ("API types", types),
                   ("Packages", packages)], aliases)
    errors += self_test(text)
    if check:
        current = read(OUT) if os.path.exists(OUT) else ""
        if current != text:
            errors.append("%s is stale: run scripts/gen-capability-index.py and commit it"
                          % os.path.relpath(OUT, ROOT))
    else:
        with open(OUT, "w", encoding="utf-8", newline="\n") as f:
            f.write(text)
        print("wrote %s: %d types, %d packages, %d goals, %d tools, %d with synonyms"
              % (os.path.relpath(OUT, ROOT), len(types), len(packages), len(goals),
                 len(tools), len(aliases)))
    for e in errors:
        print("ERROR: " + e, file=sys.stderr)
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
