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

The output is a directory of small files (references/capabilities/, each under
MAX_FILE_BYTES so an agent that reads one instead of grepping does not flood its
context), COMMITTED inside the skill directory, because the skill ships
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
OUT_DIR = os.path.join(SKILL, "references", "capabilities")
MCP_JSON = os.path.join(ROOT, "scripts", "initializr", "common", "src", "main", "resources",
                        "agent-mcp-json.json")
CLOUD_DOC = os.path.join(SKILL, "references", "cloud-agent.md")
BACKEND_DOC = os.path.join(SKILL, "references", "backend.md")
SIM_MENU = os.path.join(ROOT, "Ports", "JavaSE", "src", "com", "codename1", "impl", "javase",
                        "MCPDesktopMenu.java")
# Each file stays small enough that an agent which Reads one instead of grepping
# does not flood its context; an over-limit package is split by subpackage.
MAX_FILE_BYTES = 40000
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


def _escape_angles(code):
    return code.replace("<", "&lt;").replace(">", "&gt;")


def clean_doc(lines):
    """Joins doc-comment lines into plain text and returns its first sentence."""
    text = " ".join(l.strip() for l in lines)
    # Code keeps its angle brackets (`/launch/<slug>`, `List<String>`): they are escaped before
    # HTML tags are stripped, and html.unescape below turns them back.
    text = re.sub(r"\{@(?:link|linkplain|code)\s+([^}]*)\}", lambda m: _escape_angles(m.group(1)), text)
    text = re.sub(r"`[^`]*`", lambda m: _escape_angles(m.group(0)), text)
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


def mcp_entries():
    """The MCP servers an agent meets, each checked against the file that defines it."""
    import json
    errors, entries = [], {}
    servers = json.loads(read(MCP_JSON)).get("mcpServers", {})
    if len(servers) != 1:
        errors.append("%s: expected exactly one server (BuildCloud)" % MCP_JSON)
    for name, spec in servers.items():
        entries["mcp:" + name] = {
            "name": name, "kind": "mcp server", "target": "mcp:" + name,
            "purpose": "BuildCloud (%s, %s transport, browser sign-in): native iOS/Android/"
                       "desktop/web cloud builds, signing, push credentials, store submission."
                       % (spec.get("url"), spec.get("type"))}
    if "cn1-backend" not in read(BACKEND_DOC) or "127.0.0.1:8080/mcp" not in read(BACKEND_DOC):
        errors.append("%s no longer names cn1-backend at 127.0.0.1:8080/mcp" % BACKEND_DOC)
    entries["mcp:cn1-backend"] = {
        "name": "cn1-backend", "kind": "mcp server", "target": "mcp:cn1-backend",
        "purpose": "The project's own backend while it runs locally (http://127.0.0.1:8080/mcp): "
                   "inspect and exercise endpoints. Cannot build or ship the app."}
    if '"cn1-" +' not in read(SIM_MENU):
        errors.append("%s no longer prefixes simulator servers with cn1-" % SIM_MENU)
    entries["mcp:cn1-<app>"] = {
        "name": "cn1-<app>", "kind": "mcp server", "target": "mcp:cn1-<app>",
        "purpose": "The running simulator (cn1:agent, or the simulator's MCP menu): read the "
                   "screen, tap, type. Cannot build or ship the app."}
    # BuildCloud's tools, from the bullet list under "## Tools" in cloud-agent.md.
    doc = read(CLOUD_DOC)
    sec = doc.split("\n## Tools", 1)[1].split("\n## ", 1)[0] if "\n## Tools" in doc else ""
    for bullet in re.split(r"\n- ", "\n" + sec)[1:]:
        text = " ".join(bullet.split())
        head = text.split(" -- ")[0]
        while re.search(r"\([^()]*\)", head):          # argument lists name args, not tools
            head = re.sub(r"\([^()]*\)", "", head)
        names = re.findall(r"`([a-z_]+)`", head)
        purpose = clean_doc([text.split(" -- ", 1)[1]]) if " -- " in text else clean_doc([text])
        for n in names:
            key = "mcp:codenameone-cloud/" + n
            entries[key] = {"name": n, "kind": "BuildCloud MCP tool", "target": key,
                            "purpose": purpose}
    if not any(k.endswith("/get_build_log") for k in entries):
        errors.append("%s: could not read the BuildCloud tool list" % CLOUD_DOC)
    return entries, errors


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
                          "package, cn1: goal, skill tool or mcp: server/tool" % (ALIASES, n, target))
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
            if known[target]["purpose"] and "mcp" not in known[target]["kind"].lower():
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


COLUMNS = "`name | also known as | where (import / goal / tool / MCP server) | what it does | see`"

README = """# Codename One capabilities

**Before concluding Codename One lacks something, grep this directory** for the
word you would use AND its synonyms from other stacks:

    grep -ri -E 'toast|snackbar' references/capabilities/

Do not read these files whole -- grep them, then open the reference a hit names.
Every public API type, package, notable one-call method, `cn1:` goal, skill tool
and MCP server is one line:

""" + COLUMNS + """

The "also known as" column holds the names other stacks use (Android, iOS,
React/web, Flutter, Swing, Spring). Generated by `scripts/gen-capability-index.py`
from the sources plus `scripts/capability-index/aliases.txt`; never edit by hand.
Also see `references/component-catalog.md` (pub.dev / npm package names). Not
here: build hints (`references/build-hints.md`), CSS (`references/css.md`), the
JDK subset (`references/java-api-subset.md`).

## Files
"""


