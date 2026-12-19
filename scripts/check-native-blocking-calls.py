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
"""Fail on a native that blocks without telling ParparVM's collector it is parked.

ParparVM's collector is stop-the-world for Java threads: it raises
threadBlockedByGC and waits for every thread whose threadActive is set to
reach a safepoint. The translator adds nothing around a native call, so a
native that BLOCKS -- dispatch_sync to the main queue, a semaphore wait, a
condition wait, a sleep -- keeps its thread "active" for the whole wait and
the collector waits with it. iOS CI measured cycles of 10-220 s, once 59
minutes; if the thing the native waits for (the main thread) is itself waiting
on the collector, nothing ever moves.

The contract (vm/ByteCodeTranslator/src/cn1_globals.h, CN1_YIELD_THREAD_TS and
CN1_RESUME_THREAD_TS): a blocking native brackets the wait with

    CN1_YIELD_THREAD;        // or CN1_YIELD_THREAD_TS(threadStateData)
    ... blocking call ...
    CN1_RESUME_THREAD;       // or CN1_RESUME_THREAD_TS(threadStateData)
    (CN1_YIELD_THREAD_IF_ATTACHED(v)/CN1_RESUME_THREAD_IF_ATTACHED(v) count too.)

While yielded the collector may run and move nothing but may FREE anything not
rooted, and it treats the thread's Java stack as frozen. So inside the region
the code must not use Java state at all: no threadStateData, no
CN1_THREAD_STATE_PASS* / CN1_THREAD_GET_STATE_PASS*, no call to a runtime
helper whose first parameter is CODENAME_ONE_THREAD_STATE (allocation,
strings, arrays, monitors, exceptions -- the list is read from the headers at
run time, not hard-coded), no generated Java function (com_/java_/net_/org_
names, __NEW_*, virtual_*). Block literals written inside the region are
checked too: a dispatch_sync block runs while the caller is parked.

Rules:
  1. every blocking primitive is inside a CN1_YIELD...CN1_RESUME region of
     its own function, or its line carries `// cn1-blocking: <reason>`
     (code that only runs on the main thread or on a thread that never ran
     Java, a zero timeout, ...). Locks count: @synchronized,
     pthread_mutex_lock, pthread_rwlock_*lock, os_unfair_lock_lock,
     [NSLock lock], dispatch_barrier_sync. The reason that makes a lock safe
     is that every holder runs a short critical section that never waits
     (no Java entry, no allocation, no dispatch_sync, no other lock that can
     be held across a GC wait);
  2. regions are balanced -- no yield without resume, no resume without
     yield, no nested yield, and no return/goto/@throw/longjmp (nor a break
     or continue at the yield's own brace depth) between them, block literal
     bodies excepted;
  3. nothing inside a region uses Java state (above).
`// cn1-blocking: <reason>` on the line excuses a finding of any rule (rule 2:
a helper whose whole job is to yield or resume for its caller). A resume in a
nested branch that then returns (an error path) closes the region only until
that branch's block ends.

Rule 3 does not see a Java object read through a C pointer (`arr->length`,
CN1_ARRAY_DATA); the collector does not move objects and the native's
arguments are rooted by its caller, so that read is left to review.

No baseline and no exclusion list: a finding is fixed, or reasoned on its line.

Scope: the native trees check-native-signatures.sh verifies -- the iOS,
Windows and Linux port nativeSources, vm/backend/native, and the runtime
vm/ByteCodeTranslator/src. The backend is IN scope: it parks with the same
CN1_YIELD/CN1_RESUME macros (its virtual threads go through them too), so
the same rule holds. In vm/ByteCodeTranslator/src only native ENTRY POINTS
(functions named java_/com_/net_/org_...) are checked: the rest is the
collector and the thread machinery themselves, which implement parking and
spin on purpose (CN1_RESUME_THREAD itself expands to usleep).

Known gaps of v1:
  * Windows EnterCriticalSection / AcquireSRWLock* are not listed yet;
  * blocking I/O (read, recv, select, poll, epoll_wait) is not listed;
  * a primitive reached through a C helper of our own is only seen at the
    helper's definition, not at its callers;
  * preprocessor branches are read as straight-line code, so a yield in both
    #if and #else arms reads as nested -- write the region outside the
    conditional;
  * .h headers are not scanned in the runtime tree.
"""

import importlib.util
import os
import re
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

