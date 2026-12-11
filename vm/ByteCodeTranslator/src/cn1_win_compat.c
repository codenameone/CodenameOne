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
/*
 * Win32 implementation of the minimal POSIX surface declared in
 * cn1_win_compat.h. See that header for the rationale. Entirely gated on
 * _WIN32 so this is an empty translation unit on every other platform (it is
 * always copied into the generated "clean" project, and compiled away
 * elsewhere).
 */

#ifdef _WIN32

#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <winsock2.h>   /* before windows.h; only this unit may see it */
#include <ws2tcpip.h>
/* The console (clean) target links no Windows import libraries, only the GUI
 * target lists ws2_32; asking for it here links it wherever this lookup is
 * compiled. A UWP build gets these imports from WindowsApp.lib instead. */
#if !defined(CN1_WINDOWS_UWP)
#pragma comment(lib, "ws2_32.lib")
#endif
#include <windows.h>
#include <process.h>   /* _beginthreadex */
#include <stdlib.h>
#include <errno.h>
#include <stdio.h>
#include <string.h>
#include <wchar.h>

#include "cn1_win_compat.h"

/* Longest single SleepConditionVariableSRW timeout, ~24.8 days. Comfortably
   below INFINITE (0xFFFFFFFF), so a long wait is never mistaken for one that
   must not expire. */
#define CN1_WIN_MAX_WAIT_CHUNK_MS 0x7FFFFFFFu

/* The mirror structs in the header must match the real Win32 types exactly. */
_Static_assert(sizeof(cn1_srwlock_t) == sizeof(SRWLOCK), "SRWLOCK layout mismatch");
_Static_assert(sizeof(cn1_condvar_t) == sizeof(CONDITION_VARIABLE), "CONDITION_VARIABLE layout mismatch");

/* one-time init: double-checked CAS on the state word (0=idle 1=running 2=done) */
int pthread_once(pthread_once_t* once_control, void (*init_routine)(void)) {
    if (InterlockedCompareExchange((volatile LONG*)&once_control->state, 1, 0) == 0) {
        init_routine();
        InterlockedExchange((volatile LONG*)&once_control->state, 2);
    } else {
        while (InterlockedCompareExchange((volatile LONG*)&once_control->state, 2, 2) != 2) {
            SwitchToThread();   /* see sched_yield below: Sleep(0) can starve the initializer */
        }
    }
    return 0;
}

/* --- mutex (non-recursive, like a default pthread mutex) --- */
int pthread_mutex_init(pthread_mutex_t* mutex, const void* attr) {
    (void)attr;
    InitializeSRWLock((PSRWLOCK)&mutex->lock);
    return 0;
}

int pthread_mutex_destroy(pthread_mutex_t* mutex) {
    (void)mutex; /* SRWLOCKs need no teardown */
    return 0;
}

int pthread_mutex_lock(pthread_mutex_t* mutex) {
    AcquireSRWLockExclusive((PSRWLOCK)&mutex->lock);
    return 0;
}

/* Used by monitorEnter to find out whether a monitor is free WITHOUT blocking:
 * a thread that does not block never has to announce itself to the collector.
 * EBUSY on failure, like pthread_mutex_trylock, and TryAcquireSRWLockExclusive
 * is its exact counterpart -- it takes the lock or reports that it could not,
 * and never waits. */
int pthread_mutex_trylock(pthread_mutex_t* mutex) {
    return TryAcquireSRWLockExclusive((PSRWLOCK)&mutex->lock) ? 0 : EBUSY;
}

int pthread_mutex_unlock(pthread_mutex_t* mutex) {
    ReleaseSRWLockExclusive((PSRWLOCK)&mutex->lock);
    return 0;
}

/* --- condition variable --- */
int pthread_cond_init(pthread_cond_t* cond, const void* attr) {
    (void)attr;
    InitializeConditionVariable((PCONDITION_VARIABLE)&cond->cond);
    return 0;
}

int pthread_cond_destroy(pthread_cond_t* cond) {
    (void)cond;
    return 0;
}