def row(e, a):
    return "%s | %s | %s | %s | %s" % (
        e["name"], ", ".join(a["aliases"]), e["target"],
        (a["purpose"] if "mcp" in e["kind"].lower() else "") or e["purpose"] or a["purpose"]
        or "(" + e["kind"] + ")", a["ref"])


def render_rows(entries, aliases):
    empty = {"aliases": [], "ref": "", "purpose": ""}
    return [row(entries[k], aliases.get(k, empty))
            for k in sorted(entries, key=lambda k: (entries[k]["name"].lower(), k))]


def page(title, blurb, rows):
    return "# %s\n\n%s\n\n%s\n\n%s\n" % (title, blurb, COLUMNS, "\n".join(rows))


def bucket_files(entries, aliases, prefix):
    """Groups core entries by package under `prefix`, splitting any file over the limit."""
    groups = {}
    for k, e in entries.items():
        pkg = e["target"] if e["kind"] == "package" else e["target"].rsplit(".", 1)[0]
        if pkg != prefix and not pkg.startswith(prefix + "."):
            continue
        rest = pkg[len(prefix):].lstrip(".")
        head = rest.split(".", 1)[0] if rest else ""
        groups.setdefault(head, {})[k] = e
    files = {}
    for head in sorted(groups):
        sub = prefix + "." + head if head else prefix
        rows = render_rows(groups[head], aliases)
        text = page(sub, "Public API in `%s`%s." % (sub, " and its subpackages" if head else ""), rows)
        nested = any(e["target"].count(".") > sub.count(".") + 1 for e in groups[head].values())
        if len(text.encode("utf-8")) > MAX_FILE_BYTES and head and nested:
            files.update(bucket_files(groups[head], aliases, sub))
        else:
            files[sub.replace("com.codename1.", "").replace("com.codename1", "core") + ".md"] = text
    return files


def render(goals_tools, mcp, members, core, aliases, descriptions):
    files = {
        "mcp-servers.md": page(
            "MCP servers",
            "Which MCP server does what. Native builds, signing, push setup and App Store / "
            "Google Play submission go through `codenameone-cloud` (BuildCloud) and nothing "
            "else; see `references/cloud-agent.md` for connecting it.",
            render_rows(mcp, aliases)),
        "tools-and-goals.md": page("Build goals and skill tools",
                                   "Every `cn1:` Maven goal and every `tools/` utility.",
                                   render_rows(goals_tools, aliases)),
        "methods.md": page("Methods that are a capability of their own",
                           "One-call features that live on a class, not in one of their own.",
                           render_rows(members, aliases)),
    }
    files.update(bucket_files(core, aliases, "com.codename1"))
    lines = [README]
    for fn in sorted(files):
        title = files[fn].split("\n", 1)[0][2:]
        desc = descriptions.get(title, "")
        lines.append("- `%s` -- %s%s" % (fn, title, (": " + desc) if desc else ""))
    files["README.md"] = "\n".join(lines) + "\n"
    return files


def self_test(files):
    """queries.txt: `search words -> expected target`. Each must hit a line naming it."""
    errors = []
    rows = [l.lower().split(" | ") for t in files.values()
            for l in t.splitlines() if l.count(" | ") >= 4]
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
    mcp, errors = mcp_entries()
    known = {}
    for d in (types, packages, goals, tools, mcp):
        known.update(d)
    members = {}
    aliases, alias_errors = load_aliases(known, members)
    errors += alias_errors
    core = dict(types, **packages)
    descriptions = {p: e["purpose"] for p, e in packages.items()}
    files = render(dict(goals, **tools), mcp, members, core, aliases, descriptions)
    errors += self_test(files)
    for fn, text in sorted(files.items()):
        if len(text.encode("utf-8")) > MAX_FILE_BYTES:
            errors.append("capabilities/%s is %d bytes, over the %d limit" % (
                fn, len(text.encode("utf-8")), MAX_FILE_BYTES))
    existing = set(os.listdir(OUT_DIR)) if os.path.isdir(OUT_DIR) else set()
    rel = os.path.relpath(OUT_DIR, ROOT)
    if check:
        stale = [fn for fn in sorted(set(files) | existing)
                 if fn not in files or fn not in existing
                 or read(os.path.join(OUT_DIR, fn)) != files[fn]]
        if stale:
            errors.append("%s is stale (%s): run scripts/gen-capability-index.py and commit it"
                          % (rel, ", ".join(stale[:5])))
    else:
        os.makedirs(OUT_DIR, exist_ok=True)
        for fn in existing - set(files):
            os.remove(os.path.join(OUT_DIR, fn))
        for fn, text in files.items():
            with open(os.path.join(OUT_DIR, fn), "w", encoding="utf-8", newline="\n") as f:
                f.write(text)
        print("wrote %s: %d files, largest %d bytes; %d types, %d goals, %d tools, %d MCP, "
              "%d with synonyms" % (rel, len(files), max(len(t) for t in files.values()),
                                   len(types), len(goals), len(tools), len(mcp), len(aliases)))
    for e in errors:
        print("ERROR: " + e, file=sys.stderr)
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
