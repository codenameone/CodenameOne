/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */
// Self-test fixtures for scripts/check-ios-native-blocking-ir.py. Regenerate
// fixtures.ll after an edit with regenerate.sh (macOS, Xcode clang).
// Each com_ function is a native entry; the comment says what the gate must report.
#import <Foundation/Foundation.h>
#import <UIKit/UIKit.h>
#include <pthread.h>

// threadActive is not the first field: the gate derives its index from the resume path.
struct ThreadLocalData { long threadId; int parkCaptured; int threadActive; };
extern struct ThreadLocalData* getThreadLocalData(void);
static inline int cn1GcTryResumeActive(struct ThreadLocalData* t) {
    __atomic_store_n(&t->threadActive, 1, __ATOMIC_SEQ_CST);
    return 1;
}
extern void com_codename1_Java_callback__(void* t);
extern void cn1FixMissingHelper(void* t);
#define YIELD(t) __atomic_store_n(&(t)->threadActive, 0, __ATOMIC_RELEASE)
#define RESUME(t) while(!cn1GcTryResumeActive(t)) {}

static dispatch_semaphore_t sem;
static pthread_mutex_t heldMutex = PTHREAD_MUTEX_INITIALIZER;
static pthread_mutex_t javaMutex = PTHREAD_MUTEX_INITIALIZER;
static pthread_mutex_t quietMutex = PTHREAD_MUTEX_INITIALIZER;
static NSLock* nsl;
static int quietCount;
static int otherFlag;
static char cn1MainQueueSpecificKey;

@interface FixView : UIView
- (void)paint;
@end
@implementation FixView
- (void)paint { [self setNeedsDisplay]; }
@end