int pthread_cond_wait(pthread_cond_t* cond, pthread_mutex_t* mutex) {
    SleepConditionVariableSRW((PCONDITION_VARIABLE)&cond->cond, (PSRWLOCK)&mutex->lock, INFINITE, 0);
    return 0;
}

int pthread_cond_timedwait(pthread_cond_t* cond, pthread_mutex_t* mutex, const struct timespec* abstime) {
    /* pthread passes an absolute CLOCK_REALTIME deadline; Win32 wants a
       relative millisecond timeout, so convert against the current time. */
    /* The deadline is 64-bit milliseconds and the Win32 timeout is a 32-bit
       DWORD, so it cannot simply be narrowed. Object.wait(Long.MAX_VALUE) -- the
       usual "park until notified" idiom -- produces a wait of ~292 million
       years; truncating that to 32 bits yields an arbitrary short timeout, and a
       value whose low word happens to be 0xFFFFFFFF becomes Win32's INFINITE
       sentinel, so the wait either returns early or never expires at all. Wait
       in bounded chunks instead and only report a timeout once the ABSOLUTE
       deadline has genuinely passed. */
    struct timeval now;
    long long now_ms, abs_ms, wait_ms;
    abs_ms = (long long)abstime->tv_sec * 1000 + abstime->tv_nsec / 1000000;
    for (;;) {
        DWORD chunk;
        gettimeofday(&now, NULL);
        now_ms = (long long)now.tv_sec * 1000 + now.tv_usec / 1000;
        wait_ms = abs_ms - now_ms;
        if (wait_ms <= 0) {
            return ETIMEDOUT;
        }
        chunk = wait_ms > (long long)CN1_WIN_MAX_WAIT_CHUNK_MS
                ? CN1_WIN_MAX_WAIT_CHUNK_MS : (DWORD)wait_ms;
        if (SleepConditionVariableSRW((PCONDITION_VARIABLE)&cond->cond,
                                      (PSRWLOCK)&mutex->lock, chunk, 0)) {
            /* Signalled. A spurious wake reports success too, which is correct:
               every caller re-tests its predicate. */
            return 0;
        }
        if (GetLastError() != ERROR_TIMEOUT) {
            return 0;
        }
        /* A chunk expired. Loop to find out whether the real deadline did. */
    }
}

int pthread_cond_signal(pthread_cond_t* cond) {
    WakeConditionVariable((PCONDITION_VARIABLE)&cond->cond);
    return 0;
}

int pthread_cond_broadcast(pthread_cond_t* cond) {
    WakeAllConditionVariable((PCONDITION_VARIABLE)&cond->cond);
    return 0;
}

/* --- thread local storage ---
   Keys are stored as (TLS index + 1) so that a zero-initialised key reliably
   reads as "uninitialised" (TLS index 0 is itself a valid slot). */
int pthread_key_create(pthread_key_t* key, void (*destructor)(void*)) {
    DWORD idx;
    /* Fiber-local rather than thread-local storage, because FLS runs a callback for a
       non-null value when the thread exits and TLS does not -- so this is what makes a
       POSIX key destructor happen at all. The runtime relies on one: a thread the VM did
       not start is unregistered by its key's destructor, and without it such a thread
       stays registered after it is gone. A thread that never converts to a fiber has
       exactly one fiber, so the value is per thread as before. The calling conventions
       agree on both targets (x64 and arm64 have one). */
    idx = FlsAlloc((PFLS_CALLBACK_FUNCTION)destructor);
    if (idx == FLS_OUT_OF_INDEXES) {
        return EAGAIN;
    }
    *key = (pthread_key_t)(idx + 1);
    return 0;
}

int pthread_key_delete(pthread_key_t key) {
    if (key == 0) {
        return EINVAL;
    }
    return FlsFree((DWORD)(key - 1)) ? 0 : EINVAL;
}

void* pthread_getspecific(pthread_key_t key) {
    if (key == 0) {
        return NULL;
    }
    return FlsGetValue((DWORD)(key - 1));
}

