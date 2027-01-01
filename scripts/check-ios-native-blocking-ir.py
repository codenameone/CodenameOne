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
    `store atomic ... 0 ... release` into threadActive (its field index is read
    off cn1GcTryResumeActive), CN1_RESUME_THREAD* is the call to
    cn1GcTryResumeActive, the point where the thread is active again (the
    cn1VirtualThreadYieldIfVirtual its wait loop also calls is ignored);
  * calls are direct calls and objc_msgSend, resolved by selector and receiver
    class (a class reference, `self`, or `[Class instance]`), and by selector
    across classes when the receiver is unknown and few methods match;
  * @synchronized is objc_sync_enter/exit; its key is the receiver expression
    (`Class` for `[Class instance]` and for `self` in that class's methods,
    which is the singleton pattern the port uses);
  * blocks are their own functions. One handed to an API that runs it before
    returning (dispatch_once, enumerate...singBlock:, ...UsingComparator:,
    ...PassingTest:, performBlockAndWait:, NSFileCoordinator coordinate...Item...)
    is walked as a call at that point, in the caller's state. Any other block
    (dispatch_async, a completion handler) runs later on another thread and is
    not walked from the caller; dispatch_sync and friends are the wait, judged
    at the call. A concurrent caller of dispatch_once waits for the first
    caller's block to finish; that wait is not reported.

From every Java native entry (com_/java_ functions) it walks the call graph
with the thread's state ("active" until a yield, "parked" after it) and
reports, with the full call path:

  A. a blocking primitive reached while active;
  B. a lock taken while active, when ANY holder of the same lock, anywhere in
     the port and on any thread, waits, takes another lock, or enters Java
     while holding it (the contender waits unparked behind it);
  C. Java entered while a native lock is held (allocation included: it is a
     GC safepoint that can wait for the collector);
  D. UIKit/AppKit (main-thread-only) messaged from a Java thread rather than
     through the main queue;
  E. the Java heap touched while parked: between a yield and the resume, a call
     that enters Java (as rule C counts it: translated code, allocation, the
     runtime helpers) or a read or write of a Java object's field (a
     getelementptr into a `struct obj__*`). The collector runs concurrently
     with a parked thread; only the resume makes the heap safe to touch again,
     so arguments are converted before the yield and results made after the
     resume. Array element data (JavaArrayPrototype) is not counted: a parked
     read()/write() works on the array's own buffer, which the caller's frame
     keeps alive and the collector never moves.

The VM runtime (vm/ByteCodeTranslator/src: cn1_globals.m, nativeMethods.m ...)
is compiled and walked with the port. Code a Java thread cannot run -- the
taken side of an `[NSThread isMainThread]` or
`dispatch_get_specific(&cn1MainQueueSpecificKey)` test -- is dropped.
--self-test runs committed IR fixtures (scripts/native-blocking-ir-fixtures)
and needs no compiler; a real run also fails below parse floors (entries,
yields, resumes, locks, sends) so a broken parse cannot pass silently.

The order of events inside a function is the IR's instruction order, which at
-O0 follows the source; branches are read as straight-line code. Unresolved
messages are counted and printed, never silently treated as safe.

Known limits -- each one passes code it cannot judge, so each is stated here:

  * A conditional yield reads as a park on every path. In
    `if (x) CN1_YIELD_THREAD; wait(); if (x) CN1_RESUME_THREAD;` the wait is
    read as parked even when x is false. CN1_YIELD_THREAD_IF_ATTACHED has this
    shape and is sound: its untaken side runs on a thread the VM never
    registered, or one already inactive, and no collector waits on either. In
    the IR a hand-written `if (x)` around a yield is the same branch on a loaded
    value around the same store, so it cannot be told apart without flagging
    every _IF_ATTACHED; review such code by hand.
  * Objective-C messages to the SDK are classified by selector name, whatever
    the receiver: a wait when SDK_BLOCKING_SELECTORS or SDK_BLOCKING_FAMILIES
    names it, not one when SDK_NONBLOCKING_SELECTORS does. About 870 distinct
    SDK selectors (no port method answers them) were sent while active when
    this was made fail closed, too many to classify at once, so they are a
    ratchet (SDK_SELECTOR_BASELINE): a selector in none of the three fails the
    run, and so does a baseline row no longer sent unclassified while active.
  * A callee is taken to return in the state it was entered in, unless it is
    listed in PARKS_ON_RETURN: read straight-line, a yield on a path its caller
    never takes (getThreadLocalData's attach path, a lock's contended spin)
    otherwise made everything after the call look parked. A helper that really
    returns parked but is not listed leaves rule E blind after the call (and
    rules A and B report the parked waits after it).
  * A callee is handed the locks its caller holds as a set (see Analysis.walk),
    which is what makes a recursive relock terminate. A callee that unlocks a
    lock it did not take, which its caller took twice, therefore reads it as
    released; and no callee's unlock reaches back into its caller's frame.
  * An indirect call (a function pointer, a block called inline) cannot be
    followed. Every such site reached while active is a row of BLIND_BASELINE,
    a ratchet: a new site, or a row whose site is gone, fails the run.

