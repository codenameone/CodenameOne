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
