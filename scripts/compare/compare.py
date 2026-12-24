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
"""Competitor grid: generate the feature inventory and validate the data.

See scripts/compare/README.md for the data model. Subcommands:
    features   rewrite docs/website/data/compare/features.json
    validate   fail on any unsourced or malformed claim (source-gates.yml)
    autojudge  set the verdicts that follow from the value alone
    report     print coverage per category and per row
"""
import datetime
import json
import os
import re
import subprocess
import sys

import yaml

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
DATA = os.path.join(ROOT, "docs", "website", "data", "compare")
CAPS = os.path.join(ROOT, "scripts", "initializr", "common", "src", "main",
                    "resources", "skill", "references", "capabilities")
CATEGORIES = None  # read from categories.yaml in main()
VERDICTS = {"win", "par", "loss", "na"}
SLUG = re.compile(r"^[a-z0-9]+(-[a-z0-9]+)*$")
# Codename One renders its own UI; a page must never say otherwise.
FORBIDDEN = [
    (re.compile(r"\b(?!11 )\d+ client targets", re.I),
     "target count differs from dimensions reach.count (11)"),
    (re.compile(r"\bthe (files|grid|dimensions) (hold|list|do not|does not|describe)", re.I),
     "authoring voice: a reader sees a web page, not our data files"),
    (re.compile(r"codename one[^.]{0,80}native widgets", re.I),
     "claims Codename One uses native widgets"),
    (re.compile(r"\b(blazing|seamless(ly)?|best-in-class|revolutionary|"
                r"game-?changing|cutting-edge|world-class)\b", re.I),
     "marketing filler"),
    (re.compile(r"codename one v?(8|9|10)\.\d+(?!\s*(MB|KB|GB|ms|s\b|x|%))", re.I), "Codename One version marker"),
]


# A strength is a reason a buyer picks the competitor over Codename One. Its own
# license, the libraries it is built on, the compiler version it needs, or a
# restatement of what it is are facts about it, not advantages.
NOT_A_STRENGTH = [
    (re.compile(r"\b(licen[sc]ed?|Apache-2\.0|MIT\b|BSD|dual-licensed|open source)", re.I),
     "a license is not a strength (the GPL sheet argues ours)"),
    (re.compile(r"\b(requires|runs on|needs) (stable )?\w+ \d+(\.\d+)* or (later|newer)", re.I),
     "a version requirement is not a strength"),
    (re.compile(r"\b(compatib(le|ility) with|built on|based on) (the )?Tokio\b", re.I),
     "the library it is built on is not a strength"),
]


def load(path):
    with open(path, encoding="utf-8") as f:
        return yaml.safe_load(f)


def competitors():
    d = os.path.join(DATA, "competitors")
    out = []
    for name in sorted(os.listdir(d)):
        if name.endswith(".yaml"):
            out.append((name[:-5], load(os.path.join(d, name))))
    return out


def tracked_files():
    res = subprocess.run(["git", "ls-files"], cwd=ROOT, capture_output=True,
                         text=True, check=True)
    return set(res.stdout.splitlines())


def features():
    """One record per capability file: the package, what it is, its types."""
    readme = open(os.path.join(CAPS, "README.md"), encoding="utf-8").read()
    blurbs = dict(re.findall(r"^- `([\w.-]+)\.md` -- [\w.]+: (.*)$", readme, re.M))
    out = []
    for name in sorted(os.listdir(CAPS)):
        if not name.endswith(".md") or name == "README.md":
            continue
        key = name[:-3]
        names = []
        for line in open(os.path.join(CAPS, name), encoding="utf-8"):
            parts = [p.strip() for p in line.split("|")]
            if len(parts) >= 4 and parts[0] and not parts[0].startswith(("#", "`")):
                names.append(parts[0])
        out.append({"area": key, "about": blurbs.get(key, ""),
                    "entries": len(names), "sample": names[:12]})
    path = os.path.join(DATA, "features.json")
    with open(path, "w", encoding="utf-8") as f:
        json.dump({"source": "scripts/compare/compare.py features",
                   "areas": out}, f, indent=1, sort_keys=True)
        f.write("\n")
    print("%d feature areas, %d entries" % (len(out), sum(a["entries"] for a in out)))


