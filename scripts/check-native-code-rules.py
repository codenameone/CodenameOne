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
"""Code rules over the C, C++ and Objective-C of the ports, the VM and the backend: the whole tree, every time.

    scripts/check-native-code-rules.py [PATH ...]
    scripts/check-native-code-rules.py --self-test    fixtures: each marks with // BAD what must be found
    scripts/check-native-code-rules.py --mutate       plants bugs in copies of real sources; each must be found

NativeRangeOverflow   "at + n > length": the sum wraps around for a large n and passes. Write "n > length - at".
NativeAllocProduct    "malloc(count * size)": the product wraps around and the block is too small. Check it
                      first, or use calloc, which does.
NativeLateBlock       A block that runs later (dispatch_async, a completion handler) stores into a variable that
                      outlives it, and never compares anything: a late one can overwrite what a newer one stored.

An exception says why, on its line: // cn1-rule: <Rule> - <reason>. One that excuses nothing fails too.
This reads tokens and not types: a false alarm is expected now and then, and gets its reason.
"""

import importlib
import os
import re
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(ROOT, "scripts"))
TOKEN = importlib.import_module("check-duplicates").TOKEN

FIXTURE = os.path.join(ROOT, "scripts", "code-rules", "fixtures", "native.m.txt")

# Somebody else's code, taken whole and replaced whole, and data.
LEFT_OUT = re.compile(r"/tests?/|^vm/(tests|benchmarks)/|_amalgamation\.h$|/cn1_sqlite3(ext)?\.h$|_shaders\.h$|^scripts/code-rules/")

EXCUSE = re.compile(r"//\s*cn1-rule:\s*(\w+)(?:\s+-\s+(\S.*))?")

NAME = r"[A-Za-z_]\w*(?:(?:->|\.)\w+|\[[^\[\]]*\])*"
LIMIT = r"(?:%s(?:->|\.))?\w*(?:len|length|size|limit|capacity|cap|end|count|total|remaining)\b" % NAME
SUM = r"(?<![\w.>)\]*/%%-])(?<![*/%%-] )(%s) \+ (?:\( \w+ \) ?)?(%s)" % (NAME, NAME)
RANGE = (re.compile(SUM + r" >=? (?i:%s)(?! ?[(*/+\w])" % LIMIT),
         re.compile(r"(?<![\w.>])(?i:%s) <=? " % LIMIT + SUM.replace("(?<![\\w.>)\\]*/%-])(?<![*/%-] )", "") + r"(?! ?[*/\[(])"))
ALLOCATES = re.compile(r"\b(?:malloc|rpmalloc|alloca|realloc|rprealloc|cn1_?\w*[aA]lloc)\b \(")
PRODUCT = re.compile(r"(?<![\w.>])(%s) \* (%s)(?! ?\()" % (NAME, NAME))
LATER = re.compile(r"\b(?:dispatch_async|dispatch_after)\b|(?i:completion\w*|\w*handler|\bcallback|\breply\w*) ?: ?\^")
STORE = re.compile(r"(?<![\w.>])((?:self ?(?:->|\.) ?)?[A-Za-z_]\w*) = (?!=)")
GUARD = re.compile(r"[=!]= (?!nil\b|NULL\b|0\b|YES\b|NO\b|JAVA_NULL\b|JAVA_TRUE\b|JAVA_FALSE\b)[A-Za-z_]|\bisEqual|(?i:current|stale|cancel|closed|disposed|generation|token)")


def flat(text):
    """The code with one space between tokens and an empty string for each literal, and where each line starts in it."""
    out, starts, line, size, excuses = [], [0], 1, 0, {}
    for m in TOKEN.finditer(text):
        t = m.group()
        if t.startswith("//"):
            e = EXCUSE.match(t)
            if e:
                excuses[line] = (e.group(1), e.group(2))
        elif not t.startswith("/*") and not t[0].isspace():
            word = '""' if t[0] in "\"'" or t.startswith('@"') else t
            # "->", "==" and the like stay one token.
            if out and (word in "=>&|+-" and out[-1] + word in ("==", "!=", "<=", ">=", "->", "&&", "||", "+=", "-=", "*=", "/=", "|=",
                                                                 "&=", "++", "--", "<<", ">>")) and touching:
                out[-1] += word
                size += len(word)
            else:
                out.append(word)
                size += len(word) + 1
        touching = not t[0].isspace()
        for _ in range(t.count("\n")):
            line += 1
            starts.append(size)
    code = " ".join(out)
    return code, starts, excuses


