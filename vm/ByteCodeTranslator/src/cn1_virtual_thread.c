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

/* See cn1_virtual_thread.h for the capability gate. On a target the switch is not
 * written for, this file is empty and the header supplies no-op stubs, so nothing
 * references the assembly. */
#include "cn1_virtual_thread.h"

/* The collector's half of a handshake with the first virtual thread (cn1GcHybridDecide in
 * cn1_globals.m). A STOP-THE-WORLD cycle cannot stop a running virtual thread, so a process
 * that has one only ever runs concurrent cycles. VirtualThreadsSeen is raised by the first
 * creation and never lowered; StwInProgress is raised by the collector once its
 * cooperative threads are parked, and lowered when the cycle ends. Both sides store their
 * own flag and then read the other's, all seq_cst, so either the collector sees the new
 * virtual thread and abandons the stop-the-world cycle, or the creator sees the cycle and
 * waits it out. Defined here, outside the capability guard, because the collector
 * references them on every target and this runtime is also built on its own
 * (VirtualThreadRuntimeTest). */
volatile int cn1GcVirtualThreadsSeen = 0;
volatile int cn1GcStwInProgress = 0;

#ifdef CN1_VIRTUAL_THREADS

#include "cn1_virtual_thread.h"
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <unistd.h>
#include <pthread.h>

/*
 * The switch saves the callee-saved registers on the outgoing stack, swaps the
 * stack pointer, and restores the incoming ones. Caller-saved registers need no
 * handling: the compiler already assumes a call clobbers them, and this IS a
 * call. That is the whole reason twenty instructions is enough.
 */
struct cn1VirtualThread {
    void*  sp;          /* saved stack pointer while suspended */
    struct cn1VirtualThread* registryNext;  /* every live virtual thread, for the GC */
    struct cn1VirtualThread* registryPrev;
    void*  vmState;     /* this virtual thread's ThreadLocalData */
    int    yieldReason; /* CN1_VT_YIELD_* -- why it last gave up its host */
    int    monitors;    /* monitors held; while above zero it is PINNED -- see
                         * cn1VirtualThreadPinned */
    int    waitNap;     /* Object.wait nap backoff, ms -- see cn1VirtualThreadNapHook */
    void*  waitNapObject; /* the monitor waitNap was growing for; compared, never dereferenced */
    int    running;     /* executing on some OS thread right now */
    /*
     * The collector's claim on this virtual thread's pending-allocation table.
     *
     * Read `running` and act on it and you have a check-to-use window: the
     * virtual thread is parked when the collector looks, and the CARRIER -- a
     * different OS thread, which this loop has not stopped yet, because it stops
     * one thread state at a time -- resumes it a moment later. The collector then
     * migrates and zeroes a table the mutator has started appending to, which
     * loses an object or places one twice.
     *
     * This closes it as a Dekker exclusion rather than a lock, because a lock
     * here is the shape that has already broken this collector twice: the
     * carrier would block holding threadActive, and the collector's own wait for
     * that carrier is what the escalation exists to break. Each side publishes
     * its intent and then reads the other's, both seq_cst, so at least one sees
     * the other and they cannot both proceed.
     */
    int    gcClaim;
    /*
     * A thread stopped at a GC handshake without switching out (pinned, or in a
     * handshake that never yields), so the claim above cannot win; it waits on its
     * own stack instead, and this lets the collector treat that wait as switched out.
     * 0 = not stopped, 2 = stopped (pinnedSp published), 3 = the collector holds it.
     * The thread enters 2 itself and leaves only by CAS 2 -> 0, so while the
     * collector holds 3 it cannot move. See cn1VirtualThreadStopInPlace.
     */
    int    gcPinnedStop;
    void*  pinnedSp;    /* lowest live address of the stopped thread's stack */
    void*  stackLow;    /* mmap base */
    void*  stackHigh;   /* one past the usable end */
    size_t stackBytes;
    cn1VirtualThreadBody body;
    void*  arg;
    void*  returnSp;    /* the resumer's saved stack pointer */
    int    finished;
};

static __thread struct cn1VirtualThread* cn1CurrentVirtualThread = 0;
/* &cn1CurrentVirtualThread->monitors while a virtual thread runs, else 0: what
 * monitorEnter and monitorExit count through, at one TLS load each. */