Usage:
  check-ios-native-blocking-ir.py --project-dir <generated ...-ios-source/...-src>
                                  [--work-dir DIR] [--jobs N] [--entry REGEX]
  check-ios-native-blocking-ir.py --self-test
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
    # I/O that can wait on a peer, a pipe, a child, a name server or another
    # process's file lock. File read/write on a regular file is counted too,
    # conservatively: a slow or network-backed volume stalls the same way, so each
    # such site is parked or carries a reviewed EXEMPT row.
    "read", "write", "pread", "pwrite", "readv", "writev", "open", "openat",
    "fread", "fwrite", "fgets", "fgetc", "getc", "fopen", "fsync",
    "recv", "recvfrom", "recvmsg", "send", "sendto", "sendmsg", "accept", "connect",
    "getaddrinfo", "gethostbyname", "gethostbyname2", "getnameinfo", "poll", "select",
    "kevent", "kevent64", "waitpid", "wait", "system", "popen", "pclose", "flock",
    "CFReadStreamRead", "CFWriteStreamWrite", "CFReadStreamOpen", "CFWriteStreamOpen",
    "SCNetworkReachabilityGetFlags",
    # dispatch_apply returns when every iteration, on other threads, has finished.
    "dispatch_apply", "dispatch_apply_f",
    # These wait for the GPU to finish the queued work.
    "glFinish", "glReadPixels", "glClientWaitSync", "glClientWaitSyncAPPLE",
    # Keychain calls are an IPC round trip to securityd and can stall for seconds.
    "SecItemCopyMatching", "SecItemAdd", "SecItemUpdate", "SecItemDelete",
    # Key operations that may run on the Secure Enclave, an IPC round trip.
    "SecKeyCreateRandomKey", "SecKeyCreateSignature", "SecKeyCreateDecryptedData",
    "SecKeyCopyKeyExchangeResult",
    # The AddressBook store is a database behind an IPC to the contacts daemon.
    "ABAddressBookCreateWithOptions", "ABAddressBookSave", "ABAddressBookCopyArrayOfAllPeople",
    "ABAddressBookGetPersonCount", "ABAddressBookGetPersonWithRecordID", "ABAddressBookAddRecord",
    "ABAddressBookRemoveRecord", "ABPersonCopyArrayOfAllLinkedPeople", "ABPersonCopyImageData",
    "ABPersonCopyImageDataWithFormat", "ABPersonHasImageData",
    # Synchronous stop/dispose wait for the audio queue's own thread to finish.
    "AudioQueueStop", "AudioQueueDispose",
    # Asks the Wi-Fi daemon over IPC.
    "CNCopyCurrentNetworkInfo",
    # SQLite reads the file and, behind a busy handler, sleeps for another
    # connection's lock.
    "sqlite3_step", "sqlite3_exec", "sqlite3_open", "sqlite3_open_v2", "sqlite3_close",
    "sqlite3_close_v2", "sqlite3_prepare_v2", "sqlite3_prepare", "sqlite3_key", "sqlite3_rekey",
    # In memory, but each takes the connection's mutex (connections are opened
    # SQLITE_OPEN_FULLMUTEX), which another thread holds for the whole of a step -- and
    # a step can be inside a SQL function written in Java that has gone active again.
    "sqlite3_bind_null", "sqlite3_bind_text", "sqlite3_bind_blob", "sqlite3_bind_int64",
    "sqlite3_bind_double", "sqlite3_bind_int", "sqlite3_column_blob", "sqlite3_column_bytes",
    "sqlite3_column_double", "sqlite3_column_int64", "sqlite3_column_int",
    "sqlite3_column_text", "sqlite3_column_type", "sqlite3_column_name", "sqlite3_errmsg",
    "sqlite3_reset", "sqlite3_finalize", "sqlite3_create_function_v2",
    "sqlite3_create_function",
    # Each only reads a field, but takes the connection's mutex to do it.
    "sqlite3_changes", "sqlite3_changes64", "sqlite3_last_insert_rowid", "sqlite3_get_autocommit",
}
# Called with this second argument, fcntl waits for another process's lock.
F_SETLKW = "9"
# SDK and libc functions with no body in the IR that do not wait. A name matching
# neither these nor a defined function is an "unknown external" (see unknown_external).
# Prefixes are kept to families that are pure computation or a call into the
# Objective-C runtime; a broad family (NS, CF, Sec, str ...) is listed by name so
# that a new call from it is classified by someone who has read whether it waits.
KNOWN_EXTERNAL_PREFIXES = (
    "llvm.", "objc_", "_objc_", "class_", "object_", "sel_", "method_", "ivar_", "protocol_",
    "CG", "CT", "CC_", "CCCrypt", "CCHmac", "CCKey", "MT", "GLK", "gl", "vDSP_", "vImage",
    "os_unfair_lock_", "os_log", "_os_log", "os_signpost", "_os_signpost", "atomic_",
    "__atomic", "__sync", "__cxa_", "_Unwind", "__stack_chk", "__memcpy", "__memset",
    "__memmove", "__strcpy", "__strcat", "__sprintf", "__snprintf", "__vsnprintf",
    "inflate", "deflate", "crc32", "adler32", "arc4random", "mach_absolute_time",
    "CFString", "CFArray", "CFDictionary", "CFData", "CFNumber", "CFBoolean", "CFUUID",
    "CFAttributedString", "CFCharacterSet", "CFSet", "CFBag",
    # SQLite calls that read a field and take no connection mutex. sqlite3_value_* and
    # sqlite3_result_* only assert the mutex: a SQL function calls them on the thread
    # already holding it. sqlite3_free takes the allocator's leaf mutex, whose holders
    # never wait. Every other sqlite3_ call is in BLOCKING_FUNCS or unknown.
    "sqlite3_column_count", "sqlite3_bind_parameter_count", "sqlite3_free",
    "sqlite3_data_count", "sqlite3_result_", "sqlite3_value_", "sqlite3_db_handle",
    "sqlite3_errstr",
    # Core Media / Core Video buffer and time arithmetic: in-memory.
    "CMBlockBuffer", "CMSampleBuffer", "CMTime", "CMAudioFormatDescription", "CVPixelBuffer",
    # Accessibility settings reads: a cached flag.
    "UIAccessibility",
    # Translated field accessors: a load or store, no Java code runs.
    "get_field_", "set_field_",
    "_dyld_",
    # The prebuilt llama bridge (no body here): accessors and inference compute,
    # nothing waits on another thread.
    "cn1llama_",
    # Translated static accessors: Java code, judged as such.
    "get_static_", "set_static_",
)
KNOWN_EXTERNALS = {
    # printf/fprintf/puts/fputs/fflush: the runtime's diagnostic logging to stdout and
    # stderr, never a data file (data file I/O -- fopen/fread/fwrite -- is blocking).
    "fputs", "fflush", "__strncpy_chk",
    "malloc", "calloc", "realloc", "free", "posix_memalign", "abort", "exit", "printf", "fprintf",
    "sprintf", "snprintf", "vsnprintf", "vsprintf", "asprintf", "vasprintf", "puts", "putchar",
    "fclose", "fseek", "ftell", "fileno", "close", "lseek", "stat", "fstat", "lstat", "unlink",
    "rename", "mkdir", "rmdir", "opendir", "readdir", "closedir", "access", "getpid", "gettimeofday",
    "clock_gettime", "time", "localtime_r", "gmtime_r", "mktime", "timegm", "strftime", "qsort",
    "bsearch", "abs", "labs", "llabs", "atoi", "atol", "atof", "isnan", "isinf", "sin", "cos",
    "tan", "asin", "acos", "atan", "atan2", "sinh", "cosh", "tanh", "exp", "log", "log10", "pow",
    "sqrt", "cbrt", "ceil", "floor", "fmod", "round", "rint", "sinf", "cosf", "tanf", "atan2f",
    "sqrtf", "powf", "expf", "logf", "floorf", "ceilf", "fmodf", "roundf", "fabs", "fabsf",
    "hypot", "hypotf", "log1p", "expm1", "frexp", "ldexp", "modf", "nextafter", "nextafterf",
    "getenv", "setenv", "uname", "sysctlbyname", "sysctl", "raise", "signal", "sigaction",
    "backtrace", "backtrace_symbols", "syslog", "sched_yield", "isatty", "random", "rand",
    "srand", "drand48", "bzero", "ioctl", "getsockopt", "setsockopt", "socket",
    "inet_ntop", "inet_pton", "htons", "ntohs", "htonl", "ntohl", "getifaddrs", "freeifaddrs",
    "if_nametoindex", "uuid_generate", "uuid_unparse", "compress", "uncompress", "toupper",
    "tolower", "isspace", "isdigit", "isalpha", "isalnum", "setjmp", "longjmp", "_setjmp",
    "_longjmp", "sigsetjmp", "siglongjmp", "_Block_copy", "_Block_release",
    "_Block_object_assign", "_Block_object_dispose", "getThreadLocalData", "__error",
    "__isPlatformVersionAtLeast", "bind", "listen", "dladdr", "dup", "dup2", "pipe", "getfsstat",
    "getpagesize", "inet_ntoa", "realpath$DARWIN_EXTSN", "statfs", "shutdown", "syscall",
    "getcwd", "ldiv", "mmap", "munmap", "sysconf", "task_info", "pthread_getschedparam",
    "pthread_setschedparam",
    # AddressBook value objects (a record in memory), and the access request, which is
    # asynchronous (its completion runs later).
    "ABAddressBookCopyLocalizedLabel", "ABAddressBookRequestAccessWithCompletion",
    "ABMultiValueAddValueAndLabel", "ABMultiValueCopyLabelAtIndex", "ABMultiValueCopyValueAtIndex",
    "ABMultiValueCreateMutable", "ABMultiValueGetCount", "ABPersonCreate", "ABPersonGetSortOrdering",
    "ABRecordCopyValue", "ABRecordGetRecordID", "ABRecordSetValue",
    # Asynchronous: the queue runs on its own thread, the sound plays without waiting.
    "AudioQueueAllocateBuffer", "AudioQueueEnqueueBuffer", "AudioQueueNewInput", "AudioQueueStart",
    "AudioServicesPlayAlertSound",
    # Stream and run-loop object setup; nothing here connects, reads or writes.
    "CFErrorGetCode", "CFRunLoopGetMain", "CFReadStreamSetProperty", "CFWriteStreamSetProperty",
    "CFWriteStreamCopyProperty", "CFStreamCreatePairWithSocketToHost", "CNCopySupportedInterfaces",
    # Address-based reachability (no name lookup) is set up and scheduled on a run loop;
    # the flags read itself, SCNetworkReachabilityGetFlags, is blocking above.
    "SCNetworkReachabilityCreateWithAddress", "SCNetworkReachabilityScheduleWithRunLoop",
    "SCNetworkReachabilitySetCallback", "SCNetworkReachabilityUnscheduleFromRunLoop",
    # Software key handling and random bytes, computed in process.
    "SecKeyCopyExternalRepresentation", "SecKeyCopyPublicKey", "SecKeyCreateEncryptedData",
    "SecKeyCreateWithData", "SecKeyVerifySignature", "SecRandomCopyBytes",
    "NSGetUncaughtExceptionHandler", "NSSetUncaughtExceptionHandler",
    # UIApplicationMain runs on the main thread only; UIRectFill draws into the
    # calling thread's current context.
    "UIApplicationMain", "UIRectFill",
    # UTType tag lookups read the in-process type database.
    "UTTypeCopyPreferredTagWithClass", "UTTypeCreatePreferredIdentifierForTag",
    "memcpy", "memset", "memmove", "memcmp", "memchr", "strlen", "strnlen", "strcmp", "strncmp",
    "strcpy", "strncpy", "strcat", "strncat", "strchr", "strrchr", "strstr", "strdup", "strndup",
    "strtol", "strtoul", "strtoll", "strtoull", "strtod", "strtof", "strcasecmp", "strncasecmp",
    "strlcpy", "strlcat", "strerror", "strsep", "strtok_r", "strspn", "strcspn", "strpbrk",
    "CFRelease", "CFRetain", "CFBridgingRelease", "CFBridgingRetain", "CFGetTypeID",
    "CFAbsoluteTimeGetCurrent", "CFHash", "CFEqual",
    "dispatch_async", "dispatch_async_f", "dispatch_after", "dispatch_get_main_queue",
    "dispatch_get_global_queue", "dispatch_queue_create", "dispatch_semaphore_create",
    "dispatch_semaphore_signal", "dispatch_group_create", "dispatch_group_enter",
    "dispatch_group_leave", "dispatch_group_async", "dispatch_group_notify", "dispatch_once",
    "dispatch_once_f", "dispatch_time", "dispatch_walltime", "dispatch_get_specific",
    "dispatch_queue_set_specific", "dispatch_release", "dispatch_retain", "dispatch_barrier_async",
    "dispatch_source_create", "dispatch_source_set_event_handler", "dispatch_source_set_timer",
    "dispatch_resume", "dispatch_suspend", "dispatch_source_cancel",
    "pthread_self", "pthread_mutex_init", "pthread_mutex_destroy", "pthread_mutex_trylock",
    "pthread_cond_init", "pthread_cond_destroy", "pthread_cond_signal", "pthread_cond_broadcast",
    "pthread_create", "pthread_detach", "pthread_attr_init", "pthread_attr_destroy",
    "pthread_attr_setstacksize", "pthread_attr_setdetachstate", "pthread_getspecific",
    "pthread_setspecific", "pthread_key_create", "pthread_mutexattr_init",
    "pthread_mutexattr_settype", "pthread_mutexattr_destroy", "pthread_equal",
    "pthread_get_stackaddr_np", "pthread_get_stacksize_np", "pthread_mach_thread_np",
    "pthread_setname_np", "pthread_threadid_np", "pthread_kill", "pthread_once",
    "mach_thread_self", "mach_task_self", "mach_port_deallocate", "thread_suspend",
    "thread_resume", "thread_get_state", "mach_timebase_info",
    "NSLog", "NSStringFromClass", "NSClassFromString", "NSStringFromSelector",
    "NSSelectorFromString", "NSTemporaryDirectory", "NSHomeDirectory",
    "NSSearchPathForDirectoriesInDomains", "NSStringFromCGRect", "NSStringFromCGSize",
    "NSStringFromCGPoint", "NSStringFromRange", "NSGetSizeAndAlignment",
    "UIGraphicsGetCurrentContext", "UIGraphicsPushContext", "UIGraphicsPopContext",
    "UIGraphicsBeginImageContextWithOptions", "UIGraphicsBeginImageContext",
    "UIGraphicsGetImageFromCurrentImageContext", "UIGraphicsEndImageContext",
    "UIImagePNGRepresentation", "UIImageJPEGRepresentation", "UIEdgeInsetsMake",
    "UIAccessibilityIsVoiceOverRunning", "UIAccessibilityPostNotification",
}
# Unknown externals reached while active (see unknown_external) above which the
# check fails: more means a helper of ours lost its body, or a new SDK family needs
# classifying above by someone who has read whether it can wait. The fixture test
# sets its own expectation (SELF_TEST_UNKNOWN).
UNKNOWN_EXTERNAL_MAX = 0
LOCK_FUNCS = {"objc_sync_enter", "pthread_mutex_lock", "os_unfair_lock_lock",
              "pthread_rwlock_rdlock", "pthread_rwlock_wrlock", "pthread_spin_lock"}
UNLOCK_FUNCS = {"objc_sync_exit", "pthread_mutex_unlock", "os_unfair_lock_unlock",
                "pthread_rwlock_unlock", "pthread_spin_unlock"}
BLOCKING_SELECTORS = {
    "waitUntilCompleted", "waitUntilScheduled", "nextDrawable", "waitUntilAllOperationsAreFinished",
    "sleepForTimeInterval:", "sleepUntilDate:", "runUntilDate:", "runMode:beforeDate:",
    "waitUntilDate:", "wait", "lockWhenCondition:", "sendSynchronousRequest:returningResponse:error:",
}
# SDK messages that wait -- on file or media I/O, a daemon round trip, another
# thread -- the Objective-C counterparts of BLOCKING_FUNCS. Matched only when no
# port method answers the receiver (see Analysis.sdk_blocking). Sends are NOT
# fail closed (see "Known limits" above): extend these when a new SDK call can wait.
_FILE_READ = "reads a file (or a URL, which may be remote) synchronously, like read(2)"
_FILE_WRITE = "writes a file synchronously, like write(2)"
_FS = "NSFileManager: a file-system operation, synchronous on the calling thread"
_AUDIO = "a synchronous round trip to the audio server (mediaserverd), documented as slow"
_EVENTKIT = "EventKit store: a database behind IPC to the calendar daemon, like ABAddressBookSave"
_BOOKMARK = "NSURL: reads the file system, and may mount the volume a bookmark names"
SDK_BLOCKING_SELECTORS = {
    "startRunning": "AVCaptureSession: Apple documents it as blocking until the session runs",
    "stopRunning": "AVCaptureSession: blocks until the session has stopped",
    "performBlockAndWait:": "NSManagedObjectContext: runs the block on the context's queue and waits",
    "performAndWait:": "NSManagedObjectContext: runs the block on the context's queue and waits",
    "setActive:error:": _AUDIO, "setActive:withOptions:error:": _AUDIO,
    "setCategory:error:": _AUDIO, "setCategory:withOptions:error:": _AUDIO,
    "setCategory:mode:options:error:": _AUDIO, "setCategory:mode:routeSharingPolicy:options:error:": _AUDIO,
    "startAndReturnError:": "AVAudioEngine: starts the audio hardware through the audio server, synchronously",
    "prepareToPlay": "AVAudioPlayer: opens and buffers the file and acquires the audio hardware",
    "prepareToRecord": "AVAudioRecorder: creates the file and acquires the audio hardware",
    "record": "AVAudioRecorder: acquires the audio hardware synchronously",
    "recordForDuration:": "AVAudioRecorder: acquires the audio hardware synchronously",
    "recordAtTime:": "AVAudioRecorder: acquires the audio hardware synchronously",
    "copyCGImageAtTime:actualTime:error:": "AVAssetImageGenerator: decodes the frame from the media file synchronously",
    "contentsAtPath:": _FILE_READ, "createFileAtPath:contents:attributes:": _FILE_WRITE,
    "attributesOfItemAtPath:error:": _FS, "contentsOfDirectoryAtPath:error:": _FS,
    # an existence test is a stat(2) like attributesOfItemAtPath:, and waits as long on a slow volume
    "fileExistsAtPath:": _FS, "fileExistsAtPath:isDirectory:": _FS,
    "contentsOfDirectoryAtURL:includingPropertiesForKeys:options:error:": _FS,
    "subpathsOfDirectoryAtPath:error:": _FS, "setAttributes:ofItemAtPath:error:": _FS,
    "readDataOfLength:": _FILE_READ, "readDataToEndOfFile": _FILE_READ, "availableData": _FILE_READ,
    "readDataUpToLength:error:": _FILE_READ, "readDataToEndOfFileAndReturnError:": _FILE_READ,
    "writeData:": _FILE_WRITE, "writeData:error:": _FILE_WRITE,
    "synchronizeFile": "NSFileHandle: fsync(2)", "synchronizeAndReturnError:": "NSFileHandle: fsync(2)",
    "bookmarkDataWithOptions:includingResourceValuesForKeys:relativeToURL:error:": _BOOKMARK,
    "URLByResolvingBookmarkData:options:relativeToURL:bookmarkDataIsStale:error:": _BOOKMARK,
    "startAccessingSecurityScopedResource": "NSURL: asks the sandbox daemon for access, a synchronous round trip",
    "saveEvent:span:commit:error:": _EVENTKIT, "saveEvent:span:error:": _EVENTKIT,
    "removeEvent:span:commit:error:": _EVENTKIT, "removeEvent:span:error:": _EVENTKIT,
    "saveReminder:commit:error:": _EVENTKIT, "removeReminder:commit:error:": _EVENTKIT,
    "saveCalendar:commit:error:": _EVENTKIT, "commit:": _EVENTKIT, "eventsMatchingPredicate:": _EVENTKIT,
    "executeSaveRequest:error:": "CNContactStore: a database behind IPC to the contacts daemon",
    "unifiedContactsMatchingPredicate:keysToFetch:error:": "CNContactStore: a database behind IPC to the contacts daemon",
    "enumerateContactsWithFetchRequest:error:usingBlock:": "CNContactStore: a database behind IPC to the contacts daemon",
}
# (how, text, reason): "prefix" or "contains" on the selector.
SDK_BLOCKING_FAMILIES = (
    ("contains", "WithContentsOf", "NSData/NSString/NSArray/NSDictionary/UIImage " + _FILE_READ),
    ("prefix", "writeToFile:", _FILE_WRITE), ("prefix", "writeToURL:", _FILE_WRITE),
    ("prefix", "copyItemAt", _FS), ("prefix", "moveItemAt", _FS), ("prefix", "removeItemAt", _FS),
    ("prefix", "createDirectoryAt", _FS), ("prefix", "linkItemAt", _FS), ("prefix", "replaceItemAt", _FS),
    ("prefix", "fileHandleFor", "NSFileHandle: opens the file, like open(2)"),
    ("prefix", "coordinateReadingItemAt", "NSFileCoordinator: waits for every other presenter of the file"),
    ("prefix", "coordinateWritingItemAt", "NSFileCoordinator: waits for every other presenter of the file"),
    ("prefix", "waitUntil", "waits for another thread, the GPU or a date"),
)
# SDK selectors read and judged never to wait, whatever the receiver: selector -> reason.
# Moving a selector here from the baseline file is how the ratchet shrinks.
SDK_NONBLOCKING_SELECTORS = {
    "getFileSystemRepresentation:maxLength:":
        "NSString: writes the path's bytes, decomposed as the file system wants them, into the "
        "caller's buffer; text conversion in memory, which never looks at the file",
    "characterIsMember:": "NSCharacterSet: a test of a set in memory",
    "setLength:": "NSMutableData: resizes a buffer in memory",
    "startFeature:roles:contents:image:option:maxTokens:temperature:seed:schema:":
        "our CN1SystemLanguageModel: reads the schema in memory and hands the generation to a "
        "detached task; the lock it takes guards a map and its holders never wait",
}
# The unclassified SDK selectors sent while active when the ratchet was set, one per
# line. Never add to it: classify a new selector in SDK_BLOCKING_SELECTORS or
# SDK_NONBLOCKING_SELECTORS instead. A row no longer reached fails as stale.
SDK_SELECTOR_BASELINE_FILE = os.path.join(REPO_ROOT, "scripts", "native-blocking-ir-fixtures",
                                          "sdk-selector-baseline.txt")


