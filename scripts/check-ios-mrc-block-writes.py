#!/usr/bin/env python3
#
# Copyright (c) 2012-2026, Codename One and/or its affiliates. All rights reserved.
# DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
#
# This code is free software; you can redistribute it and/or modify it
# under the terms of the GNU General Public License version 2 only, as
# published by the Free Software Foundation. Codename One designates this
# particular file as subject to the "Classpath" exception as provided
# by Oracle in the LICENSE file that accompanied this code.
#
# This code is distributed in the hope that it will be useful, but WITHOUT
# ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
# FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License
# version 2 for more details (a copy is included in the LICENSE file that
# accompanied this code).
#
# You should have received a copy of the GNU General Public License version
# 2 along with this work; if not, write to the Free Software Foundation,
# Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
#
# Please contact Codename One through http://www.codenameone.com/ if you
# need additional information or have any questions.
"""Fail on an unowned object stored into a __block variable inside a block.

The iOS port compiles without ARC (CLANG_ENABLE_OBJC_ARC = NO). There, a
`__block` object variable is a plain pointer: storing into it from a block
retains nothing. The blocks that do this are almost always the
completion-handler and main-queue blocks a native waits on, and the value is
read after the block returns -- on another thread, or after a POOL_END the
block ran itself. An autoreleased value has been freed by then.

CN1OidcBrowser.m did exactly that with `[callbackURL absoluteString]`: correct
under ARC, a use-after-free without it, and every OIDC sign-in on a device
failed with a message-less NullPointerException.

So in every native that is not compiled with ARC (a file that says
"requires ARC" is), an assignment to a `__block` object variable inside a
block must store something the variable owns:

- the result of alloc/new/copy/mutableCopy/retain, or a CF Create/Copy call;
- nil, NULL or a string literal (immortal);
- or a value followed by `[var retain]` later in the same block.

A variable nothing reads after the block returns is not reported.

Anything else is reported. When the value really is kept alive by something
else (a peer the Java side holds, say), say so on the line with
`// mrr: <reason>`; the reason is required.

There is no baseline: every finding is fixed or explained in place.
"""

import os
import re
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DEFAULT_DIRS = ["Ports/iOSPort/nativeSources"]

DECL = re.compile(
    r"(?:__block\s+(?P<t1>[A-Za-z_]\w*)(?:\s*<[^;=]*?>)?\s*\*\s*(?P<v1>[A-Za-z_]\w*)"
    r"|(?P<t2>[A-Za-z_]\w*)(?:\s*<[^;=]*?>)?\s*\*\s*__block\s+(?P<v2>[A-Za-z_]\w*)"
    r"|__block\s+id\s+(?P<v3>[A-Za-z_]\w*))\s*[=;]")
OWNED = re.compile(
    r"^\s*(?:nil|NULL|0|@\"(?:[^\"\\]|\\.)*\")\s*$"
    r"|\b(?:retain|copy|mutableCopy|alloc|new)\]"
    r"|\b(?:copy|retain)\]\s*$"
    r"|\b\w*(?:Create|Copy)\w*\s*\(")
ANNOTATION = re.compile(r"//\s*mrr:\s*\S")


def strip_comments_and_strings(src):
    """Blank out comments and string/char literal contents, keeping offsets."""
    out = list(src)
    i, n = 0, len(src)
    while i < n:
        c = src[i]
        if src.startswith("//", i):
            j = src.find("\n", i)
            j = n if j < 0 else j
            for k in range(i, j):
                out[k] = " "
            i = j
        elif src.startswith("/*", i):
            j = src.find("*/", i + 2)
            j = n if j < 0 else j + 2
            for k in range(i, j):
                if out[k] != "\n":
                    out[k] = " "
            i = j
        elif c in "\"'":
            j = i + 1
            while j < n and src[j] != c and src[j] != "\n":
                j += 2 if src[j] == "\\" else 1
            for k in range(i + 1, min(j, n)):
                out[k] = " "
            i = j + 1
        else:
            i += 1
    return "".join(out)


