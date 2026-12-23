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
  3. nothing inside a region uses Java state (above), including through a
     #define whose body (transitively) does;
  4. no lock whose critical section (to its unlock, or its brace block /
     scope for @synchronized and guards) does blocking I/O -- send, recv,
     connect, accept, SSL_*, fread/fwrite/fflush/fsync, ioctl, stat,
     getaddrinfo, writeToFile:, WriteSample, ->Finalize ... -- unless the
     lock and the I/O both run parked. Reported on the lock line; a
     `cn1-blocking` reason cannot excuse it ("holders never wait" is false).
  7. a signal handler -- a function passed to signal() or set as sa_sigaction /
     sa_handler, cast or not, by assignment or designated initializer -- that
     builds a Java object (__NEW_INSTANCE_*) calls
     CN1_LOOP_UNPARK_IF_PARKED first. The translator parks loops that cannot
     allocate (LoopParking, CN1_LOOP_PARK), and a null dereference inside one
     faults onto a thread the collector holds as stopped; building the
     exception there runs its class initializer and allocates. Read in text
     order within the handler, so an unpark on another branch is trusted.
`// cn1-blocking: <reason>` on the line excuses rule 1 only. Rule 2 is excused
only by `// cn1-parking-helper: <reason>`, for a helper whose whole job is to
yield or resume for its caller. Rule 3 is never excusable.

Wrappers: a function, C++ class (RAII guard) or #define whose body holds an
unbracketed blocking call or lock with no reason -- or with the reason
`// cn1-blocking: wrapper; callers are checked` -- is itself a blocking name,
and calls to it are checked like the primitive (to a fixed point, across the
whole scope). A yield and its resume must sit in the same #if arm; anything
else fails, since branches are read as straight-line code. An _IF_ATTACHED(v)
yield must be closed by the _IF_ATTACHED(v) resume of the same variable. A resume in a
nested branch that then returns (an error path) closes the region only until
that branch's block ends; a resume in a nested branch that does NOT leave is
a rule-2 finding unless the branch yields again before it ends.

Block literals and C++ lambdas pair their own yields and resumes; a region
open where the block is written stays open inside it for rules 1 and 3.

Parking functions: CN1_YIELD_THREAD/CN1_RESUME_THREAD are not nesting-aware.
A C function holding a plain (non-_IF_ATTACHED) yield, or calling a parking
function outside any region, parks (fixed point, matched by name across
files); calling one from inside any region is rule 2 (a double yield).
_IF_ATTACHED pairs park only an attached active thread and resume only what
they parked, so a function using only those is safe to nest.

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

Known gaps:
  * blocking I/O (read, recv, select, poll, ...) outside a lock section is
    not reported; inside one only the rule-4 list counts (read/write are
    too ambiguous between files and sockets);
  * a helper whose primitive carries a non-wrapper reason is trusted at its
    definition and its callers are not checked;
  * wrapper names are matched by name across files, so a static helper
    shares its name with any other of the same spelling;
  * .h headers are not scanned in the runtime tree.

Rules 5 and 6 (below) check the two kinds of reason that make a claim about
OTHER code: "holders never wait" (every section of that lock, in every file)
and "main thread / never runs Java" (not reachable from a native entry).
scripts/check-ios-native-blocking-ir.py is the precise, interprocedural iOS
check built on clang's IR.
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
MIN_BLOCKING = 150
MIN_HELPERS = 30
MIN_LOCKS = 375

BLOCKING = re.compile(
    r'\bdispatch_(?:barrier_)?sync(?:_f)?\s*\('
    r'|\bdispatch_semaphore_wait\s*\('
    r'|\bdispatch_group_wait\s*\('
    r'|\bdispatch_block_wait\s*\('
    r'|\bpthread_cond_(?:timed)?wait\s*\('
    r'|\bpthread_join\s*\('
    r'|\bpthread_barrier_wait\s*\('
    r'|\bsem_(?:timed|clock)?wait\s*\('
    r'|\bg_cond_(?:wait|wait_until)\s*\('
    r'|\bg_thread_join\s*\('
    r'|\bgtk_dialog_run\s*\('
    r'|\bgtk_main\s*\('
    r'|\bg_main_loop_run\s*\('
    r'|\bflock\s*\('
    r'|\bSleepConditionVariable\w*\s*\('
    r'|\b(?:Msg)?WaitFor(?:Single|Multiple)Objects?(?:Ex)?\s*\('
    r'|\bSignalObjectAndWait\s*\('
    r'|\bWaitOnAddress\s*\('
    r'|\bWaitMessage\s*\('
    r'|\bGetMessage[AW]?\s*\('
    r'|(?<![\w.>])(?:u|nano)?sleep\s*\('
    r'|\bSleep(?:Ex)?\s*\('
    r'|\bsleepForTimeInterval\s*:'
    r'|\bsleepUntilDate\s*:'
    r'|\bwaitUntilDone\s*:\s*(?:YES|true)\b'
    r'|\bwaitUntilFinished\s*:\s*(?:YES|true)\b'
    r'|\bwaitUntilFinished\s*\]'
    r'|\bwaitUntilAllOperationsAreFinished\b'
    r'|\bsendSynchronousRequest\s*:'
    r'|\bCFRunLoopRun\w*\s*\('
    r'|\brunUntilDate\s*:'
    r'|\brunMode\s*:'
    r'|\bwaitUntilDate\s*:'
    r'|\blockWhenCondition\s*:'
    r'|(?:\.|->)\s*wait(?:_for|_until)?\s*\('
    r'|\s\bwait\s*\]')

# Locks are blocking too: a holder that waits (on the main thread, on another
# lock, on the collector) makes every contender wait with it. Reported apart.
LOCKS = re.compile(
    r'@synchronized\s*\('
    r'|\bpthread_mutex_(?:timed)?lock\s*\('
    r'|\bpthread_rwlock_(?:timed)?(?:rd|wr)lock\s*\('
    r'|\bpthread_spin_lock\s*\('
    r'|\bos_unfair_lock_lock\w*\s*\('
    r'|\bOSSpinLockLock\s*\('
    r'|\bg_(?:rec_)?mutex_lock\s*\('
    r'|\bg_rw_lock_(?:reader|writer)_lock\s*\('
    r'|\bEnterCriticalSection\s*\('
    r'|\bAcquireSRWLock(?:Exclusive|Shared)\s*\('
    r'|\bstd::(?:lock_guard|unique_lock|scoped_lock|shared_lock)\b'
    r'|(?:\.|->)\s*lock(?:_shared)?\s*\(\s*\)'
    r'|\s\block\s*\]'
    r'|\slockBeforeDate\s*:')

# _IF_ATTACHED(v): the same pair, skipped on a thread the VM never registered.
YIELD = re.compile(r'\bCN1_YIELD_THREAD(?:_TS\s*\([^()]*\)|_IF_ATTACHED\s*\(([^()]*)\)|\b)')
RESUME = re.compile(r'\bCN1_RESUME_THREAD(?:_TS\s*\([^()]*\)|_IF_ATTACHED\s*\(([^()]*)\)|\b)')
EXIT = re.compile(r'(?<![\w@])(return|goto|break|continue)\b|@throw\b|\b(?:_?longjmp|siglongjmp)\s*\(')
JAVA_STATE_FIXED = re.compile(
    r'\bthreadStateData\b|\bCN1_THREAD_STATE_\w*|\bCN1_THREAD_GET_STATE_\w*'
    r'|\b(?:com|java|javax|net|org)_[A-Za-z0-9_]+\s*\('
    r'|\b__NEW_\w+|\bvirtual_\w+\s*\(')
# Excuses rule 1 only. Rule 3 is never excusable.
REASON = re.compile(r'//\s*cn1-blocking:\s*\S')
# A reason that hands the check to the callers: the function becomes a blocking name.
WRAPPER_REASON = re.compile(r'//\s*cn1-blocking:\s*wrapper\b')
# Excuses rule 2 only, for a helper whose whole job is to yield or resume for its caller.
PARKING = re.compile(r'//\s*cn1-parking-helper:\s*\S')
NATIVE_ENTRY = re.compile(r'^(?:com|java|javax|net|org)_')
BLOCK_LITERAL = re.compile(r'\^\s*(?:[A-Za-z_][\w \t*]*)?(?:\([^(){};]*\))?\s*\{')
# A C++ lambda body: `[captures](args) mutable -> T {`.
LAMBDA = re.compile(r'(?<![\w\])])\[[^\[\]{};]*\]\s*(?:\([^(){};]*\))?\s*(?:mutable\s*)?(?:->\s*[\w:<>*& ]+)?\{')
UNLOCK = re.compile(r'\b\w*[Uu]nlock\w*\s*[(\]]|\bLeaveCriticalSection\s*\(|\bReleaseSRWLock\w*\s*\(|\sunlock\s*\]')
# Store calls that wait on a daemon or a database file: the keychain (an IPC to
# securityd), SQLite (file I/O and, behind a busy handler, another connection's
# lock) and the AddressBook store (a database behind the contacts daemon). Rule 4
# counts them as blocking I/O, and rule 5 as a wait of a "holders never wait" holder.
STORE_IO = re.compile(
    r'\bSecItem(?:CopyMatching|Add|Update|Delete)\s*\('
    r'|\bsqlite3_(?:step|exec|prepare\w*|open\w*|close\w*|key\w*|rekey\w*)\s*\('
    r'|\bABAddressBook(?:CreateWithOptions|Save|CopyArrayOfAllPeople\w*|GetPersonCount|GetPersonWithRecordID'
    r'|AddRecord|RemoveRecord)\s*\('
    r'|\bABPerson(?:CopyArrayOfAllLinkedPeople|CopyImageData\w*|HasImageData)\s*\(')
# Blocking I/O: only counted inside a lock's critical section (rule 4).
BLOCKING_IO = re.compile(
    r'(?<![\w.>:])(?:send|sendto|recv|recvfrom|connect|accept|fwrite|fread|fflush|fsync|ioctl|stat'
    r'|getaddrinfo|SSL_read|SSL_write|SSL_connect|SSL_do_handshake|SSL_CTX_load_verify_locations)\s*\('
    r'|\b(?:writeToFile|writeToURL|dataWithContentsOfFile|contentsOfFile)\s*:'
    r'|\bWriteSample\s*\(|(?:->|\.)\s*Finalize\s*\(|' + STORE_IO.pattern)
PP_DIRECTIVE = re.compile(r'^\s*#\s*(if|ifdef|ifndef|elif|elifdef|elifndef|else|endif)\b')
DEFINE = re.compile(r'^[ \t]*#[ \t]*define[ \t]+([A-Za-z_]\w*)')
NOT_WRAPPER_NAMES = frozenset(['', 'if', 'while', 'for', 'switch', 'return', 'sizeof', 'main',
                               'extern', 'namespace', 'struct', 'class', 'union', 'enum'])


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


def preprocessor_arms(raw):
    """Per line (1-based index), the stack of #if arms the line sits in."""
    arms = [()]
    stack = []
    counter = 0
    for line in raw.split('\n'):
        m = PP_DIRECTIVE.match(line)
        if m:
            d = m.group(1)
            if d.startswith('if'):
                counter += 1
                stack.append((counter, 0))
            elif d == 'endif':
                if stack:
                    stack.pop()
            elif stack:
                stack[-1] = (stack[-1][0], stack[-1][1] + 1)
        arms.append(tuple(stack))
    return arms


def macros(raw):
    """(name, body) of every #define, continuations joined, comments blanked."""
    out = []
    lines = blank(raw).split('\n')
    i = 0
    while i < len(lines):
        m = DEFINE.match(lines[i])
        if m:
            body = [lines[i][m.end():]]
            while lines[i].rstrip().endswith('\\') and i + 1 < len(lines):
                i += 1
                body.append(lines[i])
            out.append((m.group(1), '\n'.join(body)))
        i += 1
    return out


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


def enclosing_start(code, pos):
    """Offset of the brace opening the innermost block that contains pos."""
    depth = 0
    i = pos
    while i > 0:
        i -= 1
        if code[i] == '}':
            depth += 1
        elif code[i] == '{':
            if depth == 0:
                return i
            depth -= 1
    return 0


CASTS = ('static_cast', 'dynamic_cast', 'reinterpret_cast', 'const_cast')


def _template_open(code, close):
    """Offset of the `<` opening the template argument list whose `>` is at close, or None
    when that `>` closes no such list: a comparison or shift (`x > y`, `a >> b`), anything
    with an operator or a statement boundary in it, or a cast, whose parenthesized operand
    is the object (`static_cast<std::mutex&>(mtx)` is `mtx`), not part of a name."""
    depth, j = 0, close
    while j >= 0:
        c = code[j]
        if c == '>':
            depth += 1
        elif c == '<':
            depth -= 1
            if depth == 0:
                break
        elif not (c.isalnum() or c in '_:,*& \t\n'):
            return None
        j -= 1
    name = re.search(r'([A-Za-z_]\w*)\s*$', code[max(j - 200, 0):max(j, 0)])
    if j < 0 or not name or name.group(1) in CASTS:
        return None
    return j


def _member_receiver(code, m):
    """The object of a C++ member call `mtx.lock()` / `p->unlock()` a LOCKS/UNLOCK match is
    part of, or None when the match is not one. Only a call with no arguments is: in
    `ops->unlock(&m)` the argument names the lock, and lock_target keys on it."""
    t = m.group(0)
    if t.rstrip().endswith('(') and not code[m.end():].lstrip().startswith(')'):
        return None
    k = len(t) - len(t.lstrip())
    if t[k:k + 1] in ('.', '-'):
        end = m.start() + k
    else:
        head = code[:m.start()].rstrip()
        if not (head.endswith('.') or head.endswith('->')) or head.endswith('...'):
            return None
        end = len(head) - (1 if head.endswith('.') else 2)
    # Spacing is free around every operator (`mtx .lock()`, `p -> q`), and `::` is part of a
    # name, so `A::mtx` and `B::mtx` stay two locks. A bracket group is part of the receiver
    # only when an operator follows it (`get().lock()`, `a[i].mu`, `((T*)p)->lock()`): one
    # followed by a name is a cast or a condition, as in `(void)mtx.lock()` or
    # `if (c) mtx.lock()`, and not part of the lock. Template arguments are part of a name
    # followed by `::` or a call (`Box<A>::get()`, `get<A>()`), so two instantiations differ.
    i = len(code[:end].rstrip())
    while i > 0:
        c = code[i - 1]
        if c.isalnum() or c == '_':
            i -= 1
        elif c == '.' or (c in '>:' and i > 1 and code[i - 2] == ('-' if c == '>' else ':')):
            i = len(code[:i - (1 if c == '.' else 2)].rstrip())
        elif c == '>' and (code[i:].lstrip()[:2] == '::' or code[i:].lstrip()[:1] == '('):
            j = _template_open(code, i - 1)
            if j is None:
                break
            i = j
        elif c in ')]' and code[i:].lstrip()[:1] in ('.', '-', '['):
            depth, j = 0, i - 1
            while j >= 0:
                depth += {')': 1, ']': 1, '(': -1, '[': -1}.get(code[j], 0)
                if depth == 0:
                    break
                j -= 1
            i = max(j, 0)
        elif c.isspace() and re.search(r'(?:[^.]\.|->|::)$', code[:i].rstrip()):
            i = len(code[:i].rstrip())
        else:
            break
    return code[i:end]