def load_selector_baseline(path=SDK_SELECTOR_BASELINE_FILE):
    with open(path) as fh:
        return frozenset(l.strip() for l in fh if l.strip() and not l.startswith("#"))


LOCK_SELECTORS = {"lock", "lockBeforeDate:", "lockWhenCondition:"}
UNLOCK_SELECTORS = {"unlock", "unlockWithCondition:"}
# A YES (i8 1) last argument makes these wait for the other thread.
WAIT_DONE_SELECTORS = ("waitUntilDone:", "waitUntilFinished:")
CLASS_BLOCKING_SELECTORS = {("CATransaction", "flush"), ("NSRunLoop", "run")}
# Calls and messages that run the block they are handed before they return: the
# block is walked as a call at that point (see the module docstring).
SYNC_BLOCK_FUNCS = {"dispatch_once", "dispatch_once_f"}


def runs_block_now(sel):
    return ((sel.startswith("enumerate") and "singBlock:" in sel) or sel.endswith("UsingComparator:")
            or "PassingTest:" in sel or sel in ("performBlockAndWait:", "performAndWait:")
            or (sel.startswith("coordinate") and "Item" in sel))
IGNORED = {"cn1VirtualThreadYieldIfVirtual"}
# Functions that park and return parked, the caller resuming later. Any other
# callee is taken to return in the state it was entered in (see Analysis.walk).
# Native entries that are not walked, each the collector's own thread.
COLLECTOR_ENTRIES = {
    "java_lang_System_gcMarkSweep__":
        "the collection itself, called only from the GC thread's loop (System.java): the collector "
        "never waits for itself, and the locks and condition waits on this path (mark worklist, "
        "parallel join, remembered sets, retired blocks) are shared only with its own mark workers",
}
PARKS_ON_RETURN = {
    "_yield": "SocketImpl.m: the parking half of the _yield()/_resume() pair (cn1-parking-helper), "
              "balanced at each call site",
}
# The VM runtime the translated project compiles beside the port natives
# (vm/ByteCodeTranslator/src): Object.wait, Thread.sleep, the monitors, string
# and array natives, the GC itself. The allocator, SQLite, the Windows shim and
# the pure crypto kernels are leaf C with no CN1 thread state and are left out.
RUNTIME_SOURCES = ("cn1_globals.m", "nativeMethods.m", "cn1_reflect.m", "java_io_File.m",
                   "cn1_virtual_thread.c", "cn1_crypto_gpu_metal.m")
# __STATIC_INITIALIZER_* runs a class's <clinit>: Java code.
JAVA_CALL = re.compile(r"^(?:com|java|javax|net|org)_|^__NEW_|^virtual_|^__STATIC_INITIALIZER_")
NATIVE_ENTRY = re.compile(r"^(?:com|java|javax|net|org)_")

# --- rule D: UIKit / AppKit from a Java thread ----------------------------
# UIKit and AppKit are main-thread-only (Xcode's Main Thread Checker enforces
# it): a Java thread calling into them races UIKit's own state and can block on
# its internal locks while active, which strands the collector exactly like a
# wait. Work for them goes through dispatch to the main queue (a block, which
# this tool never walks from the caller) or runs under an isMainThread guard.
MAIN_ONLY_PREFIXES = ("UI",)
APPKIT_CLASSES = {"NSApplication", "NSView", "NSWindow", "NSViewController", "NSWindowController",
                  "NSResponder", "NSOpenGLView", "NSTextField", "NSTextView", "NSScrollView",
                  "NSAlert", "NSOpenPanel", "NSSavePanel", "NSMenu", "NSMenuItem", "NSStatusBar",
                  "NSCursor", "NSScreen", "MTKView"}
# Classes Apple documents (or designs) as usable from any thread. Reason per entry.
THREAD_SAFE_UI = {
    "UIImage": "immutable; UIImage reference: 'you can create and use image objects from any thread'",
    "UIColor": "immutable value object, documented thread-safe",
    "UIFont": "immutable; thread-safe since iOS 4 (UIKit release notes)",
    "UIBezierPath": "plain path object, no view or screen state",
    "UIGraphicsImageRenderer": "documented for use off the main thread",
    "UIGraphicsImageRendererFormat": "value object of UIGraphicsImageRenderer",
    "UIGraphicsImageRendererContext": "context of a renderer drawing on the calling thread",
    "UIGraphicsPDFRenderer": "documented for use off the main thread, like the image renderer",
    "UIImageSymbolConfiguration": "immutable value object",
    "UIEdgeInsets": "struct helper",
}
# Selectors that exist only on UIView/UIViewController/UIApplication/UIWindow,
# reported when the receiver's class is unknown and no port class defines them.
UIKIT_SELECTORS = {
    "addSubview:", "removeFromSuperview", "setNeedsDisplay", "setNeedsDisplayInRect:",
    "setNeedsLayout", "layoutIfNeeded", "layoutSubviews", "bringSubviewToFront:",
    "sendSubviewToBack:", "insertSubview:atIndex:", "becomeFirstResponder",
    "resignFirstResponder", "presentViewController:animated:completion:",
    "dismissViewControllerAnimated:completion:", "keyWindow", "rootViewController",
    "setRootViewController:", "endEditing:", "drawViewHierarchyInRect:afterScreenUpdates:",
    "snapshotViewAfterScreenUpdates:", "setUserInteractionEnabled:", "superview", "subviews",
    "openURL:options:completionHandler:", "setStatusBarStyle:", "setIdleTimerDisabled:",
    "setNetworkActivityIndicatorVisible:", "applicationState", "makeKeyAndVisible",
}

# Blocking-but-bounded I/O the natives do without parking (see BLOCKING_FUNCS): each
# claim was checked against the code, and parking these natives is the real fix.
ENCLAVE = ("in-process software key (generated with kSecAttrIsPermanent NO, or imported with "
           "SecKeyCreateWithData; no Secure Enclave token): CPU-bound key math in the process, no IPC "
           "and no wait for another thread")
WIFI = "Wi-Fi daemon IPC: local and bounded; waits for no application thread"
REACH = "address-based reachability (no name lookup): a local routing query, bounded"


# Reviewed findings that are not hazards, per (rule, function where it is
# reported, text the finding must contain: the primitive, lock or callee). A new
# wait in an exempt function is therefore reported, not excused by the old row. A stale entry (never matched) fails the run, so the table cannot
# outlive the code it excuses.
EXEMPT = {
    ("A", "cn1LoopResumeSlow", "usleep"):
        "reached only from an exception thrown inside a loop the translator parked, or a fault raised in one "
        "(CN1_LOOP_UNPARK_IF_PARKED; SignalHandler is the fault's): "
        "the thread is parked on entry by translated code this tool does not read, and this is its resume wait",
    ("A", "cn1ReadNetworkType", "SCNetworkReachabilityGetFlags"): REACH,
    ("A", "cn1_crypto_ec_generate", "SecKeyCreateRandomKey"): ENCLAVE,
    ("A", "cn1_crypto_ecdh", "SecKeyCopyKeyExchangeResult"): ENCLAVE,
    ("A", "cn1_crypto_generate_rsa_keypair", "SecKeyCreateRandomKey"): ENCLAVE,
    ("A", "cn1_seckey_op", "SecKeyCreateDecryptedData"): ENCLAVE,
    ("A", "cn1_seckey_op", "SecKeyCreateSignature"): ENCLAVE,
    ("A", "com_codename1_impl_ios_IOSNative_wifiCurrentBSSID___R_java_lang_String", "CNCopyCurrentNetworkInfo"): WIFI,
    ("A", "com_codename1_impl_ios_IOSNative_wifiCurrentSSID___R_java_lang_String", "CNCopyCurrentNetworkInfo"): WIFI,
    ("A", "java_lang_Thread_interrupt0__", "usleep"):
        "50us retry under no lock, bounded to 2000 attempts (100 ms) by the monitor-owner check",
    ("A", "cn1GcHandshakeSleep", "usleep"):
        "rung of cn1GcHandshakeBackoff, whose callers are: cn1BuilderLock and cn1PacingPark, which poll "
        "threadBlockedByGC and park themselves; codenameOneGCMark, the collector itself; "
        "cn1CreateThreadState, a thread being attached (not yet in allThreads); and the String-twin "
        "wait (cn1InitStringTwin), which spins active but behind one writer that only memcpys String's "
        "clazz into its twins and sets a few of their fields, so it is bounded and that writer never "
        "waits for the collector or another thread",
    ("B", "cn1GcGenBlockDeferFree", "cn1GcBlockRsetMutex"):
        "cn1GcBlockRsetMutex is collector-internal: its other holder is the collector marking "
        "(cn1GcMark* are the collector's own C, not Java). Helpers are not walked, so that the "
        "marker never waits for a mutator under it is a reviewed claim, not one this tool proves",
    ("C", "cn1CreateThreadState", "enters Java"):
        "runs while the thread is being attached: it is not yet in allThreads, so no collector waits on it",
    ("E", "cn1CreateThreadState", "cn1ComputeNativeStackLimit"):
        "the attach path of getThreadLocalData / cn1SpawnVirtualThread: the new thread is not yet in "
        "allThreads, so no collector scans it, and the helper only measures the native stack",
}

