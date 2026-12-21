#!/usr/bin/env python3
#
# Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
# DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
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
# You should have received a copy of the GNU General Public License version
# 2 along with this work; if not, write to the Free Software Foundation,
# Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
#
# Please contact Codename One through http://www.codenameone.com/ if you
# need additional information or have any questions.
"""Interprocedural check that an iOS native never waits while its Java thread is active.

scripts/check-native-blocking-calls.py is the cheap text gate: it reads one
function at a time and trusts a `// cn1-blocking: <reason>` on the line. A
reason such as "holders never wait" is a claim about OTHER functions -- every
holder of that lock, on any thread -- and a text gate cannot check it. The iOS
screenshot suite hung on exactly that: the collector waited for the EDT, which
was active (not parked) inside a native.

This tool compiles every iOS port native with the project's own settings (the
machinery check-ios-private-api.py uses: prefix header, every feature gate on,
per-file ARC, translated-header stubs) to LLVM IR at -O0 and reads the result:

  * the CN1 macros are found by what they lower to: CN1_YIELD_THREAD* is the
    `store atomic ... 0 ... release` into threadActive, CN1_RESUME_THREAD* is
    the call to cn1VirtualThreadYieldIfVirtual that opens its wait loop;
  * calls are direct calls and objc_msgSend, resolved by selector and receiver
    class (a class reference, `self`, or `[Class instance]`), and by selector
    across classes when the receiver is unknown and few methods match;
  * @synchronized is objc_sync_enter/exit; its key is the receiver expression
    (`Class` for `[Class instance]` and for `self` in that class's methods,
    which is the singleton pattern the port uses);
  * blocks are their own functions and are NOT walked from the caller: the
    call that takes them (dispatch_sync, ...) is the wait, judged at the call.

From every Java native entry (com_/java_ functions) it walks the call graph
with the thread's state ("active" until a yield, "parked" after it) and
reports, with the full call path:

  A. a blocking primitive reached while active;
  B. a lock taken while active, when ANY holder of the same lock, anywhere in
     the port and on any thread, waits, takes another lock, or enters Java
     while holding it (the contender waits unparked behind it);
  C. Java entered while a native lock is held.

The order of events inside a function is the IR's instruction order, which at
-O0 follows the source; branches are read as straight-line code. Unresolved
messages are counted and printed, never silently treated as safe.

Usage:
  check-ios-native-blocking-ir.py --project-dir <generated ...-ios-source/...-src>
                                  [--work-dir DIR] [--jobs N] [--entry REGEX]
"""

import argparse
import importlib.util
import os
import re
import sys
import tempfile
from concurrent.futures import ThreadPoolExecutor

REPO_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def _load(name, filename):
    spec = importlib.util.spec_from_file_location(name, os.path.join(REPO_ROOT, "scripts", filename))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


BLOCKING_FUNCS = {
    "dispatch_sync", "dispatch_sync_f", "dispatch_barrier_sync", "dispatch_barrier_sync_f",
    "dispatch_semaphore_wait", "dispatch_group_wait", "dispatch_block_wait",
    "pthread_cond_wait", "pthread_cond_timedwait", "pthread_join", "sem_wait",
    "usleep", "sleep", "nanosleep", "CFRunLoopRun", "CFRunLoopRunInMode",
}
LOCK_FUNCS = {"objc_sync_enter", "pthread_mutex_lock", "os_unfair_lock_lock",
              "pthread_rwlock_rdlock", "pthread_rwlock_wrlock", "pthread_spin_lock"}
UNLOCK_FUNCS = {"objc_sync_exit", "pthread_mutex_unlock", "os_unfair_lock_unlock",
                "pthread_rwlock_unlock", "pthread_spin_unlock"}
BLOCKING_SELECTORS = {
    "waitUntilCompleted", "waitUntilScheduled", "nextDrawable", "waitUntilAllOperationsAreFinished",
    "sleepForTimeInterval:", "sleepUntilDate:", "runUntilDate:", "runMode:beforeDate:",
    "waitUntilDate:", "wait", "lockWhenCondition:", "sendSynchronousRequest:returningResponse:error:",
}
LOCK_SELECTORS = {"lock", "lockBeforeDate:", "lockWhenCondition:"}
UNLOCK_SELECTORS = {"unlock", "unlockWithCondition:"}
# A YES (i8 1) last argument makes these wait for the other thread.
WAIT_DONE_SELECTORS = ("waitUntilDone:", "waitUntilFinished:")
CLASS_BLOCKING_SELECTORS = {("CATransaction", "flush")}
IGNORED = {"cn1VirtualThreadYieldIfVirtual"}
JAVA_CALL = re.compile(r"^(?:com|java|javax|net|org)_|^__NEW_|^virtual_")
NATIVE_ENTRY = re.compile(r"^(?:com|java|javax|net|org)_")