def tidy(code, starts):
    """Member access without spaces, so that "a -> b [ i ]" is one name. Offsets are kept by a table."""
    out, table, last = [], [], 0
    for m in re.finditer(r" ?(->|\.(?=\s[A-Za-z_])|\[|\]) ?", code):
        piece = code[last:m.start()]
        out.append(piece)
        table += range(last, m.start())
        mark = m.group(1)
        if mark == "[" and not re.search(r"[\w)\]]$", piece or (out[-2] if len(out) > 1 else "")):
            mark = " [ "  # a message, not an index
        if mark == "]" and code[m.end():m.end() + 1].isalnum():
            mark = "] "
        out.append(mark)
        table += [m.start()] * len(mark)
        last = m.end()
    out.append(code[last:])
    table += range(last, len(code) + 1)
    return "".join(out), table


def closing(code, at, pair="()"):
    depth = 0
    for i in range(at, len(code)):
        if code[i] == pair[0]:
            depth += 1
        elif code[i] == pair[1]:
            depth -= 1
            if depth == 0:
                return i
    return len(code)


def findings(text):
    """[(line, rule, message)], exceptions not yet looked at."""
    raw, starts, excuses = flat(text)
    code, table = tidy(raw, starts)

    def line(at):
        place = table[min(at, len(table) - 1)]
        low, high = 0, len(starts)
        while high - low > 1:
            mid = (low + high) // 2
            if starts[mid] <= place:
                low = mid
            else:
                high = mid
        return low + 1

    out = set()
    for pattern in RANGE:
        for m in pattern.finditer(code):
            if m.group(1).isupper() or m.group(2).isupper():
                continue
            out.add((line(m.start(1)), "NativeRangeOverflow", "%s + %s wraps around when one is large, and passes" % m.groups()[:2]))
    for m in ALLOCATES.finditer(code):
        inside = re.sub(r"sizeof \([^()]*\)|sizeof %s" % NAME, "1", code[m.end():closing(code, m.end() - 1)])
        inside = re.sub(r"\( [A-Za-z_][\w ]* \*+ \)", "", inside)
        # "(size_t) w * h" multiplies in the wide type; "void * p" and "struct clazz * p" are declarations.
        inside = re.sub(r"\( size_t \) ?%s( \* [\w.>\[\]-]+)*" % NAME, "1", inside)
        inside = re.sub(r"\b(void|char|struct \w+) \*+", "", inside)
        for p in PRODUCT.finditer(inside):
            if not p.group(1).isupper() and not p.group(2).isupper():
                out.add((line(m.start()), "NativeAllocProduct", "%s * %s wraps around, and the block is too small" % p.groups()))
    for m in LATER.finditer(code):
        # The main queue runs its blocks in the order they were given. One given from a late block is part of that one.
        if m.group() == "dispatch_async" and "dispatch_get_main_queue" in code[m.end():m.end() + 40]:
            continue
        start = code.find("^", m.start())
        end = closing(code, code.find("(", m.start())) if m.group().startswith("dispatch") else len(code)
        if start < 0 or start > end:
            continue
        brace = code.find("{", start)
        body = code[brace:closing(code, brace, "{}")]
        for s in STORE.finditer(body):
            name = s.group(1).replace(" ", "")
            before = body[:s.start()].rstrip()
            if any(GUARD.search(body[i.end() - 1:closing(body, i.end() - 1)]) for i in re.finditer(r"\bif \(", before)):
                continue
            value = body[s.end():body.find(";", s.end())]
            outlives = name.startswith("self") or name.startswith("_") or re.search(r"\bstatic [\w *]*\b%s\b" % re.escape(name), code[:start])
            if (before.endswith((";", "{", "}", ")")) and outlives
                    and not re.fullmatch(r"nil|NULL|0|YES|NO|JAVA_NULL|false|true|-? ?\d+", value.strip())):
                out.add((line(brace + s.start()), "NativeLateBlock", "%s is stored by a block that runs later, and nothing asks whether it is still wanted" % name))
    return sorted(out), excuses


def judge(text):
    found, excuses = findings(text)
    wrong, used = [], set()
    for line, rule, message in found:
        if excuses.get(line, ("",))[0] == rule:
            used.add(line)
            if not excuses[line][1]:
                wrong.append((line, rule, "this exception has no reason"))
        else:
            wrong.append((line, rule, message))
    return sorted(wrong + [(n, e[0], "this exception excuses nothing: delete it") for n, e in excuses.items() if n not in used])