# EXEMPT rows whose function is a helper excuse it for the callers reviewed with
# the row, not for any future one: function -> its direct callers at review time.
# A new caller, or a listed one that no longer calls it, fails the run; so does a
# helper row with no entry here. cn1GcHandshakeBackoff has no
# row of its own: it is listed because every call of cn1GcHandshakeSleep is a call
# of it, so its callers are the spins the cn1GcHandshakeSleep reason is about.
EXEMPT_CALLERS = {
    'cn1CreateThreadState': ('cn1CreateThreadLocalData', 'cn1SpawnVirtualThread'),
    'cn1GcGenBlockDeferFree': ('cn1RefBlockFree',),
    'cn1GcHandshakeBackoff': ('cn1BuilderLock', 'cn1CreateThreadState', 'cn1InitStringTwin', 'cn1PacingPark', 'codenameOneGCMark'),
    'cn1GcHandshakeSleep': ('cn1GcHandshakeBackoff',),
    'cn1LoopResumeSlow': ('SignalHandler', 'cn1ThrowNullPointerHere', 'cn1ThrowNullPointerOrDie', 'cn1ThrowNullPointer_R_boolean', 'cn1ThrowNullPointer_R_int', 'codenameOneGcMalloc', 'java_io_NSLogOutputStream_write___byte_1ARRAY_int_int', 'java_lang_StringBuilder_append___char_1ARRAY_int_int_R_java_lang_StringBuilder', 'java_lang_StringBuilder_append___char_R_java_lang_StringBuilder', 'java_lang_StringBuilder_append___int_R_java_lang_StringBuilder', 'java_lang_StringBuilder_append___java_lang_String_R_java_lang_StringBuilder', 'java_lang_StringBuilder_append___long_R_java_lang_StringBuilder', 'java_lang_StringBuilder_charAt___int_R_char', 'java_lang_StringBuilder_getChars___int_int_char_1ARRAY_int', 'java_lang_StringBuilder_move___int_int_int', 'java_lang_StringBuilder_put___int_char', 'java_lang_StringBuilder_resizeBufferImpl___int_boolean_R_boolean', 'java_lang_StringBuilder_toString___R_java_lang_String', 'java_lang_StringBuilder_tryAppendRange___java_lang_CharSequence_int_int_R_boolean', 'java_lang_StringBuilder_unit___int_R_char', 'java_lang_StringBuilder_zero___int_int', 'java_lang_System_arraycopy___java_lang_Object_int_java_lang_Object_int_int', 'throwArrayIndexOutOfBoundsException', 'throwException'),
    'cn1ReadNetworkType': ('com_codename1_impl_ios_IOSNative_wifiNetworkType___R_int',),
    'cn1_crypto_ec_generate': ('com_codename1_impl_ios_IOSNative_ecGenerate___byte_1ARRAY',),
    'cn1_crypto_ecdh': ('com_codename1_impl_ios_IOSNative_ecdh___byte_1ARRAY_byte_1ARRAY_byte_1ARRAY',),
    'cn1_crypto_generate_rsa_keypair': ('com_codename1_impl_ios_IOSNative_generateRsaKeyPair___int_byte_1ARRAY_byte_1ARRAY_int_1ARRAY',),
    'cn1_seckey_op': ('cn1_crypto_ec_sign', 'cn1_crypto_rsa_decrypt', 'cn1_crypto_rsa_encrypt', 'cn1_crypto_sign'),
}

# Indirect calls reached while active (function -> what is called). They cannot be
# followed, so this is a RATCHET like UI_BASELINE: function -> (sites, reason), the
# number of indirect-call sites in it reached while active. A new site fails the run
# until it is reviewed and counted, in a listed function too, and a row whose count
# is higher than the run finds fails as stale (see blind_drift).
# A count cannot see one site swapped for another in the same function; the diff
# of that function shows it, and the row's reason is what to re-read.
_JAVA_FP = "translated Java through a class-metadata function pointer: judged on the Java side"
_BLOCK = "calls a block it was handed or stored; the block's body is its own function, not linked to this call"
_SDK_BLOCK = "calls a completion handler the SDK handed the app; its body is Apple's"
BLIND_BASELINE = {
    "-[CN1NearbyCompanion whenActive:]": (1, _BLOCK),
    "-[CN1NearbyTransport forgetInvitations]": (1, "answers pending MultipeerConnectivity invitation handlers: " + _SDK_BLOCK),
    "-[CN1WatchConnectivity sendReply:payload:]": (1, "answers a WatchConnectivity reply handler: " + _SDK_BLOCK),
    "cn1btAsync": (1, _BLOCK), "cn1btSync": (1, _BLOCK), "cn1hkAsync": (1, _BLOCK),
    "cn1clReplayQueuedActions": (1, "runs action blocks CN1Call.m queued earlier: " + _BLOCK),
    "com_codename1_impl_ios_IOSNative_callRequestPermissions___int_int": (1, "calls its own local `answer` block: " + _BLOCK),
    "com_codename1_impl_ios_IOSNative_fireUIBackgroundFetchResultFailed__": (1, "UIKit's background-fetch handler: " + _SDK_BLOCK),
    "com_codename1_impl_ios_IOSNative_fireUIBackgroundFetchResultNewData__": (1, "UIKit's background-fetch handler: " + _SDK_BLOCK),
    "com_codename1_impl_ios_IOSNative_fireUIBackgroundFetchResultNoData__": (1, "UIKit's background-fetch handler: " + _SDK_BLOCK),
    "com_codename1_impl_ios_IOSNative_nativePathConsumerClose___long": (1, "PathConsumer callback struct (function pointers)"),
    "com_codename1_impl_ios_IOSNative_nativePathConsumerCurveTo___long_float_float_float_float_float_float":
        (1, "PathConsumer callback struct (function pointers)"),
    "com_codename1_impl_ios_IOSNative_nativePathConsumerDone___long": (1, "PathConsumer callback struct (function pointers)"),
    "com_codename1_impl_ios_IOSNative_nativePathConsumerLineTo___long_float_float": (1, "PathConsumer callback struct (function pointers)"),
    "com_codename1_impl_ios_IOSNative_nativePathConsumerMoveTo___long_float_float": (1, "PathConsumer callback struct (function pointers)"),
    "com_codename1_impl_ios_IOSNative_nativePathConsumerQuadTo___long_float_float_float_float":
        (1, "PathConsumer callback struct (function pointers)"),
    "com_codename1_impl_ios_IOSNative_nearbyAcceptConnection___int_java_lang_String":
        (2, "answers a MultipeerConnectivity invitation handler, NO when busy and YES otherwise: " + _SDK_BLOCK),
    "com_codename1_impl_ios_IOSNative_nearbyRejectConnection___java_lang_String":
        (1, "answers a MultipeerConnectivity invitation handler: " + _SDK_BLOCK),
    "com_codename1_impl_ios_InterpIOSNative_initializeClassById___int": (1, _JAVA_FP),
    "java_lang_Class_newInstanceImpl___R_java_lang_Object": (1, _JAVA_FP),
    "java_lang_Enum_valueOf___java_lang_Class_java_lang_String_R_java_lang_Enum": (1, _JAVA_FP),
    "java_lang_Object_wait___long_int":
        (2, "cn1VirtualThreadNapHook, the virtual-thread scheduler's nap (cn1_virtual_thread.c), for a virtual "
            "thread: the timed wait, and the naps while it takes the monitor back"),
}

# Rule D debt that predates the rule: (function, API) -> triage. A RATCHET, not
# an allow-list: a new entry means new UIKit work on a Java thread, which goes
# to the main queue instead. Delete a row when its native is fixed; a row that
# no longer matches fails the run. None of these is on a paint path.
UI_BASELINE = {
    ('CN1DragOutsideAppSupported',
     '+[UIDevice currentDevice]'):
        'reads device facts (version, model, idiom, battery)',
    ('UI_USER_INTERFACE_IDIOM',
     '+[UIDevice currentDevice]'):
        'reads device facts (version, model, idiom, battery)',
    ('cn1ClipboardTypes',
     '+[UIPasteboard generalPasteboard]'):
        'clipboard access off main; should move to the main queue',
    ('cn1IsStatusBarTapProxyInstalled',
     '-[? superview] (UIKit-only selector)'):
        'UIKit query off main; should move to the main queue',
    ('cn1nbApplyLocalName',
     '+[UIDevice currentDevice]'):
        'reads device facts (version, model, idiom, battery)',
    ('com_codename1_impl_ios_IOSFeatureNative_getBatteryLevel___R_int',
     '+[UIDevice currentDevice]'):
        'reads device facts (version, model, idiom, battery)',
    ('com_codename1_impl_ios_IOSFeatureNative_getBatteryState___R_int',
     '+[UIDevice currentDevice]'):
        'reads device facts (version, model, idiom, battery)',
    ('com_codename1_impl_ios_IOSFeatureNative_getScreenBrightness___R_float',
     '+[UIScreen mainScreen]'):
        'reads screen scale, brightness or traits',
    ('com_codename1_impl_ios_IOSNative_beginBackgroundTask__',
     '+[UIApplication sharedApplication]'):
        'Apple documents background-task begin/end as safe off the main thread',
    ('com_codename1_impl_ios_IOSNative_endBackgroundTask___long',
     '+[UIApplication sharedApplication]'):
        'Apple documents background-task begin/end as safe off the main thread',
    ('com_codename1_impl_ios_IOSNative_getClipboardContent___java_lang_String_R_java_lang_String',
     '+[UIPasteboard generalPasteboard]'):
        'clipboard access off main; should move to the main queue',
    ('com_codename1_impl_ios_IOSNative_getClipboardFileUris___R_java_lang_String',
     '+[UIPasteboard generalPasteboard]'):
        'clipboard access off main; should move to the main queue',
    ('com_codename1_impl_ios_IOSNative_getClipboardImage___R_byte_1ARRAY',
     '+[UIPasteboard generalPasteboard]'):
        'clipboard access off main; should move to the main queue',
    ('com_codename1_impl_ios_IOSNative_getClipboardRepresentation___java_lang_String_R_byte_1ARRAY',
     '+[UIPasteboard generalPasteboard]'):
        'clipboard access off main; should move to the main queue',
    ('com_codename1_impl_ios_IOSNative_getClipboardString___R_java_lang_String',
     '+[UIPasteboard generalPasteboard]'):
        'clipboard access off main; should move to the main queue',
    ('com_codename1_impl_ios_IOSNative_getDeviceName__',
     '+[UIDevice currentDevice]'):
        'reads device facts (version, model, idiom, battery)',
    ('com_codename1_impl_ios_IOSNative_getOSVersion__',
     '+[UIDevice currentDevice]'):
        'reads device facts (version, model, idiom, battery)',
    ('com_codename1_impl_ios_IOSNative_homeOpenEcosystemApp___R_boolean',
     '+[UIApplication sharedApplication]'):
        'UIApplication property or query off main; should move to the main queue',
    ('com_codename1_impl_ios_IOSNative_isDarkMode___R_boolean',
     '+[UIScreen mainScreen]'):
        'reads screen scale, brightness or traits',
    ('com_codename1_impl_ios_IOSNative_isPrintingAvailable___R_boolean',
     '+[UIPrintInteractionController isPrintingAvailable]'):
        'class query, no view state',
    ('com_codename1_impl_ios_IOSNative_nativeCreateSFSymbol___java_lang_String_int_float_int_int_1ARRAY_R_long',
     '+[UIScreen mainScreen]'):
        'reads screen scale, brightness or traits',
    ('com_codename1_impl_ios_IOSNative_setClipboardContent___java_lang_String_java_lang_String_java_lang_String_java_lang_String_java_lang_String_byte_1ARRAY_java_lang_String',
     '+[UIPasteboard generalPasteboard]'):
        'clipboard access off main; should move to the main queue',
    ('com_codename1_impl_ios_IOSNative_setClipboardString___java_lang_String',
     '+[UIPasteboard generalPasteboard]'):
        'clipboard access off main; should move to the main queue',
    ('com_codename1_impl_ios_IOSNative_setPreferredBackgroundFetchInterval___int',
     '+[UIApplication sharedApplication]'):
        'UIApplication property or query off main; should move to the main queue',
    ('isIOS7',
     '+[UIDevice currentDevice]'):
        'reads device facts (version, model, idiom, battery)',
    ('isIOS8',
     '+[UIDevice currentDevice]'):
        'reads device facts (version, model, idiom, battery)',
    ('isIOS8_2',
     '+[UIDevice currentDevice]'):
        'reads device facts (version, model, idiom, battery)',
    ('isVKBAlwaysOpen',
     '+[UIApplication sharedApplication]'):
        'UIApplication property or query off main; should move to the main queue',
}

