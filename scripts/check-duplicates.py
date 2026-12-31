#!/usr/bin/env python3
#
# Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
# DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
# This code is free software; you can redistribute it and/or modify it
# under the terms of the GNU General Public License version 2 only, as
# published by the Free Software Foundation.  Codename One designates this
# particular file as subject to the "Classpath" exception as provided
# in the LICENSE file that accompanied this code.
#
# This code is distributed in the hope that it will be useful, but WITHOUT
# ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
# FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
# version 2 for more details (a copy is included in the LICENSE file that
# accompanied this code).
#
# You should have received a copy of the GNU General Public License version
# 2 along with this work; if not, write to the Free Software Foundation,
# Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
#
# Please contact Codename One through http://www.codenameone.com/ if you
# need additional information or have any questions.
"""Copies of a function stay alike, and a new copy is not made without anybody noticing.

    scripts/check-duplicates.py                      the whole tree against scripts/code-rules/duplicates.tsv
    scripts/check-duplicates.py --update             records new copies, and drops those that are gone
    scripts/check-duplicates.py --update --reason R  lets copies go apart for the reason R, which is kept
    scripts/check-duplicates.py --self-test
    scripts/check-duplicates.py --mutate             changes one copy of real groups in memory; each must be found

Reads Java, C, C++ and Objective-C, and always the whole tree. Two functions are copies when their
bodies are the same but for names and literals, and at least MIN_TOKENS long.

A row of duplicates.tsv is one copy: "kind, group, file::function/parameters, fingerprint, reason". The kinds:

  exact, literals, shape   Found by this script. The copies are alike in every token, in all but the
                           names, or in all but names and literals, and have to stay so. When you
                           change one, change the others the same way; nothing has to be updated then.
  sync                     Marked "// cn1-sync: <group>" above the function: they do the same thing in
                           different words, so all that can be seen is that one changed and another
                           did not. This kind alone has a fingerprint.
  apart                    Once alike, and let go for the reason given.
"""

import argparse
import collections
import hashlib
import multiprocessing
import os
import re
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
LEDGER = os.path.join(ROOT, "scripts", "code-rules", "duplicates.tsv")
HEAD = "kind\tgroup\tfunction\tfingerprint\treason\n"

# Some ten lines. Shorter ones are the same by chance.
MIN_TOKENS = 100

# Tests and examples repeat themselves on purpose; the constraint solver is somebody else's.
LEFT_OUT = re.compile(r"/tests?/|^(Samples|vm/tests|vm/benchmarks)/|/snippets/|androidx/constraintlayout/core/")

TOKEN = re.compile(r"//[^\n]*|/\*.*?\*/|\"\"\"(?:\\.|[^\\])*?\"\"\"|@?\"(?:\\.|[^\"\\\n])*\"|'(?:\\.|[^'\\\n])*'"
                   r"|\d[\w.]*|[A-Za-z_$][\w$]*|\s+|.", re.S)
WORD = re.compile(r"[A-Za-z_$]")
KEPT = set("if else for while do switch case default return break continue throw try catch finally new instanceof"
           " synchronized null true false this super nil YES NO self sizeof goto struct".split())
LEVELS = ("exact", "literals", "shape")
SYNC = re.compile(r"//\s*cn1-sync:\s*([\w.-]+)")

Function = collections.namedtuple("Function", "key line size exact literals shape sync")


def digest(words):
    return hashlib.sha256(" ".join(words).encode("utf-8")).hexdigest()[:12]