int pthread_setspecific(pthread_key_t key, const void* value) {
    if (key == 0) {
        return EINVAL;
    }
    return FlsSetValue((DWORD)(key - 1), (PVOID)value) ? 0 : EINVAL;
}

/* --- threads --- */
struct cn1_thread_start {
    void* (*start)(void*);
    void* arg;
};

static unsigned __stdcall cn1_thread_trampoline(void* p) {
    struct cn1_thread_start s = *(struct cn1_thread_start*)p;
    free(p);
    s.start(s.arg);
    return 0;
}

int pthread_attr_init(pthread_attr_t* attr) {
    attr->detachstate = PTHREAD_CREATE_JOINABLE;
    return 0;
}

int pthread_attr_destroy(pthread_attr_t* attr) {
    (void)attr;
    return 0;
}

int pthread_attr_setdetachstate(pthread_attr_t* attr, int detachstate) {
    attr->detachstate = detachstate;
    return 0;
}

int pthread_create(pthread_t* thread, const pthread_attr_t* attr, void* (*start_routine)(void*), void* arg) {
    struct cn1_thread_start* s;
    uintptr_t h;
    unsigned tid = 0;
    s = (struct cn1_thread_start*)malloc(sizeof(struct cn1_thread_start));
    if (s == NULL) {
        return EAGAIN;
    }
    s->start = start_routine;
    s->arg = arg;
    /* The ParparVM clean target generates large per-method C stack frames, so
     * deep Codename One paint/layout recursion (complex forms, nested containers,
     * text wrapping in ChatView/TextArea) overflows the Win32 default 1MB thread
     * stack -> access violation. Reserve a generous 16MB stack for spawned
     * threads (notably the EDT, which performs the rendering). */
    h = _beginthreadex(NULL, (unsigned)(16 * 1024 * 1024), cn1_thread_trampoline, s, 0, &tid);
    if (h == 0) {
        free(s);
        return EAGAIN;
    }
    thread->handle = (void*)h;
    thread->id = tid;
    if (attr != NULL && attr->detachstate == PTHREAD_CREATE_DETACHED) {
        CloseHandle((HANDLE)h);
        thread->handle = NULL;
    }
    return 0;
}

int pthread_detach(pthread_t thread) {
    /* joins are unsupported in this shim anyway; detaching = releasing the
       handle so the kernel object dies with the thread (GC mark workers) */
    if (thread.handle != NULL && thread.handle != GetCurrentThread()) {
        CloseHandle((HANDLE)thread.handle);
    }
    return 0;
}

pthread_t pthread_self(void) {
    pthread_t t;
    t.handle = GetCurrentThread(); /* pseudo-handle, valid for priority calls */
    t.id = GetCurrentThreadId();
    return t;
}

int pthread_getschedparam(pthread_t thread, int* policy, struct sched_param* param) {
    HANDLE h = thread.handle ? (HANDLE)thread.handle : GetCurrentThread();
    if (policy != NULL) {
        *policy = SCHED_OTHER;
    }
    if (param != NULL) {
        param->sched_priority = GetThreadPriority(h);
    }
    return 0;
}

int pthread_setschedparam(pthread_t thread, int policy, const struct sched_param* param) {
    HANDLE h = thread.handle ? (HANDLE)thread.handle : GetCurrentThread();
    (void)policy;
    if (param != NULL) {
        SetThreadPriority(h, param->sched_priority);
    }
    return 0;
}

/* --- <unistd.h> / <sys/time.h> replacements --- */
/* PRECISE SHORT SLEEPS. Sleep() takes whole milliseconds and wakes on the system timer
   tick, 15.6ms by default, so the runtime's usleep(50) -- the collector handshake's
   backoff -- and usleep(1000) -- a pacing park -- each cost up to ~15ms here against 50us
   and 1ms on POSIX. With the collector marking serially on this platform that was the
   dominant Windows cost: emulating it on Linux made objectAllocation 3.4x slower per
   repetition. A high-resolution waitable timer (Windows 10 1803+) sleeps for the
   microseconds asked; where it is unavailable, a wait under 2ms yields against the
   monotonic clock instead of sleeping a whole tick. Longer waits keep Sleep(). */