def lock_target(code, m):
    """The lock expression a LOCKS/UNLOCK match names, normalized, or '' when
    it cannot be told (then any unlock ends the section, as before)."""
    t = m.group(0)
    recv = _member_receiver(code, m)
    if recv is not None:
        return _lock_key(recv)
    if t.rstrip().endswith('('):
        depth, i = 1, m.end()
        while i < len(code) and depth:
            depth += {'(': 1, ')': -1}.get(code[i], 0)
            i += 1
        arg = code[m.end():i - 1]
        # Only the first argument names the lock: `pthread_mutex_timedlock(&m,
        # &deadline)` and the timed rwlock calls carry a timeout after it, and
        # keying on the whole list would never match the `unlock(&m)`.
        d, cut = 0, len(arg)
        for j, c in enumerate(arg):
            if c in '([{':
                d += 1
            elif c in ')]}':
                d -= 1
            elif c == ',' and d == 0:
                cut = j
                break
        arg = arg[:cut]
    else:
        # Objective-C `[obj lock]` / `[obj unlock]`: the receiver
        b = code.rfind('[', 0, m.start() + 1)
        words = code[b + 1:m.end()].split() if b >= 0 else []
        arg = words[0] if len(words) > 1 else ''
    return _lock_key(arg)


def _lock_key(expr):
    """A lock expression as a key: no spacing, address-of, casts' parens or derefs, and no
    `this->` or leading `::`, which name the same member or global as the bare name."""
    return re.sub(r'^(?:this(?:->|\.)|::)+', '', re.sub(r'[\s&()*]', '', expr))


CONTAINER_HEAD = re.compile(r'(?:\bextern\s*|\bnamespace(?:\s+[\w:]+)?\s*)$')
CLASS_HEAD = re.compile(r'\b(?:struct|class|union)\s+(?:\w+\s+)*?([A-Za-z_]\w*)\s*(?:final\s*)?(?::[^{};()]*)?$')


def functions(code, lo=0, hi=None, cls=None):
    """(name, body_start, body_end, class) for every function body.

    extern "C" {}, namespace {} and struct/class bodies are descended into, so
    each function inside them is a unit of its own (a C++ method also records
    its class, which makes an RAII guard whose constructor locks a blocking
    name)."""
    out = []
    i = lo
    n = len(code) if hi is None else hi
    while i < n:
        if code[i] == '{':
            end = matching_brace(code, i)
            head = code[max(0, i - 400):i]
            tail = head.rstrip()
            if CONTAINER_HEAD.search(tail):
                out += functions(code, i + 1, end, cls)
                i = end + 1
                continue
            mc = CLASS_HEAD.search(tail)
            if mc and '(' not in tail[mc.start():]:
                out += functions(code, i + 1, end, mc.group(1))
                i = end + 1
                continue
            m = re.search(r'([A-Za-z_~][A-Za-z0-9_]*)\s*\([^{};]*\)\s*(?:const\s*|noexcept\s*|override\s*)*(?::[^{};]*)?$', head)
            if m is None:
                m = re.search(r'([A-Za-z_][A-Za-z0-9_:]*)\s*$', tail)
            out.append((m.group(1) if m else '', i, end, cls))
            i = end + 1
        else:
            i += 1
    return out


def line_of(code, pos):
    return code.count('\n', 0, pos) + 1


def _name_re(names, classes=()):
    alts = []
    if names:
        alts.append(r'\b(?:' + '|'.join(sorted(map(re.escape, names))) + r')\s*\(')
    if classes:
        # an RAII guard declared as a local: `CritLock lk(&cs);`
        alts.append(r'\b(?:' + '|'.join(sorted(map(re.escape, classes))) + r')\s+[A-Za-z_]\w*\s*[({]')
    return re.compile('|'.join(alts)) if alts else None


def check_text(raw, path='<text>', helpers=frozenset(), entry_only=False, stats=None,
               wrappers=frozenset(), wrapper_classes=frozenset(), found_wrappers=None,
               java_macros=frozenset(), parking=frozenset(), found_parking=None,
               io_helpers=frozenset()):
    """Findings for one file. found_wrappers, when given, collects the names
    (functions, their classes, macros) that hold an unbracketed blocking call
    or lock with no reason, or with the reason `wrapper`. found_parking
    collects the functions that park with a plain (not _IF_ATTACHED) yield,
    or call a parking function outside any region."""
    code = blank_preprocessor(blank(raw))
    raw_lines = raw.split('\n')
    arms = preprocessor_arms(raw)
    findings = []
    helper_re = _name_re(helpers)
    wrap_re = _name_re(wrappers, wrapper_classes)
    park_re = _name_re(parking)
    io_re = _name_re(io_helpers)
    jmacro_re = re.compile(r'\b(?:' + '|'.join(sorted(map(re.escape, java_macros))) + r')\b') if java_macros else None

    def marker(ln, pat):
        return ln <= len(raw_lines) and pat.search(raw_lines[ln - 1]) is not None

    def add(pos, rule, msg):
        ln = line_of(code, pos)
        if rule == 1 and marker(ln, REASON):
            return
        if rule == 2 and marker(ln, PARKING):
            return
        findings.append((path, ln, rule, msg))

    if found_wrappers is not None:
        for name, body in macros(raw):
            if name.startswith(('CN1_YIELD_THREAD', 'CN1_RESUME_THREAD')):
                continue
            if BLOCKING.search(body) or LOCKS.search(body) or (wrap_re is not None and wrap_re.search(body)):
                found_wrappers.add((name, None))
    if found_parking is not None and park_re is not None:
        # `#define WAIT() waitIt()`: a call through the alias parks like the
        # call it expands to, so it gets the same rule-2 check.
        for name, body in macros(raw):
            if not name.startswith(('CN1_YIELD_THREAD', 'CN1_RESUME_THREAD')) and park_re.search(body):
                found_parking.add(name)

    for name, start, end, cls in functions(code):
        if entry_only and not NATIVE_ENTRY.match(name):
            continue
        body = code[start:end + 1]
        blocks = []
        for pat in (BLOCK_LITERAL, LAMBDA):
            for m in pat.finditer(body):
                if m.start() == 0:
                    continue
                b = m.end() - 1
                blocks.append((b, matching_brace(body, b)))
        blocks = sorted(set(blocks))

        def scope_of(p):
            best = None
            for s, e in blocks:
                if s < p < e and (best is None or s > best[0]):
                    best = (s, e)
            return best

        events = []
        macro_spans = []
        for m in YIELD.finditer(body):
            events.append((m.start(), 'yield', m.group(1)))
            macro_spans.append((m.start(), m.end()))
        for m in RESUME.finditer(body):
            events.append((m.start(), 'resume', m.group(1)))
            macro_spans.append((m.start(), m.end()))
        for m in BLOCKING.finditer(body):
            events.append((m.start(), 'block', m.group(0).strip()))
        locks = []
        for m in LOCKS.finditer(body):
            events.append((m.start(), 'lock', m.group(0).strip()))
            locks.append(m)
        if wrap_re is not None:
            for m in wrap_re.finditer(body):
                events.append((m.start(), 'wrap', m.group(0).rstrip('({ \t')))
        if park_re is not None:
            for m in park_re.finditer(body):
                if m.group(0).rstrip('( \t') != name:
                    events.append((m.start(), 'park', m.group(0).rstrip('( \t')))
        for m in EXIT.finditer(body):
            events.append((m.start(), 'exit', m.group(0)))
        ios = list(BLOCKING_IO.finditer(body))
        if io_re is not None:
            ios += [m for m in io_re.finditer(body) if m.group(0).rstrip('( \t') != name]
        for m in ios:
            events.append((m.start(), 'io', m.group(0)))
        for pat in (JAVA_STATE_FIXED, helper_re, jmacro_re):
            if pat is not None:
                for m in pat.finditer(body):
                    events.append((m.start(), 'java', m.group(0).rstrip('( \t')))
        for s, e in blocks:
            events.append((s, 'scope', (s, e)))
        events.sort(key=lambda e: e[0])
        open_spans = []  # (lo, hi) offsets in body that run parked
        parked_at = {}   # lock / io offset -> parked on the path that reaches it

        def unbracketed(gpos, kind, text):
            ln = line_of(code, gpos)
            if kind in ('block', 'wrap') and stats is not None:
                stats['blocking' if kind == 'block' else 'wrapped'] += 1
            if kind == 'lock' and stats is not None:
                stats['locks'] += 1
            if found_wrappers is not None and (not marker(ln, REASON) or marker(ln, WRAPPER_REASON)):
                found_wrappers.add((name, cls))
            if kind == 'lock' and holder_waits_reason(raw_lines[ln - 1] if ln <= len(raw_lines) else '') \
                    and not marker(ln, THREAD_REASON) and name not in wrappers:
                # A reason that says the holder waits is excluded from rule 5's "never wait"
                # claims (guard_claim) because it is why the acquirer parks. Taken unparked, it
                # is the opposite: the contender waits unparked behind a holder that blocks.
                # It stands only where the line also says this thread never runs Java (rule 6
                # verifies that) or the function is a wrapper (its callers are checked).
                add(gpos, 5, 'lock `%s` is taken unparked, but its reason says the holder blocks; a Java'
                    ' thread waiting here stalls the collector behind that holder -- park the acquirer'
                    ' with CN1_YIELD_THREAD, or say on the line that this thread never runs Java' % text)
            what = {'block': 'blocking call', 'lock': 'lock', 'wrap': 'call to blocking wrapper'}[kind]
            add(gpos, 1, '%s `%s` outside a CN1_YIELD_THREAD/CN1_RESUME_THREAD region' % (what, text))

        def check_pair(gpos, ytext, rtext, yline):
            if (ytext or None) != (rtext or None):
                add(gpos, 2, 'CN1_RESUME_THREAD%s does not match CN1_YIELD_THREAD%s (line %d)'
                    % ('_IF_ATTACHED(%s)' % rtext if rtext else '', '_IF_ATTACHED(%s)' % ytext if ytext else '', yline))
            rl = line_of(code, gpos)
            if arms[yline] != arms[rl] if rl < len(arms) and yline < len(arms) else False:
                add(gpos, 2, 'CN1_YIELD_THREAD (line %d) and its resume are in different preprocessor arms;'
                    ' write the region outside the conditional' % yline)

        def walk(scope, inherited, same_thread=False):
            """One scope: the function body (None) or a block literal / lambda.
            A block's yields and resumes pair among themselves; the enclosing
            region, if open where the block is written, stays open inside it."""
            lo, hi = scope if scope else (0, len(body))
            open_at = None
            open_text = None
            open_depth = 0
            closed_until = None  # a resume in a nested branch closes the region only to its block's end
            branch = None        # (resume pos, exited) for that nested resume
            for pos, kind, text in events:
                if not lo <= pos < hi or (scope and pos == lo and kind == 'scope'):
                    continue
                inner = scope_of(pos if kind != 'scope' else pos)
                if kind == 'scope':
                    parent = scope_of(pos)
                    if parent != scope:
                        continue
                elif inner != scope:
                    continue
                gpos = start + pos
                depth = body.count('{', lo, pos) - body.count('}', lo, pos)
                if closed_until is not None and pos > closed_until:
                    if not branch[1]:
                        add(start + branch[0], 2, 'CN1_RESUME_THREAD in a branch that does not leave the'
                            ' function; the code after the branch may run unparked or parked')
                    closed_until = None
                parked = inherited or (open_at is not None and closed_until is None)
                if kind in ('lock', 'io'):
                    parked_at[pos] = parked
                if kind == 'io':
                    continue
                if kind == 'scope':
                    # `[&](){ ... }();` runs right here, on this thread, so it
                    # inherits this path's parking state for rule 2 too; a
                    # block or lambda handed to another API runs elsewhere.
                    after = body[text[1] + 1:text[1] + 40].lstrip()
                    walk(text, parked, after.startswith('('))
                    continue
                if closed_until is not None and kind != 'yield':
                    if kind == 'resume':
                        add(gpos, 2, 'CN1_RESUME_THREAD with no CN1_YIELD_THREAD before it')
                    elif kind in ('block', 'lock', 'wrap'):
                        unbracketed(gpos, kind, text)
                    elif kind == 'exit':
                        branch = (branch[0], True)
                    elif kind == 'park' and scope is None and found_parking is not None:
                        found_parking.add(name)
                    elif kind == 'java' and inherited:
                        add(gpos, 3, '`%s` uses Java state while yielded' % text)
                    continue
                if kind == 'yield':
                    if closed_until is not None:
                        closed_until = None  # re-parked before the branch ends
                        open_spans.append((pos, pos))
                        continue
                    if open_at is not None:
                        add(gpos, 2, 'CN1_YIELD_THREAD while already yielded (line %d)' % line_of(code, start + open_at))
                    elif inherited and scope is not None and same_thread:
                        add(gpos, 2, 'CN1_YIELD_THREAD in an immediately invoked lambda while the caller'
                            ' is already yielded')
                    elif inherited and scope is not None:
                        pass  # a block runs on its own thread; its pair is its own
                    if not text and scope is None and found_parking is not None:
                        found_parking.add(name)
                    open_at = pos
                    open_text = text
                    open_depth = depth
                elif kind == 'resume':
                    if open_at is None:
                        if inherited and same_thread:
                            add(gpos, 2, 'CN1_RESUME_THREAD in an immediately invoked lambda resumes the'
                                ' caller before its own CN1_RESUME_THREAD')
                        else:
                            add(gpos, 2, 'CN1_RESUME_THREAD with no CN1_YIELD_THREAD before it')
                        continue
                    check_pair(gpos, open_text, text, line_of(code, start + open_at))
                    open_spans.append((open_at, pos))
                    if depth > open_depth:
                        closed_until = enclosing_end(body, pos)
                        branch = (pos, False)
                        continue
                    open_at = None
                elif kind in ('block', 'lock', 'wrap'):
                    if not parked:
                        unbracketed(gpos, kind, text)
                    elif stats is not None:
                        stats['blocking' if kind == 'block' else 'locks' if kind == 'lock' else 'wrapped'] += 1
                elif kind == 'park':
                    if parked:
                        add(gpos, 2, 'call to parking function `%s` while yielded; it yields again' % text)
                    elif scope is None and found_parking is not None:
                        found_parking.add(name)
                elif kind == 'exit':
                    if open_at is None:
                        continue
                    if text in ('break', 'continue') and depth > open_depth:
                        continue
                    add(gpos, 2, '`%s` leaves the function while yielded (yield at line %d)' % (text, line_of(code, start + open_at)))
                elif kind == 'java':
                    if any(a <= pos < b for a, b in macro_spans):
                        continue  # the macro's own argument names the state it parks
                    if parked:
                        add(gpos, 3, '`%s` uses Java state while yielded' % text)
            if open_at is not None and closed_until is not None:
                # The region was closed only inside a branch. The path that
                # skips the branch reaches the end still parked, unless the
                # branch is the final `else` of a chain and nothing follows.
                bstart = enclosing_start(body, branch[0])
                tail = body[closed_until + 1:hi].strip(' \t\n};')
                if tail or not re.search(r'\belse\s*$', body[:bstart]):
                    add(start + open_at, 2, 'CN1_YIELD_THREAD is resumed only in a branch (line %d); the path'
                        ' that skips it leaves %s still yielded'
                        % (line_of(code, start + branch[0]), 'this block' if scope else (name or 'this function')))
            if open_at is not None:
                if closed_until is None:
                    add(start + open_at, 2, 'CN1_YIELD_THREAD with no CN1_RESUME_THREAD in %s'
                        % ('this block' if scope else (name or 'this function')))
            if inherited and scope is not None:
                open_spans.append((lo, hi))

        is_c_fn = c_function_head(code, start, name)
        if found_parking is not None and not is_c_fn:
            found_parking.discard(name)
        walk(None, False)
        if found_parking is not None and not is_c_fn:
            found_parking.discard(name)

        # Rule 4: blocking I/O inside a lock's critical section that is not parked.
        # The section is rule 5's (lock_section): it ends at this lock's own unconditional
        # unlock, and an early exit's tail, which has released it, is not part of it.
        for m in locks:
            lp = m.start()
            _, sec_end, early = lock_section(body, m)
            for io in sorted(ios, key=lambda x: x.start()):
                if not m.end() <= io.start() < sec_end:
                    continue
                if any(a <= io.start() < z for a, z in early):
                    continue
                # parking judged on the I/O's own path, not by source-text span
                if parked_at.get(lp) and parked_at.get(io.start()):
                    continue
                findings.append((path, line_of(code, start + lp), 4,
                                 'lock `%s` is held across blocking I/O `%s` (line %d) on an unparked thread;'
                                 ' park acquirers with CN1_YIELD_THREAD_IF_ATTACHED or move the I/O out'
                                 % (m.group(0).strip(), io.group(0).strip(' (:'), line_of(code, start + io.start()))))
                break
    return findings