PORT_DIRS = [
    'Ports/iOSPort/nativeSources',
    'Ports/WindowsPort/nativeSources',
    'Ports/LinuxPort/nativeSources',
    'vm/backend/native',
]
RUNTIME_DIR = 'vm/ByteCodeTranslator/src'
HELPER_HEADERS = [
    'vm/ByteCodeTranslator/src/cn1_globals.h',
    'vm/ByteCodeTranslator/src/xmlvm.h',
    'Ports/iOSPort/nativeSources/xmlvm.h',
]
SOURCE_EXT = ('.c', '.m', '.mm', '.cpp', '.cc', '.cxx', '.h')

# A parser that matches nothing must not report clean.
MIN_FILES = 150
MIN_BLOCKING = 120
MIN_HELPERS = 30

BLOCKING = re.compile(
    r'\bdispatch_(?:barrier_)?sync(?:_f)?\s*\('
    r'|\bdispatch_semaphore_wait\s*\('
    r'|\bdispatch_group_wait\s*\('
    r'|\bpthread_cond_(?:timed)?wait\s*\('
    r'|\bSleepConditionVariable\w*\s*\('
    r'|\bWaitFor(?:Single|Multiple)Objects?(?:Ex)?\s*\('
    r'|(?<![\w.>])(?:u|nano)?sleep\s*\('
    r'|\bSleep(?:Ex)?\s*\('
    r'|\bsleepForTimeInterval\s*:'
    r'|\bsleepUntilDate\s*:'
    r'|\bwaitUntilDone\s*:\s*(?:YES|true)\b'
    r'|\bsendSynchronousRequest\s*:'
    r'|\bCFRunLoopRun\w*\s*\('
    r'|\brunUntilDate\s*:'
    r'|\brunMode\s*:'
    r'|\bwaitUntilDate\s*:'
    r'|\blockWhenCondition\s*:'
    r'|\s\bwait\s*\]')

# Locks are blocking too: a holder that waits (on the main thread, on another
# lock, on the collector) makes every contender wait with it. Reported apart.
LOCKS = re.compile(
    r'@synchronized\s*\('
    r'|\bpthread_mutex_lock\s*\('
    r'|\bpthread_rwlock_(?:rd|wr)lock\s*\('
    r'|\bos_unfair_lock_lock\s*\('
    r'|\s\block\s*\]')

# _IF_ATTACHED(v): the same pair, skipped on a thread the VM never registered.
YIELD = re.compile(r'\bCN1_YIELD_THREAD(?:_TS\s*\([^()]*\)|_IF_ATTACHED\s*\([^()]*\)|\b)')
RESUME = re.compile(r'\bCN1_RESUME_THREAD(?:_TS\s*\([^()]*\)|_IF_ATTACHED\s*\([^()]*\)|\b)')
EXIT = re.compile(r'(?<![\w@])(return|goto|break|continue)\b|@throw\b|\b(?:_?longjmp|siglongjmp)\s*\(')
JAVA_STATE_FIXED = re.compile(
    r'\bthreadStateData\b|\bCN1_THREAD_STATE_\w*|\bCN1_THREAD_GET_STATE_\w*'
    r'|\b(?:com|java|javax|net|org)_[A-Za-z0-9_]+\s*\('
    r'|\b__NEW_\w+|\bvirtual_\w+\s*\(')
REASON = re.compile(r'//\s*cn1-blocking:\s*\S')
NATIVE_ENTRY = re.compile(r'^(?:com|java|javax|net|org)_')
BLOCK_LITERAL = re.compile(r'\^\s*(?:[A-Za-z_][\w \t*]*)?(?:\([^(){};]*\))?\s*\{')


def _load_blanker():
    path = os.path.join(ROOT, 'scripts', 'check-native-cpp-linkage.py')
    spec = importlib.util.spec_from_file_location('cn1_cpp_linkage', path)
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    inner = mod.blank_comments_and_literals

    def keep_newlines(text):
        # The linkage blanker turns a backslash-newline continuation inside a
        # string literal into spaces, which shifts every later line number
        # (IOSNative.m's WKWebView bootstrap script moved findings 6 lines).
        # Lengths are preserved, so put the raw newlines back.
        out = inner(text)
        if out.count('\n') == text.count('\n'):
            return out
        chars = list(out)
        for i, ch in enumerate(text):
            if ch == '\n':
                chars[i] = '\n'
        return ''.join(chars)
    return keep_newlines