#ifndef CREATE_WAITABLE_TIMER_HIGH_RESOLUTION
#define CREATE_WAITABLE_TIMER_HIGH_RESOLUTION 0x00000002
#endif

/* One timer per thread, created on first use and closed when the thread exits. The
   fiber-local slot's destructor is what closes it, so a thread that sleeps once does not
   leak a handle. */
static DWORD cn1_sleep_timer_slot = FLS_OUT_OF_INDEXES;
static LONG cn1_sleep_timer_slot_state = 0;   /* 0 = not tried, 1 = trying, 2 = ready */

static void WINAPI cn1_close_sleep_timer(void* handle) {
    if (handle != NULL && handle != INVALID_HANDLE_VALUE) {
        CloseHandle((HANDLE)handle);
    }
}

static HANDLE cn1_sleep_timer(void) {
    if (InterlockedCompareExchange(&cn1_sleep_timer_slot_state, 1, 0) == 0) {
        cn1_sleep_timer_slot = FlsAlloc(cn1_close_sleep_timer);
        InterlockedExchange(&cn1_sleep_timer_slot_state, 2);
    }
    while (InterlockedCompareExchange(&cn1_sleep_timer_slot_state, 2, 2) != 2) {
        SwitchToThread();
    }
    if (cn1_sleep_timer_slot == FLS_OUT_OF_INDEXES) {
        return NULL;
    }
    HANDLE timer = (HANDLE)FlsGetValue(cn1_sleep_timer_slot);
    if (timer == NULL) {
        timer = CreateWaitableTimerExW(NULL, NULL, CREATE_WAITABLE_TIMER_HIGH_RESOLUTION,
                                       TIMER_ALL_ACCESS);
        /* INVALID_HANDLE_VALUE records "not supported here" so it is not retried. */
        FlsSetValue(cn1_sleep_timer_slot, timer != NULL ? (void*)timer : INVALID_HANDLE_VALUE);
    }
    return timer == INVALID_HANDLE_VALUE ? NULL : timer;
}

int usleep(unsigned int usec) {
    if (usec == 0) {
        /* A yield, not a zero-length sleep: see sched_yield. */
        SwitchToThread();
        return 0;
    }
    HANDLE timer = cn1_sleep_timer();
    if (timer != NULL) {
        LARGE_INTEGER due;
        due.QuadPart = -(LONGLONG)usec * 10;   /* relative, in 100ns units */
        if (SetWaitableTimer(timer, &due, 0, NULL, NULL, FALSE)) {
            WaitForSingleObject(timer, INFINITE);
            return 0;
        }
    }
    if (usec < 2000) {
        long long end = cn1_monotonic_micros() + (long long)usec;
        while (cn1_monotonic_micros() < end) {
            SwitchToThread();
        }
        return 0;
    }
    Sleep((DWORD)((usec + 999) / 1000));
    return 0;
}

/* A YIELD THAT CAN REACH A LOWER-PRIORITY THREAD. Sleep(0) gives the processor only to
   a ready thread of EQUAL OR HIGHER priority, and the collector runs one step below the
   mutators (it lowers its own priority when it starts). So a mutator spin-yielding while
   it waits for the collector never let the collector run: with the process on one core
   it could only progress when Windows' starvation boost fired, every few seconds, and a
   Bench workload the other platforms finish in a second ran past a 900-second limit.
   SwitchToThread yields to any thread ready on this processor, whatever its priority. */
int sched_yield(void) {
    SwitchToThread();
    return 0;
}

long long cn1_monotonic_micros(void) {
    /* QPC is Win32's monotonic clock. The divide is split so ticks * 1e6
       cannot overflow 64 bits at multi-GHz tick rates over long uptimes.
       No cached static for the frequency: QueryPerformanceFrequency is a
       cheap userspace read of a boot constant, and a lazily-written shared
       static would be a formal C data race across concurrent sleepers. */
    LARGE_INTEGER freq;
    LARGE_INTEGER count;
    QueryPerformanceFrequency(&freq);
    QueryPerformanceCounter(&count);
    return (count.QuadPart / freq.QuadPart) * 1000000LL
         + ((count.QuadPart % freq.QuadPart) * 1000000LL) / freq.QuadPart;
}