def c_function_head(code, start, name):
    """True when the body at start belongs to a C function `name(...)` (not an
    Objective-C method, whose last selector word is not a callable name, and
    not a macro-decorated or truncated head)."""
    if not name or name.isupper() or NATIVE_ENTRY.match(name):
        return False
    head = code[max(0, start - 2000):start]
    m = None
    for m in re.finditer(r'(?<![\w:])' + re.escape(name) + r'\s*\([^{};]*\)[^{};()]*$', head):
        pass
    if m is None:
        return False
    line = head[head.rfind('\n', 0, m.start()) + 1:m.start()].lstrip()
    return not line.startswith(('-', '+'))


def derive_java_macros(texts, helpers=frozenset()):
    """#define names whose body (transitively) uses Java state."""
    defs = []
    for raw in texts:
        defs += [(n, b) for n, b in macros(raw) if not n.startswith(('CN1_YIELD_THREAD', 'CN1_RESUME_THREAD'))]
    helper_re = _name_re(helpers)
    found = set()
    while True:
        mre = re.compile(r'\b(?:' + '|'.join(sorted(map(re.escape, found))) + r')\b') if found else None
        new = set(found)
        for n, b in defs:
            if n in new:
                continue
            if JAVA_STATE_FIXED.search(b) or (helper_re and helper_re.search(b)) or (mre and mre.search(b)):
                new.add(n)
        if new == found:
            return found
        found = new


# A call whose block or lambda argument runs later, on another thread.
ASYNC_CALL = re.compile(r'(?:\bdispatch_after\w*|\w*[Aa]sync\w*|\bperformSelectorInBackground\w*'
                        r'|\bdetachNewThread\w*|\bCreateThread|\b_beginthread\w*|\bpthread_create'
                        r'|\bstd::thread|\bthread)\s*\($')


def blank_deferred_bodies(body):
    """`body` with the bodies of lambdas and blocks that do not run during the
    call blanked: one stored in a variable that is never called in this body, or
    one handed to an asynchronous API. An immediately invoked lambda, a stored
    one that is called, and a block passed to a synchronous call (dispatch_sync,
    a sort comparator) still run here, so they stay."""
    spans = []
    for pat in (BLOCK_LITERAL, LAMBDA):
        for m in pat.finditer(body):
            if m.start() == 0:
                continue
            b = m.end() - 1
            e = matching_brace(body, b)
            if e is None or e <= b:
                continue
            if body[e + 1:e + 40].lstrip().startswith('('):
                continue  # invoked right here
            head = body[:m.start()].rstrip()
            v = re.search(r'([A-Za-z_]\w*)\s*(?:\[[^\]]*\])?\s*=$', head)
            if v:
                if re.search(r'\b%s\s*\(' % re.escape(v.group(1)), body[e + 1:]):
                    continue  # stored, then called in this body
                spans.append((b, e))
                continue
            # an argument: deferred when the innermost open call is asynchronous
            depth, k = 0, m.start() - 1
            while k >= 0:
                c = body[k]
                if c in ')]':
                    depth += 1
                elif c in '([':
                    if depth == 0:
                        break
                    depth -= 1
                elif c in ';{}' and depth == 0:
                    k = -1
                    break
                k -= 1
            if k >= 0 and body[k] == '(' and ASYNC_CALL.search(body[max(0, k - 60):k + 1]):
                spans.append((b, e))
    if not spans:
        return body
    out = list(body)
    for b, e in spans:
        for i in range(b + 1, e):
            if out[i] != '\n':
                out[i] = ' '
    return ''.join(out)


def derive_io_helpers(texts):
    """Function names whose body (transitively) does blocking I/O, so rule 4
    follows `lock; helper(); unlock` to the send the helper makes."""
    bodies = []
    for raw in texts:
        code = blank_preprocessor(blank(raw))
        for name, s, e, _ in functions(code):
            if name and ':' not in name and name not in NOT_WRAPPER_NAMES and c_function_head(code, s, name):
                bodies.append((name, blank_deferred_bodies(code[s:e + 1])))
    found = set()
    while True:
        rx = _name_re(found)
        new = set(found)
        for n, b in bodies:
            if n not in new and (BLOCKING_IO.search(b) or (rx is not None and any(
                    x.group(0).rstrip('( \t') != n for x in rx.finditer(b)))):
                new.add(n)
        if new == found:
            return found
        found = new


def derive_wrappers(sources, helpers=frozenset(), java_macros=frozenset()):
    """Iterate to a fixed point: (function names, class names, parking function names).

    sources: [(raw, entry_only)]."""
    names, classes, parks = set(), set(), set()
    while True:
        found = set()
        fpark = set()
        for raw, entry_only in sources:
            check_text(raw, helpers=helpers, entry_only=entry_only, wrappers=names,
                       wrapper_classes=classes, found_wrappers=found, java_macros=java_macros,
                       parking=parks, found_parking=fpark)
        n2 = set(names)
        c2 = set(classes)
        for name, cls in found:
            if name and ':' not in name and name not in NOT_WRAPPER_NAMES:
                n2.add(name)
            if cls:
                c2.add(cls)
        p2 = parks | {n for n in fpark if n and ':' not in n and n not in NOT_WRAPPER_NAMES}
        if n2 == names and c2 == classes and p2 == parks:
            return names, classes, parks
        names, classes, parks = n2, c2, p2



# ---------------------------------------------------------------------------
# Rules 5 and 6: an exemption's reason is checked, not trusted.
#
# `// cn1-blocking: X guards ...; holders never wait` on a lock claims that
# every critical section of that lock is short and never waits. A Java thread
# that contends for it waits UNPARKED (threadActive stays set), so one holder
# that waits -- or enters Java, which can reach a safepoint and wait for the
# collector, or allocate -- stalls the collector behind the contender. Rule 5
# finds every section holding the same lock (same lock expression, across the
# files of one port) and follows the calls it can resolve in the file: C
# functions, and Objective-C messages by their first selector word.
#
# `// cn1-blocking: ... main thread / never runs Java ...` claims the call is
# not reached from a Java thread. Rule 6 fails it when the function is a Java
# native entry, or is called (in the same file, not through a deferred block)
# from one.
GUARD_REASON = re.compile(r'//\s*cn1-blocking:.*\b(?:guards?|monitor|holders?|critical section)\b', re.I)
# A reason that says the holder DOES wait ("parked above; the holder blocks in send") is
# why the acquirer parks, the opposite of a "never wait" claim, and is not read as one.
HOLDER_WAITS = re.compile(r'\bholders?\s+(?:may\s+|can\s+)?(?:block|blocks|stat|stats)\b', re.I)
# A "never wait" claim that rests on the descriptor: the socket is in non-blocking mode,
# so a send/recv or an SSL call under the lock returns at once instead of waiting for the
# peer. Believed only in a file that puts descriptors in that mode (NONBLOCKING_MODE);
# file I/O under such a lock is still a wait.
NONBLOCKING_CLAIM = re.compile(r'\bnon-?blocking\s+(?:fd|descriptor|socket)s?\b', re.I)
NONBLOCKING_MODE = re.compile(r'\bO_NONBLOCK\b|\bFIONBIO\b')
SOCKET_IO = re.compile(r'(?:send|sendto|recv|recvfrom|connect|accept|SSL_read|SSL_write|SSL_connect'
                       r'|SSL_do_handshake)\s*\($')


def guard_claim(line):
    """True when a `// cn1-blocking:` reason claims a lock's holders never wait."""
    return bool(GUARD_REASON.search(line)) and not HOLDER_WAITS.search(line)


def holder_waits_reason(line):
    """True when the line's `// cn1-blocking:` reason says a holder of the lock waits."""
    m = REASON.search(line)
    return m is not None and HOLDER_WAITS.search(line, m.start()) is not None
THREAD_REASON = re.compile(r'//\s*cn1-blocking:.*(?:\bmain thread|\bnever r[au]ns? Java|\bnative[- ]only'
                           r'|\bnot a Java thread|\bonly (?:runs|reached) off a Java thread)', re.I)
OBJC_METHOD = re.compile(r'^[ \t]*[-+]\s*\([^)]*\)\s*([A-Za-z_]\w*)', re.M)
OBJC_SEND = re.compile(r'\[\s*(?:self|super|[A-Za-z_]\w*|\[[^\[\]]*\])\s+([A-Za-z_]\w*)\s*[:\]]')
C_CALL = re.compile(r'(?<![\w.>])([A-Za-z_]\w*)\s*\(')
# Waits UIKit / Metal / Foundation make on the caller's thread (rule 5 only;
# rule 1 already has the dispatch / semaphore / condition / sleep family).
UI_BLOCKING = re.compile(
    r'\bwaitUntil(?:Completed|Scheduled)\b|\bnextDrawable\b|\[\s*CATransaction\s+flush\s*\]'
    r'|\bwaitUntilDone\s*:\s*(?:YES|true)\b')


def lock_section(body, m):
    """(start, end, early) of the critical section the LOCKS match m opens in body.

    The section ends at an unlock of the same lock at the lock's own brace depth. An
    unlock nested deeper is an early exit (`if (e) { unlock(&m); return; }`): the code
    after the branch still holds the lock, so the section goes on, and `early` lists the
    (from, to) span of body from that unlock to the exit statement that ends its
    branch, which does not.
    An unlock call whose lock cannot be read (`cn1ScreenUnlocked()`) never ends a
    section whose lock can, and a conditional one (`if (y) unlock(&m);`) neither ends it
    nor opens an early exit: the lock may still be held after it."""
    g = m.group(0)
    if '@synchronized' in g:
        b = body.find('{', m.end())
        return m.end(), (matching_brace(body, b) if b >= 0 else len(body)), []
    if any(k in g for k in ('lock_guard', 'scoped_lock', 'unique_lock', 'shared_lock')):
        return m.end(), enclosing_end(body, m.start()), []
    target = lock_target(body, m)
    early = []
    for u in UNLOCK.finditer(body, m.end()):
        ut = lock_target(body, u)
        if target and ut != target:
            continue
        if _conditional(body, u.start()):
            continue
        if body.count('{', m.end(), u.start()) > body.count('}', m.end(), u.start()):
            early.append((u.start(), _early_exit_end(body, u.end(), enclosing_end(body, u.start()))))
            continue
        return m.end(), u.start(), early
    return m.end(), enclosing_end(body, m.start()), early