DEFINE = re.compile(r'^define\b[^@]*@("(?:[^"\\]|\\.)*"|[\w.$]+)\((.*)\)[^{]*\{\s*$')
SELNAME = re.compile(r'^@(OBJC_METH_VAR_NAME_[\w.]*) = .*c"([^"]*)\\00"')
SELREF = re.compile(r'^@(OBJC_SELECTOR_REFERENCES_[\w.]*) = .*ptr @(OBJC_METH_VAR_NAME_[\w.]*)')
CLASSREF = re.compile(r'^@"?(OBJC_CLASSLIST_REFERENCES_\$_[\w.]*)"? = .*ptr @"OBJC_(?:METACLASS|CLASS)_\$_(\w+)"')
ASSIGN = re.compile(r'^\s*(%[\w.]+) = (.*)$')
CALL = re.compile(r'\b(?:call|invoke)\b[^@%]*?(@"(?:[^"\\]|\\.)*"|@[\w.$]+|%[\w.]+)\((.*)\)')
ARG = re.compile(r'(?:ptr|i\d+)\s+(?:noundef\s+)?(?:nonnull\s+)?(?:align \d+\s+)?(%[\w.]+|@"?[\w.$]+"?|-?\d+|null|true|false)')
METHOD_NAME = re.compile(r'^\\01([-+])\[(\w+)(?:\(\w*\))? ([^\]]+)\]$')


def parse_module(path, fns, selectors, classrefs):
    """Read one .ll into fns[name] = {'events': [...], 'class': cls, 'kind': '-'/'+'}."""
    sels, cls_refs = {}, {}
    names = {}
    lines = open(path, errors="replace").read().split("\n")
    for ln in lines:
        m = SELNAME.match(ln)
        if m:
            names[m.group(1)] = m.group(2)
    for ln in lines:
        m = SELREF.match(ln)
        if m:
            sels[m.group(1)] = names.get(m.group(2), "?")
        m = CLASSREF.match(ln)
        if m:
            cls_refs[m.group(1)] = m.group(2)
    cur = None
    for ln in lines:
        if cur is None:
            m = DEFINE.match(ln)
            if not m:
                continue
            name = m.group(1).strip('"')
            mm = METHOD_NAME.match(name)
            cur = {"events": [], "class": mm.group(2) if mm else None, "kind": mm.group(1) if mm else None,
                   "file": os.path.basename(path)[:-3]}
            if mm:
                name = "%s[%s %s]" % (mm.group(1), mm.group(2), mm.group(3))
            vals = {}
            self_ptr = None
            pending_self = mm is not None
            fns.setdefault(name, cur)
            if fns[name] is not cur:
                cur = {"events": [], "class": None, "kind": None, "file": cur["file"]}  # duplicate static
            continue
        if ln.startswith("}"):
            cur = None
            continue
        a = ASSIGN.match(ln)
        if a:
            lhs, rhs = a.groups()
            lm = re.match(r'load ptr, ptr @"?([\w.$]+)"?', rhs)
            if lm and lm.group(1) in sels:
                vals[lhs] = ("sel", sels[lm.group(1)])
            elif lm and lm.group(1) in cls_refs:
                vals[lhs] = ("class", cls_refs[lm.group(1)])
            elif lm:
                vals[lhs] = ("global", lm.group(1))
            elif pending_self and re.match(r'alloca ptr', rhs) and self_ptr is None:
                self_ptr = lhs
            elif self_ptr and re.match(r'load ptr, ptr %s\b' % re.escape(self_ptr), rhs):
                vals[lhs] = ("self", cur["class"])
            else:
                # -O0 spills every value: follow `store %v, %slot` / `load %slot`
                lm = re.match(r'load ptr, ptr (%[\w.]+)', rhs)
                if lm and ("slot", lm.group(1)) in vals:
                    vals[lhs] = vals[("slot", lm.group(1))]
        sm = re.match(r'\s*store ptr (%[\w.]+), ptr (%[\w.]+)', ln)
        if sm and sm.group(1) in vals:
            vals[("slot", sm.group(2))] = vals[sm.group(1)]
        # CN1_YIELD_THREAD_TS's threadActive store is the only non-volatile
        # release store the macros make (the park-stable stores are volatile).
        if re.match(r"\s*store atomic i\d+ [^,]+, ptr %[\w.]+ release", ln):
            cur["events"].append(("yield",))
            continue
        c = CALL.search(ln)
        if not c:
            continue
        callee = c.group(1).lstrip("@").strip('"')
        if callee.startswith("\\01_"):
            callee = callee[4:]
        args = ARG.findall(c.group(2))
        lhs = a.group(1) if a else None
        if callee.startswith("objc_msgSend$"):
            # clang's selector stubs: objc_msgSend$sel(recv, undef, args...)
            callee, args = "objc_msgSend", args[:1] + ["%sel"] + args[1:]
            vals["%sel"] = ("sel", c.group(1).strip('@"')[len("objc_msgSend$"):])
        if callee == "objc_msgSend" or callee.startswith("objc_msgSend"):
            recv = vals.get(args[0]) if args else None
            sel = vals.get(args[1], ("sel", "?"))[1] if len(args) > 1 else "?"
            rc = None
            if recv and recv[0] in ("class", "self", "inst"):
                rc = recv[1]
            if lhs and recv and recv[0] == "class" and sel in ("instance", "sharedInstance", "getInstance"):
                vals[lhs] = ("inst", recv[1])
            if sel in LOCK_SELECTORS or sel in UNLOCK_SELECTORS:
                # [lockObject lock]: keyed like a C lock, by the global or class it names
                key = (recv[1] if recv and recv[0] in ("global", "self", "inst", "class") else "?") + ".nslock"
                cur["events"].append(("lock" if sel in LOCK_SELECTORS else "unlock", key, sel))
                continue
            ev = ("send", sel, rc, recv[0] if recv else None, args[2:])
            cur["events"].append(ev)
            continue
        if callee in LOCK_FUNCS or callee in UNLOCK_FUNCS:
            key = "?"
            if args:
                v = vals.get(args[0])
                if v and v[0] in ("self", "inst", "class"):
                    key = v[1]
                elif v and v[0] == "global":
                    key = v[1]
                elif args[0].startswith("@"):
                    key = args[0].strip('@"')
            cur["events"].append(("lock" if callee in LOCK_FUNCS else "unlock", key, callee))
            continue
        # CN1_RESUME_THREAD waits for the collector (parked) and becomes active
        # in cn1GcTryResumeActive; its usleep loop runs before that, parked.
        if callee == "cn1GcTryResumeActive":
            cur["events"].append(("resume",))
            continue
        cur["events"].append(("call", callee, args))
    return fns