long long cn1_win_available_memory(void) {
    MEMORYSTATUSEX status;
    status.dwLength = sizeof(status);
    if (!GlobalMemoryStatusEx(&status)) {
        return 0;
    }
    return (long long) status.ullAvailPhys;
}

int cn1_win_cpu_count(void) {
#if defined(WINAPI_FAMILY) && (WINAPI_FAMILY == WINAPI_FAMILY_APP)
    /* GetActiveProcessorCount is desktop only. A UWP app (the Xbox target) is
     * never spread over processor groups, so the system info count is the same
     * number there. */
    SYSTEM_INFO info;
    GetNativeSystemInfo(&info);
    return (int) info.dwNumberOfProcessors;
#else
    return (int) GetActiveProcessorCount(ALL_PROCESSOR_GROUPS);
#endif
}

void cn1_win_current_stack_limits(void** low, void** high) {
    ULONG_PTR lo = 0, hi = 0;
    GetCurrentThreadStackLimits(&lo, &hi);
    *low = (void*)lo;
    *high = (void*)hi;
}

void* cn1_win_suspend_capture(unsigned long threadId, void** handleOut, char* regs,
                              size_t cap, size_t* lenOut) {
    HANDLE h;
    CONTEXT ctx;
    void* sp;
    size_t len;
    *handleOut = NULL;
    *lenOut = 0;
    h = OpenThread(THREAD_SUSPEND_RESUME | THREAD_GET_CONTEXT | THREAD_QUERY_INFORMATION,
                   FALSE, (DWORD)threadId);
    if (h == NULL) {
        return 0;
    }
    if (SuspendThread(h) == (DWORD)-1) {
        CloseHandle(h);
        return 0;
    }
    /* SuspendThread only REQUESTS the suspension; GetThreadContext does not return until
       the thread has actually stopped, which is what makes the registers read here the
       ones it is frozen with. */
    memset(&ctx, 0, sizeof(ctx));
    ctx.ContextFlags = CONTEXT_INTEGER | CONTEXT_CONTROL;
    if (!GetThreadContext(h, &ctx)) {
        ResumeThread(h);
        CloseHandle(h);
        return 0;
    }
#if defined(_M_ARM64) || defined(__aarch64__)
    sp = (void*)ctx.Sp;
#else
    sp = (void*)ctx.Rsp;
#endif
    len = sizeof(ctx) < cap ? sizeof(ctx) : cap;
    memcpy(regs, &ctx, len);
    *lenOut = len;
    *handleOut = (void*)h;
    return sp;
}

void cn1_win_resume_thread(void* handle) {
    if (handle != NULL) {
        ResumeThread((HANDLE)handle);
        CloseHandle((HANDLE)handle);
    }
}

int gettimeofday(struct timeval* tv, void* tz) {
    FILETIME ft;
    ULARGE_INTEGER li;
    unsigned long long t;
    (void)tz;
    GetSystemTimePreciseAsFileTime(&ft); /* 100ns ticks since 1601-01-01 */
    li.LowPart = ft.dwLowDateTime;
    li.HighPart = ft.dwHighDateTime;
    t = li.QuadPart - 116444736000000000ULL; /* shift to the Unix epoch */
    tv->tv_sec = (long)(t / 10000000ULL);
    tv->tv_usec = (long)((t % 10000000ULL) / 10);
    return 0;
}

/*
 * IANA time zone offsets.
 *
 * The Microsoft C runtime only understands the "EST5EDT" form of TZ, not an
 * IANA identifier, and its struct tm carries no GMT offset at all -- so the
 * POSIX path the runtime uses elsewhere reports zero for every named zone.
 * Windows ships ICU as icu.dll (Windows 10 1703 and later), whose calendar
 * speaks IANA identifiers directly and knows the daylight rules for the
 * instant being asked about.
 *
 * ICU is resolved at runtime rather than linked: the clean target builds
 * against a minimal SDK layout that need not carry icu.lib or <icu.h>, and a
 * host without ICU degrades to the caller's fallback instead of failing to
 * load. The two enum values used here are fixed by ICU's stable C API --
 * UCAL_GREGORIAN, and the ZONE_OFFSET / DST_OFFSET calendar fields.
 */