__thread int* cn1VirtualThreadMonitorCount = 0;

/*
 * Every live virtual thread, so the collector can find the parked ones.
 *
 * A parked virtual thread's stack is referenced by nothing else -- not by the
 * thread that created it, which has moved on, and not by the scheduler, which
 * only knows the ones it has queued. If it is not enumerable here then a Java
 * reference held in a C temporary of a parked request is invisible to the scan,
 * and the object under it is freed while the request still means to use it.
 */
static struct cn1VirtualThread* cn1VirtualThreadRegistry = 0;
static pthread_mutex_t cn1VirtualThreadRegistryLock = PTHREAD_MUTEX_INITIALIZER;

/*
 * Releasing a virtual thread while the collector is scanning is a use-after-free,
 * so it is deferred instead.
 *
 * The collector does not stop the world and then scan: it stops and scans ONE
 * thread at a time, rebuilding its virtual-thread snapshot inside that loop, and
 * every OTHER thread keeps running throughout -- including host threads, whose
 * whole job is finishing connections and freeing the virtual threads that served
 * them. So a pointer copied into the snapshot can be freed, and its stack
 * unmapped, before the scan that snapshot feeds ever reads it. The wider the
 * loop, the wider the window: with 64 idle Java threads padding it out this
 * segfaulted 2 runs in 6, and with 4 it never did -- the idle threads take no
 * part in the race, they only lengthen it.
 *
 * A free that lands during a scan therefore unlinks the virtual thread and parks
 * it here rather than releasing it; the collector drains the list when the scan
 * is over. Both the free and the snapshot serialise on the registry lock, which
 * is what makes the handoff exact rather than merely likely: whichever gets the
 * lock first decides, and there is no ordering in which one sees a half-state of
 * the other. The lock is never HELD across a scan -- a frozen thread can be
 * holding it, so waiting for it under a freeze would deadlock; the flag is what
 * crosses that boundary, not the mutex.
 */
static int cn1VirtualThreadScanActive = 0;              /* guarded by the registry lock */
static struct cn1VirtualThread* cn1VirtualThreadRetired = 0;  /* likewise */

int cn1ProcessHasMemoryBudget(void);   /* cn1_globals.m */

static void cn1VirtualThreadRelease(struct cn1VirtualThread* co) {
    size_t pageSize = (size_t)sysconf(_SC_PAGESIZE);
    munmap((unsigned char*)co->stackLow - pageSize, co->stackBytes + pageSize);
    free(co);
}

static void cn1VirtualThreadRegister(struct cn1VirtualThread* vt) {
    pthread_mutex_lock(&cn1VirtualThreadRegistryLock);
    vt->registryPrev = 0;
    vt->registryNext = cn1VirtualThreadRegistry;
    if(cn1VirtualThreadRegistry != 0) {
        cn1VirtualThreadRegistry->registryPrev = vt;
    }
    cn1VirtualThreadRegistry = vt;
    pthread_mutex_unlock(&cn1VirtualThreadRegistryLock);
}

static void cn1VirtualThreadUnregister(struct cn1VirtualThread* vt) {
    pthread_mutex_lock(&cn1VirtualThreadRegistryLock);
    if(vt->registryPrev != 0) {
        vt->registryPrev->registryNext = vt->registryNext;
    } else if(cn1VirtualThreadRegistry == vt) {
        cn1VirtualThreadRegistry = vt->registryNext;
    }
    if(vt->registryNext != 0) {
        vt->registryNext->registryPrev = vt->registryPrev;
    }
    vt->registryNext = 0;
    vt->registryPrev = 0;
    pthread_mutex_unlock(&cn1VirtualThreadRegistryLock);
}

void cn1VirtualThreadForEach(void (*fn)(struct cn1VirtualThread* vt, void* ctx),
                             void* ctx) {
    struct cn1VirtualThread* vt;
    pthread_mutex_lock(&cn1VirtualThreadRegistryLock);
    for(vt = cn1VirtualThreadRegistry ; vt != 0 ; vt = vt->registryNext) {
        fn(vt, ctx);
    }
    pthread_mutex_unlock(&cn1VirtualThreadRegistryLock);
}