def is_date(v):
    if isinstance(v, datetime.date):
        return True
    return isinstance(v, str) and re.match(r"^\d{4}-\d{2}-\d{2}$", v) is not None


def text_of(obj):
    if isinstance(obj, dict):
        return " ".join(text_of(v) for v in obj.values())
    if isinstance(obj, list):
        return " ".join(text_of(v) for v in obj)
    return str(obj)


def approach_applies(rule, slug, c):
    """Does an architecture fact sheet (approaches.yaml) apply to competitor c?

    layouts/vs/single.html applies the same three rules when it links the sheets."""
    if slug in (rule.get("slugs") or []):
        return True
    cell = rule.get("cell")
    if cell:
        v = str(((c.get("cells") or {}).get(cell["dim"]) or {}).get("v", ""))
        if any(v.startswith(w) for w in cell["starts"]):
            return True
    lic = rule.get("license")
    return bool(lic and re.search(lic, str(c.get("license", ""))))


def check_capabilities(errors):
    """data/compare/capabilities.yaml: every cell has a known level and a
    source; every Codename One cell names a path in the tree; the widget
    list matches its count."""
    path = os.path.join(DATA, "capabilities.yaml")
    if not os.path.exists(path):
        return
    cap = load(path)
    levels = set(cap["levels"])
    cols = cap["columns"]
    roster = {slug for slug, _ in competitors()}
    for col in cols:
        if col not in roster:
            errors.append("capabilities.yaml: column %s is not in the roster" % col)
    for g in cap["groups"]:
        for row in g["rows"]:
            where = "capabilities.yaml: %s" % row["id"]
            if row["cn1"]["v"] not in levels:
                errors.append(where + ": unknown Codename One level")
            if not os.path.exists(os.path.join(ROOT, row["cn1"]["path"])):
                errors.append(where + ": %s does not exist" % row["cn1"]["path"])
            for col in cols:
                cell = row["cells"].get(col)
                if not cell or len(cell) != 2:
                    errors.append("%s: %s needs [level, source]" % (where, col))
                elif cell[0] not in levels:
                    errors.append("%s: %s has unknown level %s" % (where, col, cell[0]))
                elif not str(cell[1]).startswith("https://"):
                    errors.append("%s: %s source is not an https URL" % (where, col))
    w = cap["widgets"]
    if len(w["cn1"]["list"]) != w["cn1"]["count"] or len(set(w["cn1"]["list"])) != w["cn1"]["count"]:
        errors.append("capabilities.yaml: widget list has %d names, count says %d"
                      % (len(w["cn1"]["list"]), w["cn1"]["count"]))
    for col in cols:
        o = w["others"].get(col) or {}
        if not str(o.get("src", "")).startswith("https://"):
            errors.append("capabilities.yaml: widgets.%s needs a source" % col)