ARC_IF = re.compile(r"^\s*#\s*(?:if\s+__has_feature\s*\(\s*objc_arc\s*\)|ifdef\s+CN1_USE_ARC)(?!\w)")
MRC_IF = re.compile(r"^\s*#\s*(?:if\s+!\s*__has_feature\s*\(\s*objc_arc\s*\)|ifndef\s+CN1_USE_ARC)(?!\w)")


def arc_only_lines(lines):
    """1-based line numbers inside a branch compiled only under ARC.

    The port builds without ARC, so an `#if __has_feature(objc_arc)` /
    `#ifdef CN1_USE_ARC` branch is not what ships; its plain store is right
    for the compiler that would read it.
    """
    stack, arc_only = [], set()
    for number, line in enumerate(lines, 1):
        if ARC_IF.match(line):
            stack.append(True)
        elif MRC_IF.match(line):
            stack.append(False)
        elif re.match(r"^\s*#\s*if", line):
            stack.append(None)
        elif re.match(r"^\s*#\s*(?:else|elif)\b", line) and stack:
            stack[-1] = None if stack[-1] is None else not stack[-1]
        elif re.match(r"^\s*#\s*endif\b", line) and stack:
            stack.pop()
        elif True in stack:
            arc_only.add(number)
    return arc_only


def matching_brace(code, open_at):
    depth = 0
    for k in range(open_at, len(code)):
        if code[k] == "{":
            depth += 1
        elif code[k] == "}":
            depth -= 1
            if depth == 0:
                return k
    return len(code)


def block_bodies(code):
    """(start, end) of every block literal body: ^ [ (params) ] {"""
    bodies = []
    for m in re.finditer(r"\^\s*(?:[A-Za-z_][\w\s\*<>,]*?)?\s*(?:\([^()]*(?:\([^()]*\)[^()]*)*\))?\s*\{", code):
        start = m.end() - 1
        bodies.append((start, matching_brace(code, start)))
    return bodies


def enclosing_scope_end(code, pos):
    depth = 0
    for k in range(pos, len(code)):
        if code[k] == "{":
            depth += 1
        elif code[k] == "}":
            if depth == 0:
                return k
            depth -= 1
    return len(code)


def is_object_type(name):
    if name == "id":
        return True
    if re.fullmatch(r"[A-Z0-9_]+", name):  # JAVA_ARRAY_INT, GLfloat-style C types
        return False
    return name[:1].isupper() and not name.endswith("Ref")


def check_file(path):
    with open(path, "r", errors="replace") as handle:
        src = handle.read()
    if "requires ARC" in src:
        return []
    code = strip_comments_and_strings(src)
    lines = src.split("\n")
    line_starts = [0]
    for line in lines:
        line_starts.append(line_starts[-1] + len(line) + 1)

    def line_of(pos):
        lo, hi = 0, len(line_starts) - 1
        while lo < hi:
            mid = (lo + hi + 1) // 2
            if line_starts[mid] <= pos:
                lo = mid
            else:
                hi = mid - 1
        return lo + 1

    bodies = block_bodies(code)
    arc_only = arc_only_lines(lines)
    findings = []
    for decl in DECL.finditer(code):
        var = decl.group("v1") or decl.group("v2") or decl.group("v3")
        typ = decl.group("t1") or decl.group("t2") or "id"
        if not is_object_type(typ):
            continue
        scope_end = enclosing_scope_end(code, decl.end())
        assign = re.compile(r"(?<![\w.>&*])" + re.escape(var) + r"\s*=(?!=)\s*([^;]*);")
        for m in assign.finditer(code, decl.end(), scope_end):
            inside = [b for b in bodies if b[0] < m.start() < b[1] and b[0] > decl.start()]
            if not inside:
                # Stored outside any block: a problem only if a block that may
                # run later -- a completion handler -- reads it.
                value = m.group(1).strip()
                if OWNED.search(value):
                    continue
                readers = [b for b in bodies if b[0] > decl.end() and b[0] < scope_end
                           and re.search(r"(?<![\w.>])" + re.escape(var) + r"\b", code[b[0]:b[1]])]
                if not readers:
                    continue
                line_no = line_of(m.start())
                if line_no in arc_only or ANNOTATION.search(lines[line_no - 1]):
                    continue
                findings.append("%s:%d: __block %s %s is assigned an unowned value a later block reads: %s"
                                % (os.path.relpath(path, ROOT), line_no, typ, var,
                                   " ".join(value.split())[:100]))
                continue
            body_end = min(b[1] for b in inside)
            value = m.group(1).strip()
            if OWNED.search(value):
                continue
            if re.search(r"\[\s*" + re.escape(var) + r"\s+retain\s*\]", code[m.end():body_end]):
                continue
            # Only a value read once the block has returned can outlive its pool.
            if not re.search(r"(?<![\w.>])" + re.escape(var) + r"\b", code[body_end:scope_end]):
                continue
            line_no = line_of(m.start())
            if line_no in arc_only or ANNOTATION.search(lines[line_no - 1]):
                continue
            findings.append("%s:%d: __block %s %s is assigned an unowned value inside a block: %s"
                            % (os.path.relpath(path, ROOT), line_no, typ, var,
                               " ".join(value.split())[:100]))
    return findings