class Analysis:
    def __init__(self, fns, helpers):
        self.fns = fns
        self.helpers = helpers
        self.by_sel = {}
        for n, f in fns.items():
            m = re.match(r"^[-+]\[(\w+) (.+)\]$", n)
            if m:
                self.by_sel.setdefault(m.group(2), []).append(n)
        self.unresolved = 0
        self.blind = set()
        self.too_deep = set()
        self._summary = {}
        self._holder_hazard = {}

    def resolve(self, ev):
        """Candidate defined functions for a call/send event."""
        if ev[0] == "call":
            return [ev[1]] if ev[1] in self.fns else []
        sel, rc, rkind = ev[1], ev[2], ev[3]
        cands = self.by_sel.get(sel, [])
        if rc:
            want = "+" if rkind == "class" else "-"
            exact = [c for c in cands if c.startswith(want + "[" + rc + " ")]
            if exact:
                return exact
        if len(cands) > 3:
            # over-approximate: an unknown receiver may be any implementer
            self.unresolved += 1
        return cands

    def primitive(self, ev):
        """Description when the event itself waits, else None."""
        if ev[0] == "call" and ev[1] in BLOCKING_FUNCS:
            return ev[1]
        if ev[0] == "send":
            sel, rc = ev[1], ev[2]
            if sel in BLOCKING_SELECTORS or (rc, sel) in CLASS_BLOCKING_SELECTORS:
                return "-[%s %s]" % (rc or "?", sel)
            if any(sel.endswith(w) or (w in sel) for w in WAIT_DONE_SELECTORS):
                if ev[4] and ev[4][-1] in ("1", "true"):
                    return "-[%s %s] (YES)" % (rc or "?", sel)
        return None

    def java(self, ev):
        if ev[0] == "call" and (ev[1] in self.helpers or (ev[1] not in self.fns and JAVA_CALL.match(ev[1]))):
            return ev[1]
        if ev[0] == "call" and ev[1] in self.fns and JAVA_CALL.match(ev[1]) and not NATIVE_ENTRY.match(ev[1]):
            return ev[1]
        return None

    def lock_of(self, ev):
        if ev[0] == "lock":
            return ev[1]
        return None

    def holder_hazard(self, fn, key, depth=0, seen=None):
        """(path, what) when fn, holding `key`, waits / locks / enters Java."""
        seen = seen if seen is not None else set()
        if fn in seen or depth > 8:
            return None
        seen.add(fn)
        f = self.fns[fn]
        held = 0
        res = None
        for ev in f["events"]:
            if depth == 0:
                if ev[0] == "lock" and ev[1] == key:
                    held += 1
                    continue
                if ev[0] == "unlock" and ev[1] == key and held:
                    held -= 1
                    continue
                if not held:
                    continue
            res = self._event_hazard(ev, key, depth, seen)
            if res:
                return ([fn] + res[0], res[1])
        return None

    def _event_hazard(self, ev, key, depth, seen):
        p = self.primitive(ev)
        if p:
            return ([], "waits in " + p)
        j = self.java(ev)
        if j:
            return ([], "enters Java " + j)
        lk = self.lock_of(ev)
        if lk and lk != key:
            return ([], "takes lock " + lk)
        if ev[0] in ("call", "send"):
            for c in self.resolve(ev):
                r = self.holder_hazard(c, key, depth + 1, seen)
                if r:
                    return r
        return None

    def holders(self, key):
        return [n for n, f in self.fns.items() if any(e[0] == "lock" and e[1] == key for e in f["events"])]

    def lock_hazard(self, key):
        if key not in self._holder_hazard:
            self._holder_hazard[key] = None
            if not key.startswith("?"):  # an unidentified lock is never grouped with another
                for h in self.holders(key):
                    r = self.holder_hazard(h, key)
                    if r:
                        self._holder_hazard[key] = r
                        break
        return self._holder_hazard[key]

    def walk(self, entry):
        """Findings (kind, path, what) from one native entry."""
        out = []
        seen = {}

        def go(fn, active, held, path, depth):
            sig = (fn, active, tuple(held))
            if sig in seen:
                return seen[sig]
            if depth > 30:
                self.too_deep.add(fn)
                return active
            seen[sig] = active
            held = list(held)
            for ev in self.fns[fn]["events"]:
                if ev[0] == "yield":
                    active = False
                    continue
                if ev[0] == "resume":
                    active = True
                    continue
                p = self.primitive(ev)
                if p and active:
                    out.append(("A", path + [fn], "waits in %s while the Java thread is active" % p))
                lk = self.lock_of(ev)
                if lk:
                    if active:
                        hz = self.lock_hazard(lk)
                        if hz:
                            out.append(("B", path + [fn], "takes lock %s while active; holder %s %s"
                                        % (lk, " -> ".join(hz[0]), hz[1])))
                    held.append(lk)
                    continue
                if ev[0] == "unlock" and ev[1] in held:
                    held.remove(ev[1])
                    continue
                j = self.java(ev)
                if j and held:
                    out.append(("C", path + [fn], "enters Java %s while holding %s" % (j, ", ".join(held))))
                if ev[0] in ("call", "send"):
                    for c in self.resolve(ev):
                        if NATIVE_ENTRY.match(c):
                            continue
                        active = go(c, active, held, path + [fn], depth + 1)
                    if ev[0] == "call" and ev[1].startswith("%"):
                        self.blind.add((fn, "indirect call (function pointer / inline block)", active))
            seen[sig] = active
            return active

        go(entry, True, [], [], 0)
        return out