blank = _load_blanker()


def blank_preprocessor(text):
    """Blank directive lines (with continuations) so a #define body is not code."""
    out = []
    cont = False
    for line in text.split('\n'):
        if cont or line.lstrip().startswith('#'):
            cont = line.rstrip().endswith('\\')
            out.append(' ' * len(line))
        else:
            out.append(line)
    return '\n'.join(out)


def derive_helpers(header_texts):
    """Every function a header declares with CODENAME_ONE_THREAD_STATE first."""
    names = set()
    pat = re.compile(r'\b([A-Za-z_][A-Za-z0-9_]*)\s*\(\s*CODENAME_ONE_THREAD_STATE\b')
    for text in header_texts:
        for m in pat.finditer(blank(text)):
            names.add(m.group(1))
    names.discard('if')
    return names


def matching_brace(code, i):
    depth = 0
    n = len(code)
    while i < n:
        c = code[i]
        if c == '{':
            depth += 1
        elif c == '}':
            depth -= 1
            if depth == 0:
                return i
        i += 1
    return n - 1


def enclosing_end(code, pos):
    """Offset of the brace closing the innermost block that contains pos."""
    depth = 0
    i = pos
    while i > 0:
        i -= 1
        if code[i] == '}':
            depth += 1
        elif code[i] == '{':
            if depth == 0:
                return matching_brace(code, i)
            depth -= 1
    return len(code)


def functions(code):
    """(name, body_start, body_end) for every top-level brace body."""
    out = []
    i = 0
    n = len(code)
    while i < n:
        if code[i] == '{':
            end = matching_brace(code, i)
            head = code[max(0, i - 400):i]
            m = re.search(r'([A-Za-z_][A-Za-z0-9_]*)\s*\([^{};]*\)\s*$', head)
            if m is None:
                m = re.search(r'([A-Za-z_][A-Za-z0-9_:]*)\s*$', head.rstrip())
            out.append((m.group(1) if m else '', i, end))
            i = end + 1
        else:
            i += 1
    return out


def line_of(code, pos):
    return code.count('\n', 0, pos) + 1