def tracked(paths):
    listed = subprocess.run(["git", "-C", ROOT, "ls-files", "-z", "--"] + (paths or ["*.c", "*.cc", "*.cpp", "*.cxx", "*.h", "*.m", "*.mm"]),
                            capture_output=True, text=True, check=True).stdout.split("\0")
    return [p for p in listed if re.search(r"\.(c|cc|cpp|cxx|h|m|mm)$", p) and not LEFT_OUT.search(p)]


def read(path):
    with open(os.path.join(ROOT, path), encoding="utf-8", errors="replace", newline="") as f:
        return f.read()


def self_test():
    with open(FIXTURE, encoding="utf-8") as f:
        text = f.read()
    want = {(n, m.group(1)) for n, l in enumerate(text.split("\n"), 1) for m in [re.search(r"// BAD (\w+)", l)] if m}
    failed = []
    for what, source in (("as written", text), ("with CRLF", text.replace("\n", "\r\n"))):
        got = {(line, rule) for line, rule, _ in judge(source)}
        failed += ["%s: missed %s on line %d" % (what, r, n) for n, r in sorted(want - got)]
        failed += ["%s: %s on line %d is right" % (what, r, n) for n, r in sorted(got - want)]
    if judge(""):
        failed.append("something in an empty file")
    for f in failed:
        print("FAILED " + f)
    print("self-test: %s" % ("%d failures" % len(failed) if failed else "ok"))
    return 1 if failed else 0


# (rule, file, text there now, text with the bug). None as the text now: added at the end.
MUTATIONS = [
    ("NativeRangeOverflow", "vm/ByteCodeTranslator/src/nativeMethods.m", "length > srcArr->length - srcOffset", "srcOffset + length > srcArr->length"),
    ("NativeRangeOverflow", "Ports/iOSPort/nativeSources/CN1Bluetooth.m", "len > a->length - offset", "offset + len > a->length"),
    ("NativeRangeOverflow", "Ports/WindowsPort/nativeSources/cn1_windows_net.c", "(DWORD)__cn1Arg4 > conn->pendingCap - conn->pendingLen",
     "conn->pendingLen + (DWORD)__cn1Arg4 > conn->pendingCap"),
    ("NativeRangeOverflow", "vm/ByteCodeTranslator/src/cn1_globals.m", "while(ncap - gcSatbTop < n)", "while(ncap < gcSatbTop + n)"),
    ("NativeAllocProduct", "Ports/LinuxPort/nativeSources/cn1_linux_gl.c", "malloc((size_t) w * h * 4)", "malloc(w * h * 4)"),
    ("NativeAllocProduct", "Ports/WindowsPort/nativeSources/cn1_windows_webauthn.c", "calloc((size_t) n, sizeof(WEBAUTHN_CREDENTIAL))",
     "malloc(n * idsLen)"),
    ("NativeLateBlock", "Ports/iOSPort/nativeSources/IOSNative.m", None, """
static NSString *cn1Planted;
void cn1Plant(NSURLSession *s, NSURL *u) {
    [[s dataTaskWithURL:u completionHandler:^(NSData *data, NSURLResponse *r, NSError *e) {
        dispatch_async(dispatch_get_main_queue(), ^{
            cn1Planted = [[NSString alloc] initWithData:data encoding:NSUTF8StringEncoding];
        });
    }] resume];
}
"""),
    ("NativeLateBlock", "Ports/MacPort/nativeSources/METALView.m", None, """
void cn1Plant(METALView *self, NSString *text) {
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW, 100), dispatch_get_main_queue(), ^{
        self.planted = text;
    });
}
"""),
]


def mutate():
    missed = 0
    for rule, path, old, new in MUTATIONS:
        text = read(path)
        changed = text + new if old is None else text.replace(old, new)
        before = [f for f in judge(text) if f[1] == rule]
        after = [f for f in judge(changed) if f[1] == rule]
        ok = changed != text and len(after) > len(before)
        print("%-8s %-20s %s" % ("caught" if ok else "MISSED", rule, path))
        missed += not ok
    print("%d bugs planted, %d missed" % (len(MUTATIONS), missed))
    return 1 if missed or not MUTATIONS else 0


def main():
    if "--self-test" in sys.argv:
        return self_test()
    if "--mutate" in sys.argv:
        return mutate()
    files = tracked(sys.argv[1:])
    if not files:
        sys.exit("No native sources there")
    count = 0
    for path in files:
        for line, rule, message in judge(read(path)):
            print("%s:%d: %s: %s" % (path, line, rule, message))
            count += 1
    print("%d files, %d findings" % (len(files), count))
    return 1 if count else 0


if __name__ == "__main__":
    sys.exit(main())