def name_of(tokens, brace):
    """(name, number of parameters) of the function whose body starts at this brace, or None."""
    at = brace - 1
    while at > 0 and (WORD.match(tokens[at][0]) or tokens[at][0] in ",.@"):
        at -= 1
    if tokens[at][0] == ")" and (at == brace - 1 or "throws" in [t for t, _ in tokens[at:brace]]
                                 or tokens[at + 1][0] in ("const", "override", "noexcept")):
        depth, end = 0, at
        while at >= 0:
            t = tokens[at][0]
            if t in (")", "]", "}"):
                depth += 1
            elif t in ("(", "[", "{"):
                depth -= 1
                if depth == 0:
                    break
            at -= 1
        commas = depth = 0
        for t, _ in tokens[at + 1:end]:
            # "Map<K, V> m" is one parameter.
            depth += (t in ("(", "[", "{", "<")) - (t in (")", "]", "}", ">"))
            commas += t == "," and depth == 0
        if at < 1:
            return None
        name = tokens[at - 1][0]
        if not WORD.match(name) or name in KEPT or at > 1 and tokens[at - 2][0] == "new":
            return None
        return name, commas + 1 if end > at + 1 else 0
    # Objective-C: "- (void)send:(NSData *)data to:(int)port {"
    at = brace - 1
    # A "-" or "+" that begins its line. What stands before can be anything: "@implementation X" has no end.
    while at > 0 and tokens[at][0] not in (";", "}", "{") and not (
            tokens[at][0] in ("-", "+") and tokens[at - 1][1] < tokens[at][1]):
        at -= 1
    head = [t for t, _ in tokens[at:brace]]
    if len(head) > 3 and head[0] in "+-" and head[1] == "(":
        parts = [head[i - 1] for i in range(1, len(head)) if head[i] == ":" and WORD.match(head[i - 1])]
        rest = head[head.index(")") + 1:]
        return (":".join(parts) + ":", len(parts)) if parts else (rest[0], 0) if rest else None
    return None


def functions(path, text):
    """Every function of the file with a body, however short."""
    tokens, marks, line = [], [], 1
    for m in TOKEN.finditer(text):
        t = m.group()
        if t[:2] in ("//", "/*"):
            mark = SYNC.match(t)
            if mark:
                marks.append((len(tokens), mark.group(1), line))
        elif not t[0].isspace():
            tokens.append((t, line))
        line += t.count("\n")
    out, stack, seen, opened = [], [], collections.Counter(), []
    for i, (t, _) in enumerate(tokens):
        if t == "{":
            stack.append(i)
        elif t == "}" and stack:
            opened.append((stack.pop(), i))
    used = set()
    for start, end in sorted(opened):
        name = name_of(tokens, start)
        if name is None:
            continue
        key = "%s::%s/%d" % (path, name[0], name[1])
        seen[key] += 1
        if seen[key] > 1:
            key += "#%d" % seen[key]
        body = [t for t, _ in tokens[start:end + 1]]
        sync = None
        for n, (at, group, _) in enumerate(marks):
            # The first function after the comment.
            if n not in used and at <= start:
                sync = group
                used.add(n)
        literal = re.compile(r"[@\"'\d]")
        out.append(Function(key, tokens[start][1], len(body), digest(body),
                            digest(["I" if WORD.match(t) and t not in KEPT else t for t in body]),
                            digest(["I" if WORD.match(t) and t not in KEPT else "L" if literal.match(t) and t != "@" else t
                                    for t in body]), sync))
    lost = ["%s:%d: cn1-sync: no function follows" % (path, l) for n, (_, _, l) in enumerate(marks) if n not in used]
    return out, lost


def read(path):
    with open(os.path.join(ROOT, path), encoding="utf-8", errors="replace") as f:
        return functions(path, f.read())


def tree():
    listed = subprocess.run(["git", "-C", ROOT, "ls-files", "-z", "*.java", "*.m", "*.mm", "*.h", "*.c", "*.cpp"],
                            capture_output=True, text=True, check=True).stdout.split("\0")
    paths = [p for p in listed if p and not LEFT_OUT.search(p) and os.path.exists(os.path.join(ROOT, p))]
    if len(paths) < 1000:
        sys.exit("Only %d files: this is not the whole tree" % len(paths))
    out, lost = {}, []
    with multiprocessing.Pool(min(6, os.cpu_count() or 1)) as pool:
        for found, bad in pool.imap_unordered(read, paths, chunksize=64):
            out.update((f.key, f) for f in found)
            lost += bad
    return out, lost


def level_of(copies):
    """The strictest way in which these are alike, or None."""
    for level in LEVELS:
        if len({getattr(f, level) for f in copies}) == 1:
            return level
    return None