int cn1VirtualThreadSnapshot(struct cn1VirtualThread** out, int max) {
    struct cn1VirtualThread* vt;
    int n = 0;
    pthread_mutex_lock(&cn1VirtualThreadRegistryLock);
    for(vt = cn1VirtualThreadRegistry ; vt != 0 ; vt = vt->registryNext) {
        if(n < max) {
            out[n] = vt;
        }
        n++;
    }
    pthread_mutex_unlock(&cn1VirtualThreadRegistryLock);
    return n;
}

/*
 * The virtual thread `addr` lies in, by the registry itself: one that started after the
 * snapshot was taken. A server starts one per connection, so without this there was a host on
 * such a stack in most cycles of a busy one, and every one of those cycles skipped its sweep.
 *
 * Tried, not taken: a thread the collector has frozen may hold the lock. What is found cannot
 * go away, because it is found by the stack pointer of a host that is stopped on it.
 */
static struct cn1VirtualThread* cn1VirtualThreadStartedSince(void* addr) {
    struct cn1VirtualThread* vt;
    int tries = 0;
    while(pthread_mutex_trylock(&cn1VirtualThreadRegistryLock) != 0) {
        if(++tries > 300) {
            return 0;
        }
        if(tries < 200) {
            cn1VirtualThreadSpinHint();
        } else {
            usleep(20);
        }
    }
    for(vt = cn1VirtualThreadRegistry ; vt != 0 ; vt = vt->registryNext) {
        if(addr >= vt->stackLow && addr < vt->stackHigh) {
            break;
        }
    }
    pthread_mutex_unlock(&cn1VirtualThreadRegistryLock);
    return vt;
}

struct cn1VirtualThread* cn1VirtualThreadForStackAddress(void* addr, int count,
                                                         struct cn1VirtualThread** snapshot) {
    int i;
    if(addr == 0) {
        return 0;
    }
    for(i = 0 ; i < count ; i++) {
        struct cn1VirtualThread* vt = snapshot[i];
        if(vt != 0 && addr >= vt->stackLow && addr < vt->stackHigh) {
            return vt;
        }
    }
    return cn1VirtualThreadStartedSince(addr);
}

/** The high end of this virtual thread's stack, for a range the caller bounds. */
void* cn1VirtualThreadArg(struct cn1VirtualThread* vt) {
    return vt == 0 ? 0 : vt->arg;
}

void* cn1VirtualThreadStackHigh(struct cn1VirtualThread* vt) {
    return vt == 0 ? 0 : vt->stackHigh;
}

int cn1VirtualThreadIsRunning(struct cn1VirtualThread* vt) {
    return vt != 0 && vt->running;
}

void* cn1VirtualThreadResumerSp(struct cn1VirtualThread* vt) {
    return vt == 0 ? 0 : vt->returnSp;
}

void* cn1VirtualThreadState(struct cn1VirtualThread* vt) {
    return vt == 0 ? 0 : vt->vmState;
}

void cn1VirtualThreadSetState(struct cn1VirtualThread* vt, void* state) {
    if(vt != 0) {
        vt->vmState = state;
    }
}

/* Implemented in assembly: save callee-saved regs, switch sp, restore. */
extern void cn1VirtualThreadSwitch(void** saveSp, void* newSp);
/* The trampoline the new stack is primed to return into. */
extern void cn1VirtualThreadTrampoline(void);
/* Set up the initial frame so the first switch lands in the trampoline. */
extern void* cn1VirtualThreadPrime(void* stackHigh, void* co, void* trampoline);

/* Entered on the virtual thread's own stack, with the virtual thread in x19/rbx. */
void cn1VirtualThreadMain(struct cn1VirtualThread* co) {
    co->body(co->arg);
    co->finished = 1;
    /* The body returned: go back and never come here again. A virtual thread whose
     * body returns must not fall off the end of its stack. */
    for(;;) {
        cn1VirtualThreadSwitch(&co->sp, co->returnSp);
    }
}