def validate():
    errors = []
    dims = load(os.path.join(DATA, "dimensions.yaml"))
    groups = {g["id"] for g in dims["groups"]}
    dim_ids = set()
    for d in dims["dimensions"]:
        if d["group"] not in groups:
            errors.append("dimensions.yaml: %s has unknown group" % d["id"])
        dim_ids.add(d["id"])
    check_counts(dims["dimensions"], errors)
    check_capabilities(errors)
    files = tracked_files()
    ev_path = os.path.join(DATA, "evidence.yaml")
    evidence = {}
    if os.path.exists(ev_path):
        for e in load(ev_path).get("evidence", []):
            if e["id"] in evidence:
                errors.append("evidence.yaml: duplicate id " + e["id"])
            evidence[e["id"]] = e
            for key in ("path", "harness"):
                p = e.get(key)
                if p and p not in files and not any(f.startswith(p.rstrip("/") + "/") for f in files):
                    errors.append("evidence %s: %s %s is not tracked in git" % (e["id"], key, p))

    roster = load(os.path.join(ROOT, "scripts", "compare", "roster.yaml"))
    roster_slugs = {e["slug"] for cat in roster.values() for e in cat}
    for e in evidence.values():
        for slug in e.get("competitors") or []:
            if slug not in roster_slugs:
                errors.append("evidence %s: %s is not a roster slug" % (e["id"], slug))

    def check_src(where, item, need_date=True):
        src = item.get("src")
        if not src:
            errors.append(where + ": no src")
        elif src.startswith("ev:"):
            if src[3:] not in evidence:
                errors.append(where + ": unknown evidence " + src)
        elif not src.startswith("https://"):
            errors.append(where + ": src must be https:// or ev:<id>")
        elif need_date and not is_date(item.get("at")):
            errors.append(where + ": web source needs at: YYYY-MM-DD")

    for d in dims["dimensions"]:
        if "cn1" in d:
            check_src("dimensions.yaml %s cn1" % d["id"], d["cn1"])
    comp_dir = os.path.join(DATA, "competitors")
    for name in sorted(os.listdir(comp_dir)):
        if not name.endswith(".yaml"):
            # A stray backup (sed -i -E on macOS writes <file>-E) breaks the Hugo build.
            errors.append("competitors/%s: only <slug>.yaml files belong here" % name)
    seen = set()
    for slug, c in competitors():
        w = "competitors/%s.yaml" % slug
        if not SLUG.match(slug) or c.get("slug") != slug:
            errors.append(w + ": slug must match the file name and be kebab-case")
        if slug in seen:
            errors.append(w + ": duplicate")
        seen.add(slug)
        for key in ("name", "category", "license", "summary", "website"):
            if not c.get(key):
                errors.append("%s: missing %s" % (w, key))
        if c.get("category") not in CATEGORIES:
            errors.append("%s: unknown category %r" % (w, c.get("category")))
        if c.get("traction"):
            check_src(w + " traction", c["traction"])
        view = (dims.get("views") or {}).get(c.get("category"))
        for dim, cell in (c.get("cells") or {}).items():
            if dim not in dim_ids:
                errors.append("%s: unknown dimension %s" % (w, dim))
                continue
            if view and dim not in view:
                # A server framework is compared with the backend only; a row about
                # iOS or watches on its page is the wrong comparison, not a win.
                errors.append("%s %s: not a row for category %s (dimensions.yaml views)" % (w, dim, c.get("category")))
                continue
            if cell.get("r") not in VERDICTS:
                errors.append("%s %s: verdict must be one of %s" % (w, dim, sorted(VERDICTS)))
            if dim == "ui.model" and cell.get("r") == "loss":
                # Drawing our own UI is the design, and native views embed in it.
                errors.append("%s ui.model: a design decision, never a loss" % w)
            if cell.get("r") != "na":
                check_src("%s %s" % (w, dim), cell)
            want = rule_verdict(dim, cell.get("v", ""), c.get("category"))
            if want and cell.get("r") != want:
                errors.append("%s %s: rule says %s (run compare.py autojudge)" % (w, dim, want))
        # Strengths come from measurements or real capability gaps; an empty list
        # is better than filler, so none is required.
        for i, s in enumerate(c.get("strengths") or []):
            check_src("%s strength %d" % (w, i), s)
            for pattern, why in NOT_A_STRENGTH:
                if pattern.search(s.get("claim", "")):
                    errors.append("%s strength %d: %s" % (w, i, why))
        for i, s in enumerate(c.get("edge") or []):
            check_src("%s edge %d" % (w, i), s, need_date=False)
            if re.search(r"\b(GPL|licen[sc]e|GitHub stars)\b", s.get("claim", ""), re.I):
                errors.append("%s edge %d: license and adoption stay out of the comparison; the page footer links the GPL sheet" % (w, i))
        for i, t in enumerate(c.get("when_they_win") or []):
            if re.search(r"\b(written in|already (use|uses|has)|needs? (its|the) .{0,30}licens)", t, re.I):
                errors.append("%s when_they_win %d: a tautology, not a capability Codename One lacks" % (w, i))
        if c.get("features"):
            bf = load(os.path.join(DATA, "backend_features.yaml"))
            ids = {r["id"] for g in bf["groups"] for r in g["rows"]}
            for fid, a in c["features"].items():
                if fid not in ids:
                    errors.append("%s features: unknown row %s" % (w, fid))
                    continue
                if not re.match(r"(Built in|Official module|Third party|No)\b", a.get("v", "")):
                    errors.append("%s features %s: start with Built in, Official module, Third party or No" % (w, fid))
                check_src("%s features %s" % (w, fid), a)
            missing = ids - set(c["features"])
            if missing:
                errors.append("%s features: no answer for %s" % (w, ", ".join(sorted(missing))))
        body = text_of(c)
        for pattern, why in FORBIDDEN:
            if pattern.search(body):
                errors.append("%s: %s" % (w, why))
    ap_path = os.path.join(DATA, "approaches.yaml")
    ap_ids = set()
    comps = dict(competitors())
    for a in (load(ap_path).get("approaches", []) if os.path.exists(ap_path) else []):
        w = "approaches.yaml %s" % a.get("id")
        if not a.get("id") or not SLUG.match(a["id"]) or a["id"] in ap_ids:
            errors.append(w + ": id must be unique kebab-case")
        ap_ids.add(a.get("id"))
        for key in ("title", "question", "summary", "points", "concessions", "applies_to"):
            if not a.get(key):
                errors.append("%s: missing %s" % (w, key))
        for kind in ("points", "concessions"):
            for i, pt in enumerate(a.get(kind) or []):
                check_src("%s %s %d" % (w, kind, i), pt)
        rule = a.get("applies_to") or {}
        for slug in rule.get("slugs") or []:
            if slug not in roster_slugs:
                errors.append("%s: %s is not a roster slug" % (w, slug))
        if rule.get("cell") and rule["cell"].get("dim") not in dim_ids:
            errors.append("%s: unknown dimension %s" % (w, rule["cell"].get("dim")))
        if rule.get("license"):
            try:
                re.compile(rule["license"])
            except re.error as ex:
                errors.append("%s: bad license pattern: %s" % (w, ex))
        hits = [slug for slug, c in comps.items() if approach_applies(rule, slug, c)]
        if not hits:
            errors.append(w + ": applies to no competitor")
        body = text_of(a)
        for pattern, why in FORBIDDEN:
            if pattern.search(body):
                errors.append("%s: %s" % (w, why))
        print("%s: linked from %d pages" % (a.get("id"), len(hits)))
    # Charts: every value must be a number the evidence entry already states, so a
    # chart cannot show what was not measured. Stories may only place charts that
    # include their own competitor.
    charts = {}
    ch_path = os.path.join(DATA, "charts.yaml")
    if os.path.exists(ch_path):
        for ch in load(ch_path).get("charts", []):
            w = "charts.yaml %s" % ch.get("id")
            if ch.get("id") in charts:
                errors.append(w + ": duplicate id")
            charts[ch.get("id")] = ch
            ev = evidence.get(ch.get("ev"))
            if not ev:
                errors.append(w + ": unknown evidence %r" % ch.get("ev"))
                continue
            for key in ("title", "note", "groups", "series"):
                if not ch.get(key):
                    errors.append("%s: missing %s" % (w, key))
            stated = text_of(ev.get("numbers")).replace(",", "")
            stated_numbers = {float(n) for n in re.findall(r"(?<![\w.])\d+(?:\.\d+)?", stated)}
            if not any(sr.get("slug") == "cn1" for sr in ch.get("series") or []):
                errors.append(w + ": no cn1 series")
            for sr in ch.get("series") or []:
                slug = sr.get("slug")
                if slug != "cn1" and slug not in roster_slugs:
                    errors.append("%s: %s is not a roster slug" % (w, slug))
                values = sr.get("values") or []
                if len(values) != len(ch.get("groups") or []):
                    errors.append("%s: %s has %d values for %d groups" % (w, slug, len(values), len(ch.get("groups") or [])))
                for v in values:
                    if v is None:
                        continue
                    if isinstance(v, bool) or not isinstance(v, (int, float)):
                        errors.append("%s: %s value %r is not a number" % (w, slug, v))
                    elif float(v) not in stated_numbers:
                        errors.append("%s: %s value %s is not stated by evidence %s" % (w, slug, v, ev["id"]))
    for slug, c in competitors():
        w = "competitors/%s.yaml" % slug
        if "story" in c and not c.get("abstract"):
            errors.append(w + ": a story needs an abstract above it")
        for i, sec in enumerate(c.get("story") or []):
            if not sec.get("title") or not sec.get("body"):
                errors.append("%s: story %d needs a title and a body" % (w, i + 1))
            for cid in sec.get("charts") or []:
                ch = charts.get(cid)
                if not ch:
                    errors.append("%s: story %d names unknown chart %s" % (w, i + 1, cid))
                elif not any(sr.get("slug") == slug for sr in ch.get("series") or []):
                    errors.append("%s: chart %s has no %s series" % (w, cid, slug))
    for e in errors:
        print("ERROR " + e)
    print("%d competitors, %d errors" % (len(seen), len(errors)))
    return 1 if errors else 0