TAIL_END = re.compile(EXIT.pattern + r'|\bcase\b|\bdefault\s*:|\b[A-Za-z_]\w*\s*:(?!:)')
COND_HEAD = re.compile(r'\s*(?:(?:case\b.*?[^:]|default|[A-Za-z_]\w*)\s*:(?!:)\s*)*(?:(if|while|for|switch)\s*\(|else\b)')


# _operand_block, _statement_begin and _conditional decide whether an unlock always runs,
# and they do it by scanning text, not by parsing C, C++ or Objective-C. They have known
# limits, and the two directions of failure differ:
# - Failing closed (a conditional verdict for an unlock that always runs) keeps a section
#   open too long. That shows up as a finding on the full-tree run, so it cannot pass
#   unnoticed.
# - Failing open (an unconditional verdict for a guarded unlock) ends a section early, and
#   nothing reports it. The known cases are block and lambda spellings this tree does not
#   use: a specifier or return type outside the words below, or a block operand reached
#   through a macro. The self-tests pin the spellings the tree does use.
# On iOS, scripts/check-ios-native-blocking-ir.py reads the compiled IR and is
# authoritative. This gate is the fast, every-port first line, and when the two disagree
# the IR gate is right.
FOR_HEAD = re.compile(r'\bfor\s*$')
# What precedes the `{` of a statement's body; any other block is an operand.
STMT_BLOCK_WORD = re.compile(r'(?:\b(?:else|do|try|__try|__finally)|@try|@finally|@autoreleasepool)\s*$')
# Words that put an expression, not a statement's body, after a parenthesized group: an
# expression keyword before a compound literal (`else (P){0}.x`), or a specifier between a
# lambda's parameters and its body (`[]() noexcept(true) {`, `-> decltype(auto) {`).
OPERAND_WORDS = frozenset((
    'return', 'sizeof', 'alignof', '_Alignof', 'else', 'do', 'case', 'throw', 'co_await',
    'co_yield', 'co_return', 'noexcept', 'decltype', '__attribute__', '__declspec', 'alignas',
    '_Alignas', 'typeof', '__typeof', '__typeof__'))


def _block_open(body, close):
    """Offset of the `{` that the `}` at close matches."""
    depth, j = 0, close
    while j >= 0:
        depth += {'}': 1, '{': -1}.get(body[j], 0)
        if depth == 0:
            return j
        j -= 1
    return 0


def _operand_block(body, open_):
    """Whether the block opened at open_ is an operand -- a block literal (`^{`,
    `^(int a) {`), a lambda (`[&]{`, `](int a) {`), a compound literal or initializer
    (`(T){0}`, `= {`), `i{0}` -- rather than a statement's body (`if (c) {`, `else {`,
    `do {`, a bare block after `;`, `FOREACH(x) {`). Decided by what precedes the brace,
    because what follows a statement's body can be anything a statement starts with:
    `*p = 0`, `--n`. After a parenthesized group, a name before it makes the block a
    statement's body -- `if`, `catch`, `@synchronized`, `if constexpr`, a loop macro --
    since no expression puts a block literal after a call; `^(int a) {`, `](int a) {`
    and `= (T){0}` have none, a specifier (`noexcept(true)`) or an expression keyword
    (`else (P){0}`) is not one, and `^ BOOL (id o) {` / `^ unsigned int (void) {` /
    `^NSString * _Nullable (id o) {` name a block's return type."""
    k = open_ - 1
    while k >= 0 and body[k].isspace():
        k -= 1
    if k < 0 or body[k] in ';{}:':
        return False
    if body[k] == ')':
        depth, o = 0, k
        while o >= 0:
            depth += {')': 1, '(': -1}.get(body[o], 0)
            if depth == 0:
                break
            o -= 1
        w = o - 1
        while w >= 0 and body[w].isspace():
            w -= 1
        e = w + 1
        while w >= 0 and (body[w].isalnum() or body[w] in '_@'):
            w -= 1
        word = body[w + 1:e]
        if o < 0 or not word or word[0].isdigit() or word in OPERAND_WORDS:
            return True
        # A statement keyword, a loop macro, or the last word of a block literal's return
        # type: walk back over the rest of the type looking for the caret.
        angle, lim = 0, max(0, w - 160)
        while w >= lim:
            ch = body[w]
            if ch == '>':
                angle += 1
            elif ch == '<' and angle:
                angle -= 1
            elif not (ch.isalnum() or ch in '_@*&: \t\n' or (ch == ',' and angle)):
                break
            w -= 1
        return w >= 0 and body[w] == '^'
    return not STMT_BLOCK_WORD.search(body, max(0, k - 20), k + 1)


def _statement_begin(body, pos):
    """Where the statement holding pos begins: after the brace that opens its block or
    closes the one before, else after the `;` before it. A `;` inside parentheses
    separates a for header's clauses, which the scan learns only on reaching the `(`;
    a header has two, so a third at one level means the first ended a statement. A block
    literal or lambda body that is an operand (`x && f(^{ a; }, unlock(&m))`) is part of
    the statement, not where it begins, and so is one inside a for header."""
    depth = low = 0
    semis = []
    j = pos - 1
    while j >= 0:
        c = body[j]
        if c in ')]':
            depth += 1
        elif c in '([':
            depth -= 1
            if depth < low:
                low, semis = depth, []
        elif depth == low:
            if c == '}':
                o = _block_open(body, j)
                if not _operand_block(body, o):
                    return j + 1
                j = o
            elif c == '{':
                return j + 1
            elif c == ';':
                semis.append(j)
                if len(semis) == 3:
                    return semis[0] + 1
        j -= 1
    return 0


def _conditional(body, pos):
    """Whether the code at pos runs only on a condition: the body of an `if`/`else`/`while`/
    `for` with no braces of its own, an operand behind `&&`, `||` or `?` at any level of
    the expression holding it (`if (x && unlock(&m) == 0)`, `f(c ? unlock(&m) : 0)`,
    `c ? a, unlock(&m) : 0`), or a `for` loop's increment. Not a condition itself,
    `if (pthread_mutex_unlock(&m) != 0)`, and not an operand after a comma that ends the
    guard: `v = a ? b : c, unlock(&m);` always unlocks."""
    start = _statement_begin(body, pos)
    # One entry per group still open at pos:
    # [behind && or ||, `?` still open, behind a closed `?:`, `;` count, is a for header].
    levels = [[False, 0, False, 0, False]]
    i = start
    while i < pos:
        c = body[i]
        lv = levels[-1]
        if c == '{':
            i = min(matching_brace(body, i), pos)
        elif c in '([':
            levels.append([False, 0, False, 0,
                           c == '(' and FOR_HEAD.search(body, max(start, i - 40), i) is not None])
        elif c in ')]':
            if len(levels) > 1:
                levels.pop()
        elif c == ';':
            if len(levels) == 1:
                start = i + 1
            lv[0], lv[1], lv[2] = False, 0, False
            lv[3] += 1
        elif c == ',':
            # A comma inside an open `?`'s middle operand is still guarded by it.
            lv[0] = lv[2] = False
        elif c == '?':
            lv[1] += 1
        elif c == ':' and body[i + 1:i + 2] != ':' and body[i - 1:i] != ':':
            if lv[1]:
                lv[1] -= 1
                lv[2] = True
            else:
                # A colon closing no `?` ends the expression before it: an ObjC selector
                # part (`[o a:c ? x : y b:unlock(&m)]`), a label, a range-for.
                lv[0] = lv[2] = False
        elif body.startswith('&&', i) or body.startswith('||', i):
            lv[0] = True
            i += 1
        i += 1
    if any(a or q or k for a, q, k, _, _ in levels) or any(f and n >= 2 for _, _, _, n, f in levels):
        return True
    head = body[start:pos]
    k = COND_HEAD.match(head)
    if not k:
        return False
    if not k.group(1):
        return True
    # Past the condition's closing paren is the body; inside it, the guards above decided.
    depth = 0
    for c in head[k.end() - 1:]:
        depth += {'(': 1, ')': -1}.get(c, 0)
        if depth == 0:
            return True
    return False


def _statement_start(body, pos):
    """Whether the token at pos begins a statement: after `;`, a brace, or a label's colon
    (not `::`). `if (x) return;`, `else break;` and `for (;;) break;` do not."""
    j = pos - 1
    while j >= 0 and body[j].isspace():
        j -= 1
    return j < 0 or body[j] in ';{}' or (body[j] == ':' and (j == 0 or body[j - 1] != ':'))


def _early_exit_end(body, pos, limit):
    """Where the tail of an early exit that unlocked at pos ends: after the first exit
    statement at the unlock's own depth (`return`, `goto`, `break`...), or at the next label
    there (`case`, `default`, a goto target), whichever comes first, else at limit, the end
    of its block. A label can be reached with the lock held.
    Not simply the block: in a switch that block holds every later `case`, which still holds
    the lock when it is entered directly, fallen into or not. Only an exit that is a
    statement of its own counts: a conditional `if (x) return;` is not where the branch
    ends."""
    for x in TAIL_END.finditer(body, pos, limit):
        if body.count('{', pos, x.start()) != body.count('}', pos, x.start()):
            continue
        if not _statement_start(body, x.start()):
            continue
        if not EXIT.match(body, x.start()):
            # `completion:` after a block argument (`animations:^{ ... }\n completion:`)
            # starts a line after a brace like a label does, but sits inside the message.
            if any(body.count(o, pos, x.start()) > body.count(z, pos, x.start()) for o, z in ('[]', '()')):
                continue
            return x.start()
        semi = body.find(';', x.end(), limit)
        return semi + 1 if semi >= 0 else limit
    return limit


def section_text(body, m):
    """The text of the section m opens, with each early exit's tail blanked (lines kept)."""
    s, e, early = lock_section(body, m)
    out = list(body[s:e])
    for a, z in early:
        for i in range(max(a, s), min(z, e)):
            if out[i - s] != '\n':
                out[i - s] = ' '
    return ''.join(out)


def section_target(body, m):
    """The lock expression, whitespace removed; `@synchronized(x)` keys on x."""
    if '@synchronized' in m.group(0):
        i, depth = m.end(), 1
        while i < len(body) and depth:
            depth += {'(': 1, ')': -1}.get(body[i], 0)
            i += 1
        return re.sub(r'\s+', '', body[m.end():i - 1])
    return lock_target(body, m)


def _file_index(code, fns, kinds=('c', 'objc')):
    """name -> [deferred-blanked body] for the C functions ('c') and Objective-C
    methods ('objc', keyed by the first selector word) of one file."""
    idx = {}
    for name, s, e, _ in fns:
        mh = None
        for mm in OBJC_METHOD.finditer(code, max(0, s - 400), s):
            mh = mm
        if mh is not None and not re.search(r'[{};]', code[mh.end():s]):
            if 'objc' not in kinds:
                continue
            key = mh.group(1)
        elif name and c_function_head(code, s, name):
            if 'c' not in kinds:
                continue
            # A definition of a primitive the gate already classifies by name is an
            # emulation of it -- the runtime's Windows pthread layer (cn1_win_compat.c)
            # defines pthread_mutex_lock and pthread_cond_wait over SRW locks. A call to one
            # is judged as that primitive; following it into the emulation would read a
            # condition wait as a wait under the caller's own lock.
            if LOCKS.match(name + '(') or BLOCKING.match(name + '('):
                continue
            key = name
        else:
            continue
        idx.setdefault(key, []).append(blank_deferred_bodies(code[s:e + 1]))
    return idx


SYNC_BLOCK_CALL = re.compile(r'(?:\bdispatch_(?:barrier_)?sync\w*|\bcn1RunSync\w*|\benumerate\w*|\bsort\w*'
                             r'|\bindexOfObject\w*|\bfilter\w*)\s*[(:]\s*(?:[^;{}]*[,:]\s*)?$')


def blank_section_blocks(text, all_blocks=False):
    """text with every block literal / lambda body blanked unless it is handed
    to a call that runs it before returning: a block given to NSNotificationCenter,
    a completion handler or a timer runs later, after the lock is released."""
    out = list(text)
    for pat in (BLOCK_LITERAL, LAMBDA):
        for m in pat.finditer(text):
            b = m.end() - 1
            e = matching_brace(text, b)
            if e is None or e <= b or text[e + 1:e + 40].lstrip().startswith('('):
                continue
            if not all_blocks and SYNC_BLOCK_CALL.search(text[max(0, m.start() - 200):m.start()]):
                continue
            for i in range(b + 1, e):
                if out[i] != '\n':
                    out[i] = ' '
    return ''.join(out)


def _cond_wait_on(m, text, own_target, sync=False):
    """A condition wait on the held lock releases it while waiting.

    sync: the held lock is an @synchronized (objc_sync) one. `[c wait]` releases
    only the NSCondition's own mutex -- the one `[c lock]` takes -- never an
    objc_sync lock on the same object, so inside @synchronized(c) it waits holding it."""
    g = m.group(0)
    if 'pthread_cond_' in g:
        args = text[m.end():text.find(')', m.end())].split(',')
        return len(args) > 1 and re.sub(r'[\s&()*]', '', args[1]) == own_target
    # Only an Objective-C `[cond wait]` / `[cond waitUntilDate:...]` send, and only
    # when the `[` found is the one enclosing the match: a C call such as
    # dispatch_semaphore_wait( never releases the lock, and an earlier, already
    # closed `[self foo]` must not be read as the wait's receiver.
    sel = g.strip()
    if sync or sel.endswith('(') or not (sel.startswith('waitUntilDate') or re.match(r'wait\s*\]$', sel)):
        return False
    b = text.rfind('[', 0, m.start() + 1)
    if b < 0 or ']' in text[b:m.start()]:
        return False
    words = text[b + 1:m.end()].split()
    return bool(words) and words[0] == own_target


# Collector calls a holder may make, passing the collector's thread state: they never run
# Java. gcMarkObject claims a mark bit and pushes onto the mark worklist. The debugger's root
# pass (cn1_debugger_mark_issued_roots) calls it under its table lock when it cannot allocate
# a copy, on the collector thread with no local mark buffer, where the push takes no lock
# (gcMarkWorklistPush); a parallel worker or an assisting mutator flushes its buffer under
# gcMarkWorklistMutex, whose holders only copy entries and broadcast. Only the name and the
# thread-state argument are excused: anything else in the call is still checked, a call made
# inside it or a `threadStateData->field` read alike, as it would be anywhere under a lock. Excusing
# the whole call would hide whatever its other arguments call. The IR gate
# excuses the collector the same way (COLLECTOR_ENTRIES in check-ios-native-blocking-ir.py).
COLLECTOR_CALLS = re.compile(r'\bgcMarkObject\s*\(')