DEFINE = re.compile(r'^define\b[^@]*@("(?:[^"\\]|\\.)*"|[\w.$]+)\((.*)\)[^{]*\{\s*$')
SELNAME = re.compile(r'^@(OBJC_METH_VAR_NAME_[\w.]*) = .*c"([^"]*)\\00"')
SELREF = re.compile(r'^@(OBJC_SELECTOR_REFERENCES_[\w.]*) = .*ptr @(OBJC_METH_VAR_NAME_[\w.]*)')
CLASSREF = re.compile(r'^@"?(OBJC_CLASSLIST_REFERENCES_\$_[\w.]*)"? = .*ptr @"OBJC_(?:METACLASS|CLASS)_\$_(\w+)"')
ASSIGN = re.compile(r'^\s*(%[\w.]+) = (.*)$')
CALL = re.compile(r'\b(?:call|invoke)\b[^@%]*?(@"(?:[^"\\]|\\.)*"|@[\w.$]+|%[\w.]+)\((.*)\)')
ARG = re.compile(r'(?:ptr|i\d+)\s+(?:noundef\s+)?(?:(?:zeroext|signext)\s+)?(?:nonnull\s+)?(?:align \d+\s+)?(?:captures\([^)]*\)\s+)?(%[\w.]+|@"?[\w.$]+"?|-?\d+|null|true|false)')
METHOD_NAME = re.compile(r'^\\01([-+])\[(\w+)(?:\(\w*\))? ([^\]]+)\]$')
CLASSDEF = re.compile(r'^@"OBJC_CLASS_\$_(\w+)" = .*?\{ ptr @"OBJC_METACLASS_\$_\w+", ptr @"OBJC_CLASS_\$_(\w+)"')
LABEL = re.compile(r'^([\w.$]+):')
GLOBAL_BLOCK = re.compile(r'^@"?(__block_literal_global[\w.]*)"? = .*?ptr @"?(__[\w.$]+_block_invoke[\w.$]*)"?')
JFIELD = re.compile(r'getelementptr inbounds (?:nuw )?%struct\.obj__(\w+), ptr')
SUCC = re.compile(r'label %([\w.$]+)')
INVOKE = re.compile(r'(?:%[\w.]+\s*=\s*)?invoke\b')


def main_only_blocks(succs, guards):
    """Blocks a thread reaches only through a guard edge that holds on the main thread."""
    cut = set(guards)
    reach, todo = set(), ["^entry"]
    while todo:
        b = todo.pop()
        if b in reach:
            continue
        reach.add(b)
        todo.extend(t for t in succs.get(b, ()) if (b, t) not in cut)
    return set(succs) - reach


def end_function(cur, succs, guards, block):
    """Drops the main-only events from `events`, the list the entry walk reads.

    `all_events` keeps them, for the lock-holder analysis: a Java thread contending
    for a lock waits on whichever thread holds it, the main thread included, so a
    holder that takes the lock and waits only on the main thread is still a holder
    whose wait an active contender inherits."""
    while len(cur["evb"]) < len(cur["events"]):
        cur["evb"].append(block)
    cur["all_events"] = cur["events"]
    if guards:
        main = main_only_blocks(succs, guards)
        kept = [e for e, b in zip(cur["events"], cur["evb"]) if b not in main]
        cur["main_only"] = len(cur["events"]) - len(kept)
        cur["events"] = kept
    del cur["evb"]


def parse_module(path, fns, supers):
    """Read one .ll into fns[name] = {'events': [...], 'class': cls, 'kind': '-'/'+'}.

    Events inside blocks that only the main thread can reach -- the taken side
    of `[NSThread isMainThread]` or `dispatch_get_specific(&cn1MainQueueSpecificKey)`
    -- are dropped: no Java thread runs them. A guard is followed through the
    -O0 spills, `icmp`, `xor ..., true`, and short-circuit `||`."""
    sels, cls_refs = {}, {}
    names, blocks = {}, {}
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
        m = CLASSDEF.match(ln)
        if m:
            supers[m.group(1)] = m.group(2)
        m = GLOBAL_BLOCK.match(ln)
        if m:
            blocks[m.group(1)] = m.group(2)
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
            cur["evb"] = []
            block, succs, guards = "^entry", {"^entry": []}, []
            switch_block = None
            continue
        if switch_block is not None:
            # LLVM prints a switch's cases one per line after `switch ..., label %default [`,
            # up to a line holding `]`. Each case is an edge of the switch's block: left out,
            # a case block looks unreachable, and in a function with a main-thread guard
            # end_function drops its events as main-only.
            succs[switch_block].extend(SUCC.findall(ln))
            if "]" in ln:
                switch_block = None
            continue
        if ln.startswith("}"):
            end_function(cur, succs, guards, block)
            cur = None
            continue
        while len(cur["evb"]) < len(cur["events"]):
            cur["evb"].append(block)
        lb = LABEL.match(ln)
        if lb:
            block = lb.group(1)
            succs.setdefault(block, [])
            continue
        st = ln.strip()
        if st.startswith("to label "):
            # LLVM prints an invoke's `to label %ok unwind label %lpad` on the line after the
            # call. Those are the block's edges: left out, every block after an invoke looks
            # unreachable, and in a function with a main-thread guard end_function drops its
            # events as main-only.
            succs[block].extend(SUCC.findall(ln))
            continue
        invoke = INVOKE.match(st) is not None
        if st.startswith(("br ", "switch ", "indirectbr ")) or (invoke and " to label " in ln):
            succs[block].extend(SUCC.findall(ln))
            if st.startswith("switch ") and "[" in st and "]" not in st:
                switch_block = block
            bm = re.match(r'br i1 (%[\w.]+), label %([\w.$]+), label %([\w.$]+)', st)
            if bm and vals.get(bm.group(1), ("",))[0] == "ismain":
                guards.append((block, bm.group(2) if vals[bm.group(1)][1] else bm.group(3)))
            if not invoke:
                continue   # an invoke is also a call, `%x = invoke` included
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
                lm = re.match(r'load (?:ptr|i\d+), ptr (%[\w.]+)', rhs)
                if lm and ("slot", lm.group(1)) in vals:
                    vals[lhs] = vals[("slot", lm.group(1))]
                # a main-thread test, through comparisons and negations
                gm = re.match(r'(icmp (ne|eq)|xor|zext|trunc) (?:ptr|i\d+) (%[\w.]+)(.*)$', rhs)
                if gm and vals.get(gm.group(3), ("",))[0] == "ismain":
                    pol = vals[gm.group(3)][1]
                    rest = gm.group(4)
                    if gm.group(2) == "eq" and re.match(r', (0|null|false)\b', rest):
                        pol = not pol
                    elif gm.group(1) == "xor" and re.match(r', (true|1|-1)\b', rest):
                        pol = not pol
                    elif gm.group(1).startswith("icmp") and not re.match(r', (0|null|false)\b', rest):
                        pol = None
                    if pol is not None:
                        vals[lhs] = ("ismain", pol)
        if a:
            # a field of struct ThreadLocalData, by its index in the IR type
            gm = re.match(r'getelementptr inbounds (?:nuw )?%struct\.ThreadLocalData, ptr %[\w.]+, i32 0, i32 (\d+)$', rhs)
            if gm:
                vals[lhs] = ("tldfield", int(gm.group(1)))
            # a field of a Java object (rule E)
            gm = JFIELD.match(rhs)
            if gm:
                cur["events"].append(("jfield", gm.group(1)))
            # the invoke slot (index 3) of a block literal built on the stack
            gm = re.match(r'getelementptr inbounds (?:nuw )?<\{ ptr, i32, i32, ptr, ptr[^}]*\}>, ptr (%[\w.]+), i32 0, i32 3$', rhs)
            if gm:
                vals[lhs] = ("blockslot", gm.group(1))
            # -O0 passes an __atomic_store_n value through a temporary
            cm = re.match(r'load i\d+, ptr (%[\w.]+)', rhs)
            if cm and ("const", cm.group(1)) in vals:
                vals[lhs] = vals[("const", cm.group(1))]
        sm = re.match(r'\s*store (?:ptr|i\d+) (%[\w.]+), ptr (%[\w.]+)', ln)
        if sm and sm.group(1) in vals:
            vals[("slot", sm.group(2))] = vals[sm.group(1)]
        sm = re.match(r'\s*store ptr @"?([\w.$]+)"?, ptr (%[\w.]+)', ln)
        if sm and sm.group(1) in blocks:
            vals[("slot", sm.group(2))] = ("block", blocks[sm.group(1)])
        elif sm and sm.group(1).endswith("_block_invoke") or (sm and "_block_invoke_" in sm.group(1)):
            if vals.get(sm.group(2), ("",))[0] == "blockslot":
                vals[vals[sm.group(2)][1]] = ("block", sm.group(1))
        sm = re.match(r'\s*store i\d+ (-?\d+|true|false), ptr (%[\w.]+)', ln)
        if sm:
            vals[("const", sm.group(2))] = ("const", {"true": 1, "false": 0}.get(sm.group(1), sm.group(1)))
        # An atomic store into a ThreadLocalData field. Which field is threadActive
        # is settled after parsing (threadactive_index): a yield is a release store
        # of 0 into it, never just any release store -- cn1AoStore, the builder
        # lock and the park-capture stores are release stores too.
        am = re.match(r"\s*store atomic i\d+ ([^,]+), ptr (%[\w.]+) (\w+)", ln)
        if am:
            fld = vals.get(am.group(2))
            v = am.group(1).split()[-1]
            v = vals.get(v, ("const", v))[1] if v.startswith("%") else {"true": 1, "false": 0}.get(v, v)
            if fld and fld[0] == "tldfield":
                cur["events"].append(("tldstore", fld[1], str(v), am.group(3)))
            continue
        c = CALL.search(ln)
        if not c:
            continue
        callee = c.group(1).lstrip("@").strip('"')
        if callee.startswith("\\01_"):
            callee = callee[4:]
        args = ARG.findall(c.group(2))
        lhs = a.group(1) if a else None
        # the blocks (or, for dispatch_once_f, the function) this call is handed
        now = [vals[x][1] for x in args if vals.get(x, ("",))[0] == "block"]
        now += [blocks[x.strip('@"')] for x in args if x.startswith("@") and x.strip('@"') in blocks]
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
            if lhs and sel == "isMainThread":
                vals[lhs] = ("ismain", True)
            if sel in LOCK_SELECTORS or sel in UNLOCK_SELECTORS:
                # [lockObject lock]: keyed like a C lock, by the global or class it names
                key = (recv[1] if recv and recv[0] in ("global", "self", "inst", "class") else "?") + ".nslock"
                cur["events"].append(("lock" if sel in LOCK_SELECTORS else "unlock", key, sel))
                continue
            if callee.startswith("objc_msgSendSuper"):
                # [super sel]: the superclass's method, never every implementer
                ev = ("send", sel, cur["class"], "super", args[2:])
                cur["events"].append(ev)
                continue
            ev = ("send", sel, rc, recv[0] if recv else None, args[2:])
            cur["events"].append(ev)
            if runs_block_now(sel):
                cur["events"].extend(("call", b, []) for b in now)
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
        if callee == "dispatch_get_specific" and lhs and args and args[0].strip('@"') == "cn1MainQueueSpecificKey":
            vals[lhs] = ("ismain", True)
        if callee == "cn1GcTryResumeActive":
            cur["events"].append(("resume",))
            continue
        # The sleep of a resume wait loop, `if(!cn1VirtualThreadYieldIfVirtual()) usleep(...)`.
        # Read straight-line, a function with two resumes (an early-return one and the
        # final one) would see the second loop's sleep as active; mark_yields drops it when
        # the same function yielded earlier, and keeps it as a plain usleep otherwise.
        if callee == "usleep" and cur["events"] and cur["events"][-1][:2] == ("call", "cn1VirtualThreadYieldIfVirtual"):
            cur["events"].append(("resumesleep",))
            continue
        cur["events"].append(("call", callee, args))
        if callee in SYNC_BLOCK_FUNCS:
            if callee == "dispatch_once_f" and len(args) > 2 and args[2].startswith("@"):
                now.append(args[2].strip('@"'))
            cur["events"].extend(("call", b, []) for b in now)
    return fns