def report():
    dims = load(os.path.join(DATA, "dimensions.yaml"))["dimensions"]
    comps = competitors()
    per_cat = {}
    for slug, c in comps:
        per_cat.setdefault(c.get("category"), []).append(slug)
    for cat, slugs in sorted(per_cat.items(), key=lambda kv: str(kv[0])):
        print("%-11s %3d  %s" % (cat, len(slugs), " ".join(slugs)))
    roster = load(os.path.join(ROOT, "scripts", "compare", "roster.yaml"))
    have = {slug for slug, _ in comps}
    missing = [e["slug"] for cat in roster.values() for e in cat if e["slug"] not in have]
    print("\nroster: %d listed, %d missing: %s" % (
        sum(len(v) for v in roster.values()), len(missing), " ".join(missing)))
    print()
    for d in dims:
        n = sum(1 for _, c in comps if d["id"] in (c.get("cells") or {}))
        tally = {}
        for _, c in comps:
            r = (c.get("cells") or {}).get(d["id"], {}).get("r")
            if r:
                tally[r] = tally.get(r, 0) + 1
        print("%-24s %3d  %s" % (d["id"], n, tally))


CN1_STARS = 1961  # https://github.com/codenameone/CodenameOne, 2026-12-16
FIRST_PARTY = re.compile(r"^(yes|supported|stable)\b", re.I)
PARTIAL = re.compile(r"^(community|beta|alpha|preview|experimental|partial|third[- ]party|via|limited)", re.I)
ABSENT = re.compile(r"^(no|none|not supported|unsupported|not available)\b", re.I)
PERMISSIVE = re.compile(r"\b(MIT|BSD|Apache|MPL|LGPL|EPL|GPL|ISC|Zlib|Unlicense|public domain|open source)\b", re.I)


