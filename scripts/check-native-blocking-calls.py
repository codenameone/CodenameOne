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
  8. nothing inside CN1_PARKED(...) / CN1_PARKED_TS(ts, ...) uses Java state
     -- the fixed names, the derived helpers and macros, a Java object's
     storage or length, or a function of the same file that touches any of
     those -- parks or resumes again, leaves the region (return, goto,
     longjmp), or drains a pool or holds a lock across it (POOL_END,
     @synchronized, which cn1_globals.h forbids there); storage taken from a
     Java array or String before a region and used in it -- or the NSString
     toNSString caches in a String, which the String releases with its slot --
     is followed by CN1_KEEP_ALIVE of that object after the region and after
     the last use of what was taken from it (through
     `x = (cast)y` aliases, fields, messages sent to the holder, the file's
     helpers' parameters and what its helpers return). The keep-alive's name
     must still hold that object there: after `a = b;` neither `a` nor `b`
     keeps the array `a` held before, an alias made before still does. It
     runs on every path out of the region -- not in a branch, before any
     return, goto, break, continue or throw that leaves after it, used or
     not, and under every #if arm the region is under. A region written by hand,
     CN1_YIELD_THREAD to each CN1_RESUME_THREAD that ends it, is held to the
     same keep-alive, which the ports' CN1_SOCKET_KEEP_ALIVE and
     CN1_KEEP_ALIVE_ACROSS_SAFEPOINT also are; and in every file that calls
     sqlite3_* (SQLITE_PARKED_FILES -- cn1_db_sqlite_impl.h, which the Linux
     and Windows ports share, and IOSNative.m -- with parse floors, and any
     other outside SQLITE_EXEMPT_DIRS) every call that takes the connection's
     mutex -- or a #define alias of one -- runs inside such a region, or in a
     helper marked `// cn1-parked-only: <reason>` that is itself called only
     from one. Connections are opened FULLMUTEX and may be shared between
     threads: a thread waiting for that mutex while active is one the
     collector waits for, while the holder may be inside a SQL function
     written in Java, active and waiting out the collection. The calls that
     take no mutex (sqlite3_column_count, _bind_parameter_index, _errstr,
     _value_*, _result_* ...) are SQLITE_UNLOCKED, each read in the
     amalgamation; sqlite3_changes and the other field reads that lock are not.
     The files are read raw, macro bodies included; an alias is judged by
     every sqlite3_ call in its body. A function's body is read un-macroed, so
     a native written as a #define is checked like any other, and each floor
     counts the calls, the regions and the functions read.
`// cn1-blocking: <reason>` on the line excuses rule 1 only. Rule 2 is excused
only by `// cn1-parking-helper: <reason>`, for a helper whose whole job is to
yield or resume for its caller. Rule 3 is never excusable, and neither is the
Java-state half of rule 8; `// cn1-parked-only:` marks a rule-8 helper. Every
marker may be written as a block comment, `/* cn1-blocking: <reason> */`, the
only kind a #define body can hold.

Natives written as #define bodies (MACRO_BINDINGS, the shared SQLite binding)
are held to rules 1-7 as well, read un-macroed with every offset kept.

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

Every rule reads both arms of an #if as code, and matches braces per arm
(arm_brace_pairs): a function whose #if and #else each open a block that one
shared brace closes ends at its own closing brace. Matched across the arms,
that brace closed the first arm's block only, and the function ran on into
every function below it, which the rules then never read as functions.

Spin-lock backoffs (SPIN_BACKOFFS, rpmalloc's _rpmalloc_spin) are leaves: a
CPU pause on every architecture a port builds for, behind a fallback arm that
sleeps for zero time. The collector's own entries (COLLECTOR_CALLS) are no
rule-4 I/O helper: their only I/O is a validation build's stderr report.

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
  * .h headers are not scanned in the runtime tree, except MACRO_BINDINGS;
  * file I/O (stat, unlink, fopen ...) is not a rule-1 blocking call, in any
    file; the SQLite binding parks its own (cn1DbFileExists, cn1DbFileRemove);
  * rule 8's mutex check skips vm/backend/native (SQLITE_EXEMPT_DIRS): that
    binding offloads its slow calls parked and serializes each connection in
    Java (Db's gate), so no thread there waits on a mutex another one holds;
  * the keep-alive half of rule 8 follows storage through assignments (in
    if and loop heads and initializers too) and the file's own helpers, not
    through a struct field written by one function and read by another, nor
    across files; what a call answers carries what it is handed only for the
    strchr family and the copying calls that answer their destination (but
    `p = skipws(p)` is taken to leave p holding), and a call outside COPIES
    (which has the read and write family) is taken to keep what it is handed
    in its first argument, the handle (`sqlite3_bind_blob(st, ...)`, not with
    SQLITE_TRANSIENT, nor a local array of a scalar type: an array of a
    struct or of a typedef'd pointer counts as a handle) -- one that keeps it in another
    argument is not followed, and an unknown copying call over-reports; a
    message keeps what it is handed, in its value when sent to a class
    (`[NSValue valueWithPointer:p]`) and in a receiver that is a variable or
    its field (never self or super), unless the keyword it goes under copies
    or takes a number (COPYING_KEYWORDS, SCALAR_KEYWORDS) -- a copying
    selector missing from those lists over-reports; a cached NSString is
    followed only from toNSString's value or the receiver of a message sent
    to it, never from a message that takes it as an argument, which retains
    it; an integer cast of one name less another (`(int)(p - out)`, with
    arithmetic after it) is taken as a distance, not the address, so
    `(long)(p - n)` of an int n is missed -- the gate has no types to tell
    them apart;
  * CN1_KEEP_ALIVE of an array is accepted for storage read out of one of its
    ELEMENTS, although another thread can replace that element while the
    region runs; the binding copies such a slot by hand (cn1DbOwnSlot);
  * two over-reports, both failing safe: rules 1-7 check code under #if 0
    like any other arm, and a return inside a block literal written in a
    region is reported as leaving the region, though it leaves only the block;
  * rule 8 reads #if arms by their text, evaluating only `#if 0` and `#if 1`:
    two blocks under the same `#ifdef X` are one arm, but a keep-alive in
    every arm of an #if / #else is not told from one in a single arm, and is
    reported; put one where every build of the region has it;
  * a `cn1-parked-only` marker on a prototype line is not told from one on
    the definition;
  * rule 8 accepts the ports' CN1_SOCKET_KEEP_ALIVE and
    CN1_KEEP_ALIVE_ACROSS_SAFEPOINT by name, in any file, without reading
    what that file defines them as;
  * storage or a cached NSString handed to a function or method that parks
    inside itself (cn1IntentsWriteStagedImages, setBody:, transferFile:) is
    not followed into it; those callers keep the object alive by hand;
  * paths are read from the text, not from a control-flow graph: a jump's
    landing is followed (a break or continue out of the loop or switch that
    holds the region, a goto to its label), a use in another arm of an
    if / else than the jump is not on its path, nor is an exit in an arm or
    a later case (after the region's own case jumps) that the region is not
    in, unless a loop holds both and comes round to it; a reassignment ends
    what a name held only where it runs on every path to the region, and a
    struct is followed field by field (`job.data = p` makes job.data the
    holder, `job.result` is no use of it; an array of them,
    `iov[0].iov_base = p`, is held whole); storage is followed forward from
    where it is taken, so an assignment above that point which a loop comes
    round to (`q = p;` then `p = CN1_ARRAY_DATA(a);` in one body) is not.

Rules 5 and 6 (below) check the two kinds of reason that make a claim about
OTHER code: "holders never wait" (every section of that lock, in every file)
and "main thread / never runs Java" (not reachable from a native entry).
scripts/check-ios-native-blocking-ir.py is the precise, interprocedural iOS
check built on clang's IR.
"""

import bisect
import functools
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
# Every marker may also be written /* cn1-...: <reason> */, the only comment a #define body can hold.
# Excuses rule 1 only. Rule 3 is never excusable.
REASON = re.compile(r'(?://|/\*)\s*cn1-blocking:\s*\S')
# A reason that hands the check to the callers: the function becomes a blocking name.
WRAPPER_REASON = re.compile(r'(?://|/\*)\s*cn1-blocking:\s*wrapper\b')
# Excuses rule 2 only, for a helper whose whole job is to yield or resume for its caller.
PARKING = re.compile(r'(?://|/\*)\s*cn1-parking-helper:\s*\S')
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


def arm_brace_pairs(text):
    """{open: close} offsets of the braces in text (comments and strings blanked, directive lines
    still in it), matched per #if arm. Every arm starts from the braces open at its #if, and the
    code after #endif goes on from the first arm's, plus any deeper ones another arm left open
    (`#ifdef X` / `#else` / `if (b) {` / `#endif`, closed by a later `#ifndef X`); a brace another
    arm leaves open at a depth the first arm reaches closes where the first arm's at that depth
    does. Matched across both arms instead, `#if !TARGET_OS_TV`
    / `if (a) {` / `#else` / `if (b) {` / `#endif` is two opens and one close, and the function
    holding it runs on through every function after it."""
    pairs, alias, stack, frames = {}, {}, [], []
    pos = 0
    cont = False
    for line in text.split('\n'):
        if cont or line.lstrip().startswith('#'):
            m = None if cont else PP_DIRECTIVE.match(line)
            if m is not None:
                d = m.group(1)
                if d.startswith('if'):
                    frames.append([list(stack), None, []])   # at the #if, first arm's end, the others'
                elif d == 'endif':
                    if frames:
                        snap, first, others = frames.pop()
                        if first is None:
                            first = list(stack)
                        else:
                            others.append(list(stack))
                        # The first arm's braces go on, and the deepest other arm's beyond them: a
                        # brace only a later arm opens is closed later, in a later #if or after.
                        deepest = max(others, key=len) if others else first
                        target = first + deepest[len(first):]
                        for o in [first] + others:
                            for k, b in enumerate(o):
                                if k < len(target) and b != target[k]:
                                    alias[b] = target[k]
                        stack = target
                elif frames:   # else, elif
                    f = frames[-1]
                    if f[1] is None:
                        f[1] = list(stack)
                    else:
                        f[2].append(list(stack))
                    stack = list(f[0])
            cont = line.rstrip().endswith('\\')
        else:
            for b in re.finditer(r'[{}]', line):
                if b.group(0) == '{':
                    stack.append(pos + b.start())
                elif stack:
                    pairs.setdefault(stack.pop(), pos + b.start())
        pos += len(line) + 1
    for o in alias:
        f = alias[o]
        for _ in range(len(alias)):
            if f not in alias:
                break
            f = alias[f]
        if f in pairs:
            pairs.setdefault(o, pairs[f])
    return pairs


def functions(code, lo=0, hi=None, cls=None, pairs=None):
    """(name, body_start, body_end, class) for every function body. `pairs`, from
    arm_brace_pairs, matches braces per #if arm.

    extern "C" {}, namespace {} and struct/class bodies are descended into, so
    each function inside them is a unit of its own (a C++ method also records
    its class, which makes an RAII guard whose constructor locks a blocking
    name)."""
    out = []
    i = lo
    n = len(code) if hi is None else hi
    while i < n:
        if code[i] == '{':
            end = pairs.get(i) if pairs is not None else None
            if end is None:
                end = matching_brace(code, i)
            head = code[max(0, i - 400):i]
            tail = head.rstrip()
            if CONTAINER_HEAD.search(tail):
                out += functions(code, i + 1, end, cls, pairs)
                i = end + 1
                continue
            mc = CLASS_HEAD.search(tail)
            if mc and '(' not in tail[mc.start():]:
                out += functions(code, i + 1, end, mc.group(1), pairs)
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
    blanked = blank(raw)
    code = blank_preprocessor(blanked)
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

    for name, start, end, cls in functions(code, pairs=arm_brace_pairs(blanked)):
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
        blanked = blank(raw)
        code = blank_preprocessor(blanked)
        for name, s, e, _ in functions(code, pairs=arm_brace_pairs(blanked)):
            # The collector's own entries are excused here as rule 5 excuses them (COLLECTOR_CALLS):
            # their only I/O is the stderr report of a validation build (CN1_BIBOP_VALIDATE, the
            # CN1_GC_VERIFY mark trace), a corruption printed before abort() or a trace line.
            if COLLECTOR_CALLS.match(name + '('):
                continue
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
# Every claim pattern reads the same comment forms as REASON: a line comment to the end of the
# line, or a block comment (the only kind a #define body can hold) up to its close.
CLAIM_TEXT = r'(?://\s*cn1-blocking:.*|/\*\s*cn1-blocking:(?:(?!\*/).)*)'
GUARD_REASON = re.compile(CLAIM_TEXT + r'\b(?:guards?|monitor|holders?|critical section)\b', re.I)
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
THREAD_REASON = re.compile(CLAIM_TEXT + r'(?:\bmain thread|\bnever r[au]ns? Java|\bnative[- ]only'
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


# Spin-lock backoffs: functions that wait only by pausing the CPU while another thread holds a
# lock whose holders do bounded native work and never enter Java, so a thread spinning there is
# never waiting on the collector. rpmalloc's _rpmalloc_spin is one `pause` or `yield` instruction
# on every architecture a port builds for (x86, aarch64, ARMv7, MSVC); its zero-length nanosleep is
# the fallback arm for any other, and the gate reads every arm of an #if as code. A call to one is
# a leaf, not followed. rpmalloc.c is upstream's byte for byte (see malloc.c), so the
# classification lives here rather than as a marker on its line.
SPIN_BACKOFFS = frozenset(['_rpmalloc_spin'])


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
            if LOCKS.match(name + '(') or BLOCKING.match(name + '(') or name in SPIN_BACKOFFS:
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
    parsed = {path: (blank(raw), raw.split('\n')) for path, raw in texts.items()}
    parsed = {path: (blank_preprocessor(b), lines, functions(blank_preprocessor(b), pairs=arm_brace_pairs(b)))
              for path, (b, lines) in parsed.items()}
    trees = {}
    for path, (code, _lines, fns) in parsed.items():
        trees.setdefault(_tree(path), []).append((code, fns))
    for path, raw in (index_texts or {}).items():
        if path not in parsed:
            blanked = blank(raw)
            code = blank_preprocessor(blanked)
            trees.setdefault(_tree(path), []).append((code, functions(code, pairs=arm_brace_pairs(blanked))))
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
    blanked = blank(raw)
    code = blank_preprocessor(blanked)
    handlers = {m.group(1) or m.group(2) for m in SIGNAL_INSTALL.finditer(code)} - {'SIG_DFL', 'SIG_IGN'}
    out = []
    for name, s, e, _ in (functions(code, pairs=arm_brace_pairs(blanked)) if handlers else ()):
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


# Rule 8. The Linux and Windows ports share one SQLite binding, and every call it makes that takes
# the connection's mutex runs parked (see the header comment in cn1_db_sqlite_impl.h for why).
# The header is generated into each port's build from here, so it is read raw: its natives are the
# body of a #define, which blank_preprocessor would erase.
SQLITE_PARKED_FILES = ['vm/ByteCodeTranslator/src/cn1_db_sqlite_impl.h', 'Ports/iOSPort/nativeSources/IOSNative.m']
# Natives written as the body of a #define. Rules 1-7 read them un-macroed (unmacro), as code.
MACRO_BINDINGS = ['vm/ByteCodeTranslator/src/cn1_db_sqlite_impl.h']
# Beyond the two bindings, every scanned file that calls sqlite3_ is held to rule 8's mutex check,
# except the backend's binding: it offloads its slow calls parked and serializes each connection in
# Java (Db's gate), so no thread there waits on a mutex another one holds.
SQLITE_EXEMPT_DIRS = ('vm/backend/native/',)
# Per file, (calls, regions, functions): a parser that matches nothing must not report clean. The
# header's functions are its natives read un-macroed; read without unmacro it has a handful.
SQLITE_FLOORS = {'vm/ByteCodeTranslator/src/cn1_db_sqlite_impl.h': (45, 30, 150),
                 'Ports/iOSPort/nativeSources/IOSNative.m': (34, 62, 1200)}
SQLITE_CALL = re.compile(r'\bsqlite3_(\w+)\s*\(')
# No connection mutex (read off the bundled amalgamation, cn1_sqlite3_amalgamation.h): a field
# read, a code's text, the allocator (whose own mutex is a leaf, never held across anything that
# waits), and what a SQL function calls on the thread that already holds the connection's mutex.
# Not sqlite3_changes, sqlite3_last_insert_rowid or sqlite3_get_autocommit: each reads one field,
# but takes the connection's mutex to do it.
SQLITE_UNLOCKED = re.compile(
    r'(?:column_count|bind_parameter_count|bind_parameter_index|bind_parameter_name|data_count'
    r'|stmt_readonly|sql|db_handle|context_db_handle|errstr|libversion(?:_number)?|free|malloc'
    r'|realloc|user_data|value_\w+|result_\w+)$')
# `#define cn1SqlKey(db, k, n) sqlite3_key(...)`: the alias is checked where it is called.
SQLITE_ALIAS = re.compile(
    r'^[ \t]*#[ \t]*define[ \t]+(\w+)(?:\([^)]*\))?(?:[ \t]|\\\n)+\(?[ \t]*sqlite3_(\w+)\b', re.M)
PARKED_SPAN = re.compile(r'\bCN1_PARKED(_TS)?\s*\(')
PARKED_ONLY = re.compile(r'(?://|/\*)\s*cn1-parked-only:\s*\S')
# A declaration (`extern int sqlite3_key(sqlite3 *db, ...)`) is not a call: a type name in front of
# the name (`*` counts only after one, so `(*sqlite3_errmsg(d))` is a call), on this side of any
# preprocessor line, and a parameter list -- every parameter a type with an optional name.
DECLARED_BY = re.compile(r'\b(?!return\b|else\b|do\b|case\b|sizeof\b)[A-Za-z_]\w*(?:\s*\*)*\s*$')
PARAMETER = re.compile(r'^\s*(?:\.\.\.|(?:(?:const|volatile|unsigned|signed|struct|enum|union)\s+)*'
                       r'[A-Za-z_]\w*(?:\s*\*+\s*|\s+)(?:const\s*)?(?:[A-Za-z_]\w*)?\s*(?:\[\s*\])?'
                       r'|(?:(?:const|unsigned|signed|struct)\s+)*[A-Za-z_]\w*\s*\**\s*'
                       r'\(\s*\*\s*(?:[A-Za-z_]\w*)?\s*\)\s*\([^()]*\)'   # void (*xDel)(void*)
                       r'|void|char|short|int|long|float|double|size_t)\s*$')
# An empty parameter list, `int sqlite3_key();`, is a declaration only after a word that starts
# one: a bare macro line (`POOL_BEGIN`) followed by a call has the same shape otherwise.
DECLARATION_HEAD = re.compile(r'^\s*(?:extern|static|typedef|SQLITE_API|void|int|long|char|short'
                              r'|unsigned|signed|const|double|float)\b')
PARKED_EXIT = re.compile(r'(?<![\w@])(?:return|goto|throw)\b|@throw\b|\b(?:_?longjmp|siglongjmp)\s*\(')
# cn1_globals.h forbids both inside CN1_PARKED: a pool drained, or a lock held, across the park.
PARKED_FORBIDDEN = re.compile(r'\bPOOL_END\b|@synchronized\b')
# A Java object's storage read while parked: the collector may be moving or sweeping it.
PARKED_HEAP = re.compile(r'\bCN1_ARRAY_DATA\s*\(|\(\s*JAVA_ARRAY\s*\)|\bstruct\s+obj__\w+'
                         r'|->java_\w+|\bcn1Str\w*\s*\(|->\s*length\b')
# Storage taken from a Java array or String, and what keeps its object reachable past a region.
STORAGE_OF = re.compile(r'(?:\b(?:CN1_ARRAY_DATA|cn1StrChars)\s*\((?:\s*\()*\s*(?:\(\s*\w+\s*\**\s*\)\s*)?'
                        r'|\(\s*\(\s*JAVA_ARRAY\s*\)\s*(?=\w+\s*\)\s*->\s*data\b))'   # the macro written out
                        r'(\w+)\s*\)(?:\s*->\s*data\b)?'
                        r'(?!\s*(?:\(|\w+\b(?!\s*:)))')   # `((JAVA_ARRAY)v)`: JAVA_ARRAY then v was a cast;
                        # `CN1_ARRAY_DATA(a) length:n]` is a message's next keyword
# A String's cached NSString: owned by the String, released when its slot is reclaimed. Every
# message sent to it, or to what it answers, is taken to carry it (`[p UTF8String]` does).
# toNSString(<thread state>, s): either PASS_ARG macro, or a state variable or getter and a comma.
PEER_OF = re.compile(r'\btoNSString\s*\(\s*(?:CN1_THREAD_(?:GET_)?STATE_PASS_ARG|\w+(?:\s*\(\s*\))?\s*,)\s*'
                     r'(?:\(\s*\w+\s*\**\s*\)\s*)?(\w+)\s*\)')
RETURN_EXPR = re.compile(r'\breturn\b([^;]*);')
# The sockets' asm barrier (with the "memory" clobber that keeps it after the call) and
# nativeMethods.m's store to a volatile static are the same promise under the names those files
# define; the names are trusted, not their definitions.
KEPT_ALIVE = re.compile(r'\b(?:CN1_KEEP_ALIVE|CN1_SOCKET_KEEP_ALIVE|CN1_KEEP_ALIVE_ACROSS_SAFEPOINT)'
                        r'\s*\(\s*(\w+)\s*\)')
ALIAS_OF = re.compile(r'\b(\w+)\s*=\s*(?:\(\s*\w+\s*\**\s*\)\s*)?(\w+)\s*;')
C_WORDS = frozenset('if else for while do switch case return sizeof goto break continue'.split())
# A park or resume inside a region nests inside the region's own and leaves it active.
PARKED_PARKING = re.compile(r'\bCN1_(?:YIELD|RESUME)_THREAD\w*|\bcn1GcTryResumeActive\b')
# CN1_PARKED_TS is a do { } while (0): a break or continue of its own leaves without the resume.
PARKED_JUMP = re.compile(r'(?<![\w@])(break|continue)\b')
LOOP_HEAD = re.compile(r'(?:\bfor\s*\([^{}]*\)|\b(while|switch)\s*\([^{};]*\)|\bdo)\s*$')


def _close_paren(code, i):
    depth = 0
    for j in range(i, len(code)):
        if code[j] == '(':
            depth += 1
        elif code[j] == ')':
            depth -= 1
            if depth == 0:
                return j
    return len(code)


def _first_comma(code, lo, hi):
    depth = 0
    for j in range(lo, hi):
        c = code[j]
        if c in '([{':
            depth += 1
        elif c in ')]}':
            depth -= 1
        elif c == ',' and depth == 0:
            return j
    return hi


def _statement_head(code, lo, pos):
    """The text of the statement that ends at pos, back to the `;`, `{` or `}` that starts it,
    skipping parenthesized text (a for header's own semicolons)."""
    depth = 0
    i = pos - 1
    while i >= lo:
        c = code[i]
        if c == ')':
            depth += 1
        elif c == '(':
            depth -= 1
        elif depth == 0 and c in ';{}':
            break
        i -= 1
    return code[i + 1:pos]


def unmacro(raw):
    """A file whose natives are #define bodies, made plain code with every offset kept: the first
    line of a continued #define becomes spaces, each continuation backslash a space, `##` two."""
    out = []
    cont = False
    for line in raw.split('\n'):
        ends = line.rstrip().endswith('\\')
        if not cont and ends and line.lstrip().startswith('#'):
            out.append(' ' * len(line))
        elif cont or ends:
            out.append(re.sub(r'\\(\s*)$', r' \1', line).replace('##', '  '))
        else:
            out.append(line)
        cont = ends
    return '\n'.join(out)


def _split_args(text):
    parts, depth, cur = [], 0, []
    for c in text:
        if c in '([{':
            depth += 1
        elif c in ')]}':
            depth -= 1
        if c == ',' and depth == 0:
            parts.append(''.join(cur))
            cur = []
        else:
            cur.append(c)
    parts.append(''.join(cur))
    return [p.strip() for p in parts]


def _is_declaration(code, start, open_paren):
    before = code[max(0, start - 200):start].split('\n')
    for k in range(len(before) - 2, -1, -1):
        if before[k].lstrip().startswith('#'):
            before = before[k + 1:]
            break
    before = '\n'.join(before)
    if not DECLARED_BY.search(before[-80:]):
        return False
    args = code[open_paren + 1:_close_paren(code, open_paren)]
    if not args.strip():
        return DECLARATION_HEAD.match(re.split(r'[;{}]', before)[-1]) is not None
    return all(PARAMETER.match(p) for p in _split_args(args))


def _parameters(fcode, body_start):
    """The parameter names of the function whose body opens at body_start, in order."""
    head = fcode[max(0, body_start - 800):body_start].rstrip()
    head = head.replace('CN1_THREAD_STATE_MULTI_ARG', 'CODENAME_ONE_THREAD_STATE,')
    if not head.endswith(')'):
        return []
    depth = 0
    for i in range(len(head) - 1, -1, -1):
        if head[i] == ')':
            depth += 1
        elif head[i] == '(':
            depth -= 1
            if depth == 0:
                names = []
                for p in _split_args(head[i + 1:-1]):
                    m = re.search(r'(\w+)\s*(?:\[\s*\])?$', p)
                    names.append(m.group(1) if m else '')
                return names
    return []


def _call_args(code, m):
    """The arguments of the call whose name m matched (m ends at the open parenthesis)."""
    op = m.end() - 1
    text = code[op + 1:_close_paren(code, op)].replace('CN1_THREAD_STATE_PASS_ARG', 'threadStateData,')
    out = []
    for a in _split_args(text):
        a = re.sub(r'^(?:\(\s*\w+\s*\**\s*\)\s*)?&?\s*', '', a)   # a cast, an address
        out.append(a if re.match(r'^\w+$', a) else '')
    return out


# Calls whose result points into the storage they are handed: what they answer carries it.
POINTS_INTO = frozenset('strchr strrchr strstr strpbrk memchr memrchr memmem strcasestr strnstr strchrnul '
                        'strsep strtok strtok_r wcschr wcsrchr wcsstr basename dirname'.split())
# Calls that answer the destination they are handed first: `q = memmove(p, ...)` points where p does.
ANSWERS_FIRST = frozenset('memcpy memmove strcpy strncpy strcat strncat stpcpy stpncpy'.split())
CALL_HEAD = re.compile(r'\b(\w+)\s*\(')


def _strip_calls(rhs, unknown=False):
    """rhs with every call taken out whole, `(size_t)n` and `(a + b)` arguments included -- a call
    uses what it is handed and answers something else -- except one that answers a pointer into
    its argument, which leaves its arguments in place, and one that answers its destination, which
    leaves that. With `unknown`, only a call known to answer something else is taken out: what
    `p = skipws(p)` answers may still point into what p held."""
    pos = 0
    while True:
        m = CALL_HEAD.search(rhs, pos)
        if m is None:
            return rhs
        if m.group(1) in C_WORDS and m.group(1) != 'sizeof':
            pos = m.end()
            continue
        close = _close_paren(rhs, m.end() - 1)
        name = m.group(1)
        if name in POINTS_INTO or name.endswith('NoCopy') or unknown and name not in COPIES \
                and name not in ANSWERS_FIRST and name != 'sizeof':
            keep = rhs[m.end():close]
        elif name in ANSWERS_FIRST:
            keep = (_split_args(rhs[m.end():close]) or [''])[0]
        else:
            keep = ''
        rhs = rhs[:m.start()] + ' ' + keep + ' ' + rhs[close + 1:]
        pos = m.start()


@functools.lru_cache(maxsize=None)
def _use_re(holder):
    """What reads holder: the name, or for a field (`job.data`, from `job.data = p`) the struct
    anywhere but through another of its fields -- `&job` hands the field on, `job.result` does not."""
    if '.' not in holder:
        return re.compile(r'\b%s\b' % re.escape(holder))
    base, field = holder.split('.', 1)
    return re.compile(r'\b%s\b(?!\s*(?:\.|->)\s*(?!%s\b)\w)' % (re.escape(base), re.escape(field)))


def _lvalue_pat(holder):
    """The pattern of holder written as the target of an assignment."""
    if '.' not in holder:
        return re.escape(holder)
    base, field = holder.split('.', 1)
    return r'%s\s*(?:\.|->)\s*%s' % (re.escape(base), re.escape(field))


# An assignment: the name it writes, its first field (`job.data = p` writes job.data; `iov[0].iov_base
# = p` writes iov.iov_base, which every use of iov but through another field reads), and the value.
ASSIGNMENT = re.compile(r'\s*(?:[\w\s*]*?\b)?(\w+)(?:\s*\[[^\]]*\])*(?:\s*(?:->|\.)\s*(\w+))?'
                        r'(?:\s*(?:\[[^\]]*\]|(?:->|\.)\s*\w+))*\s*=(?!=)(.*)$', re.S)
# What precedes a statement's own text: an if, loop or switch head, else, do, a case or goto label.
STATEMENT_LEAD = re.compile(r'\s*(?:(?:if|while|for|switch)\s*\(|else\b|do\b|case\b[^:;]*:(?!:)|default\s*:'
                            r'|\w+\s*:(?!:))')


# An assignment in the head of an if, loop or switch: after `(`, `,`, `;`, `&&` or `||`.
HEAD_ASSIGNMENT = re.compile(r'(?<=[(,;&|])\s*(?:[\w\s*]*?\b)?(\w+)(?:\s*\[[^\]]*\])*(?:\s*(?:->|\.)\s*(\w+))?'
                             r'(?:\s*(?:\[[^\]]*\]|(?:->|\.)\s*\w+))*\s*=(?!=)')


def _head_assignments(code, a, b):
    """(start, end, holder, rhs) for each assignment in the head [a, b) of an if, loop or switch:
    `for (char *p = ...; ...; q = p)`, `if ((p = ...) != NULL)`, `while ((q = strchr(p, 44)))`.
    The value runs to a comma or semicolon at its own depth, or to the parenthesis around it."""
    out = []
    for m in HEAD_ASSIGNMENT.finditer(code, a, b):
        depth, j = 0, m.end()
        while j < b:
            c = code[j]
            if c in '([{':
                depth += 1
            elif c in ')]}':
                if depth == 0:
                    break
                depth -= 1
            elif c in ',;' and depth == 0:
                break
            j += 1
        out.append((m.start(1), j, m.group(1) + ('.' + m.group(2) if m.group(2) else ''), code[m.end():j]))
    return out


def _initializer_brace(code, i, depth=0):
    """Whether the `{` at i opens a value -- an initializer (`= { p, n }`, one nested in another), an
    Objective-C literal (`@{ ... }`) or a compound literal (`(struct iovec){ ... }`) -- not a block."""
    before = code[max(0, i - 200):i].rstrip()
    if before[-1:] in ('=', ',', '@'):
        return True
    if before[-1:] == '{' and depth < 8:
        return _initializer_brace(code, max(0, i - 200) + len(before) - 1, depth + 1)
    if before[-1:] == ')':
        o = _open_paren_of(code, max(0, i - 200) + len(before) - 1)
        return o is not None and re.search(r'(?:[=,(&?:]|\breturn)\s*$', code[max(0, o - 40):o]) is not None
    return False


def _open_paren_of(code, close):
    """The offset of the bracket that the `)`, `]` or `}` at close closes, or None."""
    depth = 0
    for i in range(close, max(-1, close - 4000), -1):
        if code[i] in ')]}':
            depth += 1
        elif code[i] in '([{':
            depth -= 1
            if depth == 0:
                return i
    return None


def _assignments(code, lo, hi):
    """(start, end, holder, rhs) for each assignment in [lo, hi): statements split at `;`, at braces
    and at commas outside parentheses (`char *p = ..., *q = ...`), read past the head of the if, loop
    or else they are the body of, and the head's own assignments. An initializer's braces (`= { p, n
    }`, `@{ ... }`, `(struct iovec){ ... }`) are part of its value."""
    out = []
    parts, depth, begin, i = [], 0, lo, lo
    while i < hi:
        c = code[i]
        if c in '([':
            depth += 1
        elif c in ')]':
            depth = max(0, depth - 1)
        elif c == '{' and depth == 0 and _initializer_brace(code, i):
            close = _close_brace(code, i, hi)
            i = close
        elif depth == 0 and c in ';{},':
            parts.append((begin, i))
            begin = i + 1
        i += 1
    parts.append((begin, hi))
    for a, b in parts:
        while True:
            m = STATEMENT_LEAD.match(code, a, b)
            if m is None:
                break
            if m.group(0).endswith('('):
                close = _close_paren(code, m.end() - 1)
                out += _head_assignments(code, m.end(), min(close, b))
                a = close + 1
            else:
                a = m.end()
            if a <= m.start():
                break
        m = ASSIGNMENT.match(code[a:b])
        if m is None:
            continue
        holder = m.group(1) + ('.' + m.group(2) if m.group(2) else '')
        out.append((a, b, holder, m.group(3)))
    return out


@functools.lru_cache(maxsize=4)
def _file_assignments(code):
    found = sorted(_assignments(code, 0, len(code)))
    return found, [a for a, _, _, _ in found]


def _assignments_within(code, lo, hi):
    """_assignments of the statements that start in [lo, hi), read once per file: one that runs on
    past hi has its value cut there."""
    found, starts = _file_assignments(code)
    out = []
    for a, b, holder, rhs in found[bisect.bisect_left(starts, lo):bisect.bisect_left(starts, hi)]:
        if b > hi:
            rhs = rhs[:max(0, len(rhs) - (b - hi))]
            b = hi
        out.append((a, b, holder, rhs))
    return out


def _close_brace(code, at, hi):
    """The offset of the brace that closes the one at `at`, or hi."""
    depth = 0
    for i in range(at, hi):
        if code[i] == '{':
            depth += 1
        elif code[i] == '}':
            depth -= 1
            if depth == 0:
                return i
    return hi


def _carried(rhs, names, messages, unknown=False):
    """What of the expression rhs can carry storage: without its calls (but what a POINTS_INTO call is
    handed; with `unknown`, `_strip_calls`) and its messages (but, with `messages`, the receiver of
    one sent to one of names, and what a *NoCopy: message is handed, which it keeps). Without
    `messages` (raw storage, not a retained NSString), a message keeps every argument it is not
    known to copy (`[NSValue valueWithPointer:p]`; not `[NSData dataWithBytes:p length:n]`)."""
    def message(k):
        text = k.group(0)
        same = IDENTITY_MESSAGE.match(text)
        if same and ':' not in text:
            return ' %s ' % same.group(1)   # `[x autorelease]` is x
        if not messages:
            if not _class_message(text):
                return ' '
            return ' %s ' % _kept_args(text)
        if re.search(r'NoCopy\s*:', text):
            return ' %s ' % text[1:-1]
        return ' %s ' % k.group(1) if k.group(1) in names else ' '
    rhs = _strip_calls(ALLOC_ANYWHERE.sub(r'\1', rhs), unknown)   # `[[NSData alloc] init...]`: sent to the class
    while True:
        # The receiver is a name, or a literal (`[@"file:" stringByAppendingString:ns]`, blanked).
        calls = re.sub(r'(?<![\w\])])\[\s*(?:@\s*|(\w+)\b)[^\[\]]*\]', message, rhs)
        if calls == rhs:
            return rhs
        rhs = _strip_calls(calls, unknown)


WORD = re.compile(r'[A-Za-z_]\w*')
MESSAGE_HEAD = re.compile(r'(?<![\w\])])\[\s*([a-z_]\w*(?:\s*(?:\.|->)\s*\w+|\s*\[[^\[\]]*\])*)\s+(?=\w+\s*:)')


def _receiver_name(text):
    """A receiver as a holder is named: `job->sink` and `job.sink` are job.sink, `sinks[0]` is sinks;
    None for self or super themselves, which is every region of an Objective-C method."""
    text = re.sub(r'\[[^\[\]]*\]', '', text)
    m = re.match(r'\s*([A-Za-z_]\w*)(?:\s*(?:\.|->)\s*(\w+))?', text)
    if m is None or m.group(2) is None and m.group(1) in ('self', 'super'):
        return None
    return m.group(1) + ('.' + m.group(2) if m.group(2) else '')


FIRST_NAME = re.compile(r'^(?:\(\s*[\w\s*]+\)\s*)*&?\s*([A-Za-z_]\w*)')


@functools.lru_cache(maxsize=8)
def _keeping_sites(code, messages):
    """(where, keeper, arguments, their words) for each call or message that keeps what it is handed
    in something that outlives it: a call outside COPIES in its first argument, the handle
    (`sqlite3_bind_blob(st, 1, p, n, SQLITE_STATIC)`, `curl_easy_setopt(job->curl, ..., p)`; not with
    SQLITE_TRANSIENT, which copies), a message that does not copy in its receiver. A cached NSString
    (`messages`) is retained by what keeps it, so none of this applies to one."""
    if messages:
        return []
    out = []
    for m in CALL_HEAD.finditer(code):
        name = m.group(1)
        if name in C_WORDS or name in COPIES or name in POINTS_INTO:
            continue
        close = _close_paren(code, m.end() - 1)
        args = [a for a in _split_args(code[m.end():close]) if a and a != 'threadStateData']
        if len(args) < 2 or any(a == 'SQLITE_TRANSIENT' for a in args):
            continue
        first = FIRST_NAME.match(args[0])
        if first is None or CONSTANT_ARG.match(first.group(1)) or first.group(1) in ('self', 'super') \
                or _local_array(code, first.group(1), m.start()):
            continue   # `char buf[256]; copy_utf8(buf, p, ...)`: an array holds no pointer it is handed
        out.append((m.start(), first.group(1), args[1:]))
    for m in MESSAGE_HEAD.finditer(code):
        keeper = _receiver_name(m.group(1))
        if keeper is None:
            continue
        close, depth = m.start(), 0
        for close in range(m.start(), len(code)):
            depth += {'[': 1, ']': -1}.get(code[close], 0)
            if depth == 0:
                break
        parts = re.split(r'\b(\w+)\s*:(?!:)', _flat_keep(code[m.end():close]))
        args = [parts[i + 1] for i in range(1, len(parts) - 1, 2)
                if not _copies_under(parts[i], code[m.start():close])]
        if args:
            out.append((m.start(), keeper, args))
    return [(at, keeper, args, frozenset(WORD.findall(' '.join(args))))
            for at, keeper, args in sorted(out)]


@functools.lru_cache(maxsize=4)
def _bodies(code):
    """Where each brace at the top level of the file opens, in order: a function body's among them
    (in an `extern "C" {` block the block's; `_local_array` checks scope by itself)."""
    out, depth = [], 0
    for i, c in enumerate(code):
        if c == '{':
            if depth == 0:
                out.append(i)
            depth += 1
        elif c == '}':
            depth = max(0, depth - 1)
    return out


# Element types an array of which holds no pointer: `char buf[256]` is handed a pointer to copy into.
SCALAR_TYPE = (r'(?:(?:const|static|unsigned|signed|volatile|long|short)\s+)*'
               r'(?:char|short|int|long|float|double|size_t|ssize_t|BOOL|bool|unichar|Byte|UInt8|UInt16|UInt32'
               r'|UInt64|SInt32|u?int(?:8|16|32|64)_t|JAVA_(?:BYTE|CHAR|SHORT|INT|LONG|FLOAT|DOUBLE|BOOLEAN)'
               r'|JAVA_ARRAY_(?:BYTE|CHAR|SHORT|INT|LONG|FLOAT|DOUBLE|BOOLEAN)|j(?:byte|char|short|int|long|float|double|boolean)'
               r'|uint8|UniChar|UTF8Char|UTF16Char|GLfloat|GLint|GLuint|GLubyte|GLushort|GLshort|GLbyte|GLsizei'
               r'|NSInteger|NSUInteger|CGFloat|unsigned|signed)')


def _local_array(code, name, at):
    """Whether name is declared before at, in the function that holds at, as an array of something
    of a scalar type (`char buf[256];`, SCALAR_TYPE) whose block is still open there: it holds no
    pointer it is handed. An element read (`h[0]`) is not a declaration, and an array of pointers,
    structs or a typedef the gate cannot see through (`char* parts[4]`, `CFTypeRef refs[2]`) may
    hold one."""
    bodies = _bodies(code)
    k = bisect.bisect_right(bodies, at)
    start = bodies[k - 1] if k else 0
    for d in re.finditer(r'(?:^|[;{}])\s*%s\s+(?:\**\s*\w+(?:\s*\[[^\]]*\])*\s*(?:=(?:[^,;(){}]|\([^()]*\)|\{[^{}]*\})*)?,\s*)*%s\s*\[[^\]]*\](?:\s*\[[^\]]*\])*\s*[;=]'
                         % (SCALAR_TYPE, re.escape(name)), code[start:at]):
        depth = 0   # still in scope at `at`: no brace closes the block it was declared in
        for c in code[start + d.end():at]:
            depth += {'{': 1, '}': -1}.get(c, 0)
            if depth < 0:
                break
        else:
            return True
    return False


def _kept_args(text):
    """The arguments of the message text that it keeps: under every keyword that neither copies nor
    takes a number."""
    parts = re.split(r'\b(\w+)\s*:(?!:)', text[1:-1])
    return ' '.join(parts[i + 1] for i in range(1, len(parts) - 1, 2)
                    if not _copies_under(parts[i], text))


ALLOC_MESSAGE = re.compile(r'\[\s*([A-Z]\w*)\s+(?:alloc|new)\s*\]$')
ALLOC_ANYWHERE = re.compile(r'\[\s*([A-Z]\w*)\s+(?:alloc|new)\s*\]')
# A message that answers its receiver: `[[[NSData alloc] initWithBytesNoCopy:...] autorelease]` is
# the NoCopy value itself, and so is a copy of one, which an immutable NSData answers with itself.
IDENTITY_MESSAGE = re.compile(r'^\[(.*)\s(?:autorelease|retain|copy)\s*\]$', re.S)


def _flat_keep(text):
    """text with every message nested in it blanked to spaces (a message's own arguments are not its
    nested messages'), subscripts kept (`@(p[i])`), and a conditional's `?` ... `:` made no keyword."""
    def one(k):
        if re.search(r'[\w)\]\x03]\s*$', text[:k.start()]):
            return '\x02' + k.group(0)[1:-1] + '\x03'   # a subscript: kept, its brackets hidden
        same = IDENTITY_MESSAGE.match(k.group(0))
        if same and ':' not in k.group(0):
            return same.group(1)   # `[x autorelease]` is x
        alloc = ALLOC_MESSAGE.match(k.group(0))
        if alloc:
            return alloc.group(1)   # `[[NSData alloc] initWithBytesNoCopy:...]` is sent to the class
        if _class_message(k.group(0)):
            return ' %s ' % _kept_args(k.group(0))   # `[NSValue valueWithPointer:p]` keeps p
        return ' ' * len(k.group(0))
    while True:
        flat = re.sub(r'\[[^\[\]]*\]', one, text)
        if flat == text:
            break
        text = flat
    text = re.sub(r'\?([^?:]*):', lambda k: '?' + k.group(1) + ' ', text)
    return text.replace('\x02', '[').replace('\x03', ']')


@functools.lru_cache(maxsize=4096)
def _carried_raw(arg):
    """_carried of a call or message argument, for raw storage: the same whatever names are asked."""
    return _carried(arg, frozenset(), False)


def _hands(arg, name):
    """Whether the argument text hands over what name holds: the name itself, cast, offset, chosen
    or taken by address (`(const void*) p`, `p + off`, `n ? p : NULL`, `&p[off]`), not an element of
    it (`p[i]`) or what a call made of it (`toNSString(p)`, `strlen(p)`)."""
    if name.split('.')[0] not in arg:
        return False
    if _pointer_distance(arg):
        return False   # `(int)(p - out)`: the distance between two pointers, not either
    carried = _carried_raw(arg)
    for u in _use_re(name).finditer(carried):
        after, before = carried[u.end():], carried[:u.start()]
        if re.match(r'\s*\[', after) and not re.search(r'&\s*$', before):
            continue   # `p[i]`: an element
        if re.search(r'(?:[*!]|[=!<>]=|[<>])\s*$', before) or re.match(r'\s*(?:[=!<>]=|<(?!<)|>(?!>))', after):
            continue   # `*p`, `!p`, `p != NULL`: a value or a truth, not the pointer
        return True
    return False


def _pointer_distance(arg):
    """Whether arg is a number made of the distance between two pointers: an integer cast of a
    group that is one name less another and nothing else, with arithmetic on constants after it
    (`(int)(p - out)`, `(int)(p - out) + 1`, `(int)((p) - out)`). Without types `(long)(p - n)` cannot be told from it,
    so anything more -- `(long)(p + (n - m))`, `(int)(p + n - out)` -- is taken as the address."""
    m = INTEGER_CAST.match(arg)
    if m is None:
        return False
    close = _close_paren(arg, m.end() - 1)
    inner = arg[m.end():close].strip()
    while inner.startswith('(') and _close_paren(inner, 0) == len(inner) - 1:
        inner = inner[1:-1].strip()
    inner = re.sub(r'\(\s*([A-Za-z_][\w.]*(?:\s*->\s*\w+)*)\s*\)', r'\1', inner)   # `(p) - out`
    return re.match(r'[A-Za-z_][\w.]*(?:\s*->\s*\w+)*\s*-(?!>)\s*[A-Za-z_][\w.]*(?:\s*->\s*\w+)*$', inner) is not None \
        and re.match(r'\s*(?:[-+*/%]\s*(?:\d[\w.]*|sizeof\s*\([^()]*\))\s*)*$', arg[close + 1:]) is not None
    # only numbers after it: `(long)(p - out) + p` is the address again


# `(int)(p - out)`: a cast of the address itself (`(long)p`, `(uintptr_t)p`) still holds
# it, and so does an argument that only starts with a cast (`(int)n ? p : out`).
INTEGER_CAST = re.compile(r'\s*\(\s*(?:(?:unsigned|signed|long|short|const)\s+)*(?:int|long|short|char|size_t|ssize_t'
                          r'|ptrdiff_t|NSInteger|NSUInteger|u?int(?:8|16|32|64)_t|BOOL|bool|double|float|unsigned|signed)'
                          r'\s*\)\s*\(')


def _derived(code, lo, hi, names, messages=False, at=None, pairs=None, kept=False):
    """names, and every variable assigned in [lo, hi) from an expression that carries one of them:
    `bytes = n ? (const void*)data : ""` carries data; `rc = f(data)` and `d = [NSData
    dataWithBytes:data length:n]` do not -- a call or a message uses it, and `data[i]` carries it.
    With `messages`, a message sent to one of them carries it, `c = [p UTF8String]`: what an
    NSString answers can be its own storage. One that only takes it as an argument does not.
    With `at` (name -> where it was given what it carries) and `pairs`, a name carries nothing
    once a statement that runs on every path to the use gave it another value (`q = p + off;
    p = NULL;` leaves q holding it, and p not), and `at` is filled in for every name found.
    With `kept`, one handed to a call outside COPIES makes the call's first argument, the handle
    such APIs keep it in, hold it (`sqlite3_bind_blob(st, 1, p, n, SQLITE_STATIC)` makes st a
    holder; `g(p, n)` makes nothing one), and one handed to a message
    that does not copy it makes a receiver that is not a class hold it (`[sink setData:d]`)."""
    names = set(names)
    assigns = _assignments_within(code, lo, hi)
    sites = [t for t in _keeping_sites(code, messages) if lo <= t[0] < hi] if kept else ()

    def give(n, b):
        if at is not None and at.get(n, -1) < b:
            at[n] = b
        if n not in names:
            names.add(n)
            return True
        return False

    def carries(n, t):
        if at is None or pairs is None or n not in at:
            return True
        return at[n] <= t and _reassigned_before(code, n, at[n], t, pairs) is None
    grew = True
    while grew:
        grew = False
        by_word = {}   # names by their first word: a value is tested only for the names it spells
        for n in names:
            by_word.setdefault(n.split('.')[0], []).append(n)
        for a, b, lhs, rhs in assigns:
            if lhs.split('.')[0] in names and lhs not in names:
                continue
            rhs = _carried(rhs, names, messages)
            if not any(_use_re(n).search(rhs) and carries(n, a)
                       for w in set(WORD.findall(rhs)) for n in by_word.get(w, ())):
                continue
            grew = give(lhs, b) or grew   # at: its `;`, where a reassignment that follows starts
            by_word.setdefault(lhs.split('.')[0], []).append(lhs)
        if not kept:
            continue
        for at_, keeper, args, words in sites:
            if keeper in names:
                continue
            if any(carries(n, at_) and _hands(a, n) for w in words for n in by_word.get(w, ()) for a in args):
                stop = code.find(';', at_)
                grew = give(keeper, hi if stop < 0 else min(stop, hi)) or grew
    return names


def _jumps_out(code, lo, pos, kw):
    """True when the break/continue at pos belongs to no loop (or, for break, switch) opened
    inside [lo, pos) -- so it would leave the parked region itself."""
    if re.search(r'\b(?:for|while)\s*\(|\bdo\b', _statement_head(code, lo, pos)):
        return False   # an unbraced loop: `for (...) if (x) break;`
    depth = 0
    for i in range(pos - 1, lo - 1, -1):
        c = code[i]
        if c == '}':
            depth += 1
        elif c == '{':
            if depth:
                depth -= 1
                continue
            m = LOOP_HEAD.search(code[max(lo, i - 300):i])
            if m is not None and (kw == 'break' or m.group(1) != 'switch'):
                return False
    return True


def _runs_after(code, lo, pos, pairs):
    """True when the statement at pos runs on every path that falls out of the statement ending at
    lo without leaving the function: no block opened in [lo, pos) is still open at pos (braces
    matched per #if arm, `pairs`), and it is not the body of an unbraced if, else or loop. A path
    that leaves first is _exit_findings' to judge."""
    if re.search(r'\b(?:if|while|for|switch)\s*\(|\belse\b|\bdo\b', _statement_head(code, lo, pos)):
        return False
    opens = [m.start() for m in OPEN_BRACE.finditer(code, lo, pos)]
    if any(pairs.get(b, len(code)) > pos for b in opens):
        return False
    # A case label between them of a switch still open at pos: the statement after it is where
    # the switch jumps for that case, and the path from lo leaves by a `break` before it. A label
    # of a switch that ended in between (opened before lo or not) says nothing about pos.
    return not any(pairs.get(_innermost_open(pairs, c.start()), -1) > pos
                   for c in CASE_LABEL.finditer(code, lo, pos))


def _innermost_open(pairs, at):
    """The brace of the innermost block holding offset at, or -1."""
    best = -1
    for b, c in pairs.items():
        if best < b < at < c:
            best = b
    return best


OPEN_BRACE = re.compile(r'\{')
CASE_LABEL = re.compile(r'\b(?:case\b[^;:{}]*|default\s*):(?!:)')
# What opens a block literal or a C++ lambda: a return in its body leaves the block, not the
# function around it.
CLOSURE_HEAD = re.compile(r'(?:\^\s*(?:\w+\s*)?(?:\([^()]*\))?|\]\s*(?:\([^()]*\))?\s*(?:mutable\s*)?'
                          r'(?:->\s*[\w:<>*&\s]+)?)\s*$')


def _enclosing_opens(code, pairs, lo, pos):
    """The braces opened in [lo, pos) that are still open at pos, innermost first."""
    return [m.start() for m in OPEN_BRACE.finditer(code, lo, pos)
            if pairs.get(m.start(), len(code)) > pos][::-1]


LEAVES_FUNCTION = -1


def _leaves_past(code, pairs, s, e, lo, x):
    """Where the jump at x (return, goto, break, continue, throw) goes, for the region that starts
    at lo in the function s..e: None when it stays inside what follows the region (a break of a
    loop or switch opened after lo, a return in a block literal or lambda, which leaves only that
    body), LEAVES_FUNCTION for a return, a throw, a longjmp or a goto to no label of this
    function, and otherwise the offset it lands at -- past the end of the loop or switch holding
    the region that a break or continue leaves (a continue's loop ends there too), or the label of
    a goto."""
    opens = _enclosing_opens(code, pairs, s, x)
    if any(b >= lo and CLOSURE_HEAD.search(code, max(s, b - 200), b) for b in opens):
        return None
    word = re.match(r'\w+', code[x:])
    w = word.group(0) if word else ''
    if w == 'goto':
        name = re.match(r'goto\s+(\w+)', code[x:])
        label = name and re.compile(r'[;{}:]\s*%s\s*:(?!:)' % re.escape(name.group(1))).search(code, s, e)
        return label.end() if label else LEAVES_FUNCTION
    if w not in ('break', 'continue'):
        return LEAVES_FUNCTION
    loop = r'\b(?:for|while)\s*\(|\bdo\b' + (r'|\bswitch\s*\(' if w == 'break' else '')
    head = _statement_head(code, s, x)
    inner = list(re.finditer(loop, head))
    if inner:   # an unbraced loop, `while (n) if (rc) break;`, is the innermost
        at = x - len(head) + inner[-1].start()
        return None if at >= lo else code.find(';', x) + 1
    for b in opens:
        if re.search(loop.replace(r'\bdo\b', r'\bdo\s*$'), _statement_head(code, s, b)):
            return None if b >= lo else pairs.get(b, len(code)) + 1
    return None


def _lands_kept(code, pairs, s, e, lo, t, keeps, memo=None):
    """Whether every path from a jump that lands at t runs a keep-alive before it leaves: one that
    every path from t reaches, with no jump between them that leaves past it unless a keep-alive
    has run on its way. A jump that lands again is followed, each landing read once (`memo`:
    landing -> what it was found to do), so one back to a landing already followed (a goto to a
    retry label) is a loop, which leaves only by another jump; past 64 landings, it is not."""
    memo = {} if memo is None else memo
    todo, seen = [t], {t}
    while todo:
        u = todo.pop()
        if u not in memo:
            memo[u] = _landing(code, pairs, s, e, lo, u, keeps)
        leaves, onward = memo[u]
        if leaves:
            return False
        for v in onward:
            if v not in seen:
                if len(seen) >= 64:
                    return False
                seen.add(v)
                todo.append(v)
    return True


def _landing(code, pairs, s, e, lo, t, keeps):
    """(whether a path from the landing t leaves with no keep-alive, the landings its jumps go to)."""
    for k in KEPT_ALIVE.finditer(code, t, e):
        if not keeps(k) or not _runs_after(code, t, k.start(), pairs):
            continue
        onward = []
        for y in FUNCTION_EXIT.finditer(code, t, k.start()):
            if any(keeps(j) and _dominates(code, pairs, j.start(), y.start())
                   for j in KEPT_ALIVE.finditer(code, t, y.start())):
                continue
            went = _leaves_past(code, pairs, s, e, lo, y.start())
            if went == LEAVES_FUNCTION:
                return True, []
            if went is not None:
                onward.append(went)
        return False, onward
    return True, []


def _dominates(code, pairs, a, b):
    """Whether the statement at a runs on every path that reaches b (a < b): it is no branch's or
    loop's body, no block holding it closes before b, and no label between them can be jumped to
    past it -- a goto label, or a case label of a switch opened before a."""
    if re.search(r'\b(?:if|while|for|switch)\s*\(|\belse\b|\bdo\b', _statement_head(code, 0, a)):
        return False
    if any(o < a < c < b for o, c in pairs.items()):
        return False
    if any(_innermost_open(pairs, c.start()) < a for c in CASE_LABEL.finditer(code, a, b)):
        return False
    return not any(g.group(0)[0] != '{' or not code[max(0, g.start() - 40):g.start()].rstrip().endswith('@')
                   for g in GOTO_LABEL.finditer(code, a, b))   # `@{ key: v }`, `@ { ... }`: no label


GOTO_LABEL = re.compile(r'[;{}]\s*(?!default\b|case\b)\w+\s*:(?!:)')


def _exclusive(code, pairs, u, x):
    """Whether u and x sit in different arms of one if / else chain, so no path runs both: u in a
    braced arm that closes before x, and x in an else that follows it."""
    for b, c in pairs.items():
        if not b < u < c < x:
            continue
        p = c + 1
        while True:
            m = ELSE_ARM.match(code, p)
            if m is None:
                break
            q = m.end()
            if m.group(1):   # else if (...)
                q = _close_paren(code, q - 1) + 1
            q += len(code[q:q + 200]) - len(code[q:q + 200].lstrip())
            if q < len(code) and code[q] == '{':
                end = pairs.get(q, len(code))
            else:
                end = code.find(';', q)
                end = len(code) if end < 0 else end
            if q <= x <= end:
                return True
            p = end + 1
    return False


ELSE_ARM = re.compile(r'\s*else\b\s*(if\s*\()?')
# What ends a case without falling into the next. Not continue: inside a loop it comes round again.
CASE_JUMP = re.compile(r'(?<![\w@])(?:break|return|goto)\b')


def _opens_loop(code, o):
    """Whether the brace at o opens a loop's body: its statement is only `for (...)`, `while (...)`
    or `do`, not `for (...) if (...)`."""
    head = _statement_head(code, 0, o).strip()
    if head == 'do':
        return True
    m = re.match(r'(?:for|while)\s*\(', head)
    return m is not None and _close_paren(head, m.end() - 1) == len(head) - 1


UNBRACED_LOOP = re.compile(r'\b(?:for|while)\s*\(|\bdo\b')


def _looped(code, pairs, u, x):
    """Whether a loop may hold both u and x (u < x), so a path can come round from u to x on the next
    iteration: a braced loop body holding both, or a loop head in the statement that opens a block
    holding u (`for (;;) if (c) { ... } else return;`, an unbraced body). A region that is no braced
    block's is in no arm `_exclusive` reads, so its own statement needs no look."""
    for o, c in pairs.items():
        if not o < u < c:
            continue
        if _opens_loop(code, o):
            if x < c:
                return True
        elif UNBRACED_LOOP.search(_statement_head(code, 0, o)):
            return True   # the block is an arm of an unbraced loop's body: `for (;;) if (c) { ... }`
    return False


def _off_path(code, pairs, u, x):
    """Whether no path runs u and then x: they sit in different arms of one if / else chain and no
    loop holds them both."""
    return _exclusive(code, pairs, u, x) and not _looped(code, pairs, u, x)


def _later_case(code, pairs, lo, hi, x):
    """Whether x is under a later case label of the switch that holds the region, and the region's
    case ends in a jump of its own before that label, so no path from the region falls through."""
    if _looped(code, pairs, lo, x):
        return False
    for c in CASE_LABEL.finditer(code, hi, x):
        sw = _innermost_open(pairs, c.start())
        if not (sw < lo and x < pairs.get(sw, -1)):
            continue
        for j in CASE_JUMP.finditer(code, hi, c.start()):
            if _innermost_open(pairs, j.start()) == sw and not re.search(
                    r'\b(?:if|while|for|switch)\s*\(|\belse\b|\bdo\b', _statement_head(code, 0, j.start())):
                return True
    return False


# Library calls that read the storage they are handed and keep nothing of it: what they return or
# write is a copy. Any other call a Java array's or String's storage is handed to straight, without a
# variable, is taken to keep it in its other arguments, as sqlite3_bind_blob does in the statement
# when it is told SQLITE_STATIC.
COPIES = frozenset('memcpy memmove memcmp strlen strnlen strcmp strncmp strcpy strncpy strlcpy strcat '
                   'strncat strlcat strdup strndup atoi atol atof strtol strtoul strtod '
                   'snprintf sprintf printf fprintf fwrite write send fread read recv recvfrom sendto pread '
                   'pwrite readv writev SSL_read SSL_write SSL_peek crc32 adler32 CC_MD5_Update CC_SHA1_Update '
                   'CC_SHA224_Update CC_SHA256_Update CC_SHA384_Update CC_SHA512_Update CCHmacUpdate SHA1_Update '
                   'SHA256_Update SHA512_Update MD5_Update HMAC_Update EVP_DigestUpdate EVP_EncryptUpdate '
                   'EVP_DecryptUpdate EVP_CipherUpdate CCCryptorUpdate CCCrypt'.split())
# strchr and its kind keep nothing either, but answer a pointer into the storage: COPIES leaves them
# out so that `q = strchr(CN1_ARRAY_DATA(a), '/')` makes q a holder (`_derived`, POINTS_INTO).


# Selector keywords whose argument is read and copied, nothing of it kept once the message returns:
# the messages' COPIES. Any other message keeps what it is handed, as a call outside COPIES does.
COPYING_KEYWORDS = frozenset('dataWithBytes initWithBytes appendBytes withBytes getBytes stringWithUTF8String '
                             'initWithUTF8String stringWithCString initWithCString stringWithCharacters '
                             'initWithCharacters getCharacters getCString stringWithFormat initWithFormat '
                             'appendFormat write read setBytes setVertexBytes setFragmentBytes '
                             'newBufferWithBytes'.split())
# Keywords that copy only when sent to the Foundation classes that define them: an application's
# own `-initWithString:` (DrawStringTextureCache) may keep the string it is handed.
FOUNDATION_COPYING_KEYWORDS = frozenset('stringWithString initWithString'.split())
FOUNDATION_STRING_RECEIVER = re.compile(r'\[\s*(?:\[\s*)?NS(?:Mutable)?(?:String|AttributedString|URL)\b')


def _copies_under(keyword, text):
    """Whether the message text copies, rather than keeps, what it is handed under keyword."""
    return keyword in COPYING_KEYWORDS or keyword in SCALAR_KEYWORDS \
        or keyword in FOUNDATION_COPYING_KEYWORDS and FOUNDATION_STRING_RECEIVER.match(text) is not None


# Keywords whose argument is a number or a flag: whatever it is computed from, it holds nothing.
SCALAR_KEYWORDS = frozenset('length maxLength count encoding size options atomically freeWhenDone range '
                            'capacity offset index usedLength'.split())


def _class_message(message):
    """Whether the message text (from its `[`) is sent to a class, `[NSValue ...]` or `[[NSData alloc]
    ...]`: its value is an object made of what it is handed. What an instance answers, `[self crc:p
    length:n]`, is no more a holder than what an unknown call answers."""
    return re.match(r'\[\s*(?:\[\s*)?[A-Z]', message) is not None


def _keeper(message):
    """The receiver of the message text that keeps what it is handed, or None: a variable or one of
    its fields (`[sink ...]`, `[self.sink ...]`), never a class or self / super, which is every region
    of an Objective-C method."""
    m = MESSAGE_HEAD.match(message)
    return None if m is None else _receiver_name(m.group(1))


def _message_copies(message):
    """Whether the message text (from its `[` to an argument) copies that argument: the keyword it is
    handed under is one of COPYING_KEYWORDS (`initWithBytesNoCopy:` is not)."""
    keywords = re.findall(r'(\w+)\s*:(?!:)', _flat(message[1:]))
    return bool(keywords) and _copies_under(keywords[-1], ALLOC_ANYWHERE.sub(r'\1', message))


def _flat(text):
    """text without what parentheses and brackets hold: its own top level."""
    while True:
        flat = re.sub(r'\([^()]*\)|\[[^\[\]]*\]', ' ', text)
        if flat == text:
            return text
        text = flat


def _copied(code, m):
    """Whether the storage at m is handed to what copies it: a message but a *NoCopy: one, or a
    COPIES call that answers something else (memcpy answers its destination, which may be this)."""
    message = _message_of(code, m.start())
    if message is not None:
        return _message_copies(message) or not _class_message(message)
    into = _enclosing_call(code, m.start())
    return into is not None and into[0] in COPIES and into[0] not in ANSWERS_FIRST


def _taken(code, m):
    """Whether the storage STORAGE_OF matched at m outlives its expression: held by the variable the
    statement assigns, or handed to a call that may keep it. Not an element read or written in
    place, `((JAVA_ARRAY_INT*) CN1_ARRAY_DATA(a))[i]`, nor one only a copying call is handed."""
    if _element_access(code, m):
        return False
    message = _message_of(code, m.start())
    if message is not None:
        return not _message_copies(message)   # `[NSData dataWithBytes:...]` copies; others keep it
    if _assigned_by(code, m.start()):
        return True
    into = _enclosing_call(code, m.start())
    return into is not None and into[0] not in COPIES


def _element_access(code, m):
    """Whether the storage at m is subscripted or dereferenced on the spot, and not then taken by
    address again (`&((char*) CN1_ARRAY_DATA(a))[off]` is a pointer into it)."""
    j = m.end()
    while j < len(code) and code[j] in ') \t\n':
        j += 1
    before = code[max(0, m.start() - 120):m.start()].rstrip()
    while True:
        stripped = re.sub(r'(?:\(\s*\w[\w\s]*?\**\s*\)|\()\s*$', '', before)
        if stripped == before:
            break
        before = stripped
    if before.endswith('&'):
        return False
    # A pointer cannot be multiplied, so a `*` before it (`return *(int*) CN1_ARRAY_DATA(a)`) reads it.
    return (j < len(code) and code[j] == '[') or before.endswith('*')


# A call argument that names no variable: a number, a macro constant, a literal keyword.
CONSTANT_ARG = re.compile(r'(?:\d\w*|[A-Z][A-Z0-9_]*|nil|true|false)$')


def _call_start(code, pos):
    """Where the name of the call whose argument list holds pos starts (pos when there is none)."""
    depth = 0
    for i in range(pos - 1, -1, -1):
        c = code[i]
        if c in ')]':
            depth += 1
        elif c in '([':
            if depth == 0:
                m = re.search(r'\w+\s*$', code[max(0, i - 120):i]) if c == '(' else None
                return i - len(m.group(0)) if m else pos
            depth -= 1
        elif c in ';{}' and depth == 0:
            return pos
    return pos


def _enclosing_call(code, pos):
    """(name, its arguments) of the call whose argument list holds pos, or None when pos is not a
    call argument (a statement, a condition, a cast)."""
    depth = 0
    i = pos - 1
    while i >= 0:
        c = code[i]
        if c in ')]':
            depth += 1
        elif c in '([':
            if depth == 0:
                break
            depth -= 1
        elif c in ';{}' and depth == 0:
            return None
        i -= 1
    if i < 0 or code[i] != '(':
        return None
    m = re.search(r'(\w+)\s*\($', code[max(0, i - 120):i + 1])
    if m is None or m.group(1) in C_WORDS:
        return None
    name = m.group(1)

    class _At:
        def end(self):
            return i + 1
    return name, _call_args(code, _At())


def _from_itself(code, name, at):
    """Whether the assignment to name whose `=` follows at gives it a value carried from itself:
    `p = p + off`, `p = strchr(p, 47)` and `p = skipws(p)` may still point into what p held; `ns =
    [@"file:" stringByAppendingString:ns]` is a string of its own, `p = strdup(p)` a copy, and `s =
    [s retain]` is s."""
    eq = code.index('=', at)
    end = code.find(';', eq)
    rhs = _carried(code[eq + 1:end if end >= 0 else len(code)], {name}, True, unknown=True)
    return _use_re(name).search(rhs) is not None


@functools.lru_cache(maxsize=None)
def _reassignment_re(name):
    """A statement of its own giving name a value: `; p = ...`, `} p = ...`, `else p = ...`."""
    return re.compile(r'(?:[;{})]|\belse)\s*(%s)\s*=(?!=)' % _lvalue_pat(name))


def _reassigned(code, name, a, b, pairs):
    """Where `name` is given another value in [a, b) by a statement of its own that runs on every
    path from a, or None: what it held before is not what it holds after. One in a branch
    (`if (n < 0) p = buf;`) leaves the other paths holding what it held."""
    for m in _reassignment_re(name).finditer(code, a, b):
        if _runs_after(code, a, m.start(1), pairs) and not _from_itself(code, name, m.end(1)):
            return m.start()
    return None


@functools.lru_cache(maxsize=4)
def _word_index(code):
    """word -> where it starts as a word of its own in code, in order."""
    index = {}
    for m in WORD.finditer(code):
        index.setdefault(m.group(0), []).append(m.start())
    return index


def _word_places(code, word):
    return _word_index(code).get(word, ())


def _reassigned_before(code, name, a, b, pairs):
    """Where `name` is given another value in [a, b) by a statement that runs on every path to b
    (`_dominates`), or None. One in a branch the region is not in leaves that path holding what it
    held; one in the branch that holds the region (`if (x) { p = buf; CN1_PARKED(...p...); }`) does
    not."""
    pattern = _reassignment_re(name)
    base = name.split('.')[0]
    places = _word_places(code, base)
    for i in places[bisect.bisect_left(places, a):bisect.bisect_left(places, b)]:
        if base == name:   # `p =`, not `p ==` or `p + 1`: the next character tells, without the pattern
            j = i + len(base)
            while j < b and code[j] in ' \t\r\n':
                j += 1
            if code[j:j + 1] != '=' or code[j + 1:j + 2] == '=':
                continue
        k = i   # the pattern starts at the `;`, brace or else before the name
        while k > a and code[k - 1] in ' \t\r\n\f\v':
            k -= 1
        for start in (k - 1, k - 4):
            m = pattern.match(code, start, b) if start >= a else None
            if m is not None and _dominates(code, pairs, m.start(1), b) \
                    and not _from_itself(code, name, m.end(1)):
                return m.start()
    return None


# A statement that leaves the function. A Java exception raised from a native longjmps, so a throw
# helper is one too, though the gate cannot tell one from a call by its name: write the keep-alive
# before it.
FUNCTION_EXIT = re.compile(r'(?<![\w@])(?:return|goto|break|continue|throw)\b|@throw\b'
                           r'|\b(?:_?longjmp|siglongjmp)\s*\(')


def _exit_findings(code, path, s, e, lo, hi, kept_at, uses, keeps, obj, kind, kept_alive_line, pairs,
                   elsewhere=lambda p: False):
    """Every path out of the region runs a keep-alive, so one that leaves between the region and the
    keep-alive that `kept_at` names needs its own before it leaves: after the last use on its path
    and on every path to the jump. Whether or not that path uses what was taken after the region --
    where the jump's condition is known before the region, the compiler may give each path a copy
    of the region (loop unswitching does), and the copy on a path without a keep-alive holds
    nothing through it. `uses` are where what was taken is read after the region; the function is
    s..e. A break, continue or goto that lands where a keep-alive still runs leaves nothing; a use
    in another arm of an if / else than the jump is not on its path."""
    out = []
    memo = {}
    for x in FUNCTION_EXIT.finditer(code, hi, kept_at):
        if elsewhere(x.start()) or _off_path(code, pairs, lo, x.start()) or _later_case(code, pairs, lo, hi, x.start()):
            continue
        went = _leaves_past(code, pairs, s, e, lo, x.start())
        if went is None or (went != LEAVES_FUNCTION and _lands_kept(code, pairs, s, e, lo, went, keeps, memo)):
            continue
        end = code.find(';', x.start())
        end = kept_at if end < 0 else min(end, kept_at)
        before = [u for u in uses if hi <= u < end and not _off_path(code, pairs, u, x.start())]
        last = max(before) if before else hi
        if any(keeps(k) and _dominates(code, pairs, k.start(), x.start())
               for k in KEPT_ALIVE.finditer(code, last, x.start())):
            continue
        out.append((path, line_of(code, last if before else x.start()), 8,
                    '%s of %s is used in the parked region at line %d, and the function can leave at line %d'
                    ' without running CN1_KEEP_ALIVE(%s) at line %d: on that path nothing keeps %s reachable'
                    '%s; keep it alive before it leaves too'
                    % (kind[0].upper() + kind[1:], obj, line_of(code, lo), line_of(code, x.start()), obj,
                       kept_alive_line, obj, ' past its use here' if before else ' through the region')))
    return out


def _alias_groups(code, lo, hi):
    """Names in [lo, hi) joined by `x = (cast)y;`: each maps to every name holding the same object."""
    group = {}
    for m in ALIAS_OF.finditer(code, lo, hi):
        a, b = m.group(1), m.group(2)
        g = group.get(a, {a}) | group.get(b, {b})
        for n in g:
            group[n] = g
    return group


# Any assignment to a bare name (not `s->p =`, `s.p =`, `a[i] =`, `==`, `<=`, `!=`).
ASSIGNED = re.compile(r'(?<![\w.>])(\w+)\s*=(?!=)')


def _bindings(code, lo, hi):
    """name, pos -> the object the name holds at pos, replaying [lo, hi)'s assignments in text
    order: `x = (cast)y;` hands x what y holds, any other assignment gives x an object of its own,
    and a name not yet assigned holds the one it came in with. A keep-alive of a name keeps alive
    only what the name holds where the keep-alive is: after `a = b;` keeping `b` or `a` alive does
    nothing for the array `a` held before. Text order, like the rest of the keep-alive check."""
    events = []
    for m in ASSIGNED.finditer(code, lo, hi):
        a = ALIAS_OF.match(code, m.start())
        events.append((m.end(), m.group(1), a.group(2) if a and a.group(1) == m.group(1) else None,
                       m.start()))

    def held(name, pos):
        state = {}
        for at, target, source, start in events:
            if at > pos:
                break
            state[target] = state.get(source, ('in', source)) if source else ('new', start)
        return state.get(name, ('in', name))
    return held


def _peer_holder(code, pos):
    """The variable assigned the NSString toNSString answers at pos, or a message sent to it:
    `p = toNSString(...)`, `q = x ? nil : toNSString(...)`, `c = [toNSString(...) UTF8String]`.
    Not `e = [store eventWithIdentifier:toNSString(...)]`, which only reads it."""
    i = pos
    while i > 0 and code[i - 1] not in ';{}':
        i -= 1
    if re.search(r'(?:=(?!=)|\?|\s:)\s*(?:\(\s*[\w\s*]+\)\s*)?(?:\[\s*)*$', code[i:pos]) is None:
        return None
    return _assigned_by(code, pos)


ASSIGNED_TO = re.compile(r'\s*(?:[\w\s*]*?\b)?(\w+)\s*(?:\[[^\]]*\]\s*)*(?:(?:->|\.)\s*\w+\s*(?:\[[^\]]*\]\s*)*)*'
                         r'=(?!=)')


def _assigned_by(code, pos):
    """The variable the statement around pos assigns (`s` for `s->p = ...`, `s.p`, `s[i].p`), or None:
    also through an initializer (`struct iovec v = { CN1_ARRAY_DATA(a), n }`), in the head of an if
    or loop (`for (char *p = ...;`) and inside a grouping parenthesis (`if ((p = ...) != NULL)`)."""
    i = pos
    while i > 0:
        c = code[i - 1]
        if c == '}':
            o = _open_paren_of(code, i - 1)
            if o is None or not _initializer_brace(code, o):
                break
            i = o
        elif c == ';' or c == '{' and not _initializer_brace(code, i - 1):
            break
        else:
            i -= 1
    # Where it may start: the statement, or -- innermost first -- just inside a parenthesis still open
    # at pos that groups or is an if, loop or switch head. Not a call's: `p = f(...)` assigns p.
    stack = []
    for j in range(i, pos):
        if code[j] in '([{':
            stack.append(j)
        elif code[j] in ')]}' and stack:
            stack.pop()
    starts = [i] + [o + 1 for o in stack if code[o] == '(' and (
        re.search(r'\b(?:if|while|for|switch)\s*$', code[max(i, o - 40):o])
        or not re.search(r'[\w\])]\s*$', code[max(i, o - 40):o]))]
    for start in reversed(starts):
        depth, k = 0, start
        for j in range(start, pos):   # `char *p = ..., *q = ...`: the declarator pos is in
            if code[j] in '([{':
                depth += 1
            elif code[j] in ')]}':
                depth -= 1
            elif code[j] in ',;' and depth == 0:
                k = j + 1
        m = ASSIGNED_TO.match(code, k, pos)
        if m:
            return m.group(1)
    return None


def _identity_outer(code, pos):
    """Where the `[` of a message that answers its receiver opens, when the message at pos is that
    receiver (`[[NSData ... ] autorelease]`), or None."""
    j = pos - 1
    while j >= 0 and code[j] in ' \t\r\n':
        j -= 1
    if j < 0 or code[j] != '[' or code[pos:pos + 1] != '[':
        return None
    depth = 0
    for e in range(pos, len(code)):
        depth += {'[': 1, ']': -1}.get(code[e], 0)
        if depth == 0:
            break
    else:
        return None
    return j if re.match(r'\s*(?:autorelease|retain|copy)\s*\]', code[e + 1:]) else None


def _message_of(code, pos):
    """The message whose argument pos is, from its `[` up to pos (`[NSData dataWithBytes:`), or None."""
    depth = 0
    i = pos - 1
    while i >= 0:
        c = code[i]
        if c in ')]':
            depth += 1
        elif c in '([':
            if depth == 0:
                break
            depth -= 1
        elif c in ';{}' and depth == 0:
            return None
        i -= 1
    if i < 0 or code[i] != '[':
        return None   # a call's argument
    before = re.search(r'(?:(\w+)|[\])])\s*$', code[max(0, i - 40):i])
    if before and (before.group(1) is None or before.group(1) not in C_WORDS):
        return None   # a subscript: `p[...]`, `f(x)[...]`; not `return [...]`
    if not re.search(r'\w\s*:(?!:)', _flat(code[i + 1:pos])):
        return None   # no selector keyword: a C++ capture list, `[p = (char*) ..., n]`
    return code[i:pos]


def parked_findings(raw, path='<text>', helpers=frozenset(), java_macros=frozenset(), sqlite=True,
                    stats=None, macro=None):
    """Rule 8 for one file: what runs inside CN1_PARKED / CN1_PARKED_TS, and, in the SQLite
    runtime (`sqlite`), that every call taking the connection's mutex runs there. `macro`: the
    natives are #define bodies (default: the file is one of MACRO_BINDINGS)."""
    if not sqlite and PARKED_SPAN.search(raw) is None and PARKED_ONLY.search(raw) is None \
            and YIELD.search(raw) is None:
        return []
    code = blank(raw)
    if macro is None:
        macro = path in MACRO_BINDINGS
    # Function bodies, read from the un-macroed text (same offsets) where the natives are macros.
    ftext = blank(unmacro(raw)) if macro else code
    fcode = blank_preprocessor(ftext)
    lines = raw.split('\n')
    spans = []
    out = []
    for m in PARKED_SPAN.finditer(code):
        op = m.end() - 1
        end = _close_paren(code, op)
        if end >= len(code):
            out.append((path, line_of(code, m.start()), 8,
                        'this parked region\'s parentheses do not balance (a preprocessor branch inside'
                        ' it?): it cannot be checked, so it is not accepted'))
            continue
        lo = op + 1
        if m.group(1):
            lo = _first_comma(code, lo, end) + 1   # the thread state argument is not parked
        spans.append((lo, end, 'the parked region'))
    pairs = arm_brace_pairs(ftext)
    fns = [(n, s, e) for n, s, e, _ in functions(fcode, pairs=pairs) if n and n not in C_WORDS]
    bodies = []
    for name, s, e in fns:
        ln = line_of(code, s)
        if any(0 < k <= len(lines) and PARKED_ONLY.search(lines[k - 1]) for k in (ln, ln - 1)):
            bodies.append((s, e, name))
    regions = spans + [(s, e, 'cn1-parked-only %s' % n) for s, e, n in bodies]
    counts = None
    if stats is not None and sqlite:
        counts = stats.setdefault('rule8', {}).setdefault(path, [0, 0, 0])
        counts[1] += len(spans)
        counts[2] += len(fns)

    def parked(pos):
        return any(lo <= pos < hi for lo, hi, _ in regions)

    helper_re = _name_re(helpers)
    jmacro_re = re.compile(r'\b(?:' + '|'.join(sorted(map(re.escape, java_macros))) + r')\b') if java_macros else None
    touches = [p for p in (JAVA_STATE_FIXED, helper_re, jmacro_re, PARKED_HEAP) if p is not None]
    # This file's own functions that touch Java state or the heap, directly or through each other.
    heap_fns = {n for n, s, e in fns if any(p.search(code, s, e) for p in touches)}
    while heap_fns:
        call = _name_re(heap_fns)
        more = {n for n, s, e in fns if n not in heap_fns and call.search(code, s + 1, e)}
        if not more:
            break
        heap_fns |= more
    heap_re = _name_re(heap_fns - {n for _, _, n in bodies})
    for lo, hi, what in regions:
        for pat in touches + ([heap_re] if heap_re is not None else []):
            for m in pat.finditer(code, lo, hi):
                out.append((path, line_of(code, m.start()), 8,
                            '%s inside %s: nothing Java runs parked -- read arguments before the'
                            ' region and make Java values after it%s'
                            % (m.group(0).rstrip('( \t'), what,
                               ' (it touches Java state itself)' if pat is heap_re else '')))
        for m in PARKED_PARKING.finditer(code, lo, hi):
            out.append((path, line_of(code, m.start()), 8,
                        '%s inside %s: the region already parks, and this leaves the rest of it'
                        ' active' % (m.group(0), what)))
        if what == 'the parked region':
            for m in PARKED_FORBIDDEN.finditer(code, lo, hi):
                out.append((path, line_of(code, m.start()), 8,
                            '%s inside a parked region: cn1_globals.h forbids it (a pool drained, or a'
                            ' lock held, across the park)' % m.group(0)))
            for m in PARKED_EXIT.finditer(code, lo, hi):
                out.append((path, line_of(code, m.start()), 8,
                            '%s inside a parked region leaves it without the resume' % m.group(0).rstrip('( \t')))
            for m in PARKED_JUMP.finditer(code, lo, hi):
                if _jumps_out(code, lo, m.start(), m.group(1)):
                    out.append((path, line_of(code, m.start()), 8,
                                '%s inside a parked region leaves it without the resume: the region is'
                                ' a do { } while (0)' % m.group(1)))
    # A region written out by hand, CN1_YIELD_THREAD ... CN1_RESUME_THREAD: rules 1-7 hold what
    # runs in it, and the storage it uses needs a keep-alive just the same. Every resume up to the
    # next yield ends it on some path -- an early `CN1_RESUME_THREAD; return -1;` and the one the
    # loop falls through to -- so each is a span of its own, and each path out is held to a
    # keep-alive, as the one way out of a CN1_PARKED is.
    raw_spans = []
    for _, s, e in fns:
        yields = [y for y in YIELD.finditer(fcode, s, e) if not parked(y.start())]
        for i, y in enumerate(yields):
            until = yields[i + 1].start() if i + 1 < len(yields) else e
            for r in RESUME.finditer(fcode, y.end(), until):
                raw_spans.append((y.end(), r.start(), 'the parked region'))

    def parked_or_raw(pos):
        return parked(pos) or any(lo <= pos < hi for lo, hi, _ in raw_spans)
    out += _keep_alive_findings(fcode, path, fns, spans + raw_spans, parked_or_raw, pairs,
                                compiled_arms(ftext))
    if not sqlite:
        return out
    aliases, alias_lines = set(), set()
    for m in SQLITE_ALIAS.finditer(code):
        end = _define_end(code, m.start())
        if any(not SQLITE_UNLOCKED.match(n) for n in re.findall(r'\bsqlite3_(\w+)', code[m.start():end])):
            aliases.add(m.group(1))
        alias_lines |= set(range(line_of(code, m.start()), line_of(code, end) + 1))
    call_re = SQLITE_CALL if not aliases else re.compile(
        r'\b(?:sqlite3_(\w+)|' + '|'.join(sorted(map(re.escape, aliases))) + r')\s*\(')
    for m in call_re.finditer(code):
        if (m.group(1) is not None and SQLITE_UNLOCKED.match(m.group(1))) or line_of(code, m.start()) in alias_lines \
                or _is_declaration(code, m.start(), m.end() - 1):
            continue
        if counts is not None:
            counts[0] += 1
        if not parked(m.start()):
            out.append((path, line_of(code, m.start()), 8,
                        '%s takes the connection\'s mutex, so it runs parked: inside CN1_PARKED_TS,'
                        ' or in a helper marked // cn1-parked-only: called only from one'
                        % m.group(0).rstrip('( \t')))
    names = {n for _, _, n in bodies if n}
    if names:
        defs = {line_of(code, s) - k for s, _, _ in bodies for k in (0, 1)}
        for m in re.finditer(r'\b(?:' + '|'.join(sorted(map(re.escape, names))) + r')\s*\(', code):
            ln = line_of(code, m.start())
            if ln in defs:
                continue   # the definition's own header
            if not parked(m.start()):
                out.append((path, ln, 8, '%s is cn1-parked-only and is called outside a parked region'
                            % m.group(0).rstrip('( \t')))
    return out


def _define_end(code, start):
    """The end of the #define that starts at start: its last continued line."""
    i = start
    while True:
        j = code.find('\n', i)
        if j < 0:
            return len(code)
        if not code[i:j].rstrip().endswith('\\'):
            return j
        i = j + 1


def sqlite_scoped(path, raw):
    """Whether rule 8's mutex check holds this file: the two bindings, and any other native that
    calls sqlite3_ outside SQLITE_EXEMPT_DIRS."""
    return path in SQLITE_PARKED_FILES or (
        not path.startswith(SQLITE_EXEMPT_DIRS) and 'sqlite3_' in raw and SQLITE_CALL.search(blank(raw)) is not None)


def _other_build(mine, region):
    """Whether a line under the #if arms `mine` is in no build of a region under `region`: it is in
    another arm of an #if the region is in, or in an arm never compiled."""
    taken = {key[0]: key[1] for key in region}
    return any(len(key) == 3 and key not in region or taken.get(key[0], key[1]) != key[1] for key in mine)


def compiled_arms(text):
    """Per line (1-based), the #if arms the line is compiled under, as a frozenset: an arm that is
    always compiled (`#if 1`, the #else of `#if 0`) is left out, and one that never is (`#if 0`,
    the rest of `#if 1`) is marked 'never', so it holds no line a build compiles. An arm is known by
    its #if as written and the directives that led to it, so two `#ifdef X` blocks are one arm."""
    arms = [frozenset()]
    stack = []   # [the #if as written, the directives that led to this arm, the #if's own condition]
    for line in text.split('\n'):
        m = PP_DIRECTIVE.match(line)
        if m:
            d = m.group(1)
            cond = ' '.join(line[m.end():].split('//')[0].split('/*')[0].split())
            if d.startswith('if'):
                stack.append([d + ' ' + cond, (), cond if d == 'if' else None])
            elif d == 'endif':
                if stack:
                    stack.pop()
            elif stack:
                stack[-1][1] += ((d + ' ' + cond).strip(),)
                if d != 'else':
                    stack[-1][2] = stack[-1][2] if stack[-1][2] == '1' else None   # #elif: unknown
        keys = set()
        for n, path, cond in stack:
            arm = len(path)
            if cond == '0':
                if arm == 0:
                    keys.add((n, path, 'never'))
                elif arm > 1:
                    keys.add((n, path))
            elif cond == '1':
                if arm:
                    keys.add((n, path, 'never'))
            else:
                keys.add((n, path))
        arms.append(frozenset(keys))
    return arms


def _keep_alive_findings(code, path, fns, spans, parked, pairs, arms=None):
    """Storage taken from a Java array or String before a parked region and used inside it, or a
    String's cached NSString: the object has to stay reachable until the region is over, which
    CN1_KEEP_ALIVE after the region says -- the collector runs while the thread is parked, and
    nothing else keeps the reference live. Followed through this file's helpers: one that takes
    its parameter's storage into another argument, and one whose return value is that storage."""
    params = {}
    for n, s, _ in fns:
        params.setdefault(n, _parameters(code, s))
    storage = {}   # helper -> indices of the parameters whose storage it takes
    returns = {}   # helper -> indices of the parameters whose storage it answers
    for _ in range(6):
        grew = False
        call = _name_re(storage)
        rcall = _name_re(returns)
        for n, s, e in fns:
            groups = _alias_groups(code, s, e)
            plist = params.get(n, [])
            taken = []   # (where, object, names holding it)
            rets = [(r.start(), r.end(), r.group(1)) for r in RETURN_EXPR.finditer(code, s, e)]
            for m in STORAGE_OF.finditer(code, s, e):
                answered = any(a <= m.start() < b for a, b, _ in rets) and not _element_access(code, m) \
                    and not _copied(code, m)
                if not answered and not _taken(code, m):
                    continue   # copied or read in place: the helper keeps nothing of it
                held = _assigned_by(code, m.start())
                taken.append((m.start(), m.group(1), {held} if held else set()))
            if call is not None:
                for m in call.finditer(code, s + 1, e):
                    args = _call_args(code, m)
                    taken += [(m.start(), args[i], set()) for i in storage[m.group(0).rstrip('( \t')]
                              if i < len(args) and args[i]]
            if rcall is not None:
                for m in rcall.finditer(code, s + 1, e):
                    args = _call_args(code, m)
                    held = _assigned_by(code, m.start())
                    taken += [(m.start(), args[i], {held} if held else set())
                              for i in returns[m.group(0).rstrip('( \t')] if i < len(args) and args[i]]
            idx, ridx = set(), set()
            for where, obj, held in taken:
                objs = groups.get(obj, {obj})
                mine = {i for i, q in enumerate(plist) if q in objs}
                if not mine:
                    continue
                idx |= mine
                held = _derived(code, where, e, held)
                if any(a <= where < b or any(_use_re(h).search(x) for h in held)
                       for a, b, x in rets):
                    ridx |= mine
            for table, got in ((storage, idx), (returns, ridx)):
                if got - table.get(n, set()):
                    table[n] = table.get(n, set()) | got
                    grew = True
        if not grew:
            break
    call = _name_re(storage)
    rcall = _name_re(returns)
    out = []
    for n, s, e in fns:
        holds = None
        for lo, hi, _ in spans:
            if not s < lo < e:
                continue
            need = []   # (where, object, names that hold what was taken, kind, messages carry)
            for m in STORAGE_OF.finditer(code, s, lo):
                if parked(m.start()) or _element_access(code, m):
                    continue
                message = _message_of(code, m.start())
                if message is not None and _message_copies(message):
                    continue   # `[NSData dataWithBytes:...]` copies; dataWithBytesNoCopy: keeps it
                held = _assigned_by(code, m.start())
                # Handed straight to a call: kept in that call's other arguments, unless it copies --
                # whether or not its result is assigned (`rc = sqlite3_bind_blob(...)`), and the
                # assigned name too, which may be a pointer into it (`q = find(CN1_ARRAY_DATA(a))`).
                into = _enclosing_call(code, m.start())
                others = set()
                if into is not None and into[0] not in COPIES:
                    others = {a for a in into[1] if a and a not in (m.group(1), 'threadStateData')
                              and not CONSTANT_ARG.match(a)}
                if message is not None and not _class_message(message) and held \
                        and held == _assigned_by(code, m.start() - len(message)):
                    held = None   # `crc = [self crc:CN1_ARRAY_DATA(a) length:n]`: an instance's answer
                start = m.start()
                for _ in range(8):   # `sink_set(sink, wrap([NSData dataWithBytesNoCopy:...]))`: handed on
                    if message is not None:
                        if _message_copies(message):
                            break
                        if not _class_message(message):
                            if _keeper(message):
                                others.add(_keeper(message))   # `[sink setBuffer:...]`: the receiver keeps it
                            break
                        start -= len(message)   # a class made a value of it: who is that handed to?
                    else:
                        same = _identity_outer(code, start)
                        if same is not None:   # `[[... initWithBytesNoCopy:...] autorelease]`: the value itself
                            start = same
                            message = _message_of(code, start)
                            continue
                        outer = _enclosing_call(code, start)
                        if outer is None or outer[0] in COPIES or outer[0] in POINTS_INTO:
                            break
                        others |= {a for a in outer[1] if a and a != 'threadStateData'
                                   and not CONSTANT_ARG.match(a)}
                        start = _call_start(code, start)
                    message = _message_of(code, start)
                if held or others:
                    need.append((m.start(), m.group(1), ({held} if held else set()) | others, 'the storage', False))
            for m in PEER_OF.finditer(code, s, lo):
                held = _peer_holder(code, m.start())
                if held and not parked(m.start()):
                    need.append((m.start(), m.group(1), {held}, 'the cached NSString', True))
            if call is not None:
                for m in call.finditer(code, s + 1, lo):
                    if parked(m.start()):
                        continue
                    args = _call_args(code, m)
                    idx = storage[m.group(0).rstrip('( \t')]
                    held = {a for j, a in enumerate(args) if j not in idx and a and a != 'threadStateData'}
                    need += [(m.start(), args[i], held, 'the storage', False) for i in idx if i < len(args) and args[i]]
            if rcall is not None:
                for m in rcall.finditer(code, s + 1, lo):
                    held = _assigned_by(code, m.start())
                    if not held or parked(m.start()):
                        continue
                    args = _call_args(code, m)
                    need += [(m.start(), args[i], {held}, 'the storage', False)
                             for i in returns[m.group(0).rstrip('( \t')] if i < len(args) and args[i]]
            for where, obj, held, kind, messages in need:
                taken_end = code.find(';', where)   # the `;` itself: `_reassignment_re` starts at one
                taken_end = where if taken_end < 0 else taken_end
                given = {h: taken_end for h in held}
                held = _derived(code, where, lo, held, messages, given, pairs, kept=True)
                held = {h for h in held if _reassigned_before(code, h, given.get(h, taken_end), lo, pairs) is None}
                if not any(_use_re(h).search(code, lo, hi) for h in held):
                    continue   # nothing taken reaches the region
                if holds is None:
                    holds = _bindings(code, s, e)
                # A keep-alive counts when its name holds, where it is, the object `obj` held
                # where the storage was taken: the name itself, or a stable alias of it.
                if re.match(r'\w+$', obj):
                    target = holds(obj, where)
                    named = lambda k, target=target: holds(k.group(1), k.start()) == target
                else:
                    named = lambda k, obj=obj: k.group(1) == obj
                # And compiled whenever the region is: a keep-alive under an #if the region is not
                # under is absent from the builds without it.
                at_region = arms[line_of(code, lo)] if arms else frozenset()
                compiled = lambda k, at=at_region: not arms or arms[line_of(code, k.start())] <= at
                # Code in another arm of an #if the region is in, or in one never compiled, is in no
                # build of the region: its uses, keep-alives and exits are another build's.
                elsewhere = (lambda p, at=at_region: _other_build(arms[line_of(code, p)], at)) if arms \
                    else (lambda p: False)
                keeps = lambda k, named=named, compiled=compiled: named(k) and compiled(k)
                # Kept alive past the last use of what was taken, not just past the region: a use
                # after the keep-alive (an error log of the path) reads it once nothing holds the
                # object, and a forced stop can collect it there. What is taken from the holder after
                # the region (`c = [p UTF8String]`, `q = b + 1`) is followed too.
                after = _derived(code, where, e, held, messages)
                # A name given another value after the region holds something else from there on.
                spans_of = {h: (hi, _reassigned(code, h, hi, e, pairs) or e) for h in after}
                found = [u for h, (a, b) in spans_of.items()
                         for u in _use_re(h).finditer(code, a, b) if not elsewhere(u.start())]
                uses = [u.start() for u in found]
                last = max([hi] + [u.end() for u in found])
                # On every path out of the region. A keep-alive in a branch is a use on that path only:
                # where the condition is known before the region the compiler may copy the region into
                # each path (loop unswitching does, for a condition the loop never changes), and the
                # copy that skips the keep-alive holds nothing through its region.
                kept = [k for k in KEPT_ALIVE.finditer(code, last, e) if keeps(k) and not elsewhere(k.start())]
                going = [k for k in kept if _runs_after(code, hi, k.start(), pairs)]
                if going:
                    k0 = going[0].start()
                    out += _exit_findings(code, path, s, e, lo, hi, k0, uses, keeps, obj, kind, line_of(code, k0),
                                          pairs, elsewhere)
                    continue
                if kept:
                    out.append((path, line_of(code, where), 8,
                                'CN1_KEEP_ALIVE(%s) at line %d is in a branch or loop body, so not every path'
                                ' out of the parked region at line %d runs it; put it where every one does'
                                % (obj, line_of(code, kept[-1].start()), line_of(code, lo))))
                    continue
                armed = [k for k in KEPT_ALIVE.finditer(code, hi, e)
                         if named(k) and not compiled(k) and not elsewhere(k.start())]
                if armed:
                    out.append((path, line_of(code, where), 8,
                                'CN1_KEEP_ALIVE(%s) at line %d is compiled only under a preprocessor branch the'
                                ' parked region at line %d is not in, so a build without that branch keeps'
                                ' nothing alive; put it where every build of the region has it'
                                % (obj, line_of(code, armed[0].start()), line_of(code, lo))))
                    continue
                early = [k for k in KEPT_ALIVE.finditer(code, hi, last) if keeps(k) and not elsewhere(k.start())]
                if early:
                    out.append((path, line_of(code, where), 8,
                                '%s of %s is used at line %d, and CN1_KEEP_ALIVE(%s) at line %d does not run after'
                                ' it on that path: nothing keeps %s reachable there; keep it alive past that use'
                                % (kind[0].upper() + kind[1:], obj, line_of(code, last - 1), obj,
                                   line_of(code, early[-1].start()), obj)))
                    continue
                out.append((path, line_of(code, where), 8,
                            '%s of %s is used in the parked region at line %d, and nothing keeps'
                            ' %s reachable until it ends at line %d: CN1_KEEP_ALIVE(%s) after the region'
                            % (kind[0].upper() + kind[1:], obj, line_of(code, lo), obj, line_of(code, hi), obj)))
    return list(dict.fromkeys(out))   # one region's spans can say the same thing


def rule_text(path, raw):
    """What rules 1-7 read of a file: a binding written as #define bodies, un-macroed."""
    return unmacro(raw) if path in MACRO_BINDINGS else raw


def explicit_files(paths):
    """(path, entry_only) for files named on the command line: the runtime's own sources are held
    to their native entry points, a macro binding (also under the runtime) to every native."""
    return [(p, p.startswith(RUNTIME_DIR) and p not in MACRO_BINDINGS) for p in paths]


def floor_errors(stats, paths=SQLITE_PARKED_FILES):
    """Rule 8's per-file floors (SQLITE_FLOORS) against what a run counted, for the bindings in
    `paths`."""
    out = []
    for p in paths:
        got = list(stats.get('rule8', {}).get(p, [])) + [0, 0, 0]
        want = SQLITE_FLOORS[p]
        if any(g < w for g, w in zip(got, want)):
            out.append('rule 8 read %d SQLite calls, %d parked regions and %d functions in %s, below the'
                       ' floor (%d / %d / %d); the parser or the binding is broken'
                       % (got[0], got[1], got[2], p, want[0], want[1], want[2]))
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
    ('rule 4: a lock held across a helper that writes a report', 4,
     'static void dump(JAVA_OBJECT o) {\n#ifdef CN1_BIBOP_VALIDATE\n fprintf(stderr, "x");\n fflush(stderr);\n#endif\n}\n'
     'void f(void) {\n pthread_mutex_lock(&m);\n dump(o);\n pthread_mutex_unlock(&m);\n}\n'),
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
    ('the collector\'s validation report is not a lock holder\'s I/O (COLLECTOR_CALLS)',
     'void gcMarkObject(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT o, JAVA_BOOLEAN force) {\n#ifdef CN1_BIBOP_VALIDATE\n'
     ' fprintf(stderr, "x");\n fflush(stderr);\n abort();\n#endif\n}\n'
     'void f(CODENAME_ONE_THREAD_STATE) {\n pthread_mutex_lock(&m); // cn1-blocking: holders never wait\n'
     ' gcMarkObject(threadStateData, o, JAVA_FALSE);\n'
     ' pthread_mutex_unlock(&m);\n}\n'),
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
        ('rule 6: a block-comment "main thread only" claim in a native entry', 6, {
            'a.m': 'void com_x_Y_z__(CODENAME_ONE_THREAD_STATE) {\n'
                   ' usleep(5); /* cn1-blocking: main thread only */\n}\n'}),
        ('rule 5: a holder of a block-comment "never wait" lock blocks', 5, {
            'a.m': 'void f(void) {\n pthread_mutex_lock(&m); /* cn1-blocking: holders never wait */\n'
                   ' n++;\n pthread_mutex_unlock(&m);\n}\n',
            'b.m': 'void h(void) {\n CN1_YIELD_THREAD;\n pthread_mutex_lock(&m);\n usleep(5);\n'
                   ' pthread_mutex_unlock(&m);\n CN1_RESUME_THREAD;\n}\n'}),
    ]
    # A spin that reaches a wait is still one; only the named backoffs are leaves (SPIN_BACKOFFS).
    spin = ('#if defined(__aarch64__)\n __asm__ volatile("yield" ::: "memory");\n#else\n'
            ' struct timespec ts = {0};\n nanosleep(&ts, 0);\n#endif\n')
    rule56.append(('rule 5: a holder whose allocator spins in a backoff that is not a named one', 5, {
        PORT_DIRS[0] + '/a.c': 'void f(void) {\n pthread_mutex_lock(&m); %s\n p = realloc(p, n);\n'
                               ' pthread_mutex_unlock(&m);\n}\n' % g,
        RUNTIME_DIR + '/malloc.c': 'void* realloc(void* p, size_t n) {\n while (busy) { my_spin(); }\n return p;\n}\n'
                                   'static void my_spin(void) {\n%s}\n' % spin}))
    for label, rule, texts in rule56:
        got = {f[2] for f in exemption_findings(texts, helpers)}
        if rule not in got:
            print('self-test FAILED: %s produced rules %s' % (label, sorted(got)))
            ok = False
    passing = [
        ('rule 5: a holder whose allocator spins in rpmalloc\'s backoff', {
            PORT_DIRS[0] + '/a.c': 'void f(void) {\n pthread_mutex_lock(&m); %s\n p = realloc(p, n);\n'
                                   ' pthread_mutex_unlock(&m);\n}\n' % g,
            RUNTIME_DIR + '/malloc.c': 'void* realloc(void* p, size_t n) {\n while (busy) { _rpmalloc_spin(); }\n'
                                       ' return p;\n}\nstatic void _rpmalloc_spin(void) {\n%s}\n' % spin}),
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
    KH = 'void f(JAVA_OBJECT a, int n) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n int rc;\n'
    RH = ('JAVA_INT f(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT buffer, JAVA_INT fd, JAVA_INT length) {\n'
          ' char* data = (char*) CN1_ARRAY_DATA(buffer);\n int n;\n')
    rule8 = [
        ('rule 8: an unparked step in a #define body', True, True,
         '#define D(P) \\\nJAVA_INT P##_s(CODENAME_ONE_THREAD_STATE, JAVA_LONG s) { \\\n'
         ' return sqlite3_step((sqlite3_stmt*)s); \\\n}\n'),
        ('rule 8: a cn1-parked-only helper called outside a region', True, True,
         'static int h(sqlite3* d) { // cn1-parked-only: exec\n return sqlite3_exec(d, "x", 0, 0, 0);\n}\n'
         'int f(sqlite3* d) { return h(d); }\n'),
        ('rule 8: a call through a #define alias, unparked, at the call', [2], True,
         '#define K(d, k, n) sqlite3_key((d), (k), (n))\nint f(sqlite3* d) { return K(d, "k", 1); }\n'),
        ('rule 8: a call through a continued #define alias, at the call', [3], True,
         '#define K(d, k, n) \\\n    sqlite3_key((d), (k), (n))\nint f(sqlite3* d) { return K(d, "k", 1); }\n'),
        ('rule 8: Java state inside a parked region', True, False,
         'void f(CODENAME_ONE_THREAD_STATE) { CN1_PARKED_TS(threadStateData, g = stringToUTF8(threadStateData, s)); }\n'),
        ('rule 8: a break of the region itself', True, False,
         'void f(CODENAME_ONE_THREAD_STATE) { CN1_PARKED_TS(threadStateData, { if (x) break; g(); }); }\n'),
        ('rule 8: a continue inside a switch still leaves the region', True, False,
         'void f(CODENAME_ONE_THREAD_STATE) { CN1_PARKED_TS(threadStateData, { switch (x) { case 1: continue; } }); }\n'),
        ('rule 8: break and continue of loops inside the region', False, False,
         'void f(CODENAME_ONE_THREAD_STATE) { CN1_PARKED_TS(threadStateData, {\n'
         ' for (i = 0; i < n; i++) { if (a[i]) break; }\n do { if (y) continue; } while (z);\n'
         ' while (w) { switch (v) { case 1: break; } }\n}); }\n'),
        ('rule 8: a return inside a parked region', True, False,
         'int f(CODENAME_ONE_THREAD_STATE) { CN1_PARKED_TS(threadStateData, { if (x) return 1; }); return 0; }\n'),
        ('rule 8: a generated Java call inside a cn1-parked-only helper', True, False,
         'static void h(void) { // cn1-parked-only: x\n java_lang_Long_valueOf___long_R_java_lang_Long(0, 1);\n}\n'),
        ('rule 8: a parked call in a #define body; unlocked calls stay active', False, True,
         '#define D(P) \\\nJAVA_INT P##_c(CODENAME_ONE_THREAD_STATE, JAVA_LONG s) { \\\n int rc; \\\n'
         ' CN1_PARKED_TS(threadStateData, rc = sqlite3_step((sqlite3_stmt*)s)); \\\n'
         ' return rc + sqlite3_column_count((sqlite3_stmt*)s); \\\n}\n'),
        ('rule 8: declarations are not calls', False, True,
         'extern int sqlite3_key(sqlite3 *db, const void *pKey, int nKey);\n'
         'static int sqlite3_rekey(sqlite3 *db, const void *p, int n) { return 1; }\n'),
        ('rule 8: a cn1-parked-only helper and an alias, called parked', False, True,
         '#define K(d, k, n) sqlite3_key((d), (k), (n))\n'
         'static int h(sqlite3* d) { // cn1-parked-only: exec\n return sqlite3_exec(d, "x", 0, 0, 0) + K(d, "k", 1);\n}\n'
         'int f(CODENAME_ONE_THREAD_STATE, sqlite3* d) { int rc; CN1_PARKED_TS(threadStateData, rc = h(d)); return rc; }\n'),
        ('rule 8: a SQL function reads its values and sets its result active', False, True,
         'static void fn(sqlite3_context* c, int n, sqlite3_value** v) {'
         ' sqlite3_result_int64(c, sqlite3_value_int64(v[0])); }\n'),
        ('rule 8: sqlite3_changes takes the connection mutex', True, True,
         'JAVA_LONG f(sqlite3* d) { return sqlite3_changes(d); }\n'),
        ('rule 8: sqlite3_get_autocommit takes the connection mutex', True, True,
         'int f(sqlite3* d) { return sqlite3_get_autocommit(d) ? 0 : 1; }\n'),
        ('rule 8: sqlite3_last_insert_rowid takes the connection mutex', True, True,
         'JAVA_LONG f(sqlite3* d) { return sqlite3_last_insert_rowid(d); }\n'),
        ('rule 8: field reads that take no mutex stay active', False, True,
         'int f(sqlite3_stmt* s, sqlite3_context* c) { return sqlite3_data_count(s)'
         ' + sqlite3_stmt_readonly(s) + (sqlite3_context_db_handle(c) != 0); }\n'),
        ('rule 8: a region whose parentheses do not balance', True, False,
         'void f(CODENAME_ONE_THREAD_STATE) { CN1_PARKED_TS(threadStateData, g(); }\n'),
        ('rule 8: a Java array read inside a region', True, False,
         'void f(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT a) {'
         ' CN1_PARKED_TS(threadStateData, n = ((JAVA_ARRAY)a)->length); }\n'),
        ('rule 8: Java array storage inside a region', True, False,
         'void f(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT a) {'
         ' CN1_PARKED_TS(threadStateData, p = CN1_ARRAY_DATA(a)); }\n'),
        ('rule 8: a call through an object-like alias, unparked', [2], True,
         '#define S sqlite3_step\nint f(sqlite3_stmt* s) { return S(s); }\n'),
        ('rule 8: a call under a dereference is a call', True, True,
         'int f(sqlite3* d) { return *sqlite3_errmsg(d) != 0; }\n'),
        ('rule 8: a yield nested inside a region', True, False,
         'void f(CODENAME_ONE_THREAD_STATE) { CN1_PARKED_TS(threadStateData,'
         ' { CN1_YIELD_THREAD; g(); CN1_RESUME_THREAD; }); }\n'),
        ('rule 8: a break that belongs to an unbraced loop inside a region', False, False,
         'void f(CODENAME_ONE_THREAD_STATE) { CN1_PARKED_TS(threadStateData, {\n'
         ' for (i = 0; i < n; i++) if (a[i]) break;\n while (w) if (v) continue;\n}); }\n'),
        ('rule 8: a pointer declaration is not a call', False, True,
         'extern const char *sqlite3_errmsg(sqlite3 *db);\n'),
        ('rule 8: a call after a preprocessor line is a call', [5], True,
         'int f(sqlite3_stmt* s) {\n#ifdef X\n int a;\n#endif\n sqlite3_step(s);\n return 0;\n}\n'),
        ('rule 8: a call after a bare macro line is a call', [3], True,
         'int f(sqlite3_stmt* s) {\n POOL_BEGIN\n sqlite3_step(s);\n return 0;\n}\n'),
        ('rule 8: calls after else, do and a multiplication are calls', [1, 2, 3], True,
         'int f(sqlite3_stmt* s, int x) { if (x) g(); else sqlite3_step(s); return 0; }\n'
         'int h(sqlite3_stmt* s) { do sqlite3_step(s); while (0); return 0; }\n'
         'JAVA_LONG k(sqlite3* d, int y) { return y * sqlite3_changes(d); }\n'),
        ('rule 8: prototypes with and without names are not calls', False, True,
         'int sqlite3_a(sqlite3*);\nint sqlite3_b(void);\nint sqlite3_c(sqlite3_stmt *p, int, ...);\n'),
        ('rule 8: unlocked reads stay active', False, True,
         'int f(sqlite3_stmt* s) { return sqlite3_bind_parameter_index(s, ":a")'
         ' + (sqlite3_sql(s) != 0) + (sqlite3_bind_parameter_name(s, 1) != 0) + (sqlite3_libversion() != 0); }\n'),
        ('rule 8: sqlite3_errcode takes the connection mutex', [1], True,
         'int f(sqlite3* d) { return sqlite3_errcode(d); }\n'),
        ('rule 8: a Java-state helper alone, inside a region', [1], False,
         'void f(JAVA_OBJECT s) { CN1_PARKED(myJavaHelper(s)); }\n', {'helpers': frozenset({'myJavaHelper'})}),
        ('rule 8: a Java-state macro alone, inside a region', [1], False,
         'void f(JAVA_OBJECT s) { CN1_PARKED(MY_JMACRO(s)); }\n', {'java_macros': frozenset({'MY_JMACRO'})}),
        ('rule 8: a file-local helper that reads the heap, called in a region, directly or not', [3, 4], False,
         'static int h(JAVA_OBJECT s) { return ((struct obj__java_lang_String*)s)->java_lang_String_count; }\n'
         'static int h2(JAVA_OBJECT s) { return h(s) + 1; }\n'
         'void f(JAVA_OBJECT s) { int n; CN1_PARKED(n = h(s)); }\n'
         'void g(JAVA_OBJECT s) { int n; CN1_PARKED(n = h2(s)); }\n'),
        ('rule 8: array storage used parked with nothing keeping the array', [2], False,
         'void f(JAVA_OBJECT a, int n) {\n JAVA_ARRAY_BYTE* p = (JAVA_ARRAY_BYTE*)CN1_ARRAY_DATA(a);\n int rc;\n'
         ' CN1_PARKED(rc = g(p, n));\n}\n'),
        ('rule 8: kept alive, through an alias of the array', False, False,
         'void f(JAVA_OBJECT a, int n) {\n JAVA_ARRAY arr = (JAVA_ARRAY)a;\n void* p = CN1_ARRAY_DATA(arr);\n'
         ' CN1_PARKED(g(p, n));\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: the name kept alive no longer holds the array the storage came from', [2, 8], False,
         'void f(JAVA_OBJECT a, JAVA_OBJECT b) {\n void* p = CN1_ARRAY_DATA(a);\n a = b;\n'
         ' CN1_PARKED(g(p));\n CN1_KEEP_ALIVE(b);\n}\n'
         'void h(JAVA_OBJECT a, JAVA_OBJECT b) {\n void* p = CN1_ARRAY_DATA(a);\n a = b;\n'
         ' CN1_PARKED(g(p));\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: kept alive through an alias that still holds the array the name gave up', False, False,
         'void f(JAVA_OBJECT a, JAVA_OBJECT b) {\n JAVA_OBJECT keep = a;\n void* p = CN1_ARRAY_DATA(a);\n'
         ' a = b;\n CN1_PARKED(g(p));\n CN1_KEEP_ALIVE(keep);\n}\n'),
        ('rule 8: storage carried into the region by an expression', [2], False,
         'void f(JAVA_OBJECT a, int n) {\n void* p = CN1_ARRAY_DATA(a);\n'
         ' const void* q = n > 0 ? (const void*)p : "";\n CN1_PARKED(g(q, n));\n}\n'),
        ('rule 8: storage copied by a call or a message before the region needs nothing', False, False,
         'void f(JAVA_OBJECT a, int n) {\n void* p = CN1_ARRAY_DATA(a);\n int rc = h(p, n);\n'
         ' NSData* d = [NSData dataWithBytes:p length:n];\n CN1_PARKED(rc = [d write] + rc);\n}\n'),
        ('rule 8: String storage taken by a helper, through its parameter', [2], False,
         'static void fill(JAVA_OBJECT v, slot* s) { s->p = cn1StrChars(v); }\n'
         'void f(JAVA_OBJECT v) { slot s; fill(v, &s); CN1_PARKED(g(&s)); }\n'),
        ('rule 8: String storage taken by a helper, kept alive', False, False,
         'static void fill(JAVA_OBJECT v, slot* s) { s->p = cn1StrChars(v); }\n'
         'void f(JAVA_OBJECT v) { slot s; fill(v, &s); CN1_PARKED(g(&s)); CN1_KEEP_ALIVE(v); }\n'),
        ('rule 8: a keep-alive in a branch after the region, braced or not', [2, 7], False,
         'void f(JAVA_OBJECT a, int n) {\n void* p = CN1_ARRAY_DATA(a);\n CN1_PARKED(g(p, n));\n'
         ' if (n) { CN1_KEEP_ALIVE(a); }\n}\n'
         'void h(JAVA_OBJECT a, int n) {\n void* p = CN1_ARRAY_DATA(a);\n CN1_PARKED(g(p, n));\n'
         ' if (n) CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: kept alive after the block the region is in, past another block', False, False,
         'void f(JAVA_OBJECT a, int n) {\n void* p = CN1_ARRAY_DATA(a);\n if (n) {\n  CN1_PARKED(g(p, n));\n }\n'
         ' if (n > 1) { k(); }\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a block each #if arm opens and closes before the keep-alive', False, False,
         'void f(JAVA_OBJECT a, int n) {\n void* p = CN1_ARRAY_DATA(a);\n CN1_PARKED(g(p, n));\n'
         '#if X\n if (n) {\n#else\n if (!n) {\n#endif\n  k();\n }\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: what was taken is used on a path that returns before the keep-alive', [5], False,
         'void f(JAVA_OBJECT a, int n) {\n char* p = (char*)CN1_ARRAY_DATA(a);\n int rc;\n'
         ' CN1_PARKED(rc = g(p, n));\n if (rc) { log(p); return; }\n CN1_KEEP_ALIVE(a);\n}\n'),
        # h: no use before its return, but the region still needs the array on that path -- `if (n)`
        # could be decided before the region, and the copy of the region on that path holds nothing.
        ('rule 8: a path that returns is kept alive before it leaves, used first or not', [12], False,
         'void f(JAVA_OBJECT a, int n) {\n char* p = (char*)CN1_ARRAY_DATA(a);\n int rc;\n'
         ' CN1_PARKED(rc = g(p, n));\n if (rc) { log(p); CN1_KEEP_ALIVE(a); return; }\n CN1_KEEP_ALIVE(a);\n}\n'
         'void h(JAVA_OBJECT a, int n) {\n char* p = (char*)CN1_ARRAY_DATA(a);\n int rc;\n'
         ' CN1_PARKED(rc = g(p, n));\n if (rc) return;\n log(p);\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a keep-alive that only one branch of an exit path runs', [5], False,
         'void f(JAVA_OBJECT a, int n, int x) {\n char* p = (char*)CN1_ARRAY_DATA(a);\n int rc;\n'
         ' CN1_PARKED(rc = g(p, n));\n if (rc) { log(p); if (x) { CN1_KEEP_ALIVE(a); } return; }\n'
         ' CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a break out of the loop that holds the region, not one out of a later loop', [6], False,
         'void f(JAVA_OBJECT a, int n) {\n char* p = (char*)CN1_ARRAY_DATA(a);\n int rc;\n for (;;) {\n'
         '  CN1_PARKED(rc = g(p, n));\n  if (rc) { log(p); break; }\n  CN1_KEEP_ALIVE(a);\n }\n}\n'
         'void h(JAVA_OBJECT a, int n) {\n char* p = (char*)CN1_ARRAY_DATA(a);\n int rc, i;\n'
         ' CN1_PARKED(rc = g(p, n));\n for (i = 0; i < n; i++) { log(p); if (rc) break; }\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a keep-alive under another case label of the switch', [2], False,
         'void f(JAVA_OBJECT a, int n, int x) {\n char* p = (char*)CN1_ARRAY_DATA(a);\n int rc;\n'
         ' switch (x) {\n case 0: CN1_PARKED(rc = g(p, n)); break;\n case 1: CN1_KEEP_ALIVE(a); break;\n }\n}\n'),
        ('rule 8: a return in a block literal leaves the block, not the function', False, False,
         'void f(JAVA_OBJECT a, int n) {\n char* p = (char*)CN1_ARRAY_DATA(a);\n int rc;\n'
         ' CN1_PARKED(rc = g(p, n));\n dispatch_sync(q, ^{ use(p); return; });\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a holder given other storage later holds that, not the first', False, False,
         'void f(JAVA_OBJECT a, int n) {\n char* p = (char*)CN1_ARRAY_DATA(a);\n CN1_PARKED(g(p, n));\n'
         ' CN1_KEEP_ALIVE(a);\n p = other();\n CN1_PARKED(g(p, n));\n log(p);\n}\n'),
        ('rule 8: storage handed straight to a call that keeps it, not to one that copies it', [5], False,
         'void f(JAVA_OBJECT a, sqlite3_stmt* st, int n) {\n int rc;\n char buf[64];\n'
         ' memcpy(buf, CN1_ARRAY_DATA(a), n);\n sqlite3_bind_blob(st, 1, CN1_ARRAY_DATA(a), n, SQLITE_STATIC);\n'
         ' CN1_PARKED(rc = sqlite3_step(st));\n}\n'),
        ('rule 8: a keep-alive before the region keeps nothing through it', [2], False,
         'void f(JAVA_OBJECT a, int n) {\n void* p = CN1_ARRAY_DATA(a);\n CN1_KEEP_ALIVE(a);\n'
         ' CN1_PARKED(g(p, n));\n}\n'),
        ('rule 8: an array length read inside a region', [1], False,
         'void f(JAVA_ARRAY a) { int n; CN1_PARKED(n = a->length); }\n'),
        ('rule 8: storage used parked in a #define body, nothing keeping it', [3], False,
         '#define D(P) \\\nvoid P##_f(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT a, JAVA_INT n) { \\\n'
         ' void* p = CN1_ARRAY_DATA(a); \\\n CN1_PARKED_TS(threadStateData, g(p, n)); \\\n}\n', {'macro': True}),
        ('rule 8: storage used parked in a #define body, kept alive', False, False,
         '#define D(P) \\\nvoid P##_f(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT a, JAVA_INT n) { \\\n'
         ' void* p = CN1_ARRAY_DATA(a); \\\n CN1_PARKED_TS(threadStateData, g(p, n)); \\\n'
         ' CN1_KEEP_ALIVE(a); \\\n}\n', {'macro': True}),
        ('rule 8: storage under extra parentheses, and into a dot field', [2, 6], False,
         'void f(JAVA_OBJECT a, int n) {\n void* p = CN1_ARRAY_DATA(((JAVA_ARRAY)a));\n CN1_PARKED(g(p, n));\n}\n'
         'void h(JAVA_OBJECT a, int n) {\n slot s; s.p = CN1_ARRAY_DATA(a);\n CN1_PARKED(g(&s, n));\n}\n'),
        ('rule 8: storage answered by a file-local helper', [3], False,
         'static const void* bytes(JAVA_OBJECT v) { return CN1_ARRAY_DATA(v); }\n'
         'void f(JAVA_OBJECT v, int n) {\n const void* b = bytes(v);\n CN1_PARKED(g(b, n));\n}\n'),
        ('rule 8: storage answered by a file-local helper, kept alive', False, False,
         'static const void* bytes(JAVA_OBJECT v) { return CN1_ARRAY_DATA(v); }\n'
         'void f(JAVA_OBJECT v, int n) {\n const void* b = bytes(v);\n CN1_PARKED(g(b, n));\n CN1_KEEP_ALIVE(v);\n}\n'),
        ('rule 8: a cached NSString, or a message to it, read in a region', [2, 6, 11], False,
         'void f(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT sql, sqlite3* d) {\n'
         ' const char* c = [toNSString(CN1_THREAD_STATE_PASS_ARG sql) UTF8String];\n'
         ' CN1_PARKED_TS(threadStateData, sqlite3_exec(d, c, 0, 0, 0));\n}\n'
         'void g(CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT path) {\n NSString* p = toNSString(CN1_THREAD_STATE_PASS_ARG path);\n'
         ' BOOL ok;\n CN1_PARKED(ok = [fm fileExistsAtPath:p]);\n}\n'
         'void h(CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT s) {\n NSString* p = x ? nil : toNSString(CN1_THREAD_STATE_PASS_ARG s);\n'
         ' const char* c = [p fileSystemRepresentation];\n CN1_PARKED(k(c));\n}\n'),
        ('rule 8: what was taken is used again after the keep-alive', [2, 9], False,
         'void f(CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT path) {\n NSString* p = toNSString(CN1_THREAD_STATE_PASS_ARG path);\n'
         ' BOOL ok;\n CN1_PARKED(ok = [fm removeItemAtPath:p error:nil]);\n CN1_KEEP_ALIVE(path);\n'
         ' if (!ok) { NSLog(@"%@", p); }\n}\n'
         'void g(JAVA_OBJECT a, int n) {\n char* b = (char*)CN1_ARRAY_DATA(a);\n CN1_PARKED(h(b, n));\n'
         ' CN1_KEEP_ALIVE(a);\n k(b[0]);\n}\n'),
        ('rule 8: what is taken from the holder after the region is used after the keep-alive', [2, 10], False,
         'void f(CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT path) {\n NSString* p = toNSString(CN1_THREAD_STATE_PASS_ARG path);\n'
         ' BOOL ok;\n CN1_PARKED(ok = [fm removeItemAtPath:p error:nil]);\n const char* c = [p UTF8String];\n'
         ' CN1_KEEP_ALIVE(path);\n if (!ok) { printf("%s", c); }\n}\n'
         'void g(JAVA_OBJECT a, int n) {\n char* b = (char*)CN1_ARRAY_DATA(a);\n CN1_PARKED(h(b, n));\n'
         ' char* q = b + 1;\n CN1_KEEP_ALIVE(a);\n k(q[0]);\n}\n'),
        ('rule 8: kept alive past the last use of what was taken', False, False,
         'void f(CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT path) {\n NSString* p = toNSString(CN1_THREAD_STATE_PASS_ARG path);\n'
         ' BOOL ok;\n CN1_PARKED(ok = [fm removeItemAtPath:p error:nil]);\n'
         ' if (!ok) { NSLog(@"%@", p); }\n CN1_KEEP_ALIVE(path);\n}\n'),
        ('rule 8: a cached NSString made with any form of the thread state', [2, 7, 12], False,
         'void f(JAVA_OBJECT a) {\n NSString* p = toNSString(CN1_THREAD_GET_STATE_PASS_ARG a);\n'
         ' BOOL ok;\n CN1_PARKED(ok = [fm fileExistsAtPath:p]);\n}\n'
         'void g(JAVA_OBJECT a) {\n NSString* p = toNSString(getThreadLocalData(), a);\n'
         ' BOOL ok;\n CN1_PARKED(ok = [fm fileExistsAtPath:p]);\n}\n'
         'void h(struct ThreadLocalData* tsd, JAVA_OBJECT a) {\n NSString* p = toNSString(tsd, a);\n'
         ' BOOL ok;\n CN1_PARKED(ok = [fm fileExistsAtPath:p]);\n}\n'),
        ('rule 8: a cached NSString read only before the region, or kept alive', False, False,
         'void f(CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT id) {\n'
         ' EKEvent* e = [store eventWithIdentifier:toNSString(CN1_THREAD_STATE_PASS_ARG id)];\n'
         ' NSString* p = toNSString(CN1_THREAD_STATE_PASS_ARG id);\n NSString* full = [dir stringByAppendingPathComponent:p];\n'
         ' BOOL ok;\n CN1_PARKED(ok = [store removeEvent:e] && [fm fileExistsAtPath:full]);\n}\n'
         'void g(CN1_THREAD_STATE_MULTI_ARG JAVA_OBJECT path) {\n NSString* p = toNSString(CN1_THREAD_STATE_PASS_ARG path);\n'
         ' BOOL ok;\n CN1_PARKED(ok = [fm fileExistsAtPath:p]);\n CN1_KEEP_ALIVE(path);\n}\n'),
        ('rule 8: an alias that takes the mutex in any call of its body', [3], True,
         '#define C(s) sqlite3_column_count(s) + \\\n  sqlite3_step(s)\nint f(sqlite3_stmt* s) { return C(s); }\n'),
        ('rule 8: POOL_END and @synchronized inside a region', [1, 2], False,
         'void f(void) { CN1_PARKED({ g(); POOL_END(); }); }\n'
         'void h(id o) { CN1_PARKED(@synchronized(o) { g(); }); }\n'),
        ('rule 8: function-pointer parameters and an empty list are declarations', False, True,
         'int sqlite3_create_function_v2(sqlite3* db, const char* z, int n, int e, void* p,'
         ' void (*xFunc)(sqlite3_context*, int, sqlite3_value**), void (*)(void*));\n'
         'extern int sqlite3_key();\nstatic int sqlite3_shutdown(void);\n'),
        ('rule 8: an empty-argument call after a bare macro line is a call', [3], True,
         'int f(void) {\n POOL_BEGIN\n sqlite3_shutdown();\n return 0;\n}\n'),
        ('rule 8: a function whose #if arms each open a brace ends at its own brace', [9], False,
         'void f(JAVA_OBJECT a, int n) {\n#if X\n if (n) {\n#else\n if (!n) {\n#endif\n  g();\n }\n'
         ' void* p = CN1_ARRAY_DATA(a); CN1_PARKED(g(p, n));\n}\nvoid h(JAVA_OBJECT a) { CN1_KEEP_ALIVE(a); }\n'),
        # Where a jump lands, and which paths a use is on.
        ('rule 8: a break out of the region\'s loop lands on the keep-alive', False, False,
         KH + ' for (;;) {\n  CN1_PARKED(rc = g(p, n));\n  if (rc) { log(p); break; }\n }\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a break out of the region\'s switch, past a label of that switch', False, False,
         KH + ' switch (n) {\n case 0: CN1_PARKED(rc = g(p, n)); log(p); break;\n default: break;\n }\n'
         ' CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a goto to a label before the keep-alive', False, False,
         KH + ' CN1_PARKED(rc = g(p, n));\n if (rc) { log(p); goto out; }\n k();\nout:\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a goto to a label that is not there leaves', [5], False,
         KH + ' CN1_PARKED(rc = g(p, n));\n if (rc) { log(p); goto out; }\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a goto back to a retry label before the region', False, False,
         KH + 'again:\n CN1_PARKED(rc = g(p, n));\n if (rc == 4) { log(p); goto again; }\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a break of an unbraced loop inside the region\'s loop stays', False, False,
         KH + ' for (;;) {\n  CN1_PARKED(rc = g(p, n));\n  log(p);\n  while (n) if (rc) break;\n'
         '  CN1_KEEP_ALIVE(a);\n }\n}\n'),
        ('rule 8: a return in the other arm of an if / else than a use still leaves', [5], False,
         KH + ' CN1_PARKED(rc = g(p, n));\n if (rc) { log(p); } else { return; }\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a use and a return in the same arm', [5], False,
         KH + ' CN1_PARKED(rc = g(p, n));\n if (rc) { log(p); return; }\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a C++ throw after a use leaves', [5], False,
         KH + ' CN1_PARKED(rc = g(p, n));\n if (rc) { log(p); throw 1; }\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a C++ throw inside a parked region', True, False,
         'void f(int x) { CN1_PARKED(if (x) throw 1); }\n'),
        # A reassignment ends what a name held only on every path.
        ('rule 8: a reassignment in an unbraced branch before the region', [2], False,
         KH + ' char buf[4];\n if (n < 0) p = buf;\n CN1_PARKED(rc = g(p, n));\n}\n'),
        ('rule 8: a reassignment in a braced branch before the region', [2], False,
         KH + ' char buf[4];\n if (n < 0) { p = buf; }\n CN1_PARKED(rc = g(p, n));\n}\n'),
        ('rule 8: a reassignment in an else before the region', [2], False,
         KH + ' char buf[4];\n if (n > 0) k(); else p = buf;\n CN1_PARKED(rc = g(p, n));\n}\n'),
        ('rule 8: a reassignment in a branch after the keep-alive', [2], False,
         KH + ' char buf[4];\n CN1_PARKED(rc = g(p, n));\n CN1_KEEP_ALIVE(a);\n if (rc) p = buf;\n log(p);\n}\n'),
        ('rule 8: a reassignment on every path before the region', False, False,
         KH + ' char buf[4];\n p = buf;\n CN1_PARKED(rc = g(p, n));\n}\n'),
        # Storage handed to a call whose result is kept.
        ('rule 8: storage handed to a call whose result is assigned', [3], False,
         'void f(JAVA_OBJECT a, sqlite3_stmt* st, int n) {\n int rc, r2;\n'
         ' rc = sqlite3_bind_blob(st, 1, CN1_ARRAY_DATA(a), n, SQLITE_STATIC);\n CN1_PARKED(r2 = sqlite3_step(st));\n}\n'),
        ('rule 8: storage handed to a call in a declaration', [3], False,
         'void f(JAVA_OBJECT a, sqlite3_stmt* st, int n) {\n int r2;\n'
         ' int rc = sqlite3_bind_blob(st, 1, CN1_ARRAY_DATA(a), n, SQLITE_STATIC);\n CN1_PARKED(r2 = sqlite3_step(st));\n}\n'),
        ('rule 8: storage only a copying call is handed', False, False,
         'void f(JAVA_OBJECT a, char* buf, int n) {\n int rc;\n memcpy(buf, CN1_ARRAY_DATA(a), n);\n'
         ' CN1_PARKED(rc = g(buf, n));\n}\n'),
        ('rule 8: strchr answers a pointer into the storage', [2], False,
         'void f(JAVA_OBJECT a) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n char* q = strchr(p, 47);\n'
         ' CN1_PARKED(g(q));\n}\n'),
        ('rule 8: an element read is a copy', False, False,
         'void f(JAVA_OBJECT a, struct s* q) {\n q->v = ((JAVA_ARRAY_INT*) CN1_ARRAY_DATA(a))[0];\n CN1_PARKED(g(q));\n}\n'),
        ('rule 8: the address of an element is a pointer into the storage', [2], False,
         'void f(JAVA_OBJECT a, struct s* q) {\n q->p = &((JAVA_ARRAY_INT*) CN1_ARRAY_DATA(a))[0];\n CN1_PARKED(g(q));\n}\n'),
        ('rule 8: a helper that copies the storage keeps nothing of it', False, False,
         'static char* cp(JAVA_OBJECT a, int* len) { char* c = malloc(4); memcpy(c, CN1_ARRAY_DATA(a), 4);'
         ' *len = 4; return c; }\nvoid f(JAVA_OBJECT a) { int len; char* c = cp(a, &len); CN1_PARKED(g(c, len)); }\n'),
        ('rule 8: a call with a cast argument answers no storage', False, False,
         RH + ' CN1_YIELD_THREAD;\n n = fread(&data[0], 1, (size_t) length, f);\n CN1_RESUME_THREAD;\n'
         ' CN1_KEEP_ALIVE(buffer);\n if (n == 0) return -1;\n return n;\n}\n'),
        ('rule 8: another field of a struct holding the storage is no use of it', False, False,
         RH + ' struct job j;\n j.data = &data[0];\n CN1_YIELD_THREAD;\n run(&j);\n CN1_RESUME_THREAD;\n'
         ' CN1_KEEP_ALIVE(buffer);\n return j.result;\n}\n'),
        ('rule 8: the field holding the storage, read after the keep-alive', [2], False,
         RH + ' struct job j;\n j.data = &data[0];\n CN1_YIELD_THREAD;\n run(&j);\n CN1_RESUME_THREAD;\n'
         ' CN1_KEEP_ALIVE(buffer);\n return j.data[0];\n}\n'),
        # Regions written out by hand.
        ('rule 8: storage used in a hand-written region, no keep-alive', [2], False,
         RH + ' CN1_YIELD_THREAD;\n n = read(fd, data, (size_t) length);\n CN1_RESUME_THREAD;\n return n;\n}\n'),
        ('rule 8: a hand-written region kept by the sockets\' keep-alive', False, False,
         RH + ' CN1_YIELD_THREAD;\n n = read(fd, data, (size_t) length);\n CN1_RESUME_THREAD;\n'
         ' CN1_SOCKET_KEEP_ALIVE(buffer);\n return n;\n}\n'),
        ('rule 8: a hand-written region kept by nativeMethods.m\'s keep-alive', False, False,
         RH + ' CN1_YIELD_THREAD;\n n = read(fd, data, (size_t) length);\n CN1_RESUME_THREAD;\n'
         ' CN1_KEEP_ALIVE_ACROSS_SAFEPOINT(buffer);\n return n;\n}\n'),
        ('rule 8: a hand-written region kept only on its early way out', [2], False,
         RH + ' CN1_YIELD_THREAD;\n n = read(fd, data, (size_t) length);\n if (n < 0) {\n  CN1_RESUME_THREAD;\n'
         '  CN1_KEEP_ALIVE(buffer);\n  return -1;\n }\n CN1_RESUME_THREAD;\n return n;\n}\n'),
        ('rule 8: a hand-written region kept on every way out', False, False,
         RH + ' CN1_YIELD_THREAD;\n n = read(fd, data, (size_t) length);\n if (n < 0) {\n  CN1_RESUME_THREAD;\n'
         '  CN1_KEEP_ALIVE(buffer);\n  return -1;\n }\n CN1_RESUME_THREAD;\n CN1_KEEP_ALIVE(buffer);\n return n;\n}\n'),
        ('rule 8: a cached NSString in a hand-written region', [2], False,
         'JAVA_BOOLEAN f(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT s) {\n NSString* ns = toNSString(threadStateData, s);\n'
         ' CN1_YIELD_THREAD;\n dispatch_sync(dispatch_get_main_queue(), ^{ use(ns); });\n CN1_RESUME_THREAD;\n'
         ' return JAVA_TRUE;\n}\n'),
        # Preprocessor arms.
        ('rule 8: a keep-alive only under an #if the region is not under', [2], False,
         KH + ' CN1_PARKED(rc = g(p, n));\n#if X\n CN1_KEEP_ALIVE(a);\n#endif\n}\n'),
        ('rule 8: a keep-alive under #if 0', [2], False,
         KH + ' CN1_PARKED(rc = g(p, n));\n#if 0\n CN1_KEEP_ALIVE(a);\n#endif\n}\n'),
        ('rule 8: a keep-alive under #if 1', False, False,
         KH + ' CN1_PARKED(rc = g(p, n));\n#if 1\n CN1_KEEP_ALIVE(a);\n#endif\n}\n'),
        ('rule 8: a use and a return under an #if the region is not under', [6], False,
         KH + ' CN1_PARKED(rc = g(p, n));\n#if X\n if (rc) { log(p); return; }\n#endif\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: each arm of an #if keeps its own region', False, False,
         'void f(JAVA_OBJECT a, int n) {\n int rc;\n#if X\n char* p = (char*) CN1_ARRAY_DATA(a);\n'
         ' CN1_PARKED(rc = g(p, n));\n CN1_KEEP_ALIVE(a);\n#else\n char* p = (char*) CN1_ARRAY_DATA(a);\n'
         ' CN1_PARKED(rc = h(p, n));\n CN1_KEEP_ALIVE(a);\n#endif\n}\n'),
        # Round 6: what the reviewer found.
        ('rule 8: a name derived before the holder is given another value still holds', [2], False,
         KH + ' char* q = p + n;\n p = 0;\n CN1_PARKED(rc = g(q, n));\n}\n'),
        ('rule 8: a name given a value carried from itself still holds', [2], False,
         KH + ' p = p + n;\n CN1_PARKED(rc = g(p, n));\n}\n'),
        ('rule 8: a reassignment in the branch that holds the region ends the holder there', False, False,
         KH + ' char buf[4];\n if (n) {\n  p = buf;\n  CN1_PARKED(rc = g(p, n));\n  return;\n }\n'
         ' CN1_PARKED(rc = g(p, n));\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a name derived in a braced branch', [2], False,
         KH + ' char* q = 0;\n if (n) { q = p + 1; }\n CN1_PARKED(rc = g(q, n));\n}\n'),
        ('rule 8: a name derived in an unbraced branch', [2], False,
         KH + ' char* q = 0;\n if (n) q = p + 1;\n CN1_PARKED(rc = g(q, n));\n}\n'),
        ('rule 8: a return straight after the region skips the keep-alive', [5], False,
         KH + ' CN1_PARKED(rc = g(p, n));\n return;\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a return in each arm of an if / else skips the keep-alive', [5], False,
         KH + ' CN1_PARKED(rc = g(p, n));\n if (rc) { return; } else { return; }\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a return that a keep-alive runs before, with no use', False, False,
         KH + ' CN1_PARKED(rc = g(p, n));\n if (rc) { CN1_KEEP_ALIVE(a); return; }\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a goto to a path that skips the keep-alive', [2], False,
         KH + ' CN1_PARKED(rc = g(p, n));\n if (rc) goto fail;\n CN1_KEEP_ALIVE(a);\n return;\n'
         'fail:\n log(p);\n}\n'),
        ('rule 8: an element of an array of structs holds the storage', [2], False,
         KH + ' struct iovec iov[1];\n iov[0].iov_base = p;\n CN1_PARKED(rc = writev(n, iov, 1));\n}\n'),
        ('rule 8: many gotos between the region and the keep-alive are each followed once', False, False,
         KH + ' CN1_PARKED(rc = g(p, n));\n'
         + ''.join('L%d:\n' % i + ''.join(' if (rc == %d) goto L%d;\n' % (j, (i + j) % 10) for j in range(10))
                   for i in range(10))
         + ' CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: the address of an element, through a cast of two words', [2], False,
         'void f(JAVA_OBJECT a, struct s* q) {\n q->p = &((unsigned char*) CN1_ARRAY_DATA(a))[0];\n CN1_PARKED(g(q));\n}\n'),
        ('rule 8: a dereference through a cast of two words is a copy', False, False,
         'void f(JAVA_OBJECT a, struct s* q) {\n q->v = *(const JAVA_INT*) CN1_ARRAY_DATA(a);\n CN1_PARKED(g(q));\n}\n'),
        ('rule 8: the second of two declarators', [2], False,
         'void f(JAVA_OBJECT a, JAVA_OBJECT b) {\n char *p = (char*) CN1_ARRAY_DATA(a), *q = (char*) CN1_ARRAY_DATA(b);\n'
         ' CN1_PARKED(g(q));\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: memmem answers a pointer into the storage', [2], False,
         KH + ' char* q = memmem(p, n, "x", 1);\n CN1_PARKED(rc = g(q, n));\n}\n'),
        ('rule 8: the storage macro written out', [2], False,
         'void f(JAVA_OBJECT a) {\n char* p = (char*) ((JAVA_ARRAY) a)->data;\n CN1_PARKED(g(p));\n}\n'),
        ('rule 8: the length written out is no storage', False, False,
         'void f(JAVA_OBJECT a) {\n int n = ((JAVA_ARRAY) a)->length;\n CN1_PARKED(g(n));\n}\n'),
        ('rule 8: a region and its keep-alive under two blocks of one #ifdef', False, False,
         KH + '#ifdef X\n CN1_PARKED(rc = g(p, n));\n#endif\n k();\n#ifdef X\n CN1_KEEP_ALIVE(a);\n#endif\n}\n'),
        ('rule 8: a region and its keep-alive under two different #ifdefs', [2], False,
         KH + '#ifdef X\n CN1_PARKED(rc = g(p, n));\n#endif\n k();\n#ifdef Y\n CN1_KEEP_ALIVE(a);\n#endif\n}\n'),
        ('rule 8: a cached NSString replaced by a string of its own in the branch of the region', False, False,
         'JAVA_LONG f(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT file) {\n NSString* ns = toNSString(threadStateData, file);\n'
         ' NSData* d = nil;\n if ([ns hasPrefix:@"//"]) {\n  ns = [@"file:" stringByAppendingString:ns];\n'
         '  CN1_PARKED(d = [NSData dataWithContentsOfURL:[NSURL URLWithString:ns]]);\n  return (JAVA_LONG) d;\n }\n'
         ' CN1_PARKED(d = [NSData dataWithContentsOfFile:ns]);\n CN1_KEEP_ALIVE(file);\n return (JAVA_LONG) d;\n}\n'),
        ('rule 8: a cached NSString answered back by a message sent to it still holds', [2], False,
         'JAVA_LONG f(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT file) {\n NSString* ns = toNSString(threadStateData, file);\n'
         ' NSData* d = nil;\n ns = [ns stringByStandardizingPath];\n CN1_PARKED(d = [NSData dataWithContentsOfFile:ns]);\n'
         ' return (JAVA_LONG) d;\n}\n'),
        ('rule 8: a use after the keep-alive through a value the holder carried from itself', [2], False,
         KH + ' CN1_PARKED(rc = g(p, n));\n CN1_KEEP_ALIVE(a);\n p = p + 1;\n log(p);\n}\n'),
        ('rule 8: a use after the keep-alive through a message the cached NSString answered', [2], False,
         'JAVA_LONG f(CODENAME_ONE_THREAD_STATE, JAVA_OBJECT file) {\n NSString* ns = toNSString(threadStateData, file);\n'
         ' NSData* d = nil;\n CN1_PARKED(d = [NSData dataWithContentsOfFile:ns]);\n CN1_KEEP_ALIVE(file);\n'
         ' ns = [ns stringByStandardizingPath];\n log(ns);\n return (JAVA_LONG) d;\n}\n'),
        ('rule 8: a return in the other arm of an if / else is reported where it leaves', [8], False,
         KH + ' CN1_PARKED(rc = g(p, n));\n if (rc) {\n  log(p);\n } else {\n  return;\n }\n CN1_KEEP_ALIVE(a);\n}\n'),
        # Round 7.
        ('rule 8: storage taken in the head of a for', [3], False,
         'void f(JAVA_OBJECT a, int n) {\n int rc;\n for (char* p = (char*) CN1_ARRAY_DATA(a); n > 0; n--) {\n'
         '  CN1_PARKED(rc = g(p, n));\n }\n}\n'),
        ('rule 8: storage taken in the condition of an if', [3], False,
         'void f(JAVA_OBJECT a, int n) {\n int rc; char* p;\n if ((p = (char*) CN1_ARRAY_DATA(a)) != NULL) {\n'
         '  CN1_PARKED(rc = g(p, n));\n }\n}\n'),
        ('rule 8: a name derived in the condition of a while', [2], False,
         KH + ' char* q;\n while ((q = strchr(p, 44)) != NULL) {\n  CN1_PARKED(rc = g(q, n));\n  p = q + 1;\n }\n}\n'),
        ('rule 8: a name derived in the head of a for', [2], False,
         KH + ' for (char* w = p; n > 0; n--) {\n  CN1_PARKED(rc = g(w, n));\n }\n}\n'),
        ('rule 8: storage in an initializer', [2], False,
         'void f(JAVA_OBJECT a, int fd, int n) {\n struct iovec iov = { CN1_ARRAY_DATA(a), n };\n'
         ' CN1_PARKED(writev(fd, &iov, 1));\n}\n'),
        ('rule 8: storage in a designated initializer', [2], False,
         'void f(JAVA_OBJECT a, int fd, int n) {\n struct iovec iov = { .iov_len = n, .iov_base = CN1_ARRAY_DATA(a) };\n'
         ' CN1_PARKED(writev(fd, &iov, 1));\n}\n'),
        ('rule 8: storage in a compound literal', [3], False,
         'void f(JAVA_OBJECT a, int fd, int n) {\n struct iovec iov;\n iov = (struct iovec){ CN1_ARRAY_DATA(a), n };\n'
         ' CN1_PARKED(writev(fd, &iov, 1));\n}\n'),
        ('rule 8: a block after the head of an if is no initializer', False, False,
         'void f(JAVA_OBJECT a, int fd, int n) {\n if (n) { char c = ((char*) CN1_ARRAY_DATA(a))[0]; }\n'
         ' CN1_PARKED(sleep(n));\n}\n'),
        ('rule 8: storage handed to a NoCopy message', [2], False,
         'void f(JAVA_OBJECT a, int n, NSString* path) {\n NSData* d = [NSData dataWithBytesNoCopy:CN1_ARRAY_DATA(a)'
         ' length:n freeWhenDone:NO];\n CN1_PARKED([d writeToFile:path atomically:NO]);\n}\n'),
        ('rule 8: storage handed to a message that copies it', False, False,
         'void f(JAVA_OBJECT a, int n, NSString* path) {\n NSData* d = [NSData dataWithBytes:CN1_ARRAY_DATA(a)'
         ' length:n];\n CN1_PARKED([d writeToFile:path atomically:NO]);\n}\n'),
        ('rule 8: a holder handed to a NoCopy message', [2], False,
         KH + ' NSData* d = [NSData dataWithBytesNoCopy:p length:n freeWhenDone:NO];\n'
         ' CN1_PARKED([d writeToFile:@"x" atomically:NO]);\n}\n'),
        ('rule 8: a return in the else of the region\'s if does not follow it', False, False,
         KH + ' if (n) {\n  CN1_PARKED(rc = g(p, n));\n } else {\n  return;\n }\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a return in a later case of the region\'s switch does not follow it', False, False,
         KH + ' switch (n) {\n case 1:\n  CN1_PARKED(rc = g(p, n));\n  break;\n case 2:\n  return;\n }\n'
         ' CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a case that falls through to a return', [8], False,
         KH + ' switch (n) {\n case 1:\n  CN1_PARKED(rc = g(p, n));\n case 2:\n  return;\n }\n'
         ' CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a dictionary key between a keep-alive and its return is no label', False, False,
         KH + ' CN1_PARKED(rc = g(p, n));\n if (rc) {\n  CN1_KEEP_ALIVE(a);\n'
         '  NSDictionary* u = @{ NSLocalizedDescriptionKey: @"x" };\n  return;\n }\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a label between a keep-alive and its return, and the goto to it', [9, 11], False,
         KH + ' CN1_PARKED(rc = g(p, n));\n if (rc) {\n  CN1_KEEP_ALIVE(a);\n  goto out;\nout:\n  return;\n }\n'
         ' if (n) goto out;\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a name handed to a call of the file\'s own may still hold', [2], False,
         KH + ' p = skipws(p);\n CN1_PARKED(rc = g(p, n));\n}\n'),
        ('rule 8: a name given a copy of itself holds nothing', False, False,
         KH + ' p = strdup(p);\n CN1_PARKED(rc = g(p, n));\n free(p);\n}\n'),
        ('rule 8: memmove answers the storage it writes', [2], False,
         KH + ' char* q = memmove(p, "x", 1);\n CN1_PARKED(rc = g(q, n));\n}\n'),
        ('rule 8: memcpy from the storage answers the buffer it writes', False, False,
         KH + ' char buf[8];\n char* q = memcpy(buf, p, 8);\n CN1_PARKED(rc = g(q, n));\n}\n'),
        ('rule 8: a holder given another value on the next line', False, False,
         'void f(JAVA_OBJECT a, int n, char* buf) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n p = buf;\n'
         ' CN1_PARKED(g(p, n));\n}\n'),
        ('rule 8: a derived name given another value on the next line', False, False,
         KH + ' char* q = p;\n q = "x";\n CN1_PARKED(rc = g(q, n));\n}\n'),
        ('rule 8: a helper that returns a dereference keeps nothing', False, False,
         'int first(JAVA_OBJECT a) {\n return *(int*) CN1_ARRAY_DATA(a);\n}\n'
         'void f(JAVA_OBJECT a) {\n int v = first(a);\n CN1_PARKED(sleep(v));\n}\n'),
        ('rule 8: a helper that returns a product of storage keeps it', [5], False,
         'char* at(JAVA_OBJECT a, int n) {\n return n * 0 + (char*) CN1_ARRAY_DATA(a);\n}\n'
         'void f(JAVA_OBJECT a, int n) {\n char* p = at(a, n);\n CN1_PARKED(g(p));\n}\n'),
        ('rule 8: the receiver of a NoCopy message keeps the storage', [2], False,
         'void f(JAVA_OBJECT a, int n, Sink* sink) {\n [sink setBytesNoCopy:CN1_ARRAY_DATA(a) length:n];\n'
         ' CN1_PARKED([sink flush]);\n}\n'),
        ('rule 8: a holder in an initializer', [2], False,
         KH + ' struct iovec iov = { p, n };\n CN1_PARKED(rc = writev(n, &iov, 1));\n}\n'),
        ('rule 8: storage in an initializer nested after another', [2], False,
         'void f(JAVA_OBJECT a, int fd, int n) {\n struct job j = { { 0, 1 }, CN1_ARRAY_DATA(a) };\n'
         ' CN1_PARKED(run(fd, &j));\n}\n'),
        ('rule 8: a helper that keeps a copy made by a message keeps nothing', False, False,
         'NSData* wrap(JAVA_OBJECT a, int n) {\n NSData* d = [NSData dataWithBytes:CN1_ARRAY_DATA(a) length:n];\n'
         ' return d;\n}\nvoid f(JAVA_OBJECT a, int n) {\n NSData* d = wrap(a, n);\n'
         ' CN1_PARKED([d writeToFile:@"x" atomically:NO]);\n}\n'),
        ('rule 8: a helper that returns a copy made by a message keeps nothing', False, False,
         'NSData* wrap(JAVA_OBJECT a, int n) {\n return [NSData dataWithBytes:CN1_ARRAY_DATA(a) length:n];\n}\n'
         'void f(JAVA_OBJECT a, int n) {\n NSData* d = wrap(a, n);\n CN1_PARKED([d writeToFile:@"x" atomically:NO]);\n}\n'),
        ('rule 8: a helper that returns what a NoCopy message made keeps it', [5], False,
         'NSData* wrap(JAVA_OBJECT a, int n) {\n return [NSData dataWithBytesNoCopy:CN1_ARRAY_DATA(a) length:n'
         ' freeWhenDone:NO];\n}\nvoid f(JAVA_OBJECT a, int n) {\n NSData* d = wrap(a, n);\n'
         ' CN1_PARKED([d writeToFile:@"x" atomically:NO]);\n}\n'),
        ('rule 8: a helper that returns a length keeps nothing', False, False,
         'int len(JAVA_OBJECT s) {\n return (int) strlen(cn1StrChars(s));\n}\n'
         'void f(JAVA_OBJECT s) {\n int n = len(s);\n CN1_PARKED(sleep(n));\n}\n'),
        ('rule 8: a helper that returns what memcpy wrote into the storage keeps it', [5], False,
         'char* fill(JAVA_OBJECT a, int n) {\n return memcpy(CN1_ARRAY_DATA(a), "x", 1);\n}\n'
         'void f(JAVA_OBJECT a, int n) {\n char* p = fill(a, n);\n CN1_PARKED(g(p));\n}\n'),
        ('rule 8: a break inside a block of the case still falls through', [9], False,
         KH + ' switch (n) {\n case 1:\n  CN1_PARKED(rc = g(p, n));\n  if (rc) { break; }\n case 2:\n  return;\n }\n'
         ' CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a return in the else arm reached when the loop comes round', [8], False, 'void f(JAVA_OBJECT a, int n) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n int rc;\n while (n--) {\n  if (n & 1) {\n   CN1_PARKED(rc = g(p, n));\n  } else {\n   return;\n  }\n }\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a return in a later case reached when the loop comes round', [10], False, 'void f(JAVA_OBJECT a, int n) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n int rc;\n for (;;) {\n  switch (n) {\n  case 1:\n   CN1_PARKED(rc = g(p, n));\n   break;\n  case 2:\n   return;\n  }\n  n = next(n);\n }\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a case that continues the loop reaches a later case', [11], False, 'void f(JAVA_OBJECT a, int n) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n int rc;\n while (n) {\n  switch (n) {\n  case 1:\n   CN1_PARKED(rc = g(p, n));\n   n = 2;\n   continue;\n  case 2:\n   return;\n  }\n }\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a do-while brings the region round to the other arm', [8], False, 'void f(JAVA_OBJECT a, int n) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n int rc;\n do {\n  if (n & 1) {\n   CN1_PARKED(rc = g(p, n));\n  } else {\n   return;\n  }\n } while (--n);\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: an unbraced for brings the region round to the other arm', [8], False, 'void f(JAVA_OBJECT a, int n) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n int rc;\n for (; n; n--)\n  if (n & 1) {\n   CN1_PARKED(rc = g(p, n));\n  } else\n   return;\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a hand-written region in a loop reaches the other arm', [10], False, 'void f(JAVA_OBJECT a, int fd, int n) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n int rc;\n while (n--) {\n  if (n & 1) {\n   CN1_YIELD_THREAD;\n   rc = read(fd, p, n);\n   CN1_RESUME_THREAD;\n  } else {\n   return;\n  }\n }\n CN1_KEEP_ALIVE(a);\n}\n', {'path': 'Ports/LinuxPort/nativeSources/x.c'}),
        ('rule 8: a C++ init-capture is no message', [3], False, 'void f(JAVA_OBJECT a, int n) {\n int rc;\n auto task = [p = (char*) CN1_ARRAY_DATA(a), n]() { return g(p, n); };\n CN1_PARKED(rc = run(task));\n}\n', {'path': 'Ports/WindowsPort/nativeSources/x.cpp'}),
        ('rule 8: a message that does not copy keeps the pointer it is handed', [2], False, 'void f(JAVA_OBJECT a, int n) {\n NSValue* v = [NSValue valueWithPointer:CN1_ARRAY_DATA(a)];\n CN1_PARKED(run(v, n));\n}\n'),
        ('rule 8: the receiver of a message that does not copy holds the storage', [2], False, 'void f(JAVA_OBJECT a, int n, Sink* sink) {\n [sink setBuffer:CN1_ARRAY_DATA(a) length:n];\n CN1_PARKED([sink flush]);\n}\n'),
        ('rule 8: a helper returning a message that does not copy keeps the storage', [5], False, 'NSValue* wrap(JAVA_OBJECT a) {\n return [NSValue valueWithPointer:CN1_ARRAY_DATA(a)];\n}\nvoid f(JAVA_OBJECT a, int n) {\n NSValue* v = wrap(a);\n CN1_PARKED(run(v, n));\n}\n'),
        ('rule 8: a NoCopy value handed on to another receiver', [2], False, 'void f(JAVA_OBJECT a, int n, Sink* sink) {\n [sink setData:[NSData dataWithBytesNoCopy:CN1_ARRAY_DATA(a) length:n freeWhenDone:NO]];\n CN1_PARKED([sink flush]);\n}\n'),
        ('rule 8: a holder bound to a statement makes the statement hold it', [3], False, 'void f(JAVA_OBJECT a, sqlite3_stmt* st, int n) {\n int rc;\n const void* p = CN1_ARRAY_DATA(a);\n sqlite3_bind_blob(st, 1, p, n, SQLITE_STATIC);\n CN1_PARKED(rc = sqlite3_step(st));\n}\n'),
        ('rule 8: a holder set on a handle makes the handle hold it', [3], False, 'void f(JAVA_OBJECT s, CURL* c) {\n int rc;\n const char* body = cn1StrChars(s);\n curl_easy_setopt(c, CURLOPT_POSTFIELDS, body);\n CN1_PARKED(rc = curl_easy_perform(c));\n}\n'),
        ('rule 8: a dictionary key after `@ {` is no label', False, False, 'void f(JAVA_OBJECT a, int n) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n int rc;\n CN1_PARKED(rc = g(p, n));\n if (rc) {\n  CN1_KEEP_ALIVE(a);\n  NSDictionary* u = @ { NSLocalizedDescriptionKey: @"x" };\n  return;\n }\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a holder handed to a message that does not copy it', [2], False,
         KH + ' NSValue* v = [NSValue valueWithPointer:p];\n CN1_PARKED(run(v, n));\n}\n'),
        ('rule 8: a holder handed to a message that copies it', False, False,
         KH + ' NSData* d = [NSData dataWithBytes:p length:n];\n CN1_PARKED([d writeToFile:@"x" atomically:NO]);\n}\n'),
        ('rule 8: a holder handed to a message makes its receiver hold it', [2], False,
         KH + ' [sink setBuffer:p length:n];\n CN1_PARKED([sink flush]);\n}\n'),
        ('rule 8: a NoCopy value handed to a call', [2], False,
         'void f(JAVA_OBJECT a, int n, Sink* sink) {\n'
         ' sink_set(sink, [NSData dataWithBytesNoCopy:CN1_ARRAY_DATA(a) length:n freeWhenDone:NO]);\n'
         ' CN1_PARKED(sink_flush(sink));\n}\n'),
        ('rule 8: a copying keyword is read past a message nested before the storage', False, False,
         'void f(JAVA_OBJECT a, int n, NSString* path) {\n'
         ' NSData* d = [NSData dataWithBytes:[w offsetFor:n] + (char*) CN1_ARRAY_DATA(a) length:n];\n'
         ' CN1_PARKED([d writeToFile:path atomically:NO]);\n}\n'),
        ('rule 8: an unbraced loop whose body is the region\'s if', [4], False,
         KH + ' while (n--) if (n & 1) CN1_PARKED(rc = g(p, n)); else return;\n CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: a loop inside one arm does not bring the region to the other', False, False,
         KH + ' if (n) {\n  while (n--) {\n   CN1_PARKED(rc = g(p, n));\n  }\n } else {\n  return;\n }\n'
         ' CN1_KEEP_ALIVE(a);\n}\n'),
        ('rule 8: an element read into a call that copies is no holder', False, False,
         'void f(JAVA_OBJECT a, int n) {\n NSMutableArray* ids = [NSMutableArray array];\n'
         ' JAVA_ARRAY_OBJECT* d = (JAVA_ARRAY_OBJECT*) CN1_ARRAY_DATA((JAVA_ARRAY) a);\n'
         ' for (int i = 0; i < n; i++) { [ids addObject:toNSString(CN1_THREAD_STATE_PASS_ARG d[i])]; }\n'
         ' CN1_PARKED([b fetch:ids]);\n}\n'),
        ('rule 8: a cached NSString handed to a message is retained, not held', False, False,
         'void f(JAVA_OBJECT s, NSURL* to) {\n NSFileManager* files = [NSFileManager defaultManager];\n'
         ' NSString* src = toNSString(threadStateData, s);\n'
         ' CN1_PARKED([files copyItemAtURL:[NSURL fileURLWithPath:src] toURL:to error:nil]);\n'
         ' CN1_KEEP_ALIVE(s);\n CN1_PARKED([files removeItemAtURL:to error:nil]);\n}\n'),
        ('rule 8: a buffer read into keeps nothing in the descriptor', False, False, 'void f(JAVA_OBJECT a, int n, int fd, SSL* ssl, int sock) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n char buf[64];\n int rc;\n CN1_PARKED(rc = read(fd, p, n));\n CN1_KEEP_ALIVE(a);\n CN1_PARKED(close(fd));\n}\n'),
        ('rule 8: SSL_write keeps nothing in the connection', False, False, 'void f(JAVA_OBJECT a, int n, int fd, SSL* ssl, int sock) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n char buf[64];\n int rc;\n CN1_PARKED(rc = SSL_write(ssl, p, n));\n CN1_KEEP_ALIVE(a);\n CN1_PARKED(rc = SSL_read(ssl, buf, 64));\n}\n'),
        ('rule 8: a SQLITE_TRANSIENT bind copies', False, False, 'void f(JAVA_OBJECT a, int n, NSString* path, sqlite3_stmt* st, int fd, Sink* sink) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n int rc;\n sqlite3_bind_blob(st, 1, p, n, SQLITE_TRANSIENT);\n CN1_PARKED(rc = sqlite3_step(st));\n}\n'),
        ('rule 8: a length computed from a holder holds nothing', False, False, 'void f(JAVA_OBJECT a, int n, NSString* path, sqlite3_stmt* st, int fd, Sink* sink) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n int rc;\n char* end = p + n;\n NSData* d = [NSData dataWithBytes:p length:end - p];\n CN1_PARKED([d writeToFile:path atomically:NO]);\n}\n'),
        ('rule 8: an element boxed into a message is no holder', False, False, 'void f(JAVA_OBJECT a, int n, NSString* path, sqlite3_stmt* st, int fd, Sink* sink) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n int rc;\n NSMutableArray* arr = [NSMutableArray array];\n for (int i = 0; i < n; i++) [arr addObject:@(p[i])];\n CN1_PARKED([arr writeToFile:path atomically:NO]);\n}\n'),
        ('rule 8: a local array handed a holder is no handle', False, False, 'void f(JAVA_OBJECT a, int n, NSString* path, sqlite3_stmt* st, int fd, Sink* sink) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n int rc;\n char buf[256];\n copy_utf8(buf, p, sizeof buf);\n CN1_PARKED(rc = open(buf, 0));\n}\n'),
        ('rule 8: what an instance answers holds nothing', False, False, 'void f(JAVA_OBJECT a, int n, int fd, Codec* codec) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n int rc;\n int crc = [self crc:p length:n];\n CN1_PARKED(rc = send_crc(fd, crc));\n}\n'),
        ('rule 8: self is never a holder', False, False, 'void f(JAVA_OBJECT a, int n, int fd, Codec* codec) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n int rc;\n [self parse:p length:n];\n CN1_PARKED(rc = [self flushTo:fd]);\n}\n'),
        ('rule 8: a cast holder bound to a statement', [2], False, 'void f(JAVA_OBJECT a, int n, int off, sqlite3_stmt* st, Sink* sink, CURL* c, Job* job) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n int rc;\n sqlite3_bind_blob(st, 1, (const void*)p, n, SQLITE_STATIC);\n CN1_PARKED(rc = sqlite3_step(st));\n}\n'),
        ('rule 8: a handle in a field holds what it is set to', [2], False, 'void f(JAVA_OBJECT a, int n, int off, sqlite3_stmt* st, Sink* sink, CURL* c, Job* job) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n int rc;\n curl_easy_setopt(job->curl, CURLOPT_POSTFIELDS, p);\n CN1_PARKED(rc = curl_easy_perform(job->curl));\n}\n'),
        ('rule 8: an offset holder handed to a message', [2], False, 'void f(JAVA_OBJECT a, int n, int off, sqlite3_stmt* st, Sink* sink, CURL* c, Job* job) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n int rc;\n [sink setBuffer:(p + off) length:n];\n CN1_PARKED([sink flush]);\n}\n'),
        ('rule 8: an address into a holder handed to a message', [2], False, 'void f(JAVA_OBJECT a, int n, int off, sqlite3_stmt* st, Sink* sink, CURL* c, Job* job) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n int rc;\n [sink setBuffer:&p[off] length:n];\n CN1_PARKED([sink flush]);\n}\n'),
        ('rule 8: a holder chosen by a conditional in a message', [2], False, 'void f(JAVA_OBJECT a, int n, int off, sqlite3_stmt* st, Sink* sink, CURL* c, Job* job) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n int rc;\n [sink setBuffer:n ? p : NULL length:n];\n CN1_PARKED([sink flush]);\n}\n'),
        ('rule 8: a property of self keeps what it is handed', [2], False, 'void f(JAVA_OBJECT a, int n, int off, sqlite3_stmt* st, Sink* sink, CURL* c, Job* job) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n int rc;\n [self.sink setBuffer:p length:n];\n CN1_PARKED([self.sink flush]);\n}\n'),
        ('rule 8: a NoCopy value handed through two calls', [2], False, 'void f(JAVA_OBJECT a, int n, Sink* sink) {\n sink_set(sink, wrap([NSData dataWithBytesNoCopy:CN1_ARRAY_DATA(a) length:n freeWhenDone:NO]));\n CN1_PARKED(sink_flush(sink));\n}\n'),
        ('rule 8: storage in a length keyword of a copying message', False, False,
         'void f(JAVA_OBJECT a, char* q, char* end, NSString* path) {\n'
         ' NSData* d = [NSData dataWithBytes:q length:end - (char*) CN1_ARRAY_DATA(a)];\n'
         ' CN1_PARKED([d writeToFile:path atomically:NO]);\n}\n'),
        ('rule 8: what an instance answers for the storage holds nothing', False, False,
         'void f(JAVA_OBJECT a, int n, int fd) {\n int crc = [self crc:CN1_ARRAY_DATA(a) length:n];\n'
         ' CN1_PARKED(send_crc(fd, crc));\n}\n'),
        ('rule 8: self handed the storage is no holder', False, False,
         'void f(JAVA_OBJECT a, int n) {\n [self parse:CN1_ARRAY_DATA(a) length:n];\n'
         ' CN1_PARKED([self flush]);\n}\n'),
        ('rule 8: a cached NSString set into a dictionary is retained by it', False, False,
         'void f(JAVA_OBJECT str, NSMutableDictionary* d) {\n'
         ' NSString* s = toNSString(CN1_THREAD_STATE_PASS_ARG str);\n [d setObject:s forKey:@"k"];\n'
         ' CN1_PARKED([d writeToFile:@"x" atomically:NO]);\n}\n'),
        ('rule 8: a cached NSString handed to a call is no handle', False, False,
         'void f(JAVA_OBJECT str, Box* b) {\n NSString* s = toNSString(CN1_THREAD_STATE_PASS_ARG str);\n'
         ' box_put(b, s);\n CN1_PARKED(box_flush(b));\n}\n'),
        ('rule 8: the bytes of a cached NSString wrapped NoCopy', [2], False,
         'void f(JAVA_OBJECT str, Sink* sink) {\n NSString* s = toNSString(CN1_THREAD_STATE_PASS_ARG str);\n'
         ' const char* c = [s UTF8String];\n'
         ' NSData* d = [NSData dataWithBytesNoCopy:(void*)c length:3 freeWhenDone:NO];\n'
         ' CN1_PARKED([sink write:d]);\n}\n'),
        ('rule 8: a NoCopy value set on a receiver keeps the storage', [2], False, 'void f(JAVA_OBJECT a, int n, Sink* sink, sqlite3_stmt* st, int fd) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n [sink setData:[NSData dataWithBytesNoCopy:p length:n freeWhenDone:NO]];\n CN1_PARKED([sink flush]);\n}\n'),
        ('rule 8: a boxed pointer added to a collection keeps the storage', [2], False, 'void f(JAVA_OBJECT a, int n, Sink* sink, sqlite3_stmt* st, int fd, NSMutableArray* arr, Job* job) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n [arr addObject:[NSValue valueWithPointer:p]];\n CN1_PARKED([arr writeToFile:@"x" atomically:NO]);\n}\n'),
        ('rule 8: an alloc/init NoCopy value set on a receiver keeps the storage', [2], False, 'void f(JAVA_OBJECT a, int n, Sink* sink, sqlite3_stmt* st, int fd, NSMutableArray* arr, Job* job) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n [sink setData:[[NSData alloc] initWithBytesNoCopy:p length:n freeWhenDone:NO]];\n CN1_PARKED([sink flush]);\n}\n'),
        ('rule 8: a receiver reached through an arrow keeps the storage', [2], False, 'void f(JAVA_OBJECT a, int n, Job* job) {\n [job->sink setBuffer:CN1_ARRAY_DATA(a) length:n];\n CN1_PARKED([job->sink flush]);\n}\n'),
        ('rule 8: a receiver taken from an array keeps the storage', [2], False, 'void f(JAVA_OBJECT a, int n, NSArray* sinks) {\n [sinks[0] setBuffer:CN1_ARRAY_DATA(a) length:n];\n CN1_PARKED([sinks[0] flush]);\n}\n'),
        ('rule 8: an instance variable reached through self-> keeps the storage', [2], False, 'void f(JAVA_OBJECT a, int n) {\n [self->sink setBuffer:CN1_ARRAY_DATA(a) length:n];\n CN1_PARKED([self->sink flush]);\n}\n'),
        ('rule 8: a holder set on a receiver reached through an arrow', [2], False, 'void f(JAVA_OBJECT a, int n, Job* job) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n [job->sink setBuffer:p length:n];\n CN1_PARKED([job->sink flush]);\n}\n'),
        ('rule 8: an element read is no array declaration', [4], False, 'void f(JAVA_OBJECT a, int n, Sink** hs) {\n Sink* h = hs[0];\n int k = h[0];\n char* p = (char*) CN1_ARRAY_DATA(a);\n sink_set(h, p);\n CN1_PARKED(sink_flush(h));\n}\n'),
        ('rule 8: an array of that name in another function is not this one', [3], False, 'static void g(void) { char st[16]; st[0] = 0; }\nvoid f(JAVA_OBJECT a, int n, sqlite3_stmt* st) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n sqlite3_bind_blob(st, 1, p, n, SQLITE_STATIC);\n CN1_PARKED(sqlite3_step(st));\n}\n'),
        ('rule 8: an array of pointers holds the handle it is handed', [3], False, 'void f(JAVA_OBJECT a, int n) {\n sqlite3_stmt* st[2];\n char* p = (char*) CN1_ARRAY_DATA(a);\n sqlite3_bind_blob(st[0], 1, p, n, SQLITE_STATIC);\n CN1_PARKED(sqlite3_step(st[0]));\n}\n'),
        ('rule 8: a reassignment after a form feed', False, False, 'void f(JAVA_OBJECT a, int n, int fd, char* buf, int c) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n n++;\x0c p = buf;\n CN1_PARKED(write(fd, p, n));\n}\n'),
        ('rule 8: an alloc/init NoCopy value of a holder holds the storage', [2], False, 'void f(JAVA_OBJECT a, int n, Sink* sink) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n NSData* x = [[NSData alloc] initWithBytesNoCopy:p length:n freeWhenDone:NO];\n CN1_PARKED(write_data(x));\n}\n'),
        ('rule 8: a NoCopy value through autorelease keeps the storage', [2], False, 'void f(JAVA_OBJECT a, int n, Sink* sink) {\n NSData* x = [[[NSData alloc] initWithBytesNoCopy:CN1_ARRAY_DATA(a) length:n freeWhenDone:NO] autorelease];\n CN1_PARKED([sink write:x]);\n}\n'),
        ('rule 8: a holder made through autorelease holds the storage', [2], False, 'void f(JAVA_OBJECT a, int n, Sink* sink, NSMutableArray* arr, NSMutableDictionary* d) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n NSData* x = [[[NSData alloc] initWithBytesNoCopy:p length:n freeWhenDone:NO] autorelease];\n CN1_PARKED([sink write:x]);\n}\n'),
        ('rule 8: an array of a pointer typedef holds the handle it is handed', [3], False, 'void f(JAVA_OBJECT a, int n, Job* job, Sink* sink, int fd) {\n CFTypeRef st[2];\n char* p = (char*) CN1_ARRAY_DATA(a);\n keep_in(st, p, n);\n CN1_PARKED(flush_h(st));\n}\n'),
        ('rule 8: an extern "C" block is no function: a sibling array is not this one', [4], False, 'extern "C" {\nstatic void g(void) { char st[16]; st[0] = 0; }\nvoid f(JAVA_OBJECT a, int n, sqlite3_stmt* st) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n sqlite3_bind_blob(st, 1, p, n, SQLITE_STATIC);\n CN1_PARKED(sqlite3_step(st));\n}\n}\n'),
        ('rule 8: a namespace block is no function', [4], False, 'namespace x {\nstatic void g(void) { char st[16]; st[0] = 0; }\nvoid f(JAVA_OBJECT a, int n, sqlite3_stmt* st) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n sqlite3_bind_blob(st, 1, p, n, SQLITE_STATIC);\n CN1_PARKED(sqlite3_step(st));\n}\n}\n'),
        ('rule 8: an array whose block has closed is not in scope', [4], False, 'void f(JAVA_OBJECT a, int n, Job* job, Sink* sink, int fd) {\n { char st[64]; }\n Stmt* st;\n char* p = (char*) CN1_ARRAY_DATA(a);\n keep_in(st, p, n);\n CN1_PARKED(flush_h(st));\n}\n'),
        ('rule 8: a dereferenced holder hands over a value', False, False, 'void f(JAVA_OBJECT a, int n, Sink* sink, NSMutableArray* arr, NSMutableDictionary* d) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n [sink setTag:*p];\n CN1_PARKED([sink flush]);\n}\n'),
        ('rule 8: a comparison of a holder hands over a truth', False, False, 'void f(JAVA_OBJECT a, int n, int fd, int off, Ctx* ctx, Sink* sink, char* out) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n [sink setFlag:p != NULL];\n CN1_PARKED([sink flush]);\n}\n'),
        ('rule 8: a digest update copies', False, False, 'void f(JAVA_OBJECT a, int n, int fd, int off, Ctx* ctx, Sink* sink, char* out) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n CC_SHA256_Update(ctx, p, n);\n CN1_PARKED(hash_final(out, ctx));\n}\n'),
        ('rule 8: an array of a scalar type with qualifiers is no handle', False, False, 'void f(JAVA_OBJECT a, int n, Job* job, Sink* sink, int fd) {\n unsigned char st[64];\n char* p = (char*) CN1_ARRAY_DATA(a);\n memcpy_like(st, p, n);\n CN1_PARKED(rc_open(st));\n}\n'),
        ('rule 8: a number made of a holder is no pointer', False, False,
         'void f(JAVA_OBJECT a, int n, int fd, Sink* sink, char* out) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n'
         ' sink_put(sink, (int)(p - out));\n CN1_PARKED(write(fd, p, n));\n CN1_KEEP_ALIVE(a);\n'
         ' CN1_PARKED(sink_flush(sink));\n}\n'),
        ('rule 8: a holder made NoCopy and autoreleased, set on a receiver', [2], False,
         'void f(JAVA_OBJECT a, int n, Sink* sink) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n'
         ' [sink setData:[[[NSData alloc] initWithBytesNoCopy:p length:n freeWhenDone:NO] autorelease]];\n'
         ' CN1_PARKED([sink flush]);\n}\n'),
        ('rule 8: storage made NoCopy and autoreleased, handed to a call', [2], False,
         'void f(JAVA_OBJECT a, int n, Sink* sink) {\n'
         ' sink_set(sink, [[[NSData alloc] initWithBytesNoCopy:CN1_ARRAY_DATA(a) length:n freeWhenDone:NO] autorelease]);\n'
         ' CN1_PARKED(sink_flush(sink));\n}\n'),
        ('rule 8: a receiver field keeps the storage, another field of its struct does not', False, False,
         'void f(JAVA_OBJECT a, int n, int fd, Job* job) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n'
         ' [job->sink setBuffer:p length:n];\n CN1_PARKED(write(fd, p, n));\n'
         ' CN1_KEEP_ALIVE(a);\n CN1_PARKED(job_tick(fd, job->count));\n}\n'),
        ('rule 8: the address kept as an integer still holds the storage', [2], False,
         'void f(JAVA_OBJECT a, int n, Sink* sink, char* out) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n'
         ' keep_ptr(sink, (long)p);\n CN1_PARKED(sink_flush(sink));\n}\n'),
        ('rule 8: an argument that only starts with a cast still hands the holder', [2], False,
         'void f(JAVA_OBJECT a, int n, Sink* sink, char* out) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n'
         ' keep_ptr(sink, (int)n ? p : out);\n CN1_PARKED(sink_flush(sink));\n}\n'),
        ('rule 8: a local array of a JAVA_ARRAY scalar is no handle', False, False,
         'void f(JAVA_OBJECT a, int n) {\n JAVA_ARRAY_BYTE st[64];\n char* p = (char*) CN1_ARRAY_DATA(a);\n'
         ' copy_into(st, p, n);\n CN1_PARKED(rc_open(st));\n}\n'),
        ('rule 8: a local array declared after another name is no handle', False, False,
         'void f(JAVA_OBJECT a, int n) {\n char tmp, st[64];\n char* p = (char*) CN1_ARRAY_DATA(a);\n'
         ' copy_into(st, p, n);\n CN1_PARKED(rc_open(st));\n}\n'),
        ('rule 8: stringWithString copies a NoCopy string', False, False,
         'void f(JAVA_OBJECT a, int n) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n'
         ' NSString* s = [[NSString alloc] initWithBytesNoCopy:p length:n encoding:4 freeWhenDone:NO];\n'
         ' NSString* x = [NSString stringWithString:s];\n [s release];\n CN1_PARKED(use_s(x));\n}\n'),
        ('rule 8: a copy of a NoCopy value is that value', [2], False,
         'void f(JAVA_OBJECT a, int n, Sink* sink) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n'
         ' [sink setData:[[NSData dataWithBytesNoCopy:p length:n freeWhenDone:NO] copy]];\n'
         ' CN1_PARKED([sink flush]);\n}\n'),
        ('rule 8: arithmetic on a pointer distance is a number', False, False, 'void f(JAVA_OBJECT a, int n, Sink* sink, int fd, char* out, Ctx* ctx) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n set_len(sink, (int)(p - out) + 1);\n CN1_PARKED(sink_flush(sink));\n}\n'),
        ('rule 8: a distance taken across an offset is taken as the address', [2], False, 'void f(JAVA_OBJECT a, int n, Sink* sink, int fd, char* out, Ctx* ctx) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n set_len(sink, (int)(p + n - out));\n CN1_PARKED(sink_flush(sink));\n}\n'),
        ('rule 8: an array declared after a pointer name is no handle', False, False, 'void f(JAVA_OBJECT a, int n) {\n char *q, st[4];\n char* p = (char*) CN1_ARRAY_DATA(a);\n copy_into(st, p, n);\n CN1_PARKED(rc_open(st));\n}\n'),
        ('rule 8: an array declared after an initialized array is no handle', False, False, 'void f(JAVA_OBJECT a, int n) {\n char a[2] = {1, 2}, st[4];\n char* p = (char*) CN1_ARRAY_DATA(a);\n copy_into(st, p, n);\n CN1_PARKED(rc_open(st));\n}\n'),
        ('rule 8: stringWithString to a Foundation class copies', False, False, 'void f(JAVA_OBJECT a, int n, Sink* sink, NSString* peer) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n NSString* s = [[NSString alloc] initWithBytesNoCopy:p length:n encoding:4 freeWhenDone:NO];\n [sink setName:[NSMutableString stringWithString:s]];\n [s release];\n CN1_PARKED([sink flush]);\n}\n'),
        ('rule 8: an initWithString of the application may keep the string', [2], False, 'void f(JAVA_OBJECT a, int n, Sink* sink, CN1Font* fnt) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n NSString* s = [[NSString alloc] initWithBytesNoCopy:p length:n encoding:4 freeWhenDone:NO];\n DrawStringTextureCache* d = [[DrawStringTextureCache alloc] initWithString:s f:fnt t:0 c:0 a:0];\n [s release];\n [sink setCache:d];\n CN1_PARKED([sink flush]);\n}\n'),
        ('rule 8: a distance in double parentheses is a number', False, False,
         'void f(JAVA_OBJECT a, int n, Sink* sink, char* out) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n'
         ' set_len(sink, (int)((p - out)));\n CN1_PARKED(sink_flush(sink));\n}\n'),
        ('rule 8: an address less a constant, cast to an integer, is still the address', [2], False,
         'void f(JAVA_OBJECT a, int n, Sink* sink, char* out) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n'
         ' keep_ptr(sink, (long)(p - 1));\n CN1_PARKED(sink_flush(sink));\n}\n'),
        ('rule 8: an address plus a difference is the address', [2], False,
         'void f(JAVA_OBJECT a, int n, int m, Sink* sink) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n'
         ' keep_ptr(sink, (long)(p + (n - m)));\n CN1_PARKED(sink_flush(sink));\n}\n'),
        ('rule 8: a distance between fields is a number', False, False,
         'void f(JAVA_OBJECT a, Sink* sink, Buf* b) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n'
         ' set_len(sink, (int)(p - b->start));\n CN1_PARKED(sink_flush(sink));\n}\n'),
        ('rule 8: the address added back to a distance is the address', [2], False,
         'void f(JAVA_OBJECT a, Sink* sink, char* out) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n'
         ' keep_ptr(sink, (long)(p - out) + p);\n CN1_PARKED(sink_flush(sink));\n}\n'),
        ('rule 8: a distance with one side in parentheses is a number', False, False,
         'void f(JAVA_OBJECT a, Sink* sink, char* out) {\n char* p = (char*) CN1_ARRAY_DATA(a);\n'
         ' set_len(sink, (long)((p) - out) * sizeof(int));\n CN1_PARKED(sink_flush(sink));\n}\n'),
    ]
    for case in rule8:
        label, want, sq, src = case[:4]
        kw = dict(helpers=helpers, sqlite=sq)
        kw.update(case[4] if len(case) > 4 else {})
        got = parked_findings(src, **kw)
        lines = sorted(f[1] for f in got)
        if (lines != want if isinstance(want, list) else bool(got) != want) or any(f[2] != 8 for f in got):
            print('self-test FAILED: %s: %s' % (label, got))
            ok = False
    step = 'int f(sqlite3_stmt* s) { return sqlite3_step(s); }\n'
    for p, src, want in (('Ports/LinuxPort/nativeSources/cn1_linux_db.c', step, True),
                         ('vm/backend/native/cn1_backend_db.c', step, False),
                         ('Ports/LinuxPort/nativeSources/x.c', '// sqlite3_step(s)\nint f(void);\n', False),
                         ('vm/ByteCodeTranslator/src/cn1_db_sqlite_impl.h', '', True)):
        if sqlite_scoped(p, src) != want:
            print('self-test FAILED: rule 8 scope of %s' % p)
            ok = False
    # main()'s wiring: what rules 1-7 read, which named files are entry-only, the rule-8 floors.
    h = MACRO_BINDINGS[0]
    mac0 = '#define D(P) \\\nvoid P##_f(void) { \\\n usleep(1); \\\n}\n'
    if rule_text(h, mac0) != unmacro(mac0) or rule_text('Ports/LinuxPort/nativeSources/x.c', mac0) != mac0:
        print('self-test FAILED: rule_text')
        ok = False
    if explicit_files([h, RUNTIME_DIR + '/cn1_globals.m', 'Ports/LinuxPort/nativeSources/x.c']) != [
            (h, False), (RUNTIME_DIR + '/cn1_globals.m', True), ('Ports/LinuxPort/nativeSources/x.c', False)]:
        print('self-test FAILED: explicit_files')
        ok = False
    full = {'rule8': {p: list(SQLITE_FLOORS[p]) for p in SQLITE_PARKED_FILES}}
    short = {'rule8': {p: list(SQLITE_FLOORS[p]) for p in SQLITE_PARKED_FILES}}
    short['rule8'][h][2] -= 1
    others = [p for p in SQLITE_PARKED_FILES if p != h]
    if (floor_errors(full) or len(floor_errors(short)) != 1 or len(floor_errors({})) != len(SQLITE_PARKED_FILES)
            or len(floor_errors(short, [h])) != 1 or floor_errors(short, others) or floor_errors({}, [])):
        print('self-test FAILED: floor_errors')
        ok = False
    # Braces matched per #if arm: both arms are code, and a function ends at its own brace.
    arms_src = ('void f(int n) {\n#if X\n if (n) {\n#else\n if (!n) {\n#endif\n }\n}\n'
                '#ifndef V\nvoid g(void) { }\n#else\nvoid g(int k) { if (k) { } }\n#endif\nvoid h(void) { }\n'
                # a brace only the second arm opens, closed by a later #if; then an empty first arm
                'void i(void) {\n#ifdef X\n a();\n#else\n if (b) {\n#endif\n c();\n#ifndef X\n }\n#endif\n d();\n}\n'
                'void j(void) {\n#if 0\n#else\n if (b) {\n#endif\n c();\n#if 1\n }\n#endif\n d();\n}\nvoid k(void) { }\n')
    b = blank(arms_src)
    code_b = blank_preprocessor(b)
    spans = [(n, line_of(code_b, e)) for n, _, e, _ in functions(code_b, pairs=arm_brace_pairs(b))]
    if spans != [('f', 8), ('g', 10), ('g', 12), ('h', 14), ('i', 26), ('j', 37), ('k', 38)]:
        print('self-test FAILED: functions per #if arm: %s' % spans)
        ok = False
    # A binding written as #define bodies is held to rules 1-7 once un-macroed, with every offset kept.
    mac = ('#define D(P) \\\nJAVA_INT P##_s(CODENAME_ONE_THREAD_STATE, JAVA_LONG m) { \\\n'
           ' usleep(m); \\\n return 0; \\\n}\n')
    un = unmacro(mac)
    if len(un) != len(mac) or un.count('\n') != mac.count('\n'):
        print('self-test FAILED: unmacro moved an offset')
        ok = False
    got = check_text(un, helpers=helpers)
    if [f[1] for f in got] != [3]:
        print('self-test FAILED: rules 1-7 over a #define body: %s' % got)
        ok = False
    got = check_text(unmacro(mac.replace('usleep(m); ', 'usleep(m); /* cn1-blocking: a test */ ')), helpers=helpers)
    if got:
        print('self-test FAILED: a block-comment reason in a #define body: %s' % got)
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
    # The binding header's natives are a #define body; un-macroed, they are held to rules 1-7 like
    # a port's natives. It is added after the derivations so its macros name no wrapper.
    files += [(p, False) for p in MACRO_BINDINGS if p not in texts]
    if explicit:
        # Named relative to the checkout, as tracked() names them, so `./vm/...` or an absolute
        # path is held to the same rules (rule 8 picks the SQLite bindings by name).
        explicit = [os.path.normpath(os.path.relpath(os.path.join(ROOT, p), ROOT)) for p in explicit]
        files = explicit_files(explicit)
    for p, entry_only in files:
        raw = texts[p] if p in texts else read(p)
        findings += check_text(rule_text(p, raw), p, helpers, entry_only, stats,
                               wnames, wclasses, java_macros=jmacros, parking=parks, io_helpers=io_helpers)
        findings += fault_handler_findings(raw, p)
        findings += parked_findings(raw, p, helpers, jmacros, sqlite=sqlite_scoped(p, raw), stats=stats)
    if not explicit:
        scanned = {p for p, _ in files}
        for p in SQLITE_PARKED_FILES:
            if p not in scanned:
                findings += parked_findings(read(p), p, helpers, jmacros, stats=stats)
    # Rules 5/6 group lock sections across files, so they always read the whole scope.
    findings += exemption_findings(texts, helpers, jmacros, wnames, wclasses)
    if not explicit and (len(files) < MIN_FILES or stats['blocking'] < MIN_BLOCKING
                         or stats['locks'] < MIN_LOCKS):
        print('ERROR: scanned %d files, %d blocking calls and %d locks, below the floor (%d / %d / %d);'
              ' the parser or the scope is broken'
              % (len(files), stats['blocking'], stats['locks'], MIN_FILES, MIN_BLOCKING, MIN_LOCKS))
        return 2
    # Rule 8's floors are per file, so unlike the tree-wide ones above they hold for a run over named
    # files too, for each binding it named: a parser change that matches no SQLite call must not read
    # clean because the run was `check-native-blocking-calls.py vm/.../cn1_db_sqlite_impl.h`.
    floored = [p for p in SQLITE_PARKED_FILES if not explicit or p in explicit]
    if floor_errors(stats, floored):
        for e in floor_errors(stats, floored):
            print('ERROR: ' + e)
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