// A: waits while active
void com_codename1_Fix_waitActive__(void) { dispatch_semaphore_wait(sem, DISPATCH_TIME_FOREVER); }
// clean: parks around the wait
void com_codename1_Fix_waitParked__(void) {
    struct ThreadLocalData* t = getThreadLocalData();
    YIELD(t);
    dispatch_semaphore_wait(sem, DISPATCH_TIME_FOREVER);
    RESUME(t);
}
// holder of heldMutex waits while holding it ...
static void holderWaits(void) {
    pthread_mutex_lock(&heldMutex);
    struct ThreadLocalData* t = getThreadLocalData();
    YIELD(t);
    dispatch_semaphore_wait(sem, DISPATCH_TIME_FOREVER);
    RESUME(t);
    pthread_mutex_unlock(&heldMutex);
}
void com_codename1_Fix_holder__(void) { holderWaits(); }
// B: ... so a contender taking it while active waits unparked
void com_codename1_Fix_contender__(void) { pthread_mutex_lock(&heldMutex); pthread_mutex_unlock(&heldMutex); }
// C: enters Java under a native lock
void com_codename1_Fix_javaUnderLock__(void* t) {
    pthread_mutex_lock(&javaMutex);
    com_codename1_Java_callback__(t);
    pthread_mutex_unlock(&javaMutex);
}
// D: UIKit from a Java thread, through a UIView subclass and by class
void com_codename1_Fix_uikitDirect__(FixView* v) { [v paint]; [[UIApplication sharedApplication] keyWindow]; }
// clean: guarded by isMainThread / the main-queue key, and dispatched
void com_codename1_Fix_uikitGuarded__(FixView* v) {
    if ([NSThread isMainThread] || dispatch_get_specific(&cn1MainQueueSpecificKey) != NULL) {
        [v paint];
        dispatch_semaphore_wait(sem, DISPATCH_TIME_FOREVER);
    }
    if (![NSThread isMainThread]) {
        dispatch_async(dispatch_get_main_queue(), ^{ [v paint]; });
        return;
    }
    [v setNeedsLayout];
}
// clean: documented thread-safe UIKit
void com_codename1_Fix_uikitSafe__(void) { [UIColor redColor]; [UIImage imageNamed:@"x"]; }
// unknown external: a helper with no body in the IR
void com_codename1_Fix_missingHelper__(void* t) { cn1FixMissingHelper(t); }
// A: a release store of 0 into ANOTHER ThreadLocalData field, or into a global,
// is not a yield; the wait after it is still active
void com_codename1_Fix_otherReleaseStore__(void) {
    struct ThreadLocalData* t = getThreadLocalData();
    __atomic_store_n(&t->parkCaptured, 0, __ATOMIC_RELEASE);
    __atomic_store_n(&otherFlag, 0, __ATOMIC_RELEASE);
    dispatch_semaphore_wait(sem, DISPATCH_TIME_FOREVER);
}
// clean (rules B and C): a contended lock whose every holder neither waits nor enters Java
static void quietHolder(void) { pthread_mutex_lock(&quietMutex); quietCount++; pthread_mutex_unlock(&quietMutex); }
void com_codename1_Fix_quietLock__(void) { pthread_mutex_lock(&quietMutex); quietCount--; pthread_mutex_unlock(&quietMutex); quietHolder(); }
// A through [super block]: the superclass's method is the one walked
@interface FixBase : NSObject
- (void)block;
@end
@implementation FixBase
- (void)block { dispatch_semaphore_wait(sem, DISPATCH_TIME_FOREVER); }
@end
@interface FixSub : FixBase
@end
@implementation FixSub
- (void)block { [super block]; }
@end
void com_codename1_Fix_superSend__(FixSub* s) { [s block]; }
// B: NSLock selectors are locks; this holder waits (parked) while holding nsl ...
static void nslHolder(void) {
    [nsl lock];
    struct ThreadLocalData* t = getThreadLocalData();
    YIELD(t);
    dispatch_semaphore_wait(sem, DISPATCH_TIME_FOREVER);
    RESUME(t);
    [nsl unlock];
}
void com_codename1_Fix_nslHolder__(void) { nslHolder(); }
// ... so the contender waits unparked behind it
void com_codename1_Fix_nslContender__(void) { [nsl lock]; [nsl unlock]; }
// A: waitUntilDone:YES waits for the main thread; NO does not
void com_codename1_Fix_waitDone__(NSObject* o) {
    [o performSelectorOnMainThread:@selector(description) withObject:nil waitUntilDone:YES];
}
void com_codename1_Fix_notWaitDone__(NSObject* o) {
    [o performSelectorOnMainThread:@selector(description) withObject:nil waitUntilDone:NO];
}
// --- rule E: the Java heap while parked
extern void* __NEW_ARRAY_JAVA_BYTE(void* t, int n);
struct obj__fix_Box { void* header; int value; };
// E: a parked native calls a C helper that calls one that allocates a Java array
static void* fixMakeResult(void* t) { return __NEW_ARRAY_JAVA_BYTE(t, 4); }
static void* fixParkedWork(void* t) { return fixMakeResult(t); }
void com_codename1_Fix_allocParked__(void* t) {
    struct ThreadLocalData* d = getThreadLocalData();
    YIELD(d);
    fixParkedWork(t);
    RESUME(d);
}
// E: writes a Java object's field while parked
void com_codename1_Fix_fieldParked__(struct obj__fix_Box* b) {
    struct ThreadLocalData* d = getThreadLocalData();
    YIELD(d);
    b->value = 1;
    RESUME(d);
}
// clean: reads the argument before the yield, makes the result after the resume
void* com_codename1_Fix_convertParkCreate__(void* t, struct obj__fix_Box* b) {
    int n = b->value;
    struct ThreadLocalData* d = getThreadLocalData();
    YIELD(d);
    dispatch_semaphore_wait(sem, DISPATCH_TIME_FOREVER);
    RESUME(d);
    return __NEW_ARRAY_JAVA_BYTE(t, n);
}
// A: a callee whose yield is on a path the caller does not take (getThreadLocalData's
// attach path) returns in the state it was entered in, so the wait after it is active
static void fixMaybePark(void) {
    if (otherFlag) { YIELD(getThreadLocalData()); }
}
void com_codename1_Fix_calleeYields__(void) { fixMaybePark(); dispatch_semaphore_wait(sem, DISPATCH_TIME_FOREVER); }
// clean: two resumes, an early return's and the final one; the second wait loop's
// sleep runs parked, as CN1_RESUME_THREAD's always does
extern int cn1VirtualThreadYieldIfVirtual(void);
#define RESUME_LOOP(t) do { while (otherFlag) { if (!cn1VirtualThreadYieldIfVirtual()) usleep(1000); } cn1GcTryResumeActive(t); } while (0)
void com_codename1_Fix_twoResumes__(int early) {
    struct ThreadLocalData* d = getThreadLocalData();
    YIELD(d);
    dispatch_semaphore_wait(sem, DISPATCH_TIME_FOREVER);
    if (early) { RESUME_LOOP(d); return; }
    RESUME_LOOP(d);
}
// A: an SDK message that waits (AVCaptureSession), receiver unknown
void com_codename1_Fix_sdkWait__(id session) { [session startRunning]; }
// A, inside blocks the API runs before returning: a global block (dispatch_once)
// and a stack block that captures (enumerateObjectsUsingBlock:)
void com_codename1_Fix_onceWait__(void) {
    static dispatch_once_t once;
    dispatch_once(&once, ^{ dispatch_semaphore_wait(sem, DISPATCH_TIME_FOREVER); });
}
void com_codename1_Fix_enumWait__(NSArray* a, long n) {
    [a enumerateObjectsUsingBlock:^(id o, NSUInteger i, BOOL* stop) { usleep((useconds_t) n); }];
}
// clean: a block handed to dispatch_async runs later, on another queue
void com_codename1_Fix_asyncBlock__(void) {
    dispatch_async(dispatch_get_main_queue(), ^{ dispatch_semaphore_wait(sem, DISPATCH_TIME_FOREVER); });
}
// BLIND: a function pointer called while active (BLIND_BASELINE ratchet)
void com_codename1_Fix_blindCall__(void (*f)(void)) { f(); }
// BLIND twice: the ratchet counts sites, so a row reviewed for one does not cover two
void com_codename1_Fix_blindTwice__(void (*f)(void), void (*g)(void)) { f(); g(); }
// SELECTOR: an SDK message no table classifies, sent while active (selector ratchet)
void com_codename1_Fix_unlistedSelector__(NSProcessInfo* p) { [p systemUptime]; }
// A: a wait in a switch case of a function with a main-thread guard. The cases are
// continuation lines of the IR's switch; read as edges or the case looks main-only
void com_codename1_Fix_switchWait__(int k) {
    if ([NSThread isMainThread]) { return; }
    switch (k) {
        case 0: otherFlag = 0; break;
        case 1: dispatch_semaphore_wait(sem, DISPATCH_TIME_FOREVER); break;
        case 7: otherFlag = 7; break;
        default: break;
    }
}
// A: a wait after a call inside @try, in a function with a main-thread guard. LLVM prints
// an invoke's successors on the line after it; read as edges, or every block after the
// invoke looks unreachable and its wait main-only. The call's result is kept, so the
// invoke is the `%x = invoke` form
static int fixQuiet(void) { return 1; }
void com_codename1_Fix_invokeWait__(void) {
    if ([NSThread isMainThread]) { return; }
    @try {
        otherFlag = fixQuiet();
        dispatch_semaphore_wait(sem, DISPATCH_TIME_FOREVER);
    } @catch (id e) {
    }
}
// E: a parked native calls a C helper that calls ANOTHER native, which allocates;
// the inner native is walked in its caller's (parked) state
void* com_codename1_Fix_innerAlloc__(void* t) { return __NEW_ARRAY_JAVA_BYTE(t, 4); }
static void fixCallsNative(void* t) { com_codename1_Fix_innerAlloc__(t); }
void com_codename1_Fix_parkedCallsNative__(void* t) {
    struct ThreadLocalData* d = getThreadLocalData();
    YIELD(d);
    fixCallsNative(t);
    RESUME(d);
}
// C (and B: the holder enters Java): a native that enters Java, reached through a
// helper while the caller holds a lock, is walked holding it
static pthread_mutex_t outerMutex = PTHREAD_MUTEX_INITIALIZER;
void com_codename1_Fix_innerJava__(void* t) { com_codename1_Java_callback__(t); }
static void fixLockedCallsNative(void* t) { com_codename1_Fix_innerJava__(t); }
void com_codename1_Fix_lockCallsNative__(void* t) {
    pthread_mutex_lock(&outerMutex);
    fixLockedCallsNative(t);
    pthread_mutex_unlock(&outerMutex);
}
// A and B past any depth limit: the wait is 40 calls down, inside the lock. The walks
// once stopped at depth 30 (entry) and 8 (holder) and passed both
static pthread_mutex_t deepMutex = PTHREAD_MUTEX_INITIALIZER;
static void fixDeep40(void) { dispatch_semaphore_wait(sem, DISPATCH_TIME_FOREVER); }
#define DEEP(n, m) static void fixDeep##n(void) { fixDeep##m(); }
DEEP(39, 40) DEEP(38, 39) DEEP(37, 38) DEEP(36, 37) DEEP(35, 36) DEEP(34, 35) DEEP(33, 34) DEEP(32, 33)
DEEP(31, 32) DEEP(30, 31) DEEP(29, 30) DEEP(28, 29) DEEP(27, 28) DEEP(26, 27) DEEP(25, 26) DEEP(24, 25)
DEEP(23, 24) DEEP(22, 23) DEEP(21, 22) DEEP(20, 21) DEEP(19, 20) DEEP(18, 19) DEEP(17, 18) DEEP(16, 17)
DEEP(15, 16) DEEP(14, 15) DEEP(13, 14) DEEP(12, 13) DEEP(11, 12) DEEP(10, 11) DEEP(9, 10) DEEP(8, 9)
DEEP(7, 8) DEEP(6, 7) DEEP(5, 6) DEEP(4, 5) DEEP(3, 4) DEEP(2, 3) DEEP(1, 2)
void com_codename1_Fix_deepHolder__(void) { pthread_mutex_lock(&deepMutex); fixDeep1(); pthread_mutex_unlock(&deepMutex); }
// C and B, and the walk ends with no depth limit: a recursive function that takes its
// (recursive) lock again at every level reaches a state already walked
static pthread_mutex_t recMutex;
static void fixRecursiveLock(void* t, int n) {
    pthread_mutex_lock(&recMutex);
    if (n) fixRecursiveLock(t, n - 1); else com_codename1_Java_callback__(t);
    pthread_mutex_unlock(&recMutex);
}
void com_codename1_Fix_recursiveLock__(void* t) { fixRecursiveLock(t, 3); }
// B: the wait is in the holder's own zero arm, outside its lock, and reached by recursing
// while the lock is held. The holder walk once ended on the name, so the call back into
// itself read as walked although the first pass had skipped all but the held region
static pthread_mutex_t recWaitMutex = PTHREAD_MUTEX_INITIALIZER;
static void fixRecursiveHolderWaits(int n) {
    if (n == 0) {
        struct ThreadLocalData* t = getThreadLocalData();
        YIELD(t);
        dispatch_semaphore_wait(sem, DISPATCH_TIME_FOREVER);
        RESUME(t);
        return;
    }
    pthread_mutex_lock(&recWaitMutex);
    fixRecursiveHolderWaits(n - 1);
    pthread_mutex_unlock(&recWaitMutex);
}
void com_codename1_Fix_recursiveHolderWaits__(void) { fixRecursiveHolderWaits(2); }
// A: NSFileManager's existence tests stat(2) the path
void com_codename1_Fix_fileExists__(NSFileManager* m) {
    BOOL dir;
    [m fileExistsAtPath:@"/x"];
    [m fileExistsAtPath:@"/x" isDirectory:&dir];
}
// The lock is taken and waited under only on the main thread, so the entry walk drops
// both as main-only -- but a Java thread contending for it waits on that holder all the
// same, and the holder analysis once read the filtered list and found no holder at all
static pthread_mutex_t mainHeldMutex = PTHREAD_MUTEX_INITIALIZER;
static void mainOnlyHolder(void) {
    if ([NSThread isMainThread]) {
        pthread_mutex_lock(&mainHeldMutex);
        dispatch_semaphore_wait(sem, DISPATCH_TIME_FOREVER);
        pthread_mutex_unlock(&mainHeldMutex);
    }
}
void com_codename1_Fix_mainOnlyHolder__(void) { mainOnlyHolder(); }
// B: ... so the contender, active, waits behind a wait
void com_codename1_Fix_mainHeldContender__(void) { pthread_mutex_lock(&mainHeldMutex); pthread_mutex_unlock(&mainHeldMutex); }
// A holder that takes the lock parked and resumes before it unlocks: the resume waits
// for a collection in progress, which waits for the active contender below, which
// waits for this lock
static pthread_mutex_t resumeHeldMutex = PTHREAD_MUTEX_INITIALIZER;
void com_codename1_Fix_resumeUnderLock__(void) {
    struct ThreadLocalData* t = getThreadLocalData();
    YIELD(t);
    pthread_mutex_lock(&resumeHeldMutex);
    RESUME(t);
    pthread_mutex_unlock(&resumeHeldMutex);
}
// B: ... so this contender, active, holds up the collection the holder is waiting for
void com_codename1_Fix_resumeHeldContender__(void) { pthread_mutex_lock(&resumeHeldMutex); pthread_mutex_unlock(&resumeHeldMutex); }
// clean: the same holder resuming after it unlocks
static pthread_mutex_t resumeAfterMutex = PTHREAD_MUTEX_INITIALIZER;
void com_codename1_Fix_resumeAfterUnlock__(void) {
    struct ThreadLocalData* t = getThreadLocalData();
    YIELD(t);
    pthread_mutex_lock(&resumeAfterMutex);
    pthread_mutex_unlock(&resumeAfterMutex);
    RESUME(t);
}
void com_codename1_Fix_resumeAfterContender__(void) { pthread_mutex_lock(&resumeAfterMutex); pthread_mutex_unlock(&resumeAfterMutex); }