def check_text(raw, path='<text>', helpers=frozenset(), entry_only=False, stats=None):
    code = blank_preprocessor(blank(raw))
    raw_lines = raw.split('\n')
    findings = []
    helper_re = None
    if helpers:
        helper_re = re.compile(r'\b(?:' + '|'.join(sorted(map(re.escape, helpers))) + r')\s*\(')

    def excused(ln):
        return ln <= len(raw_lines) and REASON.search(raw_lines[ln - 1]) is not None

    def add(pos, rule, msg):
        ln = line_of(code, pos)
        if excused(ln):
            return
        findings.append((path, ln, rule, msg))

    for name, start, end in functions(code):
        if entry_only and not NATIVE_ENTRY.match(name):
            continue
        body = code[start:end + 1]
        blocks = []
        for m in BLOCK_LITERAL.finditer(body):
            b = m.end() - 1
            blocks.append((b, matching_brace(body, b)))

        def in_block(p):
            return any(s < p < e for s, e in blocks)

        events = []
        macro_spans = []
        for m in YIELD.finditer(body):
            events.append((m.start(), 'yield', 'CN1_YIELD_THREAD'))
            macro_spans.append((m.start(), m.end()))
        for m in RESUME.finditer(body):
            events.append((m.start(), 'resume', 'CN1_RESUME_THREAD'))
            macro_spans.append((m.start(), m.end()))
        for m in BLOCKING.finditer(body):
            events.append((m.start(), 'block', m.group(0).strip()))
        for m in LOCKS.finditer(body):
            events.append((m.start(), 'lock', m.group(0).strip()))
        for m in EXIT.finditer(body):
            events.append((m.start(), 'exit', m.group(0)))
        for m in JAVA_STATE_FIXED.finditer(body):
            events.append((m.start(), 'java', m.group(0).rstrip('( \t')))
        if helper_re is not None:
            for m in helper_re.finditer(body):
                events.append((m.start(), 'java', m.group(0).rstrip('( \t')))
        events.sort(key=lambda e: e[0])

        open_at = None
        open_depth = 0
        closed_until = None  # a resume in a nested branch closes the region only to its block's end
        for pos, kind, text in events:
            gpos = start + pos
            depth = body.count('{', 0, pos) - body.count('}', 0, pos)
            if closed_until is not None and pos > closed_until:
                closed_until = None
            if closed_until is not None and kind != 'yield':
                if kind == 'resume':
                    add(gpos, 2, '%s with no CN1_YIELD_THREAD before it' % text)
                elif kind == 'block':
                    stats is not None and stats.__setitem__('blocking', stats['blocking'] + 1)
                    add(gpos, 1, 'blocking call `%s` outside a CN1_YIELD_THREAD/CN1_RESUME_THREAD region' % text)
                elif kind == 'lock':
                    stats is not None and stats.__setitem__('locks', stats['locks'] + 1)
                    add(gpos, 1, 'lock `%s` outside a CN1_YIELD_THREAD/CN1_RESUME_THREAD region' % text)
                continue
            if kind == 'yield':
                closed_until = None
                if open_at is not None:
                    add(gpos, 2, 'CN1_YIELD_THREAD while already yielded (line %d)' % line_of(code, start + open_at))
                open_at = pos
                open_depth = body.count('{', 0, pos) - body.count('}', 0, pos)
            elif kind == 'resume':
                if open_at is None:
                    add(gpos, 2, '%s with no CN1_YIELD_THREAD before it' % text)
                elif depth > open_depth:
                    closed_until = enclosing_end(body, pos)
                    continue
                open_at = None
            elif kind == 'block':
                if stats is not None:
                    stats['blocking'] += 1
                if open_at is None:
                    add(gpos, 1, 'blocking call `%s` outside a CN1_YIELD_THREAD/CN1_RESUME_THREAD region' % text)
            elif kind == 'lock':
                if stats is not None:
                    stats['locks'] += 1
                if open_at is None:
                    add(gpos, 1, 'lock `%s` outside a CN1_YIELD_THREAD/CN1_RESUME_THREAD region' % text)
            elif kind == 'exit':
                if open_at is None or in_block(pos):
                    continue
                if text in ('break', 'continue'):
                    depth = body.count('{', 0, pos) - body.count('}', 0, pos)
                    if depth > open_depth:
                        continue
                add(gpos, 2, '`%s` leaves the function while yielded (yield at line %d)' % (text, line_of(code, start + open_at)))
            elif kind == 'java':
                if any(a <= pos < b for a, b in macro_spans):
                    continue  # the macro's own argument names the state it parks
                if open_at is not None:
                    add(gpos, 3, '`%s` uses Java state while yielded' % text)
        if open_at is not None:
            add(start + open_at, 2, 'CN1_YIELD_THREAD with no CN1_RESUME_THREAD in %s' % (name or 'this function'))
    return findings


def tracked(dirs):
    out = subprocess.run(['git', '-C', ROOT, 'ls-files', '--'] + dirs,
                         check=True, capture_output=True, text=True).stdout.split('\n')
    return [p for p in out if p.endswith(SOURCE_EXT)]


def read(path):
    with open(os.path.join(ROOT, path), encoding='utf-8', errors='replace') as f:
        return f.read()


def load_helpers():
    texts = [read(h) for h in HELPER_HEADERS if os.path.exists(os.path.join(ROOT, h))]
    return derive_helpers(texts)