def groups_of(rows):
    out = collections.defaultdict(list)
    for row in rows:
        out[row[1]].append(row)
    return out


def check(have, rows):
    """(what is wrong, the rows as they should be). The rows hold only what needs no reason."""
    wrong, keep, recorded = [], [], collections.defaultdict(set)
    for group, copies in sorted(groups_of(rows).items()):
        kind = copies[0][0]
        here = [r for r in copies if r[2] in have]
        for r in copies:
            recorded[r[2]].add(group)
            if r[2] not in have and kind != "sync":
                wrong.append(("gone", group, "%s is recorded and is not there. Run --update when it was meant to go." % r[2]))
        if kind == "apart":
            keep += here if len(here) > 1 else []
            continue
        if kind == "sync":
            continue
        level = level_of([have[r[2]] for r in here]) if here else kind
        if len(here) > 1 and (level is None or LEVELS.index(level) > LEVELS.index(kind)):
            by = collections.defaultdict(list)
            for r in here:
                by[getattr(have[r[2]], kind)].append(r[2])
            sides = sorted(by.values(), key=len)
            wrong.append(("apart", group, "these were copies of each other and differ now. Change them all the same way:\n"
                          + "\n".join("    %d: %s:%d" % (n, k, have[k].line)
                                      for n, side in enumerate(sides, 1) for k in side)))
        if len(here) > 1:
            keep += here
    # What a comment marks.
    marked = collections.defaultdict(list)
    for f in have.values():
        if f.sync:
            marked[f.sync].append(f)
    old = {r[2]: r for r in rows if r[0] == "sync"}
    for r in old.values():
        if r[2] not in have or have[r[2]].sync != r[1]:
            wrong.append(("gone", r[1], "%s is no longer marked cn1-sync: %s. Run --update when that is right." % (r[2], r[1])))
    for group, copies in sorted(marked.items()):
        if len(copies) < 2:
            wrong.append(("alone", group, "cn1-sync: %s marks %s alone. Mark what it goes with." % (group, copies[0].key)))
        changed = [f for f in copies if f.key not in old or old[f.key][3] != f.exact]
        same = [f for f in copies if f not in changed]
        if changed and same and any(f.key in old for f in changed):
            wrong.append(("apart", group, "changed: %s\n    and not: %s\n    They do the same thing: change them together."
                          % (", ".join(f.key for f in changed), ", ".join("%s:%d" % (f.key, f.line) for f in same))))
        elif changed:
            wrong.append(("new", group, "all of cn1-sync: %s is new or changed. Run --update." % group))
        keep += [["sync", group, f.key, f.exact, old.get(f.key, [""] * 5)[4]] for f in sorted(copies)]
    # Copies nobody has recorded.
    alike = collections.defaultdict(list)
    for f in have.values():
        if f.size >= MIN_TOKENS:
            alike[f.shape].append(f)
    for copies in alike.values():
        if len(copies) < 2:
            continue
        common = set.intersection(*(recorded[f.key] for f in copies))
        if not common:
            copies.sort()
            group = digest([f.key for f in copies])
            wrong.append(("new", group, "copies of each other. Make one of them, or run --update and change them together from now on:\n"
                          + "\n".join("    %s:%d" % (f.key, f.line) for f in copies)))
            before = {g for f in copies for g in recorded[f.key]}
            # A group that grew takes the place of the smaller one.
            keep = [r for r in keep if not (r[1] in before and r[0] in LEVELS and r[2] in {f.key for f in copies})]
            keep += [[level_of(copies), group, f.key, "", ""] for f in copies]
    return wrong, keep