CAP_DIR = os.path.join(ROOT, "scripts/initializr/common/src/main/resources/skill/references/capabilities")


def capability_counts():
    """(entries, areas) of the generated capability index: the numbers ui.components cites."""
    entries = areas = 0
    for name in sorted(os.listdir(CAP_DIR)):
        if not name.endswith(".md") or name == "README.md":
            continue
        areas += 1
        with open(os.path.join(CAP_DIR, name), encoding="utf-8") as f:
            entries += sum(1 for l in f if l.count(" | ") >= 3 and not l.startswith("`name"))
    return entries, areas


def check_counts(dims, errors):
    """Counts on Codename One's own rows are floors the capability index must meet.

    A floor, not the exact count: the index is regenerated whenever a public API
    is added, and an exact figure here would fail every such pull request in a
    file its author never touched. The floor only has to be lowered when the API
    shrinks, which is the case worth stopping a build for."""
    by = {d["id"]: d for d in dims}
    v = by["ui.components"]["cn1"]["v"]
    entries, areas = capability_counts()
    m = re.match(r"Over ([\d,]+) public API entries in over (\d+) areas", v)
    if not m:
        errors.append("dimensions ui.components: must read 'Over <N> public API entries in over <M> areas'")
    elif int(m.group(1).replace(",", "")) > entries or int(m.group(2)) > areas:
        errors.append("dimensions ui.components: the capability index has only %d entries in %d areas" % (entries, areas))
    v = by["reach.count"]["cn1"]["v"]
    m = re.match(r"(\d+) client targets: ([^;]+);", v)
    if not m or int(m.group(1)) != len([t for t in m.group(2).split(",") if t.strip()]):
        errors.append("dimensions reach.count: must read '<N> client targets: <list of N>; ...' with N matching the list")