def run_calls(root):
    """Run a walk written as generators, without Python recursion; return the root's value.

    Each function of a walk is a generator that yields the generator of a call it makes,
    is sent back that call's return value, and returns its own. A call graph's longest
    path is not bounded by the interpreter's recursion limit, so with this the walks need
    no depth limit -- and a depth limit cuts the analysis short while reporting it clean."""
    stack, val = [root], None
    while stack:
        try:
            call = stack[-1].send(val)
        except StopIteration as done:
            stack.pop()
            val = done.value
            continue
        stack.append(call)
        val = None
    return val


class Analysis:
    def __init__(self, fns, helpers, supers=None):
        self.fns = fns
        self.helpers = helpers
        self.supers = supers or {}
        self.by_sel = {}
        for n, f in fns.items():
            m = re.match(r"^[-+]\[(\w+) (.+)\]$", n)
            if m:
                self.by_sel.setdefault(m.group(2), []).append(n)
        self.unresolved = 0
        self.blind = set()
        # External functions (declared, never defined in the IR) reached while the
        # Java thread is active that no table here classifies: name -> first caller.
        self.unknown = {}
        # walk()'s memo, shared by every entry: (function, active, held locks) -> active on return.
        self._walked = {}
        # SDK messages (no port method answers the selector) sent while active: sel -> first sender.
        self.sdk_sends = {}
        self._summary = {}
        self._holder_hazard = {}

    def resolve(self, ev):
        """Candidate defined functions for a call/send event."""
        if ev[0] == "call":
            # A runtime helper (allocation, string conversion, exception throw) is
            # a GC safepoint that parks itself: it is judged as "enters Java" at the
            # call, never walked as straight-line code.
            if ev[1] in IGNORED or ev[1] in self.helpers:
                return []
            return [ev[1]] if ev[1] in self.fns else []
        sel, rc, rkind = ev[1], ev[2], ev[3]
        cands = self.by_sel.get(sel, [])
        if rkind == "super":
            cls = self.supers.get(rc)
            while cls:
                exact = [c for c in cands if c[1:].startswith("[" + cls + " ")]
                if exact:
                    return exact
                cls = self.supers.get(cls)
            return []
        if rc:
            want = "+" if rkind == "class" else "-"
            exact = [c for c in cands if c.startswith(want + "[" + rc + " ")]
            if exact:
                return exact
        if len(cands) > 3:
            # over-approximate: an unknown receiver may be any implementer
            self.unresolved += 1
        return cands

    def sdk_send(self, ev, fn):
        self.sdk_sends.setdefault(ev[1], (fn, ev[2]))

    def port_answers(self, ev):
        """True when the receiver is known and a port method of its class answers the send."""
        sel, rc, rkind = ev[1], ev[2], ev[3]
        if rkind == "super":
            return True
        want = "+" if rkind == "class" else "-"
        return bool(rc) and any(c.startswith(want + "[" + rc + " ") for c in self.by_sel.get(sel, []))

    def sdk_blocking(self, ev):
        """The reason an SDK message waits, else None (SDK_BLOCKING_SELECTORS / _FAMILIES)."""
        sel = ev[1]
        why = SDK_BLOCKING_SELECTORS.get(sel)
        if why is None:
            why = next((r for how, t, r in SDK_BLOCKING_FAMILIES
                        if (sel.startswith(t) if how == "prefix" else t in sel)), None)
        if why is None or self.port_answers(ev):
            return None
        return why

    def unknown_external(self, name):
        """True for a callee with no body here that no table classifies.

        Such a call is walked as if it returned at once. That is right for the SDK's
        C APIs, but a helper of our own whose definition is missing from the IR (a
        file left out of the compile, a renamed native) would then be read as
        non-blocking without anyone noticing -- so they are counted and the count
        is held to UNKNOWN_EXTERNAL_MAX."""
        if name in self.fns or name in IGNORED or name in self.helpers:
            return False
        if NATIVE_ENTRY.match(name) or self.java(("call", name)):
            # Translated Java: no body in the natives' IR by design, judged as "enters Java".
            return False
        if name in BLOCKING_FUNCS or name in LOCK_FUNCS or name in UNLOCK_FUNCS or name in KNOWN_EXTERNALS \
                or name == "fcntl":
            return False
        return not name.startswith(KNOWN_EXTERNAL_PREFIXES)

    def primitive(self, ev):
        """Description when the event itself waits, else None."""
        if ev[0] == "call" and ev[1] in BLOCKING_FUNCS:
            return ev[1]
        if ev[0] == "call" and ev[1] == "fcntl" and len(ev[2]) > 1 and ev[2][1] == F_SETLKW:
            return "fcntl(F_SETLKW)"
        if ev[0] == "send":
            sel, rc = ev[1], ev[2]
            if sel in BLOCKING_SELECTORS or (rc, sel) in CLASS_BLOCKING_SELECTORS or self.sdk_blocking(ev):
                return "-[%s %s]" % (rc or "?", sel)
            if any(sel.endswith(w) or (w in sel) for w in WAIT_DONE_SELECTORS):
                if ev[4] and ev[4][-1] in ("1", "true"):
                    return "-[%s %s] (YES)" % (rc or "?", sel)
        return None

    def ui_class(self, cls):
        """The main-thread-only framework class cls is (or inherits from), else None."""
        # A visited set, not a count, ends the climb: a hierarchy deeper than a count
        # would be read as "not UI" and pass rule D unread.
        seen = set()
        while cls and cls not in seen:
            if cls in THREAD_SAFE_UI:
                return None
            if cls.startswith(MAIN_ONLY_PREFIXES) or cls in APPKIT_CLASSES:
                return cls
            seen.add(cls)
            cls = self.supers.get(cls)
        return None

    def uikit(self, ev):
        """Description when the event messages main-thread-only UIKit/AppKit API."""
        if ev[0] != "send":
            return None
        sel, rc, rkind = ev[1], ev[2], ev[3]
        if rkind == "super":
            return None   # the subclass's own entry is what reaches here, and is judged there
        if rc:
            ui = self.ui_class(rc)
            if not ui:
                return None
            want = "+" if rkind == "class" else "-"
            if any(c.startswith(want + "[" + rc + " ") for c in self.by_sel.get(sel, [])):
                return None   # the port's own method, walked instead
            return "%s[%s %s]%s" % (want, rc, sel, "" if ui == rc else " (a %s)" % ui)
        if sel in UIKIT_SELECTORS and not self.by_sel.get(sel):
            return "-[? %s] (UIKit-only selector)" % sel
        return None

    def java(self, ev):
        if ev[0] == "call" and ev[1] in IGNORED:
            return None
        if ev[0] == "call" and (ev[1] in self.helpers or (ev[1] not in self.fns and JAVA_CALL.match(ev[1]))):
            return ev[1]
        if ev[0] == "call" and ev[1] in self.fns and JAVA_CALL.match(ev[1]) and not NATIVE_ENTRY.match(ev[1]):
            return ev[1]
        return None

    def lock_of(self, ev):
        if ev[0] == "lock":
            return ev[1]
        return None

    def holder_hazard(self, fn, key):
        """(path, what) when fn, holding `key`, waits / locks / enters Java.

        Everything the held region calls is read, each function once per kind of walk
        (`seen` is what ends a recursive call), however deep: there is no depth limit,
        so None means every function the region can reach was read and none waits. A
        limit here once returned None past depth 8 -- the answer of a clean holder --
        and a contender behind a deep wait passed. run_calls keeps the walk off the
        Python stack, so a long chain needs no limit either.

        `seen` is keyed by (name, top), not by name: the top walk reads only fn's held
        region, so a call back into fn from inside it has to read the whole body. Keyed
        by name, a holder that recursed under its lock into an arm that waits outside it
        passed as clean."""
        seen = set()

        def visit(name, top):
            if (name, top) in seen:
                return None
            seen.add((name, top))
            held = 0
            for ev in self.fns[name]["all_events"]:
                if top:
                    if ev[0] == "lock" and ev[1] == key:
                        held += 1
                        continue
                    if ev[0] == "unlock" and ev[1] == key and held:
                        held -= 1
                        continue
                    if not held:
                        continue
                p = self.primitive(ev)
                if p:
                    return ([name], "waits in " + p)
                if ev[0] == "resume":
                    # Going active again waits out a collection in progress, and the
                    # collector is waiting for the active contender, which is waiting
                    # for this lock. A resume after the unlock is outside the region
                    # and never read here.
                    return ([name], "resumes under it, which waits for the collector")
                j = self.java(ev)
                if j:
                    return ([name], "enters Java " + j)
                lk = self.lock_of(ev)
                if lk and lk != key:
                    return ([name], "takes lock " + lk)
                if ev[0] in ("call", "send"):
                    for c in self.resolve(ev):
                        r = yield visit(c, False)
                        if r:
                            return ([name] + r[0], r[1])
            return None

        return run_calls(visit(fn, True))

    def holders(self, key):
        return [n for n, f in self.fns.items() if any(e[0] == "lock" and e[1] == key for e in f["all_events"])]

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
        """Findings (kind, path, what) from one native entry not already reported from an earlier one.

        Each function is walked once per state -- (function, active, the locks held) --
        and the answer kept across entries (self._walked): what a function does in a
        given state does not depend on who called it, and analyse() keeps one path per
        finding anyway. That memo is what ends a recursive call (it answers the state
        the function was entered in), and there is no depth limit: one used to cut the
        walk at depth 30 with a printed note and a passing exit status. A callee gets the
        held locks as a sorted set, so a recursive function that takes its own lock again
        each level reaches a state already seen instead of growing [k], [k, k], ...
        forever (the multiplicity is kept within the frame, for its own unlocks). The
        set of states is finite, and run_calls keeps the walk off the Python stack."""
        out = []
        seen = self._walked

        def go(fn, active, held, path):
            sig = (fn, active, tuple(held))
            if sig in seen:
                return seen[sig]
            seen[sig] = active
            held = list(held)
            for site, ev in enumerate(self.fns[fn]["events"]):
                if ev[0] == "yield":
                    active = False
                    continue
                if ev[0] == "resume":
                    active = True
                    continue
                if not active:
                    t = self.java(ev) or ("a field of " + ev[1] if ev[0] == "jfield" else None)
                    if t:
                        out.append(("E", path + [fn], "touches the Java heap (%s) while parked" % t))
                p = self.primitive(ev)
                if p and active:
                    out.append(("A", path + [fn], "waits in %s while the Java thread is active" % p))
                u = self.uikit(ev)
                if u:
                    out.append(("D", path + [fn], "calls main-thread-only %s from a Java thread" % u))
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
                    cands = self.resolve(ev)
                    if ev[0] == "send" and active and not cands and not p and not u:
                        self.sdk_send(ev, fn)
                    for c in cands:
                        if c in COLLECTOR_ENTRIES:
                            continue
                        # Another native (com_/java_) called from C is walked here too, in
                        # the caller's state. Its own entry walk starts active with no lock
                        # held, so a parked caller's heap access (rule E) or a caller's lock
                        # held over its entry into Java (rule C) is seen only from here.
                        after = yield go(c, active, sorted(set(held)), path + [fn])
                        # A callee entered active comes back active unless it is a declared
                        # parking helper: read straight-line, a function whose last park is
                        # on a path its caller never takes (getThreadLocalData's attach
                        # path, a lock's contended spin) would otherwise make everything
                        # after the call look parked, and rules A and B blind to it.
                        active = active if (active and not after and c not in PARKS_ON_RETURN) else after
                    if ev[0] == "call" and ev[1].startswith("%"):
                        # Keyed by the call's place in fn, so each site is counted once
                        # however many states reach it (see blind_drift).
                        self.blind.add((fn, site, active))
                    elif ev[0] == "call" and active and self.unknown_external(ev[1]):
                        self.unknown.setdefault(ev[1], fn)
            seen[sig] = active
            return active

        run_calls(go(entry, True, [], []))
        return out