#define CN1_UCAL_GREGORIAN 1
#define CN1_UCAL_ZONE_OFFSET 15
#define CN1_UCAL_DST_OFFSET 16

typedef void* CN1UCalendar;

static CN1UCalendar (__cdecl *cn1_ucal_open)(const WCHAR*, int32_t, const char*, int32_t, int32_t*);
static void (__cdecl *cn1_ucal_setMillis)(CN1UCalendar, double, int32_t*);
static int32_t (__cdecl *cn1_ucal_get)(const CN1UCalendar, int32_t, int32_t*);
static void (__cdecl *cn1_ucal_close)(CN1UCalendar);
static int cn1IcuResolved;
/* Resolution runs under a lock, and cn1IcuResolved is written only once the
 * function pointers are in place. Publishing "in progress" first, as a plain
 * flag test would, lets a second thread asking for a zone at startup see a
 * nonzero value, conclude ICU is unavailable and fall through to the CRT --
 * which cannot read IANA identifiers, so that one query intermittently
 * answers UTC. */
static SRWLOCK cn1IcuLock = SRWLOCK_INIT;

static int cn1IcuAvailable(void) {
    int resolved;
    AcquireSRWLockExclusive(&cn1IcuLock);
    if (cn1IcuResolved == 0) {
        HMODULE icu = LoadLibraryA("icu.dll");
        int ok = 0;
        if (icu != NULL) {
            cn1_ucal_open = (CN1UCalendar (__cdecl *)(const WCHAR*, int32_t, const char*, int32_t, int32_t*))
                    GetProcAddress(icu, "ucal_open");
            cn1_ucal_setMillis = (void (__cdecl *)(CN1UCalendar, double, int32_t*))
                    GetProcAddress(icu, "ucal_setMillis");
            cn1_ucal_get = (int32_t (__cdecl *)(const CN1UCalendar, int32_t, int32_t*))
                    GetProcAddress(icu, "ucal_get");
            cn1_ucal_close = (void (__cdecl *)(CN1UCalendar)) GetProcAddress(icu, "ucal_close");
            ok = cn1_ucal_open != 0 && cn1_ucal_setMillis != 0
                    && cn1_ucal_get != 0 && cn1_ucal_close != 0;
        }
        cn1IcuResolved = ok ? 1 : -1;
    }
    resolved = cn1IcuResolved;
    ReleaseSRWLockExclusive(&cn1IcuLock);
    return resolved > 0;
}

int cn1_win_zone_offset_millis(const char* zoneId, long long millis, int* offsetOut,
                               int* dstOut, int* rawOut) {
    WCHAR zone[128];
    CN1UCalendar cal;
    int32_t status = 0;
    int32_t zoneOffset, dstOffset;
    if (zoneId == 0 || zoneId[0] == 0 || !cn1IcuAvailable()) {
        return 0;
    }
    if (MultiByteToWideChar(CP_UTF8, 0, zoneId, -1, zone,
                            (int) (sizeof(zone) / sizeof(zone[0]))) == 0) {
        return 0;
    }
    cal = cn1_ucal_open(zone, -1, "en_US", CN1_UCAL_GREGORIAN, &status);
    if (status > 0 || cal == 0) {
        return 0;
    }
    cn1_ucal_setMillis(cal, (double) millis, &status);
    zoneOffset = cn1_ucal_get(cal, CN1_UCAL_ZONE_OFFSET, &status);
    dstOffset = cn1_ucal_get(cal, CN1_UCAL_DST_OFFSET, &status);
    cn1_ucal_close(cal);
    if (status > 0) {
        return 0;
    }
    if (offsetOut != 0) {
        *offsetOut = (int) (zoneOffset + dstOffset);
    }
    if (dstOut != 0) {
        *dstOut = dstOffset != 0;
    }
    if (rawOut != 0) {
        /* UCAL_ZONE_OFFSET is the standard-time offset on its own; the daylight
         * adjustment is the separate UCAL_DST_OFFSET field. */
        *rawOut = (int) zoneOffset;
    }
    return 1;
}