SELF_TEST = [
    ('rule 1: unbracketed dispatch_sync', 1,
     'void f(void) { dispatch_sync(dispatch_get_main_queue(), ^{ x(); }); }'),
    ('rule 1: unbracketed semaphore wait', 1,
     'void f(void) { dispatch_semaphore_wait(s, DISPATCH_TIME_FOREVER); }'),
    ('rule 1: unbracketed lock', 1,
     'void f(void) { @synchronized(x) { y(); } pthread_mutex_lock(&m); }'),
    ('rule 2: yield without resume', 2,
     'void f(void) { CN1_YIELD_THREAD; usleep(5); }'),
    ('rule 2: resume without yield', 2,
     'void f(void) { CN1_RESUME_THREAD; }'),
    ('rule 2: return while yielded', 2,
     'int f(void) { CN1_YIELD_THREAD; if (a) { return 1; } usleep(1); CN1_RESUME_THREAD; return 0; }'),
    ('rule 2: return after an error-path resume, then the wait', 1,
     'int f(void) { CN1_YIELD_THREAD; if (e) { CN1_RESUME_THREAD; return 0; } CN1_RESUME_THREAD; usleep(1); return 1; }'),
    ('rule 3: allocation in a block run while yielded', 3,
     'void f(CODENAME_ONE_THREAD_STATE) { CN1_YIELD_THREAD;\n'
     ' dispatch_sync(q, ^{ r = fromNSString(CN1_THREAD_GET_STATE_PASS_ARG s); });\n'
     ' CN1_RESUME_THREAD; }'),
    ('rule 3: threadStateData while yielded', 3,
     'void f(CODENAME_ONE_THREAD_STATE) { CN1_YIELD_THREAD_TS(threadStateData); g(threadStateData); CN1_RESUME_THREAD_TS(threadStateData); }'),
]
SELF_TEST_PASS = [
    ('bracketed wait, block-local return, loop break, reasoned main-thread call',
     'void f(CODENAME_ONE_THREAD_STATE) {\n'
     '  if (isMain) { dispatch_sync(q, work); // cn1-blocking: only reached off a Java thread\n'
     '  }\n'
     '  CN1_YIELD_THREAD_TS(threadStateData);\n'
     '  dispatch_sync(q, ^{ if (!v) { return; } [v show]; });\n'
     '  while (1) { if (dispatch_semaphore_wait(s, t) == 0) { break; } }\n'
     '  if (err) { CN1_RESUME_THREAD_TS(threadStateData); return; }\n'
     '  CN1_RESUME_THREAD_TS(threadStateData);\n'
     '  r = fromNSString(CN1_THREAD_STATE_PASS_ARG s); /* "usleep(1)" */\n'
     '}\n'),
]


def self_test():
    helpers = {'fromNSString', 'newStringFromCString'}
    ok = True
    for label, rule, src in SELF_TEST:
        rules = {f[2] for f in check_text(src, helpers=helpers)}
        if rule not in rules:
            print('self-test FAILED: %s produced rules %s' % (label, sorted(rules)))
            ok = False
    for label, src in SELF_TEST_PASS:
        got = check_text(src, helpers=helpers)
        if got:
            print('self-test FAILED: %s: %s' % (label, got))
            ok = False
    entry = 'static void gc(void) { usleep(1); }\nvoid java_lang_Thread_sleep___long(CODENAME_ONE_THREAD_STATE, JAVA_LONG m) { usleep(m); }\n'
    got = check_text(entry, helpers=helpers, entry_only=True)
    if [f[1] for f in got] != [2]:
        print('self-test FAILED: runtime entry-point scoping: %s' % got)
        ok = False
    if len(load_helpers()) < MIN_HELPERS:
        print('self-test FAILED: derived fewer than %d Java-state helpers' % MIN_HELPERS)
        ok = False
    print('self-test %s' % ('passed' if ok else 'FAILED'))
    return 0 if ok else 1


def main(argv):
    if '--self-test' in argv:
        return self_test()
    helpers = load_helpers()
    if len(helpers) < MIN_HELPERS:
        print('ERROR: derived only %d Java-state helpers from %s' % (len(helpers), HELPER_HEADERS))
        return 2
    explicit = [a for a in argv if not a.startswith('-')]
    stats = {'blocking': 0, 'locks': 0}
    findings = []
    if explicit:
        files = [(p, p.startswith(RUNTIME_DIR)) for p in explicit]
    else:
        files = [(p, False) for p in tracked(PORT_DIRS)]
        files += [(p, True) for p in tracked([RUNTIME_DIR]) if not p.endswith('.h')]
    for p, entry_only in files:
        full = p if os.path.isabs(p) else os.path.join(ROOT, p)
        with open(full, encoding='utf-8', errors='replace') as f:
            raw = f.read()
        findings += check_text(raw, p, helpers, entry_only, stats)
    if not explicit and (len(files) < MIN_FILES or stats['blocking'] < MIN_BLOCKING):
        print('ERROR: scanned %d files and %d blocking calls, below the floor (%d / %d);'
              ' the parser or the scope is broken' % (len(files), stats['blocking'], MIN_FILES, MIN_BLOCKING))
        return 2
    for path, ln, rule, msg in findings:
        print('%s:%d: rule %d: %s' % (path, ln, rule, msg))
    print('%d locks' % stats['locks'])
    print('%d native files, %d blocking calls, %d Java-state helpers, %d findings'
          % (len(files), stats['blocking'], len(helpers), len(findings)))
    if findings:
        print('Bracket the wait with CN1_YIELD_THREAD/CN1_RESUME_THREAD, keep Java state out of the'
              ' region, or say why on the line: // cn1-blocking: <reason>')
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