def _blank_call_heads(text, pat):
    """text with each call pat matches blanked through its first argument (lines kept)."""
    out = list(text)
    for m in pat.finditer(text):
        i, depth = m.end(), 1
        while i < len(text) and depth:
            c = text[i]
            if c in '([{':
                depth += 1
            elif c in ')]}':
                depth -= 1
            elif c == ',' and depth == 1:
                break
            i += 1
        for k in range(m.start(), i):
            if out[k] != '\n':
                out[k] = ' '
    return ''.join(out)


def _hazard(text, own_target, pats, idx, seen, depth, lock_ok=None, sync=False, nonblocking=False):
    """A description of the first thing in text that waits or enters Java.
    lock_ok(target) says whether a nested lock is itself verified clean; sync,
    whether the held lock is @synchronized (see _cond_wait_on); nonblocking, whether
    the lock's claim rests on a non-blocking descriptor (NONBLOCKING_CLAIM)."""
    helper_re, jmacro_re, wrap_re = pats
    text = _blank_call_heads(text, COLLECTOR_CALLS)
    # BLOCKING_IO, not STORE_IO alone (it includes it): a socket read or a file write
    # is as much a wait for a "never wait" holder as a keychain query, and rule 4
    # already counts all of it as blocking I/O inside a section.
    for pat in (BLOCKING, UI_BLOCKING, BLOCKING_IO):
        for m in pat.finditer(text):
            if nonblocking and pat is BLOCKING_IO and SOCKET_IO.match(m.group(0)):
                continue
            if not _cond_wait_on(m, text, own_target, sync):
                return 'blocks on `%s`' % m.group(0).strip(' (:]')
    for m in LOCKS.finditer(text):
        t = section_target(text, m)
        if t != own_target and not (lock_ok is not None and lock_ok(t)):
            return 'takes another lock `%s` whose holders are not verified' % m.group(0).strip(' (')
    for pat in (JAVA_STATE_FIXED, helper_re, jmacro_re):
        m = pat.search(text) if pat is not None else None
        if m:
            return 'enters Java `%s`' % m.group(0).strip(' (')
    m = wrap_re.search(text) if wrap_re is not None else None
    if m:
        return 'calls blocking wrapper `%s`' % m.group(0).strip(' ({')
    # No depth limit: `seen` expands each function once per question, which bounds the walk,
    # and a limit would pass a holder whose wait is one call deeper than it.
    for c in [x.group(1) for x in OBJC_SEND.finditer(text)] + [x.group(1) for x in C_CALL.finditer(text)]:
        if c in seen or c not in idx:
            continue
        seen.add(c)
        for b in idx[c]:
            h = _hazard(b, own_target, pats, idx, seen, depth + 1, lock_ok, sync, nonblocking)
            if h:
                return '%s (via `%s`)' % (h, c)
    return None


def _objc_method(code, s):
    """True when the body starting at s is an Objective-C method's."""
    mh = None
    for mm in OBJC_METHOD.finditer(code, max(0, s - 400), s):
        mh = mm
    return mh is not None and not re.search(r'[{};]', code[mh.end():s])


def _tree(path):
    """The source tree (a port's natives, the runtime) a path belongs to; C names are global within it."""
    return next((d for d in PORT_DIRS + [RUNTIME_DIR] if path.startswith(d + '/')), '')


def _entry_reachable(files):
    """name -> the Java native entry that reaches it, over [(code, fns)] of one tree.

    C calls are followed across the files of the tree (a "main thread only" helper
    in one file called by an entry in another is checked), not through a deferred
    block. Objective-C sends are not followed: a selector's first word (init, start,
    close) is shared by unrelated classes, so a claim in an iOS method is left to
    scripts/check-ios-native-blocking-ir.py, which resolves sends and ignores the
    claim comments altogether."""
    bodies = {}
    for code, fns in files:
        for name, s, e, _ in fns:
            if name and ':' not in name and name not in NOT_WRAPPER_NAMES:
                # every block is blanked: one handed to dispatch_sync / cn1RunSyncOnMainQueue
                # runs on the queue it is sent to, which is what the claim is about
                bodies.setdefault(name, []).append(blank_section_blocks(blank_deferred_bodies(code[s:e + 1]), True))
    reach = {n: n for n in bodies if NATIVE_ENTRY.match(n)}
    todo = list(reach)
    while todo:
        n = todo.pop()
        for b in bodies[n]:
            for m in C_CALL.finditer(b):
                c = m.group(1)
                if c in bodies and c not in reach:
                    reach[c] = reach[n]
                    todo.append(c)
    return reach


def exemption_findings(texts, helpers=frozenset(), java_macros=frozenset(), wrappers=frozenset(),
                       wrapper_classes=frozenset()):
    """Rules 5 and 6 as main() runs them, over every scanned {path: raw text}. The runtime's own
    lock sections are not judged, but its functions are indexed: a port holder that calls a
    runtime helper which waits is followed into it. The self-test goes through here too, so the
    split is what it tests, not a call that hands verify_exemptions both trees itself."""
    port = {p: t for p, t in texts.items() if not p.startswith(RUNTIME_DIR)}
    runtime = {p: t for p, t in texts.items() if p.startswith(RUNTIME_DIR)}
    return verify_exemptions(port, helpers, java_macros, wrappers, wrapper_classes, index_texts=runtime)


def verify_exemptions(texts, helpers=frozenset(), java_macros=frozenset(), wrappers=frozenset(),
                      wrapper_classes=frozenset(), index_texts=None):
    """Rule 5 and rule 6 findings over {path: raw text}. index_texts ({path: raw text}) is read
    only to follow a holder into a function defined there; its own sections are not checked."""
    jmacro_re = re.compile(r'\b(?:' + '|'.join(sorted(map(re.escape, java_macros))) + r')\b') if java_macros else None
    pats = (_name_re(helpers), jmacro_re, _name_re(wrappers, wrapper_classes))
    # (target, path, line, exempt, section text, file index, @synchronized, tree, non-blocking claim)
    sections = []
    findings = []
    parsed = {path: (blank_preprocessor(blank(raw)), raw.split('\n')) for path, raw in texts.items()}
    parsed = {path: (code, lines, functions(code)) for path, (code, lines) in parsed.items()}
    trees = {}
    for path, (code, _lines, fns) in parsed.items():
        trees.setdefault(_tree(path), []).append((code, fns))
    for path, raw in (index_texts or {}).items():
        if path not in parsed:
            code = blank_preprocessor(blank(raw))
            trees.setdefault(_tree(path), []).append((code, functions(code)))
    reaches = {}
    tree_index = {}
    for path, (code, raw_lines, fns) in parsed.items():
        idx = None
        for name, start, end, cls in fns:
            body = code[start:end + 1]
            deferred = None
            for m in list(LOCKS.finditer(body)) + list(BLOCKING.finditer(body)):
                ln = line_of(code, start + m.start())
                line = raw_lines[ln - 1] if ln <= len(raw_lines) else ''
                if WRAPPER_REASON.search(line):
                    continue
                if LOCKS.match(body, m.start()):
                    if idx is None:
                        # This file's functions and methods, plus the C functions of every file
                        # of the tree: C names are global within it, so a holder that calls a
                        # blocking helper defined in another file is followed there. Objective-C
                        # sends stay within the file: a first selector word such as `init`
                        # names a method of nearly every class in the tree.
                        # A port is linked with the runtime, so its holders are followed there too.
                        tree = _tree(path)
                        if tree not in tree_index:
                            tree_index[tree] = {}
                            linked = trees[tree] + (trees.get(RUNTIME_DIR, []) if tree and tree != RUNTIME_DIR else [])
                            for tcode, tfns in linked:
                                for k, v in _file_index(tcode, tfns, ('c',)).items():
                                    tree_index[tree].setdefault(k, []).extend(v)
                        idx = {k: list(v) for k, v in tree_index[tree].items()}
                        for k, v in _file_index(code, fns, ('objc',)).items():
                            idx.setdefault(k, []).extend(v)
                    sections.append((section_target(body, m), path, ln, guard_claim(line),
                                     blank_section_blocks(blank_deferred_bodies(section_text(body, m))), idx,
                                     '@synchronized' in m.group(0), _tree(path),
                                     guard_claim(line) and bool(NONBLOCKING_CLAIM.search(line))
                                     and bool(NONBLOCKING_MODE.search(code))))
                if not THREAD_REASON.search(line) or guard_claim(line):
                    continue
                if deferred is None:
                    deferred = blank_deferred_bodies(body)
                if deferred[m.start():m.end()] != body[m.start():m.end()]:
                    continue  # inside a block that runs on another queue
                if _objc_method(code, start):
                    # Sends are not followed (see _entry_reachable), so the claim cannot be checked here.
                    findings.append((path, ln, 6, '`%s` is excused as off the Java threads inside an Objective-C'
                                     ' method; which threads send it cannot be verified across files here -- use'
                                     ' the IR gate (check-ios-native-blocking-ir.py): park the wait, or move it'
                                     ' into a C function whose callers this gate can follow'
                                     % m.group(0).strip(' (')))
                    continue
                tree = _tree(path)
                if tree not in reaches:
                    reaches[tree] = _entry_reachable(trees[tree])
                reach = reaches[tree]
                if name in reach:
                    findings.append((path, ln, 6, '`%s` is excused as off the Java threads, but `%s` is'
                                     ' reached from Java native entry `%s` without a dispatch to another queue'
                                     % (m.group(0).strip(' ('), name, reach[name])))
    # One lock is one expression within one port: the ports are separate programs, so
    # `s->lock` in the Linux camera and in the Windows one are two locks, and a claim made
    # for one is not a claim about the other. (The runtime's own sections are not judged
    # here, see exemption_findings, so no lock is shared with it.)
    def holders(t, tree):
        return [x for x in sections if x[0] == t and x[7] == tree]

    def exempt(t, tree):
        return bool(t) and any(x[3] for x in holders(t, tree))

    def nonblocking(t, tree, path):
        """Whether a holder in `path` may count its socket and TLS calls as non-blocking.

        The evidence is a file's: a claim on one of its holders, in a file that sets the
        mode. It covers the holders in that file and no other -- a holder elsewhere that
        takes the same lock calls recv() on a descriptor nothing here says anything about.
        Per file rather than per holder because the mode evidence is per file anyway
        (NONBLOCKING_MODE is searched in the file's text, not traced to a descriptor), and
        the holders of one lock in one file serve that file's connections:
        cn1_backend_tls.c takes one lock in four functions around one non-blocking
        connection, and a claim on each line would repeat the same evidence four times."""
        return any(x[8] for x in holders(t, tree) if x[1] == path)

    verdict = {}

    def lock_ok_in(tree):
        def lock_ok(t):
            """A nested lock is fine when it is itself excused and every holder is clean."""
            if not exempt(t, tree):
                return False
            if (tree, t) not in verdict:
                verdict[(tree, t)] = True  # assume clean while deciding (lock cycles)
                verdict[(tree, t)] = not any(
                    _hazard(x[4], t, pats, x[5], set(), 0, lock_ok_in(x[7]), x[6], nonblocking(t, tree, x[1]))
                    for x in holders(t, tree))
            return verdict[(tree, t)]
        return lock_ok

    for t, path, ln, ex, text, idx, sync, tree, _nb in sections:
        if not exempt(t, tree):
            continue
        h = _hazard(text, t, pats, idx, set(), 0, lock_ok_in(tree), sync, nonblocking(t, tree, path))
        if h:
            findings.append((path, ln, 5, 'lock `%s` is excused as "holders never wait", but this holder %s'
                             ' while holding it; a Java thread contending for the lock waits unparked and'
                             ' stalls the collector' % (t, h)))
    return findings


# Rule 7: a fault handler resumes a parked loop before it builds a Java exception.
# Every runtime throw path already does (THROW_NULL_POINTER_EXCEPTION,
# cn1ThrowNullPointerHere, throwException itself), but a port's own handler builds the
# exception BEFORE throwException can resume, and on iOS and Linux the port's handler is
# the one installed last, replacing the runtime's cn1FaultHandler.
# The signal number may be any expression (`signal(sigs[i], h)`), the handler may be cast
# (`(sighandler_t)h`, `(void (*)(int))h`), and a sigaction field may be set in a designated
# initializer (`{ .sa_sigaction = h, ... }`). A positional initializer of struct sigaction
# is not recognized; nothing in the tree writes one.
_HANDLER_CAST = r'(?:\(\s*(?:\w+\s*\**|\w+\s*\(\s*\*\s*\)\s*\([^()]*\))\s*\)\s*)?'
SIGNAL_INSTALL = re.compile(r'\bsignal\s*\(\s*[^,()]+(?:\([^()]*\)[^,()]*)*,\s*' + _HANDLER_CAST
                            + r'&?\s*([A-Za-z_]\w*)\s*\)'
                            r'|\bsa_(?:sigaction|handler)\s*=\s*' + _HANDLER_CAST
                            + r'&?\s*([A-Za-z_]\w*)\s*[;,}]')
JAVA_OBJECT_NEW = re.compile(r'\b__NEW_INSTANCE_\w+\s*\(')
LOOP_UNPARK = re.compile(r'\bCN1_LOOP_UNPARK_IF_PARKED\s*\(|\bcn1LoopResumeSlow\s*\(')