def rule_verdict(dim, value, category=None):
    """The verdict for rows where it follows from the value alone, else None.

    These rows are judged by rule so that a batch judged by a model cannot score
    the same fact two ways on two pages."""
    v = str(value).strip()
    if (category == "backend" and dim.startswith("reach.")
            and dim not in ("reach.server", "reach.count") and ABSENT.match(v)):
        # A server framework without an iOS target is not behind on iOS; scoring
        # that as a win would pad every server page's tally.
        return "na"
    if dim == "reach.console":
        # Codename One has no retail console target (Steam and Xbox Developer Mode are
        # not one), so here the rule runs the other way.
        if ABSENT.match(v):
            return "par"
        return "loss" if (FIRST_PARTY.match(v) or PARTIAL.match(v)) else None
    if dim.startswith("reach.") and dim != "reach.count":
        if ABSENT.match(v):
            return "win"
        if PARTIAL.match(v):
            return "win"
        if FIRST_PARTY.match(v):
            return "par"
        return None
    if dim == "build.ios_without_mac":
        return "win" if ABSENT.match(v) else ("par" if FIRST_PARTY.match(v) else None)
    if dim == "lang.python":
        return "win" if ABSENT.match(v) else ("par" if FIRST_PARTY.match(v) else None)
    if dim == "ui.stability":
        # The row asks whether an OS update can restyle the shipped UI.
        return "win" if FIRST_PARTY.match(v) else ("par" if ABSENT.match(v) else None)
    if dim == "biz.license":
        # GPL with the Classpath Exception keeps the framework from being taken
        # closed while leaving the app proprietary; a permissive license gives no
        # such guarantee. The case is argued on /vs/why/gpl-license/.
        return "win" if PERMISSIVE.search(v) and not re.search(r"proprietary|commercial", v, re.I) else None
    if dim == "biz.traction":
        m = re.search(r"([\d.,]+)\s*(k)?\s*(GitHub )?stars", v, re.I)
        if m:
            n = float(m.group(1).replace(",", "")) * (1000 if m.group(2) else 1)
            return "loss" if n > CN1_STARS * 1.5 else ("win" if n * 1.5 < CN1_STARS else "par")
    return None


def autojudge():
    """Apply rule_verdict to every competitor file, in place, preserving layout."""
    changed = 0
    d = os.path.join(DATA, "competitors")
    for name in sorted(os.listdir(d)):
        if not name.endswith(".yaml"):
            continue
        path = os.path.join(d, name)
        data = load(path)
        lines = open(path, encoding="utf-8").read().split("\n")
        for dim, cell in (data.get("cells") or {}).items():
            want = rule_verdict(dim, cell.get("v", ""), data.get("category"))
            if want is None or cell.get("r") == want:
                continue
            for i, line in enumerate(lines):
                if re.match(r"^\s+%s:\s*\{" % re.escape(dim), line):
                    lines[i] = re.sub(r"\br:\s*\w+", "r: " + want, line, count=1)
                    changed += 1
                    break
            else:
                print("cannot rewrite %s %s (not a one-line cell)" % (name, dim))
        open(path, "w", encoding="utf-8").write("\n".join(lines))
    print("%d verdicts set by rule" % changed)


def main(argv):
    global CATEGORIES
    CATEGORIES = load(os.path.join(DATA, "categories.yaml"))
    cmd = argv[1] if len(argv) > 1 else "validate"
    if cmd == "features":
        features()
        return 0
    if cmd == "validate":
        return validate()
    if cmd == "autojudge":
        autojudge()
        return 0
    if cmd == "report":
        report()
        return 0
    print(__doc__)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv))