def settle(have, rows, reason):
    """The new rows, or exits when a copy went its own way and nobody said why."""
    wrong, keep = check(have, rows)
    apart = [w for w in wrong if w[0] == "apart"]
    if apart and not reason:
        for _, group, text in apart:
            print("REFUSED %s: %s" % (group, text))
        sys.exit("Change the others too. If they are to differ from now on, say why: --update --reason \"...\"")
    for _, group, _ in apart:
        # Those that still agree with each other stay held together: one copy left, not all of them.
        sides = collections.defaultdict(list)
        for r in keep:
            if r[1] == group and r[0] in LEVELS:
                sides[getattr(have[r[2]], r[0])].append(have[r[2]])
        for side in sides.values():
            if len(side) > 1:
                keep += [[level_of(side), digest([f.key for f in sorted(side)]), f.key, "", ""] for f in side]
        for r in keep:
            if r[1] == group:
                r[4] = reason
                if r[0] != "sync":
                    r[0] = "apart"
    alone = {w[1] for w in wrong if w[0] == "alone"}
    size = collections.Counter(r[1] for r in keep)
    return sorted((r for r in keep if size[r[1]] > 1 and r[1] not in alone), key=lambda r: (r[0], r[1], r[2]))


def load():
    if not os.path.exists(LEDGER):
        return []
    with open(LEDGER, encoding="utf-8") as f:
        rows = [line.rstrip("\n").split("\t") for line in list(f)[1:]]
    for n, r in enumerate(rows, 2):
        if len(r) != 5 or r[0] not in LEVELS + ("sync", "apart") or r[0] == "apart" and not r[4]:
            sys.exit("%s:%d: not a row of this file" % (os.path.relpath(LEDGER, ROOT), n))
    return rows


def self_test():
    body = "{\n int a = 1; // one\n" + "".join(" if (a > %d) { a += f(a, \"x\"); }\n" % n for n in range(8)) + " return a;\n}\n"
    one = "class A {\n int go(int p, java.util.Map<String, Integer> q) throws E " + body + "}\n"
    two = one.replace("class A", "class B")
    failed = []

    def expect(what, texts, rows, kinds):
        have = {}
        for name, text in texts.items():
            found, lost = functions(name, text)
            have.update((f.key, f) for f in found)
            if lost:
                have = {}
        got = sorted(w[0] for w in check(have, rows)[0])
        if got != sorted(kinds):
            failed.append("%s: %s, expected %s" % (what, got, kinds))
        return have

    have = expect("a new copy", {"A": one, "B": two}, [], ["new"])
    rows = settle(have, [], None)
    if [r[0] for r in rows] != ["exact"] * 2 or rows[0][2] != "A::go/2":
        failed.append("recorded as %s" % rows)
    expect("nothing changed", {"A": one, "B": two}, rows, [])
    expect("comments, layout and CRLF", {"A": one, "B": two.replace("// one", "/* { */").replace("\n", "\r\n  ")}, rows, [])
    expect("both changed alike", {"A": one.replace("a = 1", "a = 2"), "B": two.replace("a = 1", "a = 2")}, rows, [])
    changed = expect("one literal", {"A": one, "B": two.replace("a = 1", "a = 2")}, rows, ["apart"])
    expect("a brace in a string", {"A": one, "B": two.replace('"x"', '"}"', 1)}, rows, ["apart"])
    expect("one shrank", {"A": one, "B": "class B { int go(int p, int q) { return 1; } }"}, rows, ["apart"])
    expect("one is gone", {"A": one, "B": "class B { }"}, rows, ["gone"])
    expect("empty", {"A": "", "B": ""}, [], [])
    let = settle(changed, rows, "B counts from two")
    if {r[0] for r in let} != {"apart"}:
        failed.append("let go as %s" % let)
    expect("let go", {"A": one, "B": two.replace("a = 1", "a = 2")}, let, [])
    three = {"A": one, "B": two, "C": one.replace("class A", "class C")}
    rows3 = settle(expect("three copies", three, [], ["new"]), [], None)
    three["B"] = two.replace("a = 1", "a = 2")
    left3 = settle(expect("one of three parts", three, rows3, ["apart"]), rows3, "B counts from two")
    expect("one of three let go", three, left3, [])
    three["C"] = three["C"].replace("a = 1", "a = 3")
    expect("the two that stayed are still held together", three, left3, ["apart"])
    renamed = two.replace("int a", "int b").replace("(a", "(b").replace(" a ", " b ").replace("return a", "return b")
    if [r[0] for r in settle(expect("renamed", {"A": one, "B": renamed}, [], ["new"]), [], None)] != ["literals"] * 2:
        failed.append("a renamed copy is not of the kind literals")
    c = "int Go(struct s *p, int n) " + body
    m = "@implementation X\n- (int)go:(NSData *)d with:(int)n " + body + "@end\n"
    have = expect("C and Objective-C", {"a.c": c, "a.m": m}, [], ["new"])
    if sorted(have) != ["a.c::Go/2", "a.m::go:with:/2"]:
        failed.append("named %s" % sorted(have))
    left = "class A {\n // cn1-sync: size\n int size() { return 1; }\n}\n"
    right = "class B {\n // cn1-sync: size\n int length() { return x.y; }\n}\n"
    marked = settle(expect("marked", {"A": left, "B": right}, [], ["new"]), [], None)
    expect("marked and recorded", {"A": left, "B": right}, marked, [])
    expect("one marked side changed", {"A": left.replace("return 1", "return 2"), "B": right}, marked, ["apart"])
    expect("both marked sides changed", {"A": left.replace("return 1", "return 2"), "B": right.replace("x.y", "x.z")}, marked, ["new"])
    expect("a mark is gone", {"A": left, "B": right.replace("// cn1-sync: size", "")}, marked, ["alone", "gone"])
    if not functions("A", "// cn1-sync: x\nint a;\n")[1]:
        failed.append("a mark with no function under it passes")
    for f in failed:
        print("FAILED " + f)
    print("self-test: %s" % ("%d failures" % len(failed) if failed else "ok"))
    return 1 if failed else 0