FILE* cn1_win_fopen_utf8(const char* path, const char* mode) {
    wchar_t wmode[8];
    wchar_t* wide;
    wchar_t* full;
    wchar_t* target;
    DWORD fullLen;
    int wideLen;
    int i;
    FILE* f;
    for(i = 0; mode[i] != 0 && i < 7; i++) {
        wmode[i] = (wchar_t)(unsigned char)mode[i];
    }
    wmode[i] = 0;
    wideLen = MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, path, -1, NULL, 0);
    if(wideLen <= 0) {
        errno = EINVAL;
        return NULL;
    }
    wide = (wchar_t*)malloc(sizeof(wchar_t) * (size_t)wideLen);
    if(wide == NULL) {
        errno = ENOMEM;
        return NULL;
    }
    MultiByteToWideChar(CP_UTF8, 0, path, -1, wide, wideLen);
    /* Already prefixed, or short enough for the classic API: as given. */
    if(wideLen - 1 < MAX_PATH - 12 || wcsncmp(wide, L"\\\\?\\", 4) == 0) {
        f = _wfopen(wide, wmode);
        free(wide);
        return f;
    }
    fullLen = GetFullPathNameW(wide, 0, NULL, NULL);
    if(fullLen == 0) {
        f = _wfopen(wide, wmode);
        free(wide);
        return f;
    }
    /* Room for \\?\ or \\?\UNC\ in front of the resolved path. */
    full = (wchar_t*)malloc(sizeof(wchar_t) * ((size_t)fullLen + 8));
    if(full == NULL) {
        free(wide);
        errno = ENOMEM;
        return NULL;
    }
    target = full + 8;
    if(GetFullPathNameW(wide, fullLen, target, NULL) == 0) {
        f = _wfopen(wide, wmode);
        free(full);
        free(wide);
        return f;
    }
    if(target[0] == L'\\' && target[1] == L'\\') {
        /* \\server\share\x becomes \\?\UNC\server\share\x */
        target += 2;
        target -= 8;
        memcpy(target, L"\\\\?\\UNC\\", 8 * sizeof(wchar_t));
    } else {
        target -= 4;
        memcpy(target, L"\\\\?\\", 4 * sizeof(wchar_t));
    }
    f = _wfopen(target, wmode);
    free(full);
    free(wide);
    return f;
}

/* java.net.InetAddress lookup: every IPv4/IPv6 address of host, handed to add. */
void cn1_win_resolve(const char* host, void (*add)(void* ctx, const unsigned char* addr, int len),
                     void* ctx) {
    static volatile LONG wsaStarted;
    struct addrinfo hints;
    struct addrinfo* res = NULL;
    struct addrinfo* it;
    if(!wsaStarted) {
        WSADATA wsa;
        /* Racing first lookups may each start Winsock; WSAStartup is reference
           counted, so an extra start is harmless. */
        if(WSAStartup(MAKEWORD(2, 2), &wsa) == 0) {
            InterlockedExchange(&wsaStarted, 1);
        }
    }
    memset(&hints, 0, sizeof(hints));
    hints.ai_family = AF_UNSPEC;
    hints.ai_socktype = SOCK_STREAM;
    if(getaddrinfo(host, NULL, &hints, &res) != 0) {
        return;
    }
    for(it = res ; it != NULL ; it = it->ai_next) {
        if(it->ai_family == AF_INET) {
            add(ctx, (const unsigned char*)&((struct sockaddr_in*)it->ai_addr)->sin_addr, 4);
        } else if(it->ai_family == AF_INET6) {
            add(ctx, (const unsigned char*)&((struct sockaddr_in6*)it->ai_addr)->sin6_addr, 16);
        }
    }
    freeaddrinfo(res);
}

#endif /* _WIN32 */