def shadow_runtime(project_dir, work_dir):
    """A view of the generated project whose runtime headers are this tree's.

    The project may come from an older build; its cn1_globals.h then lacks a
    macro the natives use (CN1_YIELD_THREAD_IF_ATTACHED), which compiles as an
    implicit call and would hide exactly the parking this tool reads."""
    project_dir = os.path.abspath(project_dir)   # the links below must not be relative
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
    # Every port native, C included: the rasterizer and debugger helpers are C files.
    sources = sorted(n for n in os.listdir(pa.NATIVE_SOURCES) if n.endswith((".m", ".c")))
    arc = set(n for n in sources if "requires ARC" in open(os.path.join(pa.NATIVE_SOURCES, n), errors="replace").read())
    stub_dir = os.path.join(work_dir, "stubs")
    os.makedirs(stub_dir, exist_ok=True)
    defines = deltas.defines_for(gates, [])
    deltas.synthesize_generated_stubs(clang, sdk, project_dir, prefix_header, sources, defines, arc,
                                      deltas.CN1_DEFAULT_DEPLOYMENT_TARGET, stub_dir, jobs)
    os.makedirs(os.path.join(work_dir, "ir"), exist_ok=True)
    cache = os.path.join(work_dir, "modules")

    runtime_dir = os.path.join(REPO_ROOT, "vm", "ByteCodeTranslator", "src")

    def one(name):
        src_dir = runtime_dir if name in RUNTIME_SOURCES else pa.NATIVE_SOURCES
        out = os.path.join(work_dir, "ir", name + ".ll")
        cmd = [clang, "-S", "-emit-llvm", "-O0", "-arch", "arm64", "-target", pa.TRIPLE_PREFIX + deltas.CN1_DEFAULT_DEPLOYMENT_TARGET,
               "-isysroot", sdk, "-fmodules", "-fmodules-cache-path=" + cache,
               "-fobjc-arc" if name in arc else "-fno-objc-arc", "-w",
               "-Wno-error=implicit-function-declaration", "-Wno-error=int-conversion",
               "-Wno-error=incompatible-pointer-types",
               "-I", pa.NATIVE_SOURCES, "-I", project_dir, "-I", stub_dir, "-include", prefix_header]
        for d in defines:
            cmd += ["-D", d]
        cmd += [os.path.join(src_dir, name), "-o", out]
        return name, out, pa.run(cmd)

    outs, failed = [], []
    with ThreadPoolExecutor(max_workers=jobs) as pool:
        for name, out, res in pool.map(one, sources + list(RUNTIME_SOURCES)):
            if res.returncode == 0:
                outs.append(out)
            else:
                failed.append(name)
                errs = [x for x in res.stderr.splitlines() if "error" in x][:3]
                sys.stderr.write("  %s:\n    %s\n" % (name, "\n    ".join(errs)))
    if failed:
        pa.fail("%d natives did not compile to IR: %s" % (len(failed), ", ".join(failed[:8])))
    return outs


FIXTURE_DIR = os.path.join(REPO_ROOT, "scripts", "native-blocking-ir-fixtures")
# (rule, reporting function) the fixtures must produce -- and nothing else.
SELF_TEST_EXPECT = {
    ("A", "com_codename1_Fix_waitActive__"),
    ("B", "com_codename1_Fix_contender__"),
    ("B", "holderWaits"),                       # every holder is also a contender
    ("B", "com_codename1_Fix_javaUnderLock__"), # its own holder enters Java
    ("C", "com_codename1_Fix_javaUnderLock__"),
    ("D", "-[FixView paint]"),
    ("D", "com_codename1_Fix_uikitDirect__"),
    ("A", "com_codename1_Fix_otherReleaseStore__"),  # not a threadActive store: no yield
    ("A", "-[FixBase block]"),                      # reached through [super block]
    ("B", "com_codename1_Fix_nslContender__"),       # NSLock lock/unlock selectors
    ("B", "nslHolder"),
    ("A", "com_codename1_Fix_waitDone__"),           # waitUntilDone:YES
    ("E", "fixMakeResult"),                          # allocates, two calls into a parked region
    ("E", "com_codename1_Fix_fieldParked__"),        # writes a Java field while parked
    ("A", "com_codename1_Fix_calleeYields__"),       # a callee's untaken yield does not park the caller
    ("A", "com_codename1_Fix_sdkWait__"),            # [session startRunning]
    ("A", "__com_codename1_Fix_onceWait___block_invoke"),  # dispatch_once runs its block now
    ("A", "__com_codename1_Fix_enumWait___block_invoke"),  # so does enumerateObjectsUsingBlock:
    ("A", "com_codename1_Fix_switchWait__"),         # a switch case is an edge, not main-only
    ("A", "com_codename1_Fix_invokeWait__"),         # so is an invoke's next line
    ("E", "com_codename1_Fix_innerAlloc__"),         # a native walked in its parked caller's state
    ("C", "com_codename1_Fix_innerJava__"),          # ... and holding its caller's lock
    ("B", "com_codename1_Fix_lockCallsNative__"),    # that holder enters Java
    ("A", "fixDeep40"),                              # 41 calls from the entry: no depth limit
    ("B", "com_codename1_Fix_deepHolder__"),         # the holder's wait 40 calls down
    ("C", "fixRecursiveLock"),                       # recursive relocking ends, still judged
    ("B", "fixRecursiveLock"),
    ("B", "fixRecursiveHolderWaits"),                # its own zero arm waits, reached under the lock
    ("A", "com_codename1_Fix_fileExists__"),         # fileExistsAtPath: is a file-system wait
    ("B", "com_codename1_Fix_mainHeldContender__"),  # its holder waits on the main thread only
    ("B", "com_codename1_Fix_resumeHeldContender__"),  # its holder resumes under the lock
}


# The fixture helper with no body that must be counted as an unknown external.
SELF_TEST_UNKNOWN = {"cn1FixMissingHelper"}


RESUME_FN = "cn1GcTryResumeActive"


def threadactive_index(fns):
    """The IR field index of ThreadLocalData.threadActive, read off the resume path.

    cn1GcTryResumeActive (a static inline in cn1_globals.h, so its body is in every
    module that resumes) publishes the thread with an atomic store of TRUE into
    threadActive; no other field gets one there. Reading the index from the code
    instead of hardcoding it keeps it right when a field is added to the struct."""
    f = fns.get(RESUME_FN)
    idx = {e[1] for e in (f["events"] if f else ()) if e[0] == "tldstore" and e[2] == "1"}
    return idx.pop() if len(idx) == 1 else None


def mark_yields(fns):
    """Turn the release store of 0 into threadActive into a yield; drop other field stores.

    Both lists are rewritten: `events` and `all_events` (see end_function)."""
    idx = threadactive_index(fns)

    def rewrite(events):
        events = [("yield",) if (e[0] == "tldstore" and e[1] == idx and e[2] == "0" and e[3] == "release")
                  else e for e in events if e[0] != "tldstore" or e[1] == idx]
        out, yielded = [], False
        for e in events:
            if e[0] == "tldstore":
                continue
            yielded = yielded or e[0] == "yield"
            if e[0] == "resumesleep":
                if yielded:
                    continue
                e = ("call", "usleep", [])
            out.append(e)
        return out

    for f in fns.values():
        full = f.get("all_events", f["events"])
        f["events"], f["all_events"] = rewrite(f["events"]), rewrite(full)
    return idx


def analyse(lls, helpers, entry_re):
    fns, supers = {}, {}
    for p in sorted(lls):
        parse_module(p, fns, supers)
    if mark_yields(fns) is None:
        print("ERROR: could not find the threadActive field: %s has no single atomic store of 1 "
              "into a ThreadLocalData field" % RESUME_FN)
        sys.exit(2)
    an = Analysis(fns, helpers, supers)
    entries = sorted(n for n in fns if re.search(entry_re, n) and NATIVE_ENTRY.match(n)
                     and n not in COLLECTOR_ENTRIES)
    findings = {}
    for e in entries:
        for kind, path, what in an.walk(e):
            findings.setdefault((kind, path[-1], what), path)
    stats = {"modules": len(lls), "functions": len(fns), "entries": len(entries)}
    for k in ("yield", "resume", "lock", "send"):
        stats[k + "s"] = sum(1 for f in fns.values() for e in f["events"] if e[0] == k)
    stats["main-only events"] = sum(f.get("main_only", 0) for f in fns.values())
    return fns, an, entries, findings, stats


def caller_drift(an, exempt, table):
    """Messages for helper EXEMPT rows whose direct callers differ from EXEMPT_CALLERS."""
    unresolved = an.unresolved
    callers = {}
    for g, f in an.fns.items():
        for e in f["events"]:
            if e[0] in ("call", "send"):
                for c in ([e[1]] if e[0] == "call" else an.resolve(e)):
                    callers.setdefault(c, set()).add(g)
    an.unresolved = unresolved
    out = []
    need = {r[1] for r in exempt if not NATIVE_ENTRY.match(r[1])}
    for fn in sorted(need - set(table)):
        out.append("UNBOUND EXEMPTION: the EXEMPT row on helper %s has no EXEMPT_CALLERS entry; review its "
                   "callers and list them: %s" % (fn, sorted(callers.get(fn, ()))))
    for fn, want in sorted(table.items()):
        got = callers.get(fn, set())
        for c in sorted(got - set(want)):
            out.append("NEW CALLER: %s calls %s, whose EXEMPT row was reviewed for other callers; check the "
                       "reason holds for it, then add it to EXEMPT_CALLERS" % (c, fn))
        for c in sorted(set(want) - got):
            out.append("STALE CALLER: %s no longer calls %s; remove it from EXEMPT_CALLERS" % (c, fn))
    return out


def selector_drift(an, baseline, nonblocking):
    """(unclassified SDK selectors sent while active that the baseline lacks, stale baseline rows).

    an.sdk_sends already leaves out every send judged a wait (rule A) or main-thread-only."""
    got = set(an.sdk_sends) - set(nonblocking)
    return sorted(got - set(baseline)), sorted(set(baseline) - got)


def blind_drift(an, table):
    """(rows the run outgrew, rows it no longer needs), each a sorted list of
    (function, indirect-call sites reached while active, the row's count or 0).

    A row is function -> (sites, reason), and the count is what makes it per site:
    keyed by function alone, a second indirect call added to a reviewed function was
    excused by the row written for the first. A run with more sites than the row says
    fails until the new one is read; fewer fails as stale, so the count stays exact."""
    got = {}
    for fn, site, active in an.blind:
        if active:
            got.setdefault(fn, set()).add(site)
    grew = sorted((fn, len(s), table[fn][0] if fn in table else 0)
                  for fn, s in got.items() if fn not in table or len(s) > table[fn][0])
    shrank = sorted((fn, len(got.get(fn, ())), row[0])
                    for fn, row in table.items() if len(got.get(fn, ())) < row[0])
    return grew, shrank


