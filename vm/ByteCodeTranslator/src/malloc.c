/* malloc.c  -  Memory allocator  -  Public Domain  -  2016 Mattias Jansson / Rampant Pixels
 *
 * This library provides a cross-platform lock free thread caching malloc implementation in C11.
 * The latest source code is always available at
 *
 * https://github.com/rampantpixels/rpmalloc
 *
 * This library is put in the public domain; you can redistribute it and/or modify it without any restrictions.
 *
 * Modified for Codename One's ParparVM: this file is rewritten from rpmalloc's malloc.c
 * to bind the allocator to the VM's thread start and exit. The notice above is kept as
 * the original carries it.
 *
 * rpmalloc.c and rpmalloc.h are rpmalloc 1.4.5 changed for a VM whose collector thread
 * frees nearly every block; the head of rpmalloc.c lists the changes. What this file never
 * calls -- rpmalloc_finalize off Windows, rpmalloc_thread_collect, the GROW_OR_FAIL realloc
 * flag, statistics -- is as upstream left it. What this file DOES rely on
 * is enforced here, at the entry points: allocation on a thread whose heap could
 * not be created answers ENOMEM, and alignments rpmalloc cannot honour (not a
 * power of two, or its 64 KiB span size and up, including valloc on a 64 KiB
 * page kernel) answer EINVAL before rpmalloc sees them.
 *
 */

#include "rpmalloc.h"

//This file provides overrides for the standard library malloc style entry points

// Defined in cn1_globals.m, which calls it at the end of every collection.
extern void (*cn1AllocatorTrimHook)(void);

extern void*
malloc(size_t size);

extern void*
calloc(size_t count, size_t size);

extern void *
realloc(void* ptr, size_t size);

extern void*
valloc(size_t size);

extern void*
pvalloc(size_t size);

extern void*
aligned_alloc(size_t alignment, size_t size);

extern void*
memalign(size_t alignment, size_t size);

extern int
posix_memalign(void** memptr, size_t alignment, size_t size);

extern void
free(void* ptr);

extern void
cfree(void* ptr);

extern size_t
malloc_usable_size(void* ptr);

extern size_t
malloc_size(void* ptr);

#include <errno.h>
// rpmalloc cannot align to its 64 KiB span or more: the span header would push the
// block past the boundary free() masks down to. Its page-size fast path does not
// check that, so on a kernel with 64 KiB pages valloc would hand out a pointer into
// the next span. Refuse such alignments up front, as POSIX allows (EINVAL).
#define CN1_RP_MAX_ALIGNMENT ((size_t)65536)

#include <stdint.h>
// rpmalloc's own size arithmetic is unchecked unless it is built with validation on:
// calloc's count * size, and the aligned path's size + alignment padding, wrap and
// hand back a small block. These answer whether a request is safe to pass on. The
// slack covers the alignment and the span header the aligned path adds.
static inline int
cn1_rp_aligned_size_ok(size_t alignment, size_t size) {
	return size <= SIZE_MAX - alignment - 2 * CN1_RP_MAX_ALIGNMENT;
}
// A valid alignment for aligned_alloc and memalign: a power of two below the span.
static inline int
cn1_rp_alignment_ok(size_t alignment) {
	return alignment != 0 && (alignment & (alignment - 1)) == 0 && alignment < CN1_RP_MAX_ALIGNMENT;
}

#ifdef _WIN32

#include <windows.h>

static size_t page_size;
static int is_initialized;

static int
initializer(void) {
	if (!is_initialized) {
		is_initialized = 1;
		SYSTEM_INFO system_info;
		memset(&system_info, 0, sizeof(system_info));
		GetSystemInfo(&system_info);
		page_size = system_info.dwPageSize;
		rpmalloc_initialize();
		cn1AllocatorTrimHook = rpmalloc_trim;
	}
	rpmalloc_thread_initialize();
	if (!rpmalloc_is_thread_initialized()) {
		errno = ENOMEM;
		return 0;
	}
	return 1;
}

static void
finalizer(void) {
	rpmalloc_thread_finalize(1);
	if (is_initialized) {
		is_initialized = 0;
		rpmalloc_finalize();
	}
}

//TODO: Injection from rpmalloc compiled as DLL not yet implemented

#else

#include <pthread.h>
#include <stdlib.h>
#include <errno.h>
#include <stdint.h>
#include <unistd.h>

static size_t page_size;
static pthread_key_t destructor_key;
static pthread_once_t init_once = PTHREAD_ONCE_INIT;

static void
thread_destructor(void* value) {
	(void)value;
	rpmalloc_thread_finalize(1);
}

static void
global_initialize(void) {
	page_size = (size_t)sysconf(_SC_PAGESIZE);
	rpmalloc_initialize();
	cn1AllocatorTrimHook = rpmalloc_trim;
	pthread_key_create(&destructor_key, thread_destructor);
}