def fault_handler_findings(raw, path='<text>'):
    """Rule 7 for one file: a signal handler that builds a Java object before it resumes."""
    if SIGNAL_INSTALL.search(raw) is None:
        return []   # blanking only removes text, so a file with no install in it raw has none
    code = blank_preprocessor(blank(raw))
    handlers = {m.group(1) or m.group(2) for m in SIGNAL_INSTALL.finditer(code)} - {'SIG_DFL', 'SIG_IGN'}
    out = []
    for name, s, e, _ in (functions(code) if handlers else ()):
        if name not in handlers:
            continue
        body = code[s:e]
        m = JAVA_OBJECT_NEW.search(body)
        u = LOOP_UNPARK.search(body)
        if m is not None and (u is None or u.start() > m.start()):
            out.append((path, line_of(code, s + m.start()), 7,
                        'signal handler %s builds a Java object before CN1_LOOP_UNPARK_IF_PARKED: a fault inside'
                        ' a parked loop would run its class initializer and allocate while the collector holds'
                        ' the thread as stopped' % name))
    return out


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
    ('rule 2: nested yield', 2,
     'void f(void) { CN1_YIELD_THREAD; CN1_YIELD_THREAD; usleep(1); CN1_RESUME_THREAD; CN1_RESUME_THREAD; }'),
    ('rule 2: _IF_ATTACHED variable mismatch', 2,
     'void f(void) { CN1_YIELD_THREAD_IF_ATTACHED(a); usleep(1); CN1_RESUME_THREAD_IF_ATTACHED(b); }'),
    ('rule 2: _IF_ATTACHED yield closed by a plain resume', 2,
     'void f(void) { CN1_YIELD_THREAD_IF_ATTACHED(a); usleep(1); CN1_RESUME_THREAD; }'),
    ('rule 1: multi-line call', 1,
     'void f(void) {\n  dispatch_sync(\n    dispatch_get_main_queue(),\n    ^{ x(); });\n}'),
    ('rule 1: function wrapper hiding dispatch_sync', 1,
     'static void runSync(void (^b)(void)) {\n  dispatch_sync(q, b); // cn1-blocking: wrapper; callers are checked\n}\n'
     'void g(void) { runSync(^{ x(); }); }'),
    ('rule 1: unreasoned helper makes its caller a finding too', 1,
     'static void h1(void) { pthread_join(t, 0); }\nstatic void h2(void) { h1(); }\n'
     'void g(void) { CN1_YIELD_THREAD; h1(); CN1_RESUME_THREAD; h2(); }'),
    ('rule 1: macro wrapper hiding dispatch_sync', 1,
     '#define RUN_SYNC(b) \\\n    dispatch_sync(dispatch_get_main_queue(), b)\nvoid g(void) { RUN_SYNC(^{ x(); }); }'),
    ('rule 1: RAII guard whose constructor locks', 1,
     'struct Guard { CRITICAL_SECTION* c; Guard(CRITICAL_SECTION* x) : c(x) { EnterCriticalSection(c); // cn1-blocking: wrapper; callers are checked\n } };\n'
     'void g(void) { Guard lk(&cs); }'),
    ('rule 3: a reason comment does not excuse Java state', 3,
     'void f(CODENAME_ONE_THREAD_STATE) { CN1_YIELD_THREAD;\n g(threadStateData); // cn1-blocking: trust me\n CN1_RESUME_THREAD; }'),
    ('rule 2: a cn1-blocking reason does not excuse rule 2', 2,
     'void f(void) { CN1_YIELD_THREAD; // cn1-blocking: trust me\n usleep(1); }'),
    ('rule 2: yield and resume in different #if arms', 2,
     'void f(void) {\n#ifdef A\n  CN1_YIELD_THREAD;\n#else\n  CN1_YIELD_THREAD;\n#endif\n  usleep(1);\n#ifdef A\n  CN1_RESUME_THREAD;\n#endif\n}'),
    ('rule 2: yield outside #if, resume inside', 2,
     'void f(void) {\n  CN1_YIELD_THREAD;\n  usleep(1);\n#ifdef A\n  CN1_RESUME_THREAD;\n#else\n  CN1_RESUME_THREAD;\n#endif\n}'),
    ('rule 1: new primitives', 1,
     'void f(void) { sem_wait(s); }'),
    ('rule 3: Java state through a chain of macros', 3,
     '#define GET_TS threadStateData\n#define MK(s) fromNSString(GET_TS, s)\n#define MK2(s) MK(s)\n'
     'void f(CODENAME_ONE_THREAD_STATE) { CN1_YIELD_THREAD; r = MK2(s); CN1_RESUME_THREAD; }'),
    ('rule 2: a yield inside a block does not open the enclosing function', 2,
     'void f(void) { dispatch_async(q, ^{ CN1_YIELD_THREAD; }); usleep(1); CN1_RESUME_THREAD; }'),
    ('rule 2: a block-local yield with no resume', 2,
     'void f(void) { dispatch_async(q, ^{ CN1_YIELD_THREAD; usleep(1); }); }'),
    ('rule 2: a lambda-local resume', 2,
     'void f(void) { CN1_YIELD_THREAD; auto g = [&]() { CN1_RESUME_THREAD; }; usleep(1); CN1_RESUME_THREAD; }'),
    ('rule 3: Java state in a block while the enclosing region is open', 3,
     'void f(CODENAME_ONE_THREAD_STATE) { CN1_YIELD_THREAD; dispatch_sync(q, ^{ CN1_YIELD_THREAD; CN1_RESUME_THREAD; g(threadStateData); }); CN1_RESUME_THREAD; }'),
    ('rule 2: a resume in a branch that does not leave', 2,
     'void f(void) { CN1_YIELD_THREAD; if (x) { CN1_RESUME_THREAD; } usleep(1); CN1_RESUME_THREAD; }'),
    ('rule 2: a parking function called while yielded', 2,
     'static void waitIt(void) { CN1_YIELD_THREAD; usleep(1); CN1_RESUME_THREAD; }\n'
     'static void outer(void) { waitIt(); }\n'
     'void f(void) { CN1_YIELD_THREAD_IF_ATTACHED(v); outer(); CN1_RESUME_THREAD_IF_ATTACHED(v); }'),
    ('rule 4: blocking I/O under an unparked lock', 4,
     'void f(void) { pthread_mutex_lock(&m); // cn1-blocking: holders never wait\n'
     ' send(s, b, n, 0); pthread_mutex_unlock(&m); }'),
    ('rule 4: a SQLite step under an unparked lock', 4,
     'void f(void) { pthread_mutex_lock(&m); // cn1-blocking: holders never wait\n'
     ' sqlite3_step(st); pthread_mutex_unlock(&m); }'),
    ('rule 4: an AddressBook save under an unparked lock', 4,
     'void f(void) { pthread_mutex_lock(&m); // cn1-blocking: holders never wait\n'
     ' ABAddressBookSave(book, &err); pthread_mutex_unlock(&m); }'),
    ('rule 4: an unlock that is the body of an if does not end the section', 4,
     'void f(void) { pthread_mutex_lock(&m); // cn1-blocking: holders never wait\n'
     ' if (y) pthread_mutex_unlock(&m);\n send(s, b, n, 0); pthread_mutex_unlock(&m); }'),
    ('rule 4: an early-exit unlock does not end the section', 4,
     'void f(void) { pthread_mutex_lock(&m); // cn1-blocking: holders never wait\n'
     ' if (e) { pthread_mutex_unlock(&m); return; }\n send(s, b, n, 0); pthread_mutex_unlock(&m); }'),
    ('rule 4: unlock after the resume', 4,
     'void f(void) { CN1_YIELD_THREAD; pthread_mutex_lock(&m); CN1_RESUME_THREAD; fwrite(b, 1, n, fp); pthread_mutex_unlock(&m); }'),
    ('rule 2: a parking function called through a macro alias while yielded', 2,
     'static void waitIt(void) { CN1_YIELD_THREAD; usleep(1); CN1_RESUME_THREAD; }\n'
     '#define WAIT() waitIt()\n'
     'void f(void) { CN1_YIELD_THREAD_IF_ATTACHED(v); WAIT(); CN1_RESUME_THREAD_IF_ATTACHED(v); }'),
    ('rule 2: double yield in an immediately invoked lambda', 2,
     'void f(void) { CN1_YIELD_THREAD; [&]() { CN1_YIELD_THREAD; usleep(1); CN1_RESUME_THREAD; }(); CN1_RESUME_THREAD; }'),
    ('rule 2: inner resume in an immediately invoked lambda', 2,
     'void f(void) { CN1_YIELD_THREAD; [&]() { usleep(1); CN1_RESUME_THREAD; }(); usleep(1); }'),
    ('rule 2: early-return resume hides a fallthrough that exits parked', 2,
     'void f(void) { CN1_YIELD_THREAD; usleep(1); if (err) { CN1_RESUME_THREAD; return; } }'),
    ('rule 4: unlock of the inner lock does not end the outer section', 4,
     'void f(void) { pthread_mutex_lock(&a); // cn1-blocking: holders never wait\n'
     ' pthread_mutex_lock(&b); // cn1-blocking: holders never wait\n'
     ' pthread_mutex_unlock(&b); send(s, p, n, 0); pthread_mutex_unlock(&a); }'),
    ('rule 4: blocking I/O through helpers under a lock', 4,
     'static int sendAll(int s) { return send(s, p, n, 0); }\nstatic int tlsWrite(int s) { return sendAll(s); }\n'
     'void f(void) { pthread_mutex_lock(&m); // cn1-blocking: holders never wait\n'
     ' tlsWrite(s); pthread_mutex_unlock(&m); }'),
    ('rule 4: I/O after an error-path resume, under a lock', 4,
     'void f(void) { CN1_YIELD_THREAD; pthread_mutex_lock(&m);\n'
     ' if (err) { CN1_RESUME_THREAD; send(s, p, n, 0); pthread_mutex_unlock(&m); return; }\n'
     ' pthread_mutex_unlock(&m); CN1_RESUME_THREAD; }'),
    ('rule 4: an invoked lambda in a helper does I/O under the lock', 4,
     'static void prepare(void) { auto task = [&]() { send(s, p, n, 0); }; task(); }\n'
     'void f(void) { pthread_mutex_lock(&m); // cn1-blocking: holders never wait\n'
     ' prepare(); pthread_mutex_unlock(&m); }'),
    ('rule 4: an immediately invoked lambda in a helper does I/O under the lock', 4,
     'static void prepare(void) { [&]() { send(s, p, n, 0); }(); }\n'
     'void f(void) { pthread_mutex_lock(&m); // cn1-blocking: holders never wait\n'
     ' prepare(); pthread_mutex_unlock(&m); }'),
    ('rule 4: a block passed to dispatch_sync in a helper does I/O under the lock', 4,
     'static void prepare(void) { dispatch_sync(q, ^{ send(s, p, n, 0); }); }\n'
     'void f(void) { pthread_mutex_lock(&m); // cn1-blocking: holders never wait\n'
     ' prepare(); pthread_mutex_unlock(&m); }'),
    ('rule 1: std::lock_guard', 1,
     'void f(void) { std::lock_guard<std::mutex> g(m); }'),
    # The active contender of rule 5's "a reason that says the holder blocks" passing case:
    # the same wording on an acquisition that is NOT parked.
    ('rule 5: an unparked acquirer whose reason says the holder blocks', 5,
     'void com_x_Y_a__(CODENAME_ONE_THREAD_STATE) {\n'
     ' pthread_mutex_lock(&m); // cn1-blocking: the holder may block in usleep\n'
     ' n++;\n pthread_mutex_unlock(&m);\n}\n'
     'void h(void) {\n CN1_YIELD_THREAD;\n pthread_mutex_lock(&m);\n usleep(5);\n'
     ' pthread_mutex_unlock(&m);\n CN1_RESUME_THREAD;\n}\n'),
]
SELF_TEST_PASS = [
    ('I/O in an early exit that has unlocked',
     'void f(void) { pthread_mutex_lock(&m); // cn1-blocking: holders never wait\n'
     ' if (e) { pthread_mutex_unlock(&m); send(s, b, n, 0); return; }\n n++; pthread_mutex_unlock(&m); }\n'),
    ('timedlock keyed on its lock argument, not the timeout',
     'void f(void) { pthread_mutex_timedlock(&m, &dl); // cn1-blocking: holders never wait\n'
     ' n++; pthread_mutex_unlock(&m); send(s, b, n, 0); }\n'),
    ('a helper that only stores a lambda doing I/O, called under a lock',
     'static void prepare(void) { auto task = [&]() { send(s, p, n, 0); }; keep(task); }\n'
     'static void later(void) { dispatch_async(q, ^{ send(s, p, n, 0); }); }\n'
     'void f(void) { pthread_mutex_lock(&m); // cn1-blocking: holders never wait\n'
     ' prepare(); later(); pthread_mutex_unlock(&m); }\n'),
    ('IF_ATTACHED parking function nested, I/O under a parked lock, branch resume that re-parks',
     'static void waitIt(void) { CN1_YIELD_THREAD_IF_ATTACHED(a); usleep(1); CN1_RESUME_THREAD_IF_ATTACHED(a); }\n'
     'void f(void) { CN1_YIELD_THREAD_IF_ATTACHED(v); waitIt(); pthread_mutex_lock(&m); send(s, b, n, 0);\n'
     ' pthread_mutex_unlock(&m); if (x) { CN1_RESUME_THREAD_IF_ATTACHED(v); log(); CN1_YIELD_THREAD_IF_ATTACHED(v); }\n'
     ' CN1_RESUME_THREAD_IF_ATTACHED(v); }\n'
     'void g(void) { pthread_mutex_lock(&m); // cn1-blocking: holders never wait\n n++; pthread_mutex_unlock(&m); send(s, b, n, 0); }\n'),
    ('a holder-blocks reason on a parked acquirer, off a Java thread, and in a wrapper',
     'void f(void) { CN1_YIELD_THREAD; pthread_mutex_lock(&m); // cn1-blocking: parked above; the holder blocks in send\n'
     ' n++; pthread_mutex_unlock(&m); CN1_RESUME_THREAD; }\n'
     'static void worker(void) { pthread_mutex_lock(&m); // cn1-blocking: worker thread, never runs Java;'
     ' the holder may block in send\n n++; pthread_mutex_unlock(&m); }\n'
     'static void stop(void) { pthread_join(t, 0); // cn1-blocking: wrapper; callers are checked\n'
     ' pthread_mutex_lock(&m); // cn1-blocking: callers hold this thread parked; holders may block in send\n'
     ' n++; pthread_mutex_unlock(&m); }\n'
     'void g(void) { CN1_YIELD_THREAD; stop(); CN1_RESUME_THREAD; }\n'),
    ('a parking helper and a reasoned wrapper called inside a region',
     'static void yieldIt(void) { CN1_YIELD_THREAD; // cn1-parking-helper: callers pair it\n}\n'
     'static void w(void) { pthread_join(t, 0); // cn1-blocking: wrapper; callers are checked\n}\n'
     'void g(void) { CN1_YIELD_THREAD_IF_ATTACHED(v); w(); CN1_RESUME_THREAD_IF_ATTACHED(v); }\n'),
    ('dispatched lambda pair, outer unlock before I/O, branch I/O before its resume, if/else resumes',
     'void f(void) { CN1_YIELD_THREAD; auto g = [&]() { CN1_YIELD_THREAD; CN1_RESUME_THREAD; }; usleep(1); CN1_RESUME_THREAD; run(g); }\n'
     'void h(void) { pthread_mutex_lock(&a); // cn1-blocking: holders never wait\n'
     ' pthread_mutex_lock(&b); // cn1-blocking: holders never wait\n'
     ' pthread_mutex_unlock(&b); pthread_mutex_unlock(&a); send(s, p, n, 0); }\n'
     'void k(void) { CN1_YIELD_THREAD; pthread_mutex_lock(&m);\n'
     ' if (err) { send(s, p, n, 0); pthread_mutex_unlock(&m); CN1_RESUME_THREAD; return; }\n'
     ' pthread_mutex_unlock(&m); CN1_RESUME_THREAD; }\n'
     'void o(void) { [a lock]; // cn1-blocking: holders never wait\n'
     ' n++; [a unlock]; [b writeToFile:f atomically:YES]; }\n'
     'void e(void) { CN1_YIELD_THREAD; usleep(1); if (x) { CN1_RESUME_THREAD; return; } else { CN1_RESUME_THREAD; return; } }\n'),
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


def _self_check(src, helpers):
    jm = derive_java_macros([src], helpers)
    wn, wc, pk = derive_wrappers([(src, False)], helpers, jm)
    return check_text(src, helpers=helpers, wrappers=wn, wrapper_classes=wc, java_macros=jm, parking=pk,
                      io_helpers=derive_io_helpers([src]))


def self_test():
    helpers = {'fromNSString', 'newStringFromCString'}
    ok = True
    for label, rule, src in SELF_TEST:
        rules = {f[2] for f in _self_check(src, helpers)}
        if rule not in rules:
            print('self-test FAILED: %s produced rules %s' % (label, sorted(rules)))
            ok = False
    for label, src in SELF_TEST_PASS:
        got = _self_check(src, helpers)
        if got:
            print('self-test FAILED: %s: %s' % (label, got))
            ok = False
    # Rules 5/6: exemptions are verified against every holder of the same lock.
    g = '// cn1-blocking: G guards the queue; holders never wait'
    nb = '// cn1-blocking: m serialises SSL calls; holders make one call on a non-blocking descriptor'
    rule56 = [
        ('rule 5: a holder of a "never wait" lock in another file blocks', 5, {
            'a.m': '- (void)add:(id)o {\n @synchronized([C instance]) { %s\n  [q addObject:o];\n }\n}\n' % g,
            'b.m': '- (void)drain {\n @synchronized([C instance]) { %s\n  [self flush];\n }\n}\n'
                   '- (void)flush {\n dispatch_semaphore_wait(s, DISPATCH_TIME_FOREVER); // cn1-blocking: main thread only\n}\n' % g}),
        ('rule 5: a C wait after a closed [self ...] send is not a condition wait on self', 5, {
            'a.m': '- (void)add:(id)o {\n @synchronized(self) { %s\n  [self foo];\n'
                   '  dispatch_semaphore_wait(s, DISPATCH_TIME_FOREVER);\n }\n}\n' % g}),
        ('rule 5: a holder enters Java', 5, {
            'a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n com_x_Y_cb__(CN1_THREAD_GET_STATE_PASS_SINGLE_ARG);\n'
                   ' pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: [c wait] inside @synchronized(c) waits holding the objc_sync lock', 5, {
            'a.m': '- (void)g {\n @synchronized(cv) { %s\n  while (!d) { [cv wait]; }\n }\n}\n' % g}),
        ('rule 5: a holder of a "never wait" lock reads the keychain', 5, {
            'a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n SecItemCopyMatching(q, &r);\n'
                   ' pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: a holder of a "never wait" lock reads a socket', 5, {
            'a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n recv(s, b, n, 0);\n'
                   ' pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: a non-blocking descriptor does not excuse file I/O', 5, {
            'a.c': 'void f(void) {\n fcntl(fd, F_SETFL, O_NONBLOCK);\n pthread_mutex_lock(&m); %s\n'
                   ' fwrite(b, 1, n, fp);\n pthread_mutex_unlock(&m);\n}\n' % nb}),
        ('rule 5: a non-blocking claim does not excuse a holder in another file', 5, {
            'a.c': 'void f(void) {\n fcntl(fd, F_SETFL, O_NONBLOCK);\n pthread_mutex_lock(&m); %s\n'
                   ' SSL_read(ssl, b, n);\n pthread_mutex_unlock(&m);\n}\n' % nb,
            'b.c': 'void h(void) {\n CN1_YIELD_THREAD;\n pthread_mutex_lock(&m);\n recv(s2, b, n, 0);\n'
                   ' pthread_mutex_unlock(&m);\n CN1_RESUME_THREAD;\n}\n'}),
        ('rule 5: a non-blocking claim in a file that never sets the mode', 5, {
            'a.c': 'void f(void) {\n pthread_mutex_lock(&m); %s\n SSL_read(ssl, b, n);\n'
                   ' pthread_mutex_unlock(&m);\n}\n' % nb}),
        ('rule 5: an early-exit unlock does not end the section', 5, {
            'a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n if (e) { pthread_mutex_unlock(&m); return; }\n'
                   ' usleep(5);\n pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: an unlock-named call with no lock does not end the section', 5, {
            'a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n cn1ScreenUnlocked();\n'
                   ' usleep(5);\n pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: a holder calls a blocking helper defined in another file', 5, {
            'a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n h();\n pthread_mutex_unlock(&m);\n}\n' % g,
            'b.m': 'void h(void) {\n SecItemCopyMatching(q, &r);\n}\n'}),
        ('rule 5: a wait seven calls below the holder', 5, {
            'a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n h1();\n pthread_mutex_unlock(&m);\n}\n' % g
                   + ''.join('void h%d(void) {\n h%d();\n}\n' % (i, i + 1) for i in range(1, 7))
                   + 'void h7(void) {\n usleep(5);\n}\n'}),
        ('rule 5: a holder passes its thread state to anything but the collector', 5, {
            'a.m': 'void f(CODENAME_ONE_THREAD_STATE) {\n pthread_mutex_lock(&m); %s\n'
                   ' gcMarkObject(threadStateData, o, JAVA_FALSE);\n g(threadStateData);\n'
                   ' pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: a wait inside the collector call\'s other arguments', 5, {
            'a.m': 'void f(CODENAME_ONE_THREAD_STATE) {\n pthread_mutex_lock(&m); %s\n'
                   ' gcMarkObject(threadStateData, h(), JAVA_FALSE);\n pthread_mutex_unlock(&m);\n}\n'
                   'void h(void) {\n usleep(5);\n}\n' % g}),
        ('rule 5: an early exit in one case does not release the lock for the next', 5, {
            'a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n switch (k) {\n'
                   '  case 1: pthread_mutex_unlock(&m); return;\n  case 2: usleep(5); break;\n }\n'
                   ' pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: a C++ member unlock ends only its own lock', 5, {
            'a.mm': 'void f(void) {\n v[i] = 1;\n mtx.lock(); %s\n other.unlock();\n usleep(5);\n'
                    ' mtx.unlock();\n}\n' % g}),
        ('rule 5: a case that unlocks and falls through does not release the next case', 5, {
            'a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n switch (k) {\n'
                   '  case 1: pthread_mutex_unlock(&m);\n  case 2: usleep(5); break;\n }\n'
                   ' pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: a spaced C++ member unlock ends only its own lock', 5, {
            'a.mm': 'void f(void) {\n v[i] = 1;\n mtx .lock(); %s\n other .unlock();\n usleep(5);\n'
                    ' mtx .unlock();\n}\n' % g}),
        ('rule 5: a scoped C++ member unlock ends only its own lock', 5, {
            'a.mm': 'void f(void) {\n v[i] = 1;\n A::mtx.lock(); %s\n B::mtx.unlock();\n usleep(5);\n'
                    ' A::mtx.unlock();\n}\n' % g}),
        ('rule 5: an unlock that is the body of an if does not open an early exit', 5, {
            'a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n if (e) {\n  if (y) pthread_mutex_unlock(&m);\n'
                   '  usleep(5);\n }\n pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: an unlock that is the body of an if does not end the section', 5, {
            'a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n if (y) pthread_mutex_unlock(&m);\n'
                   ' usleep(5);\n pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: a goto target after an early exit is reached holding the lock', 5, {
            'a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n if (a) goto held;\n if (e) {\n'
                   '  pthread_mutex_unlock(&m);\n  if (x) return;\n held:\n  usleep(5);\n  return;\n }\n'
                   ' pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: two template instantiations hold two locks', 5, {
            'a.mm': 'void f(void) {\n v[i] = 1;\n Box<A>::get().mu.lock(); %s\n Box<B>::get().mu.unlock();\n'
                    ' usleep(5);\n Box<A>::get().mu.unlock();\n}\n' % g}),
        ('rule 5: an unlock behind && in a condition does not end the section', 5, {
            'a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n if (x && pthread_mutex_unlock(&m) == 0) {\n  y();\n }\n'
                   ' usleep(5);\n pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: an unlock behind ? in an argument does not end the section', 5, {
            'a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n (void)(c ? pthread_mutex_unlock(&m) : 0);\n'
                   ' usleep(5);\n pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: an unlock in a ternary else operand does not end the section', 5, {
            'a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n (void)(c ? 0 : pthread_mutex_unlock(&m));\n'
                   ' usleep(5);\n pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: an unlock after a comma in a ternary middle operand does not end the section', 5, {
            'a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n v = c ? a, pthread_mutex_unlock(&m) : 0;\n'
                   ' usleep(5);\n pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: a block argument does not hide the && that guards an unlock', 5, {
            'a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n x && foo(^{ y(); }, pthread_mutex_unlock(&m));\n'
                   ' usleep(5);\n pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: a block argument does not hide the if whose body is the message', 5, {
            'a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n if (c) [o a:^{ x(); } b:pthread_mutex_unlock(&m)];\n'
                   ' usleep(5);\n pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: a block in a for header does not hide its increment', 5, {
            'a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n for (b = ^{ x(); }; i < n; pthread_mutex_unlock(&m)) {\n'
                   '  y();\n }\n usleep(5);\n pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: the body of a loop macro is a statement, not an operand hiding the next if', 5, {
            'a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n TAILQ_FOREACH(e, &h, l) {\n  b();\n }\n'
                   ' if (c) pthread_mutex_unlock(&m);\n usleep(5);\n pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: an MSVC __finally body is a statement, not an operand hiding the next if', 5, {
            'a.mm': 'void f(void) {\n pthread_mutex_lock(&m); %s\n __try {\n  b();\n } __finally {\n  d();\n }\n'
                    ' if (c) pthread_mutex_unlock(&m);\n usleep(5);\n pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: a block literal with a return type does not hide the && before it', 5, {
            'a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n x && foo(^ BOOL (id o) { return YES; },'
                   ' pthread_mutex_unlock(&m));\n usleep(5);\n pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: a lambda with parameters does not hide the && before it', 5, {
            'a.mm': 'void f(void) {\n pthread_mutex_lock(&m); %s\n x && foo([&](int a) { y(a); },'
                    ' pthread_mutex_unlock(&m));\n usleep(5);\n pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: a compound literal does not hide the if whose body it is in', 5, {
            'a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n if (c) v = (P){0}.x, pthread_mutex_unlock(&m);\n'
                   ' usleep(5);\n pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: a lambda with a parenthesized specifier does not hide the && before it', 5, {
            'a.mm': 'void f(void) {\n pthread_mutex_lock(&m); %s\n x && foo([]() noexcept(true) { y(); },'
                    ' pthread_mutex_unlock(&m));\n usleep(5);\n pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: a block literal with a multi-word return type does not hide the && before it', 5, {
            'a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n x && foo(^ unsigned int (void) { return 1u; },'
                   ' pthread_mutex_unlock(&m));\n usleep(5);\n pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: a compound literal after else does not hide the else', 5, {
            'a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n if (c) y(); else (P){0}.x, pthread_mutex_unlock(&m);\n'
                   ' usleep(5);\n pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: an unlock in a for loop increment does not end the section', 5, {
            'a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n for (i = 0; i < n; pthread_mutex_unlock(&m)) {\n'
                   '  x();\n }\n usleep(5);\n pthread_mutex_unlock(&m);\n}\n' % g}),
        ('rule 5: a port holder calls a runtime function that waits', 5, {
            PORT_DIRS[0] + '/a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n rt();\n'
                                   ' pthread_mutex_unlock(&m);\n}\n' % g,
            RUNTIME_DIR + '/r.m': 'void rt(void) {\n usleep(5);\n}\n'}),
        ('rule 6: "main thread only" in a helper an entry in another file calls', 6, {
            'a.m': 'void h(void) {\n usleep(5); // cn1-blocking: runs on the main thread only\n}\n',
            'b.m': 'void com_x_Y_z__(CODENAME_ONE_THREAD_STATE) {\n h();\n}\n'}),
        ('rule 6: a "main thread only" claim in an Objective-C method cannot be verified', 6, {
            'a.m': '- (void)flush {\n usleep(5); // cn1-blocking: runs on the main thread only\n}\n'}),
        ('rule 6: "main thread only" in a function a native entry calls', 6, {
            'a.m': 'static void h(void) {\n usleep(5); // cn1-blocking: runs on the main thread only\n}\n'
                   'void com_x_Y_z__(CODENAME_ONE_THREAD_STATE) {\n h();\n}\n'}),
    ]
    for label, rule, texts in rule56:
        got = {f[2] for f in exemption_findings(texts, helpers)}
        if rule not in got:
            print('self-test FAILED: %s produced rules %s' % (label, sorted(got)))
            ok = False
    passing = [
        ('rule 5: a lock of the same name in another port is another lock', {
            PORT_DIRS[2] + '/a.c': 'void f(void) {\n pthread_mutex_lock(&s->lock); %s\n s->n++;\n'
                                   ' pthread_mutex_unlock(&s->lock);\n}\n' % g,
            PORT_DIRS[1] + '/b.c': 'void h(void) {\n CN1_YIELD_THREAD;\n EnterCriticalSection(&s->lock);\n'
                                   ' fwrite(b, 1, n, fp);\n LeaveCriticalSection(&s->lock);\n CN1_RESUME_THREAD;\n}\n'}),
        ('rule 5: a reason that says the holder blocks is not a never-wait claim', {
            'a.c': 'void f(void) {\n CN1_YIELD_THREAD;\n'
                   ' pthread_mutex_lock(&w); // cn1-blocking: parked above; the holder blocks in send\n'
                   ' send(s, b, n, 0);\n pthread_mutex_unlock(&w);\n CN1_RESUME_THREAD;\n}\n'}),
        ('rule 5: SSL calls on a non-blocking descriptor do not wait', {
            'a.c': 'void f(void) {\n fcntl(fd, F_SETFL, O_NONBLOCK);\n pthread_mutex_lock(&m); %s\n'
                   ' SSL_read(ssl, b, n);\n pthread_mutex_unlock(&m);\n}\n'
                   'void h(void) {\n CN1_YIELD_THREAD;\n pthread_mutex_lock(&m);\n SSL_write(ssl, b, n);\n'
                   ' pthread_mutex_unlock(&m);\n CN1_RESUME_THREAD;\n}\n' % nb}),
        ('rule 5: a condition wait is not followed into the runtime pthread emulation', {
            PORT_DIRS[0] + '/a.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n pthread_cond_wait(&c, &m);\n'
                                   ' pthread_mutex_unlock(&m);\n}\n' % g,
            RUNTIME_DIR + '/w.c': 'int pthread_cond_wait(pthread_cond_t* c, pthread_mutex_t* m) {\n'
                                  ' SleepConditionVariableSRW(c, m, INFINITE, 0);\n return 0;\n}\n'}),
        ('rule 5: every holder short; a block handed to an observer runs later', {
            'a.m': '- (void)add:(id)o {\n @synchronized([C instance]) { %s\n  [q addObject:o];\n'
                   '  [nc addObserverForName:n object:nil queue:nil usingBlock:^(NSNotification *x) {\n'
                   '   com_x_Y_cb__(CN1_THREAD_GET_STATE_PASS_SINGLE_ARG);\n  }];\n }\n}\n' % g,
            'b.m': 'void f(void) {\n pthread_mutex_lock(&m); %s\n while (!d) { pthread_cond_wait(&c, &m); }\n'
                   ' pthread_mutex_unlock(&m);\n}\n' % g,
            'c.m': '- (void)g {\n [cv lock]; %s\n  while (!d) { [cv wait]; }\n [cv unlock];\n}\n' % g,
            'd.m': 'void f(void) {\n pthread_mutex_lock(&m2); %s\n if (e) { pthread_mutex_unlock(&m2); usleep(5); return; }\n'
                   ' x();\n pthread_mutex_unlock(&m2);\n}\n' % g.replace('G guards', 'G2 guards'),
            'e.m': 'void f(CODENAME_ONE_THREAD_STATE) {\n pthread_mutex_lock(&m3); %s\n'
                   ' gcMarkObject(threadStateData, o, JAVA_FALSE);\n pthread_mutex_unlock(&m3);\n}\n'
                   % g.replace('G guards', 'G3 guards'),
            'f.mm': 'void f(void) {\n v[i] = 1;\n mtx.lock(); %s\n x();\n mtx.unlock();\n usleep(5);\n'
                    ' p->q.lock(); %s\n x();\n p->q.unlock();\n usleep(5);\n}\n'
                    % (g.replace('G guards', 'G4 guards'), g.replace('G guards', 'G5 guards')),
            'g.m': 'void f(void) {\n pthread_mutex_lock(&m6); %s\n switch (k) {\n'
                   '  case 1: pthread_mutex_unlock(&m6); usleep(5); return;\n  case 2: x(); break;\n }\n'
                   ' pthread_mutex_unlock(&m6);\n}\n' % g.replace('G guards', 'G6 guards'),
            # A cast before a member lock, an unlock through an object that names its lock
            # as an argument, and a conditional return inside an early exit.
            'h.mm': 'void f(void) {\n v[i] = 1;\n (void)mtx7.lock(); %s\n x();\n mtx7.unlock();\n usleep(5);\n'
                    ' pthread_mutex_lock(&m8); %s\n x();\n ops->unlock(&m8);\n usleep(5);\n'
                    ' pthread_mutex_lock(&m9); %s\n if (e) {\n  pthread_mutex_unlock(&m9);\n'
                    '  if (y) return;\n  usleep(5);\n  return;\n }\n x();\n pthread_mutex_unlock(&m9);\n}\n'
                    % (g.replace('G guards', 'G7 guards'), g.replace('G guards', 'G8 guards'),
                       g.replace('G guards', 'G9 guards')),
            # `this->` names the bare member; an unlock in a condition always runs.
            'i.mm': 'void f(void) {\n v[i] = 1;\n this->mtx10.lock(); %s\n x();\n mtx10.unlock();\n usleep(5);\n'
                    ' pthread_mutex_lock(&m11); %s\n if (pthread_mutex_unlock(&m11) != 0) {\n  x();\n }\n'
                    ' usleep(5);\n}\n'
                    % (g.replace('G guards', 'G10 guards'), g.replace('G guards', 'G11 guards')),
            # A comma ends what a `?` guards; a selector part after a block argument is no
            # label, so the early exit's tail runs to its return.
            'j.m': 'void f(void) {\n pthread_mutex_lock(&m12); %s\n v = a ? b : c, pthread_mutex_unlock(&m12);\n'
                   ' usleep(5);\n pthread_mutex_lock(&m13); %s\n if (e) {\n  pthread_mutex_unlock(&m13);\n'
                   '  [UIView animateWithDuration:0.3 animations:^{\n   x();\n  }\n  completion:^(BOOL f) {\n   y();\n'
                   '  }];\n  usleep(5);\n  return;\n }\n pthread_mutex_unlock(&m13);\n}\n'
                   % (g.replace('G guards', 'G12 guards'), g.replace('G guards', 'G13 guards')),
            # A statement after an if's body starts its own statement, however it starts; a
            # selector part ends the ternary in the argument before it.
            'l.m': 'void f(void) {\n pthread_mutex_lock(&m15); %s\n if (y) {\n  a();\n }\n'
                   ' *p = pthread_mutex_unlock(&m15);\n usleep(5);\n'
                   ' pthread_mutex_lock(&m16); %s\n [o a:c ? x : y b:pthread_mutex_unlock(&m16)];\n usleep(5);\n}\n'
                   % (g.replace('G guards', 'G15 guards'), g.replace('G guards', 'G16 guards')),
            # A loop macro that is an if's body is the whole of it: the unlock after it
            # always runs.
            'm.m': 'void f(void) {\n pthread_mutex_lock(&m17); %s\n if (c) FOREACH(x) {\n  b();\n }\n'
                   ' pthread_mutex_unlock(&m17);\n usleep(5);\n}\n' % g.replace('G guards', 'G17 guards'),
            # A cast's operand is the lock; the cast is not part of its name.
            'k.mm': 'void f(void) {\n static_cast<std::mutex&>(mtx14).lock(); %s\n x();\n mtx14.unlock();\n'
                    ' usleep(5);\n}\n' % g.replace('G guards', 'G14 guards')}),
        ('rule 6: the main-thread claim holds when the entry dispatches async', {
            'a.m': 'static void h(void) {\n usleep(5); // cn1-blocking: runs on the main thread only\n}\n'
                   'void com_x_Y_z__(CODENAME_ONE_THREAD_STATE) {\n dispatch_async(q, ^{ h(); });\n}\n'}),
    ]
    for label, texts in passing:
        got = exemption_findings(texts, helpers)
        if got:
            print('self-test FAILED: %s: %s' % (label, got))
            ok = False
    npe = 'throwException(getThreadLocalData(), __NEW_INSTANCE_java_lang_NullPointerException(getThreadLocalData()));'
    unpark = 'CN1_LOOP_UNPARK_IF_PARKED(getThreadLocalData());'
    rule7 = [
        ('rule 7: a signal() handler builds the exception while parked', True,
         'static void h(int sig) { %s }\nstatic void i(void) { signal(SIGSEGV, h); }\n' % npe),
        ('rule 7: a sigaction handler, installed before it is defined', True,
         'static void i(void) { struct sigaction sa; sa.sa_sigaction = h; }\n'
         'static void h(int s, siginfo_t* si, void* c) { %s }\n' % npe),
        ('rule 7: the unpark comes after the construction', True,
         'static void h(int sig) { JAVA_OBJECT e = __NEW_INSTANCE_java_lang_RuntimeException(getThreadLocalData()); %s'
         ' throwException(getThreadLocalData(), e); }\nvoid i(void) { signal(SIGBUS, &h); }\n' % unpark),
        ('rule 7: unparks first', False,
         'static void h(int sig) { if (main()) { return; } %s %s }\nvoid i(void) { signal(SIGSEGV, h); }\n'
         % (unpark, npe)),
        ('rule 7: a handler that builds nothing', False,
         'static void h(int sig) { signal(sig, SIG_DFL); raise(sig); }\nvoid i(void) { signal(SIGSEGV, h); }\n'),
        ('rule 7: an exception built outside any handler', False,
         'static void h(int sig) { abort(); }\nvoid j(void) { %s }\nvoid i(void) { signal(SIGABRT, h); }\n' % npe),
        ('rule 7: an install in a comment or a #define does not count', False,
         '// signal(SIGSEGV, h);\n#define X signal(SIGSEGV, h)\nstatic void h(int sig) { %s }\n' % npe),
        ('rule 7: the signal number is a variable', True,
         'static void h(int sig) { %s }\nvoid i(int s) { signal(s, h); }\n' % npe),
        ('rule 7: the signal number is an expression with a call in it', True,
         'static void h(int sig) { %s }\nvoid i(void) { signal(sigs[idx(2)], h); }\n' % npe),
        ('rule 7: the handler is cast to a typedef', True,
         'static void h(int sig) { %s }\nvoid i(void) { signal(SIGSEGV, (sighandler_t)h); }\n' % npe),
        ('rule 7: the handler is cast to a function pointer', True,
         'static void h(int sig) { %s }\nvoid i(void) { signal(SIGSEGV, (void (*)(int))&h); }\n' % npe),
        ('rule 7: a designated initializer, mid-list', True,
         'static void h(int s, siginfo_t* si, void* c) { %s }\n'
         'void i(void) { struct sigaction sa = { .sa_sigaction = h, .sa_flags = SA_SIGINFO }; }\n' % npe),
        ('rule 7: a designated initializer, last', True,
         'static void h(int sig) { %s }\nvoid i(void) { struct sigaction sa = { .sa_handler = h }; }\n' % npe),
        ('rule 7: a cast to an sa_handler field', True,
         'static void h(int sig) { %s }\nvoid i(void) { struct sigaction sa; sa.sa_handler = (void (*)(int))h; }\n'
         % npe),
        ('rule 7: restoring SIG_DFL by variable does not name a handler', False,
         'static void h(int sig) { signal(sig, SIG_DFL); raise(sig); }\nvoid j(void) { %s }\n'
         'void i(int s) { signal(s, h); }\n' % npe),
        ('rule 7: a word ending in signal is not an install', False,
         'static void h(int sig) { %s }\nvoid i(void) { pthread_cond_signal(&c); dispatch_semaphore_signal(s); }\n'
         % npe),
    ]
    for label, want, src in rule7:
        got = fault_handler_findings(src)
        if bool(got) != want or any(f[2] != 7 for f in got):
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
    stats = {'blocking': 0, 'locks': 0, 'wrapped': 0}
    findings = []
    files = [(p, False) for p in tracked(PORT_DIRS)]
    files += [(p, True) for p in tracked([RUNTIME_DIR]) if not p.endswith('.h')]
    texts = {}
    for p, entry_only in files:
        texts[p] = read(p)
    # Wrappers are derived from the whole scope even when files are named.
    macro_texts = list(texts.values()) + [read(h) for h in tracked([RUNTIME_DIR]) if h.endswith('.h')]
    jmacros = derive_java_macros(macro_texts, helpers)
    wnames, wclasses, parks = derive_wrappers([(texts[p], e) for p, e in files], helpers, jmacros)
    io_helpers = derive_io_helpers(list(texts.values()))
    if explicit:
        files = [(p, p.startswith(RUNTIME_DIR)) for p in explicit]
    for p, entry_only in files:
        raw = texts[p] if p in texts else read(p)
        findings += check_text(raw, p, helpers, entry_only, stats, wnames, wclasses,
                               java_macros=jmacros, parking=parks, io_helpers=io_helpers)
        findings += fault_handler_findings(raw, p)
    # Rules 5/6 group lock sections across files, so they always read the whole scope.
    findings += exemption_findings(texts, helpers, jmacros, wnames, wclasses)
    if not explicit and (len(files) < MIN_FILES or stats['blocking'] < MIN_BLOCKING
                         or stats['locks'] < MIN_LOCKS):
        print('ERROR: scanned %d files, %d blocking calls and %d locks, below the floor (%d / %d / %d);'
              ' the parser or the scope is broken'
              % (len(files), stats['blocking'], stats['locks'], MIN_FILES, MIN_BLOCKING, MIN_LOCKS))
        return 2
    for path, ln, rule, msg in findings:
        print('%s:%d: rule %d: %s' % (path, ln, rule, msg))
    print('%d locks, %d wrapper calls, %d wrappers (%s)' % (stats['locks'], stats['wrapped'],
          len(wnames) + len(wclasses), ', '.join(sorted(wnames | wclasses))))
    print('%d native files, %d blocking calls, %d Java-state helpers, %d Java-state macros,'
          ' %d parking functions, %d findings'
          % (len(files), stats['blocking'], len(helpers), len(jmacros), len(parks), len(findings)))
    if findings:
        print('Bracket the wait with CN1_YIELD_THREAD/CN1_RESUME_THREAD, keep Java state out of the'
              ' region, or say why on the line: // cn1-blocking: <reason>')
        return 1
    return 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