def shadow_runtime(project_dir, work_dir):
    """A view of the generated project whose runtime headers are this tree's.

    The project may come from an older build; its cn1_globals.h then lacks a
    macro the natives use (CN1_YIELD_THREAD_IF_ATTACHED), which compiles as an
    implicit call and would hide exactly the parking this tool reads."""
    shadow = os.path.join(work_dir, "project")
    if os.path.isdir(shadow):
        return shadow
    os.makedirs(shadow)
    runtime = os.path.join(REPO_ROOT, "vm", "ByteCodeTranslator", "src")
    ours = set(n for n in os.listdir(runtime) if n.endswith(".h"))
    for n in os.listdir(project_dir):
        src = os.path.join(runtime, n) if n in ours else os.path.join(project_dir, n)
        os.symlink(src, os.path.join(shadow, n))
    return shadow


def compile_ir(pa, deltas, clang, sdk, project_dir, work_dir, jobs):
    project_dir = shadow_runtime(project_dir, work_dir)
    gates = deltas.harvest_gates()
    prefix = [n for n in os.listdir(project_dir) if n.endswith("-Prefix.pch")]
    if not prefix:
        pa.fail("no *-Prefix.pch in %s" % project_dir)
    prefix_header = os.path.join(project_dir, prefix[0])
    sources = sorted(n for n in os.listdir(pa.NATIVE_SOURCES) if n.endswith(".m"))
    arc = set(n for n in sources if "requires ARC" in open(os.path.join(pa.NATIVE_SOURCES, n), errors="replace").read())
    stub_dir = os.path.join(work_dir, "stubs")
    os.makedirs(stub_dir, exist_ok=True)
    defines = deltas.defines_for(gates, [])
    deltas.synthesize_generated_stubs(clang, sdk, project_dir, prefix_header, sources, defines, arc,
                                      deltas.CN1_DEFAULT_DEPLOYMENT_TARGET, stub_dir, jobs)
    os.makedirs(os.path.join(work_dir, "ir"), exist_ok=True)
    cache = os.path.join(work_dir, "modules")

    def one(name):
        out = os.path.join(work_dir, "ir", name + ".ll")
        cmd = [clang, "-S", "-emit-llvm", "-O0", "-arch", "arm64", "-target", pa.TRIPLE_PREFIX + deltas.CN1_DEFAULT_DEPLOYMENT_TARGET,
               "-isysroot", sdk, "-fmodules", "-fmodules-cache-path=" + cache,
               "-fobjc-arc" if name in arc else "-fno-objc-arc", "-w",
               "-Wno-error=implicit-function-declaration", "-Wno-error=int-conversion",
               "-Wno-error=incompatible-pointer-types",
               "-I", pa.NATIVE_SOURCES, "-I", project_dir, "-I", stub_dir, "-include", prefix_header]
        for d in defines:
            cmd += ["-D", d]
        cmd += [os.path.join(pa.NATIVE_SOURCES, name), "-o", out]
        return name, out, pa.run(cmd)

    outs, failed = [], []
    with ThreadPoolExecutor(max_workers=jobs) as pool:
        for name, out, res in pool.map(one, sources):
            if res.returncode == 0:
                outs.append(out)
            else:
                failed.append(name)
                errs = [x for x in res.stderr.splitlines() if "error" in x][:3]
                sys.stderr.write("  %s:\n    %s\n" % (name, "\n    ".join(errs)))
    if failed:
        pa.fail("%d natives did not compile to IR: %s" % (len(failed), ", ".join(failed[:8])))
    return outs


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--project-dir")
    ap.add_argument("--ir-dir", help="reuse .ll files already produced")
    ap.add_argument("--work-dir")
    ap.add_argument("--jobs", type=int, default=os.cpu_count() or 4)
    ap.add_argument("--entry", default=r"^com_codename1_")
    ap.add_argument("--developer-dir")
    args = ap.parse_args()
    gate = _load("cn1_native_blocking", "check-native-blocking-calls.py")
    helpers = set(gate.load_helpers())
    if args.ir_dir:
        lls = [os.path.join(args.ir_dir, n) for n in os.listdir(args.ir_dir) if n.endswith(".ll")]
    else:
        pa = _load("cn1_ios_private_api", "check-ios-private-api.py")
        deltas = pa.deltas
        clang = pa.find_clang(args.developer_dir)
        sdk = pa.sdk_root("iphoneos", args.developer_dir)
        work = args.work_dir or tempfile.mkdtemp(prefix="cn1-native-blocking-ir-")
        lls = compile_ir(pa, deltas, clang, sdk, args.project_dir, work, args.jobs)
        print("IR written to     : %s" % os.path.join(work, "ir"))
    fns = {}
    for p in sorted(lls):
        parse_module(p, fns, None, None)
    an = Analysis(fns, helpers)
    entries = sorted(n for n in fns if re.search(args.entry, n) and NATIVE_ENTRY.match(n))
    if len(lls) < 50 or (len(entries) < 500 and args.entry == ap.get_default('entry')):
        print("ERROR: %d modules / %d entries; the harness is broken" % (len(lls), len(entries)))
        return 2
    findings = {}
    for e in entries:
        for kind, path, what in an.walk(e):
            findings.setdefault((kind, path[-1], what), path)
    for (kind, fn, what), path in sorted(findings.items()):
        print("%s: %s: %s\n    path: %s" % (kind, fns[fn]["file"] + ":" + fn, what, " -> ".join(path)))
    for fn, what, active in sorted(an.blind):
        if active:
            print("BLIND (active): %s: %s" % (fn, what))
    for fn in sorted(an.too_deep):
        print("BLIND (depth): %s" % fn)
    print("%d modules, %d functions, %d entries, %d unresolved sends, %d findings"
          % (len(lls), len(fns), len(entries), an.unresolved, len(findings)))
    return 1 if findings else 0


if __name__ == "__main__":
    sys.exit(main())