def judge(findings, exempt, baseline):
    """(unexcused findings, rows used, stale rows).

    An EXEMPT row is (rule, function, what it waits on / locks / enters): the third
    part must appear in the finding's text, so a NEW wait in an exempt function is
    reported rather than excused by the row written for the old one. A UI_BASELINE
    row is (function, API) and matches that exact API only."""
    real, used = [], set()
    for (kind, fn, what), path in sorted(findings.items()):
        row = next((r for r in exempt if r[0] == kind and r[1] == fn and r[2] in what), None)
        if row:
            used.add(row)
            continue
        um = re.match(r"calls main-thread-only (.*) from a Java thread$", what) if kind == "D" else None
        if um and (fn, um.group(1)) in baseline:
            used.add((fn, um.group(1)))
            continue
        real.append((kind, fn, what, path))
    return real, used, sorted((set(exempt) | set(baseline)) - used)


# judge() fixtures: a row matching the wait is used, a row for another wait in the
# same function excuses nothing and is stale, a row for a finding that is gone is stale.
SELF_TEST_EXEMPT = {
    ("A", "com_codename1_Fix_waitActive__", "dispatch_semaphore_wait"): "matches",
    ("A", "com_codename1_Fix_waitDone__", "dispatch_sync"): "other wait: excuses nothing",
    ("A", "com_codename1_Fix_gone__", "usleep"): "stale",
}
# The fixtures' other unclassified SDK selectors sent while active: the selector
# ratchet must report systemUptime (com_codename1_Fix_unlistedSelector__) as new
# and a row for a selector nothing sends as stale.
SELF_TEST_SELECTOR_BASELINE = frozenset({"enumerateObjectsUsingBlock:", "imageNamed:", "isMainThread",
                                         "performSelectorOnMainThread:withObject:waitUntilDone:", "redColor"})
SELF_TEST_BASELINE = {
    ("com_codename1_Fix_uikitDirect__", "+[UIApplication sharedApplication]"): "matches",
    ("com_codename1_Fix_uikitDirect__", "+[UIDevice currentDevice]"): "stale",
}


def self_test(helpers):
    fns, an, entries, findings, stats = analyse([os.path.join(FIXTURE_DIR, "fixtures.ll")],
                                                helpers, r"^com_codename1_")
    got = set((k, fn) for (k, fn, _w) in findings)
    ok = True
    import hashlib
    with open(os.path.join(FIXTURE_DIR, "fixtures.m"), "rb") as fh:
        want = hashlib.sha256(fh.read()).hexdigest()
    with open(os.path.join(FIXTURE_DIR, "fixtures.ll"), "rb") as fh:
        stamp = fh.readline().decode().strip()
        body = hashlib.sha256(fh.read()).hexdigest()
    if stamp != "; fixtures.m sha256: %s ir sha256: %s" % (want, body):
        print("SELF-TEST FAIL: fixtures.ll is not what regenerate.sh makes of this fixtures.m "
              "(source edited, or IR edited by hand); run regenerate.sh")
        ok = False
    for miss in sorted(SELF_TEST_EXPECT - got):
        print("SELF-TEST FAIL: expected %s finding in %s" % miss)
        ok = False
    for extra in sorted(got - SELF_TEST_EXPECT):
        print("SELF-TEST FAIL: unexpected %s finding in %s (a clean fixture was reported)" % extra)
        ok = False
    if set(an.unknown) != SELF_TEST_UNKNOWN:
        print("SELF-TEST FAIL: unknown externals %s, expected %s" % (sorted(an.unknown), sorted(SELF_TEST_UNKNOWN)))
        ok = False
    real, used, stale = judge(findings, SELF_TEST_EXEMPT, SELF_TEST_BASELINE)
    want_used = {("A", "com_codename1_Fix_waitActive__", "dispatch_semaphore_wait"),
                 ("com_codename1_Fix_uikitDirect__", "+[UIApplication sharedApplication]")}
    if used != want_used or set(stale) != (set(SELF_TEST_EXEMPT) | set(SELF_TEST_BASELINE)) - want_used \
            or not any(k == "A" and fn == "com_codename1_Fix_waitDone__" for k, fn, _w, _p in real):
        print("SELF-TEST FAIL: exemption matching: used %s, stale %s" % (sorted(used), stale))
        ok = False
    new_sel, stale_sel = selector_drift(an, SELF_TEST_SELECTOR_BASELINE | {"cn1FixGoneSelector"},
                                        {"cn1FixClassified": "fixture"})
    if new_sel != ["systemUptime"] or stale_sel != ["cn1FixGoneSelector"]:
        print("SELF-TEST FAIL: SDK selector ratchet: new %s, stale %s" % (new_sel, stale_sel))
        ok = False
    new_blind, stale_blind = blind_drift(an, {"com_codename1_Fix_gone__": (1, "stale"),
                                              "com_codename1_Fix_blindTwice__": (1, "reviewed one site")})
    if new_blind != [("com_codename1_Fix_blindCall__", 1, 0), ("com_codename1_Fix_blindTwice__", 2, 1)] \
            or stale_blind != [("com_codename1_Fix_gone__", 0, 1)]:
        print("SELF-TEST FAIL: BLIND ratchet: new %s, stale %s" % (new_blind, stale_blind))
        ok = False
    new_blind, stale_blind = blind_drift(an, {"com_codename1_Fix_blindCall__": (1, "reviewed"),
                                              "com_codename1_Fix_blindTwice__": (3, "one site went")})
    if new_blind or stale_blind != [("com_codename1_Fix_blindTwice__", 2, 3)]:
        print("SELF-TEST FAIL: BLIND count: new %s, stale %s" % (new_blind, stale_blind))
        ok = False
    drift = caller_drift(an, {("B", "holderWaits", "x"): "reviewed", ("E", "fixMakeResult", "x"): "reviewed"},
                         {"holderWaits": ("com_codename1_Fix_holder__",),
                          "quietHolder": ("com_codename1_Fix_gone__",)})
    want_drift = ["UNBOUND EXEMPTION: the EXEMPT row on helper fixMakeResult",
                  "NEW CALLER: com_codename1_Fix_quietLock__ calls quietHolder",
                  "STALE CALLER: com_codename1_Fix_gone__ no longer calls quietHolder"]
    if len(drift) != len(want_drift) or not all(d.startswith(w) for d, w in zip(drift, want_drift)):
        print("SELF-TEST FAIL: EXEMPT_CALLERS drift: %s" % drift)
        ok = False
    for k, floor in (("entries", 15), ("yields", 2), ("resumes", 2), ("locks", 3), ("main-only events", 3)):
        if stats[k] < floor:
            print("SELF-TEST FAIL: %d %s parsed from the fixtures, expected >= %d" % (stats[k], k, floor))
            ok = False
    print("self-test: %s (%s)" % ("ok" if ok else "FAILED", ", ".join("%d %s" % (v, k) for k, v in stats.items())))
    return 0 if ok else 1


# A real port parses to far more than this; less means the harness or a regex broke.
# Main-only events were once 70 on the port, of which 48 sat in blocks after an invoke whose
# successors went unread (its `to label` line) and were dropped as main-only by mistake;
# read as edges, the same IR has 22.
FLOORS = {"modules": 85, "entries": 1500, "yields": 100, "resumes": 90, "locks": 200,
          "sends": 10000, "main-only events": 15}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--project-dir")
    ap.add_argument("--ir-dir", help="reuse .ll files already produced")
    ap.add_argument("--work-dir")
    ap.add_argument("--jobs", type=int, default=os.cpu_count() or 4)
    ap.add_argument("--entry", default=r"^(?:com_codename1_|java_)")
    ap.add_argument("--developer-dir")
    ap.add_argument("--self-test", action="store_true", help="run the committed IR fixtures; needs no compiler")
    args = ap.parse_args()
    gate = _load("cn1_native_blocking", "check-native-blocking-calls.py")
    helpers = set(gate.load_helpers())
    if args.self_test:
        return self_test(helpers)
    if args.ir_dir:
        lls = [os.path.join(args.ir_dir, n) for n in os.listdir(args.ir_dir) if n.endswith(".ll")]
    else:
        if not args.project_dir:
            ap.error("--project-dir or --ir-dir is required")
        pa = _load("cn1_ios_private_api", "check-ios-private-api.py")
        deltas = pa.deltas
        clang = pa.find_clang(args.developer_dir)
        sdk = pa.sdk_root("iphoneos", args.developer_dir)
        work = args.work_dir or tempfile.mkdtemp(prefix="cn1-native-blocking-ir-")
        lls = compile_ir(pa, deltas, clang, sdk, args.project_dir, work, args.jobs)
        print("IR written to     : %s" % os.path.join(work, "ir"))
    fns, an, entries, findings, stats = analyse(lls, helpers, args.entry)
    print(", ".join("%d %s" % (v, k) for k, v in stats.items()))
    if args.entry == ap.get_default("entry"):
        low = [(k, stats[k], f) for k, f in FLOORS.items() if stats[k] < f]
        for k, v, f in low:
            print("ERROR: %d %s, expected >= %d; the harness is broken" % (v, k, f))
        if low:
            return 2
    real, used, stale = judge(findings, EXEMPT, UI_BASELINE)
    for kind, fn, what, path in real:
        print("%s: %s: %s\n    path: %s" % (kind, fns[fn]["file"] + ":" + fn, what, " -> ".join(path)))
    if args.entry != ap.get_default("entry"):
        stale = []
    for row in stale:
        print("STALE EXEMPTION: %s no longer reported; remove it from EXEMPT / UI_BASELINE" % (row,))
    new_blind, stale_blind = blind_drift(an, BLIND_BASELINE)
    new_sel, stale_sel = selector_drift(an, load_selector_baseline(), SDK_NONBLOCKING_SELECTORS)
    drift = caller_drift(an, EXEMPT, EXEMPT_CALLERS)
    if args.entry != ap.get_default("entry"):
        stale_blind = []
        stale_sel = []
        drift = [d for d in drift if not d.startswith("STALE")]
    for fn, n, want in new_blind:
        print("BLIND (active): %s: %d indirect call site(s) this tool cannot follow, reached while the "
              "Java thread is active, and BLIND_BASELINE reviewed %d; read what the new one calls and "
              "set the row to %d with the reason" % (fn, n, want, n))
    for fn, n, want in stale_blind:
        print("STALE BLIND_BASELINE row: %s has %d indirect call site(s) reached while active, the row "
              "says %d; %s" % (fn, n, want, "remove it" if n == 0 else "lower it to %d" % n))
    for sel in new_sel:
        fn, rc = an.sdk_sends[sel]
        print("SDK SELECTOR (active): %s, first sent by %s%s: no table classifies it. Read what it does "
              "and add it to SDK_BLOCKING_SELECTORS if it can wait (on I/O, another thread, a process or "
              "a server), else to SDK_NONBLOCKING_SELECTORS, with the reason either way"
              % (sel, fn, " to " + rc if rc else ""))
    for sel in stale_sel:
        print("STALE SDK SELECTOR: %s is no longer sent unclassified while active (gone, or now "
              "classified); remove it from %s" % (sel, os.path.relpath(SDK_SELECTOR_BASELINE_FILE, REPO_ROOT)))
    for d in drift:
        print(d)
    for name, caller in sorted(an.unknown.items()):
        print("UNKNOWN EXTERNAL (active): %s, first from %s" % (name, caller))
    too_many = len(an.unknown) > UNKNOWN_EXTERNAL_MAX
    if too_many:
        print("ERROR: %d unknown external callees reached while active, limit %d. Read what each one "
              "does and classify it: BLOCKING_FUNCS if it can wait (on I/O, another thread, a process "
              "or a server), else KNOWN_EXTERNALS, with a comment giving the reason either way"
              % (len(an.unknown), UNKNOWN_EXTERNAL_MAX))
    print("%d unresolved sends, %d findings, %d exempted or baselined, %d unknown externals, "
          "%d blind sites baselined, %d distinct unclassified SDK selectors sent while active (%d new)"
          % (an.unresolved, len(real), len(used), len(an.unknown), sum(row[0] for row in BLIND_BASELINE.values()), len(set(an.sdk_sends) - set(SDK_NONBLOCKING_SELECTORS)), len(new_sel)))
    return 1 if (real or stale or too_many or new_blind or stale_blind or new_sel or stale_sel or drift) else 0


if __name__ == "__main__":
    sys.exit(main())