struct cn1VirtualThread* cn1VirtualThreadCreate(cn1VirtualThreadBody body, void* arg,
                                        size_t stackBytes) {
    struct cn1VirtualThread* co;
    unsigned char* stack;
    __atomic_store_n(&cn1GcVirtualThreadsSeen, 1, __ATOMIC_SEQ_CST);
    /* The creator's half of the handshake above. It is the first statement, before any
     * lock, and it can only ever wait once in a process: after the first virtual thread
     * there are no stop-the-world cycles. A cooperative thread cannot be here while one
     * runs -- it is parked before the flag goes up -- so this never waits on a cycle that
     * is waiting on it. */
    while(__atomic_load_n(&cn1GcStwInProgress, __ATOMIC_SEQ_CST)) {
        cn1VirtualThreadSpinHint();
    }
    size_t pageSize = (size_t)sysconf(_SC_PAGESIZE);
    if(stackBytes < 16384) {
        stackBytes = 16384;
    }
    stackBytes = (stackBytes + pageSize - 1) & ~(pageSize - 1);
    co = (struct cn1VirtualThread*)calloc(1, sizeof(struct cn1VirtualThread));
    if(co == 0) {
        return 0;
    }
    /* A guard page below the stack turns an overflow into a fault at the point
     * of overflow, rather than silent corruption of whatever is mapped next. */
    stack = (unsigned char*)mmap(0, stackBytes + pageSize, PROT_READ | PROT_WRITE,
                                 MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    if(stack == MAP_FAILED) {
        free(co);
        return 0;
    }
    mprotect(stack, pageSize, PROT_NONE);
    co->stackLow  = stack + pageSize;
    co->stackHigh = stack + pageSize + stackBytes;
    co->stackBytes = stackBytes;
    co->body = body;
    co->arg = arg;
    co->finished = 0;
    /* Ready to run from here on, so that its stack has bounds: without any the collector
     * takes one it meets before the first resume for a stack it could not read. */
    co->sp = cn1VirtualThreadPrime(co->stackHigh, co, (void*)cn1VirtualThreadTrampoline);
    co->running = 0;
    co->vmState = 0;
    co->yieldReason = CN1_VT_YIELD_IO;
    cn1VirtualThreadRegister(co);
    return co;
}

void cn1VirtualThreadFree(struct cn1VirtualThread* co) {
    int deferred;
    if(co == 0) {
        return;
    }
    cn1VirtualThreadUnregister(co);
    /* Unregistered above, so no snapshot taken from here on can see it. One taken
     * BEFORE that unlink still can, and that is exactly what the flag catches --
     * read under the same lock the snapshot walks the list under. */
    pthread_mutex_lock(&cn1VirtualThreadRegistryLock);
    deferred = cn1VirtualThreadScanActive;
    if(deferred) {
        co->registryNext = cn1VirtualThreadRetired;
        cn1VirtualThreadRetired = co;
    }
    pthread_mutex_unlock(&cn1VirtualThreadRegistryLock);
    if(deferred) {
        /* THE MAPPING WAITS FOR THE SCAN, THE MEMORY DOES NOT. A scan can last a long
         * time -- under a memory budget the collector runs back to back, so one is in
         * progress most of the time -- and a server retires a virtual thread per
         * request. A Flask server under a 64MB budget held 340MB of retired stacks
         * across one scan, and the parts they had touched were 16MB of footprint past
         * its limit. The advice keeps the mapping, so a snapshot that still reads the
         * stack gets zeros or stale words rather than a fault, and a finished thread
         * has no roots left on it to lose. Only a process with a budget pays the
         * system call; without one the stack waits for the drain as it always did. */
        if(cn1ProcessHasMemoryBudget()) {
#if defined(__APPLE__) && defined(MADV_FREE_REUSABLE)
            if(madvise(co->stackLow, co->stackBytes, MADV_FREE_REUSABLE) != 0) {
                (void)madvise(co->stackLow, co->stackBytes, MADV_FREE);
            }
#elif defined(MADV_DONTNEED)
            (void)madvise(co->stackLow, co->stackBytes, MADV_DONTNEED);
#endif
        }
        return;
    }
    cn1VirtualThreadRelease(co);
}

/*
 * Called by the collector around the whole stop-and-scan loop, NOT around each
 * thread: the snapshot from one iteration is still being read while the next
 * iteration runs, so a per-iteration window would leave the same race in place.
 */
void cn1VirtualThreadGcScanBegin(void) {
    pthread_mutex_lock(&cn1VirtualThreadRegistryLock);
    cn1VirtualThreadScanActive = 1;
    pthread_mutex_unlock(&cn1VirtualThreadRegistryLock);
}

void cn1VirtualThreadGcScanEnd(void) {
    struct cn1VirtualThread* list;
    pthread_mutex_lock(&cn1VirtualThreadRegistryLock);
    cn1VirtualThreadScanActive = 0;
    list = cn1VirtualThreadRetired;
    cn1VirtualThreadRetired = 0;
    pthread_mutex_unlock(&cn1VirtualThreadRegistryLock);
    /* Released outside the lock: munmap under it would hold up every host thread
     * trying to retire a connection, for no reason -- these are already unlinked
     * and nothing can reach them. */
    while(list != 0) {
        struct cn1VirtualThread* next = list->registryNext;
        cn1VirtualThreadRelease(list);
        list = next;
    }
}

int cn1VirtualThreadFinished(struct cn1VirtualThread* co) {
    return co != 0 && co->finished;
}

struct cn1VirtualThread* cn1VirtualThreadCurrent(void) {
    return cn1CurrentVirtualThread;
}

void cn1VirtualThreadStackBounds(struct cn1VirtualThread* co, void** low, void** high) {
    /* Only the part between the saved sp and the high end holds anything. Below
     * the saved sp is dead space the collector must not read: it is untouched
     * mmap in the best case and a previous call's debris otherwise. */
    if(co != 0 && __atomic_load_n(&co->gcPinnedStop, __ATOMIC_SEQ_CST) >= 2) {
        /* Stopped in place, possibly before its first switch-out. */
        *low = __atomic_load_n(&co->pinnedSp, __ATOMIC_RELAXED);
        *high = co->stackHigh;
        return;
    }
    if(co == 0 || co->sp == 0) {
        *low = 0; *high = 0; return;
    }
    *low = co->sp;
    *high = co->stackHigh;
}

void cn1VirtualThreadResume(struct cn1VirtualThread* co) {
    struct cn1VirtualThread* previous = cn1CurrentVirtualThread;
    if(co == 0 || co->finished) {
        return;
    }
    /*
     * THE CARRIER'S HALF OF THE HANDSHAKE, before `running` is published.
     *
     * Publish first, then read the collector's claim: the store below and the
     * collector's load are both seq_cst, so if it saw running == 0 it has not
     * yet set gcClaim, and if it has set gcClaim this load sees it. Exactly one
     * of the two proceeds.
     *
     * The wait is a spin, and bounded by construction -- the collector's claim
     * spans one table migration and no call that can block on this thread, so
     * there is nothing for this to deadlock against. It cannot wait on a
     * collection either, which is the trap the reverted attempts fell into.
     */
    __atomic_store_n(&co->running, 1, __ATOMIC_SEQ_CST);
    while(__atomic_load_n(&co->gcClaim, __ATOMIC_SEQ_CST)) {
        /* Not usleep: the claim is memory work of bounded length and a sleep
         * here would put a request's latency on the collector's schedule. */
        __atomic_store_n(&co->running, 0, __ATOMIC_SEQ_CST);
        while(__atomic_load_n(&co->gcClaim, __ATOMIC_SEQ_CST)) {
            cn1VirtualThreadSpinHint();
        }
        __atomic_store_n(&co->running, 1, __ATOMIC_SEQ_CST);
    }
    cn1CurrentVirtualThread = co;
    cn1VirtualThreadMonitorCount = &co->monitors;
    /* NOTE, and this is a KNOWN GAP rather than an oversight -- see the block above
     * cn1SpawnVirtualThread in nativeMethods.m. The attached VM state is NOT marked
     * threadActive here. Marking it looks obviously right and is a collector HANG:
     * the state has no pthread of its own, and the collector's unbounded
     * while(threadActive) wait can only be broken by a forced stop, which is gated
     * on gcPthreadValid -- permanently false for a virtual thread. A compute-only
     * virtual thread that never reaches a safepoint would stall collection forever.
     * The C stack is covered regardless, by cn1GcScanParkedVirtualThreads, which
     * scans every registered virtual thread whether or not it is running. */
    cn1VirtualThreadSwitch(&co->returnSp, co->sp);
    __atomic_store_n(&co->running, 0, __ATOMIC_SEQ_CST);
    cn1CurrentVirtualThread = previous;
    cn1VirtualThreadMonitorCount = previous != 0 ? &previous->monitors : 0;
}

/* One pause instruction where the architecture has one; a plain no-op otherwise. */
void cn1VirtualThreadSpinHint(void) {
#if defined(__x86_64__) || defined(__i386__)
    __builtin_ia32_pause();
#elif defined(__aarch64__) || defined(__arm__)
    __asm__ __volatile__("yield");
#endif
}

/* The collector's half of the handshake stop (see cn1VirtualThreadStopInPlace): 1 when it now holds the thread. */
static int cn1VirtualThreadClaimPinnedStop(struct cn1VirtualThread* co) {
    int stopped = 2;
    return __atomic_compare_exchange_n(&co->gcPinnedStop, &stopped, 3, 0,
                                       __ATOMIC_SEQ_CST, __ATOMIC_SEQ_CST) ? 1 : 0;
}

/*
 * The COLLECTOR's half: claim this virtual thread's table, and say whether the
 * claim won.
 *
 * Returns 1 when the collector may migrate -- it holds the claim and the virtual
 * thread was not running when the claim was already visible -- and 0 when the
 * virtual thread is running, in which case the claim is dropped before
 * returning and the caller must leave the table alone. A running thread that is
 * in cn1VirtualThreadStopInPlace counts as switched out.
 */
int cn1VirtualThreadGcClaim(struct cn1VirtualThread* co) {
    if(co == 0) {
        return 0;
    }
    __atomic_store_n(&co->gcClaim, 1, __ATOMIC_SEQ_CST);
    if(__atomic_load_n(&co->running, __ATOMIC_SEQ_CST)) {
        __atomic_store_n(&co->gcClaim, 0, __ATOMIC_SEQ_CST);
        return cn1VirtualThreadClaimPinnedStop(co);
    }
    return 1;
}

void cn1VirtualThreadGcRelease(struct cn1VirtualThread* co) {
    if(co != 0) {
        int held = 3;
        __atomic_store_n(&co->gcClaim, 0, __ATOMIC_SEQ_CST);
        /* Back to "stopped": the thread then leaves on its own once unblocked. */
        __atomic_compare_exchange_n(&co->gcPinnedStop, &held, 2, 0,
                                    __ATOMIC_SEQ_CST, __ATOMIC_SEQ_CST);
    }
}

void cn1VirtualThreadSetYieldReason(int reason) {
    struct cn1VirtualThread* vt = cn1CurrentVirtualThread;
    if(vt != 0) {
        vt->yieldReason = reason;
    }
}

int cn1VirtualThreadYieldReason(struct cn1VirtualThread* vt) {
    return vt == 0 ? CN1_VT_YIELD_IO : vt->yieldReason;
}

void (*cn1VirtualThreadNapHook)(void* threadStateData, long long untilMillis) = 0;
void (*cn1VirtualThreadOffloadHook)(void (*fn)(void* arg), void* arg) = 0;

int* cn1VirtualThreadWaitNap(void) {
    struct cn1VirtualThread* vt = cn1CurrentVirtualThread;
    return vt == 0 ? 0 : &vt->waitNap;
}

void** cn1VirtualThreadWaitNapObject(void) {
    struct cn1VirtualThread* vt = cn1CurrentVirtualThread;
    return vt == 0 ? 0 : &vt->waitNapObject;
}

int cn1VirtualThreadPinned(void) {
    struct cn1VirtualThread* vt = cn1CurrentVirtualThread;
    return vt != 0 && vt->monitors > 0;
}

/* Whether the collector has this state blocked; defined in cn1_globals.m, which
 * owns struct ThreadLocalData. */
extern int cn1GcStateBlockedByGc(void* state);

/*
 * Waits out a GC block on the thread's own stack. Separate and noinline so that
 * &here is below every frame that can hold a reference, including the caller's
 * spilled registers.
 */
static __attribute__((noinline)) void cn1VirtualThreadPinnedGcWait(struct cn1VirtualThread* co,
                                                                  void (*wait)(void* arg), void* arg) {
    volatile char here = 0;
    int spins = 0;
    __atomic_store_n(&co->pinnedSp, (void*)&here, __ATOMIC_RELAXED);
    __atomic_store_n(&co->gcPinnedStop, 2, __ATOMIC_SEQ_CST);
    if(wait != 0) {
        wait(arg);
    }
    for(;;) {
        if(!cn1GcStateBlockedByGc(co->vmState)) {
            int stopped = 2;
            if(__atomic_compare_exchange_n(&co->gcPinnedStop, &stopped, 0, 0,
                                           __ATOMIC_SEQ_CST, __ATOMIC_SEQ_CST)) {
                return;
            }
            /* 3: the collector is scanning this stack; its release puts back 2. */
        }
        if(spins++ < 256) {
            cn1VirtualThreadSpinHint();
        } else {
            usleep(20);
        }
    }
    (void)here;
}

/*
 * A virtual thread that waits out a GC block WITHOUT switching out: pinned (it holds
 * a monitor, so it may not yield; see cn1VirtualThreadPinned), or inside a handshake
 * that never yields at all -- CN1_GC_WAIT_UNBLOCKED, which the contended monitor
 * lock uses. Before this it spun on its host with `running` still 1, the claim could
 * not win, and the collection waited CN1_GC_VT_STOP_WAIT_NS and then skipped its
 * sweep (site 11). MEASURED on the bench demo (32 keep-alive connections): a thread
 * waiting for a monitor inside Collections.SynchronizedMap, already holding one,
 * did this on most cycles under load (running=1 monitors=1, blocked, not active);
 * the perf gate's peak memory went from 24 MB to 55 MB on half its runs.
 *
 * Here it is genuinely stopped: it is inside a runtime call, so its object stack is
 * consistent, and __builtin_unwind_init spills the callee-saved registers into this
 * frame, which lies inside the range it publishes. That is NOT the stale park
 * capture the claim comment rejects: the address is taken now, by the thread
 * itself, and the thread cannot leave until the collector lets go (CAS 2 -> 0
 * fails while the collector holds 3).
 *
 * `wait` runs stopped as well, and may take as long as it likes: see
 * cn1VirtualThreadWaitStopped.
 */
__attribute__((noinline)) void cn1VirtualThreadStopInPlace(void (*wait)(void* arg), void* arg) {
    struct cn1VirtualThread* co = cn1CurrentVirtualThread;
    __builtin_unwind_init();
    cn1VirtualThreadPinnedGcWait(co, wait, arg);
    /* Not a tail call: one would restore the spilled registers and pop this frame
     * before Wait runs, putting references back where the scan cannot see them. */
    __asm__ __volatile__("" ::: "memory");
}

void cn1VirtualThreadGcStopIfVirtual(void) {
    struct cn1VirtualThread* co = cn1CurrentVirtualThread;
    if(co != 0 && co->vmState != 0 && cn1GcStateBlockedByGc(co->vmState)) {
        cn1VirtualThreadWaitStopped(0, 0);
    }
}

int cn1VirtualThreadYieldIfVirtual(void) {
    /* Pinned: answered as "not virtual", so the caller waits the way a platform
     * thread does, holding the host -- see cn1VirtualThreadPinned. A GC block is
     * the exception: it is waited out here, stopped where the collector can claim it. */
    if(cn1CurrentVirtualThread == 0) {
        return 0;
    }
    if(cn1CurrentVirtualThread->monitors > 0) {
        struct cn1VirtualThread* co = cn1CurrentVirtualThread;
        int blocked = co->vmState != 0 && cn1GcStateBlockedByGc(co->vmState);
        cn1VirtualThreadLetCollectorIn();
        if(blocked) {
            /* Answered as a yield: the caller re-tests its condition, as it would
             * after any resume. */
            return 1;
        }
        cn1TracePinned("waiting (sleep/monitor) while holding a monitor");
        return 0;
    }
    cn1VirtualThreadSetYieldReason(CN1_VT_YIELD_RUNNABLE);
    cn1VirtualThreadYield();
    return 1;
}

void cn1VirtualThreadYield(void) {
    struct cn1VirtualThread* co = cn1CurrentVirtualThread;
    if(co == 0) {
        return;             /* not on a virtual thread: nothing to yield from */
    }
    cn1VirtualThreadSwitch(&co->sp, co->returnSp);
}

#endif /* CN1_VIRTUAL_THREADS */