def mutate(have, rows):
    """Changes one copy of a group of each kind, and copies one real function to a new place."""
    missed = 0
    planted = []
    for kind in LEVELS + ("sync",):
        picked = [c for _, c in sorted(groups_of(r for r in rows if r[0] == kind).items())]
        for copies in picked[::max(1, len(picked) // 5)]:
            key = copies[0][2]
            path = key.split("::")[0]
            with open(os.path.join(ROOT, path), encoding="utf-8", errors="replace", newline="") as f:
                lines = f.read().split("\n")
            # A statement at the start of the body.
            at = have[key].line - 1
            left, brace, right = lines[at].rpartition("{")
            lines[at] = left + brace + " planted(1); " + right
            now = dict((k, f) for k, f in have.items() if not k.startswith(path + "::"))
            now.update((f.key, f) for f in functions(path, "\n".join(lines))[0])
            planted.append((kind, key, [w for w in check(now, rows)[0] if w[0] == "apart" and w[1] == copies[0][1]]))
    alone = next(f for k, f in sorted(have.items()) if f.size > 300 and not any(r[2] == k for r in rows))
    now = dict(have)
    now["planted::copy/0"] = alone._replace(key="planted::copy/0")
    planted.append(("new", alone.key, [w for w in check(now, rows)[0] if w[0] == "new"]))
    for kind, key, found in planted:
        print("%-6s %-8s %s" % ("caught" if found else "MISSED", kind, key))
        missed += not found
    print("%d changes planted, %d missed" % (len(planted), missed))
    return 1 if missed else 0


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--update", action="store_true")
    parser.add_argument("--reason")
    parser.add_argument("--self-test", action="store_true")
    parser.add_argument("--mutate", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        return self_test()
    have, lost = tree()
    rows = load()
    for l in lost:
        print(l)
    if args.mutate:
        return mutate(have, rows)
    if args.update:
        new = settle(have, rows, " ".join((args.reason or "").split()))
        with open(LEDGER, "w", encoding="utf-8", newline="\n") as f:
            f.write(HEAD + "".join("\t".join(r) + "\n" for r in new))
        print("%d groups, %d functions" % (len(groups_of(new)), len(new)))
        return 0
    wrong, _ = check(have, rows)
    for _, group, text in wrong:
        print("%s: %s" % (group, text))
    print("%d functions, %d groups of copies, %d findings" % (len(have), len(groups_of(rows)), len(wrong) + len(lost)))
    return 1 if wrong or lost else 0


if __name__ == "__main__":
    sys.exit(main())