// LAZY, PER THREAD, ON FIRST USE. This used to interpose pthread_create (dlsym with
// RTLD_NEXT) and initialise each thread in a trampoline. In a static binary -- every
// Codename One backend built for Linux -- there is no "next" pthread_create, dlsym
// answered NULL and the first thread the runtime started jumped to address zero. It
// also missed threads it did not create, and free() silently dropped any pointer a
// not-yet-initialised thread released. Now every entry point initialises its own
// thread on first use, which covers the GC thread, the backend's host threads (a
// virtual thread never switches inside malloc, so its host's heap is the right one)
// and anything else, whoever created it. The key's destructor hands a finished
// thread's heap back for reuse; nothing is finalised at process exit, since atexit
// handlers and still-running threads keep allocating then.
// Answers 0 when this thread still has no heap: rpmalloc_thread_initialize returns
// without one when the first mapping for it fails, and an allocation on a null heap
// dereferences it. The allocating entry points then report ENOMEM instead.
static inline int
initializer(void) {
	if (__builtin_expect(!rpmalloc_is_thread_initialized(), 0)) {
		pthread_once(&init_once, global_initialize);
		rpmalloc_thread_initialize();
		if (!rpmalloc_is_thread_initialized()) {
			errno = ENOMEM;
			return 0;
		}
		pthread_setspecific(destructor_key, (void*)1);
	}
	return 1;
}


#endif

void*
calloc(size_t count, size_t size) {
	if (!initializer())
		return 0;
	if (size != 0 && count > SIZE_MAX / size) {
		errno = ENOMEM;
		return 0;
	}
	return rpcalloc(count, size);
}

// No initializer() here. rpfree works from the block's own span and its heap's owner,
// never the caller's heap: a block from another (or an orphaned) heap is deferred to
// it. Initialising would re-create a heap for a thread that is exiting -- a TLS
// destructor that runs after ours and frees something got a fresh heap, which re-armed
// the key, and a heap re-created on the last destructor pass was never returned. A
// non-null pointer also means something was allocated, so the global state is set up.
// An exiting thread that ALLOCATES still gets a heap, and the re-armed key finalises
// it on the next destructor pass.
void
free(void* ptr) {
	if (!ptr)
		return;
	rpfree(ptr);
}

void
cfree(void* ptr) {
	free(ptr);
}

void*
malloc(size_t size) {
	if (!initializer())
		return 0;
	return rpmalloc(size);
}

void*
realloc(void* ptr, size_t size) {
	if (!initializer())
		return 0;
	return rprealloc(ptr, size);
}

// Through rpaligned_alloc, never an offset into a larger block: rpmalloc finds a
// block's header by masking the pointer down to its 64 KiB span, so a pointer moved
// past the block's start is freed against whatever bytes sit at that boundary.
void*
valloc(size_t size) {
	if (!initializer())
		return 0;
	if (page_size >= CN1_RP_MAX_ALIGNMENT) {
		errno = EINVAL;
		return 0;
	}
	if (!size)
		size = page_size;
	if (!cn1_rp_aligned_size_ok(page_size, size)) {
		errno = ENOMEM;
		return 0;
	}
	return rpaligned_alloc(page_size, size);
}

void*
pvalloc(size_t size) {
	if (!initializer())
		return 0;
	if (size % page_size) {
		size_t pad = page_size - (size % page_size);
		if (pad > SIZE_MAX - size) {
			errno = ENOMEM;
			return 0;
		}
		size += pad;
	}
	return valloc(size);
}

void*
aligned_alloc(size_t alignment, size_t size) {
	if (!initializer())
		return 0;
	if (!cn1_rp_alignment_ok(alignment)) {
		errno = EINVAL;
		return 0;
	}
	if (!cn1_rp_aligned_size_ok(alignment, size)) {
		errno = ENOMEM;
		return 0;
	}
	return rpaligned_alloc(alignment, size);
}

void*
memalign(size_t alignment, size_t size) {
	if (!initializer())
		return 0;
	if (!cn1_rp_alignment_ok(alignment)) {
		errno = EINVAL;
		return 0;
	}
	if (!cn1_rp_aligned_size_ok(alignment, size)) {
		errno = ENOMEM;
		return 0;
	}
	return rpmemalign(alignment, size);
}

int
// POSIX: EINVAL unless the alignment is a power of two multiple of sizeof(void*),
// checked here because rpmalloc only validates with its asserts on; and *memptr is
// left untouched on failure.
posix_memalign(void** memptr, size_t alignment, size_t size) {
	if (alignment < sizeof(void*) || (alignment & (alignment - 1)) || alignment >= CN1_RP_MAX_ALIGNMENT)
		return EINVAL;
	if (!cn1_rp_aligned_size_ok(alignment, size))
		return ENOMEM;
	if (!initializer())
		return ENOMEM;
	void* p = rpaligned_alloc(alignment, size);
	if (!p && size)
		return ENOMEM;
	*memptr = p;
	return 0;
}

size_t
malloc_usable_size(void* ptr) {
	if (!ptr)
		return 0;
	initializer();
	return rpmalloc_usable_size(ptr);
}

size_t
malloc_size(void* ptr) {
	return malloc_usable_size(ptr);
}