def tracked_sources(dirs):
    out = subprocess.run(["git", "-C", ROOT, "ls-files", "--"] + dirs,
                         check=True, capture_output=True, text=True).stdout
    return [os.path.join(ROOT, p) for p in out.splitlines() if p.endswith((".m", ".mm"))]


# Where a test, lint or bench could compile port sources. The builders are
# not here: IPhoneBuilder gives -fobjc-arc to a cn1lib pod that asks for it,
# which is how that code really ships.
ARC_FLAG_DIRS = ["scripts", ".github"]
# As an argument: a quoted list element, or a shell word followed by another
# argument, a line continuation or the end of the line. Prose that names the
# flag ("built with -fobjc-arc (%s)") is not a compile.
ARC_FLAG = re.compile(r"[\"']-fobjc-arc[\"']|(?<![\w`-])-fobjc-arc(?=\s*(?:[;|&)\"'\\]|$)|\s+[-\w$\"'./])")
# Choosing the flag per file, from the file's own "requires ARC" marker, is
# how the target compiles those files, so it is allowed.
ARC_FLAG_PER_FILE = re.compile(r"[\"']-fobjc-arc[\"']\s+if\s+\w")


def check_arc_flags():
    """No test, lint or bench compiles with -fobjc-arc across the board.

    The port, the watch, tv and mac slices and the extensions that build its
    sources all set CLANG_ENABLE_OBJC_ARC = NO. A check compiled with ARC is
    checking a memory model the app never builds with -- and it is the one
    model under which a missing retain is correct. identity-stack.yml linted
    CN1OidcBrowser.m that way while every device sign-in crashed.
    """
    here = os.path.relpath(os.path.abspath(__file__), ROOT)
    skip = {here, "scripts/test_check_ios_mrc_block_writes.py"}
    out = subprocess.run(["git", "-C", ROOT, "grep", "-n", "-I", "-e", "-fobjc-arc", "--"] + ARC_FLAG_DIRS,
                         capture_output=True, text=True).stdout
    findings = []
    for row in out.splitlines():
        path, line_no, text = row.split(":", 2)
        if path in skip or path.endswith(".md"):
            continue
        code = re.sub(r"(^|\s)(#|//).*$", "", text)
        if not ARC_FLAG.search(code) or ARC_FLAG_PER_FILE.search(code):
            continue
        findings.append("%s:%s: compiles with -fobjc-arc; the port builds without ARC "
                        "(use -fno-objc-arc): %s" % (path, line_no, text.strip()[:100]))
    return findings


def main(argv):
    paths = [os.path.abspath(p) for p in argv[1:]] or tracked_sources(DEFAULT_DIRS)
    findings = [] if argv[1:] else check_arc_flags()
    for path in paths:
        findings.extend(check_file(path))
    findings = list(dict.fromkeys(findings))  # two #if branches can declare one name
    for finding in findings:
        print(finding)
    if findings:
        print("\n%d unowned __block store(s). The iOS port builds WITHOUT ARC: a block that\n"
              "stores into a __block object variable must store an owned value (copy/retain,\n"
              "released by the reader), or explain on the line with `// mrr: <reason>`.\n"
              "See the header of %s." % (len(findings), os.path.relpath(__file__, ROOT)))
        return 1
    print("check-ios-mrc-block-writes: %d file(s), no unowned __block stores" % len(paths))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
