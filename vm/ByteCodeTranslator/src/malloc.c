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
 */

#include "rpmalloc.h"

//This file provides overrides for the standard library malloc style entry points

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

#ifdef _WIN32

#include <windows.h>

static size_t page_size;
static int is_initialized;

static void
initializer(void) {
	if (!is_initialized) {
		is_initialized = 1;
		SYSTEM_INFO system_info;
		memset(&system_info, 0, sizeof(system_info));
		GetSystemInfo(&system_info);
		page_size = system_info.dwPageSize;
		rpmalloc_initialize();
	}
	rpmalloc_thread_initialize();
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
static inline void
initializer(void) {
	if (__builtin_expect(!rpmalloc_is_thread_initialized(), 0)) {
		pthread_once(&init_once, global_initialize);
		rpmalloc_thread_initialize();
		pthread_setspecific(destructor_key, (void*)1);
	}
}

#endif

void*
calloc(size_t count, size_t size) {
	initializer();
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
	initializer();
	return rpmalloc(size);
}

void*
realloc(void* ptr, size_t size) {
	initializer();
	return rprealloc(ptr, size);
}

// Through rpaligned_alloc, never an offset into a larger block: rpmalloc finds a
// block's header by masking the pointer down to its 64 KiB span, so a pointer moved
// past the block's start is freed against whatever bytes sit at that boundary.
void*
valloc(size_t size) {
	initializer();
	if (!size)
		size = page_size;
	return rpaligned_alloc(page_size, size);
}

void*
pvalloc(size_t size) {
	initializer();
	if (size % page_size)
		size = (1 + (size / page_size)) * page_size;
	return valloc(size);
}

void*
aligned_alloc(size_t alignment, size_t size) {
	initializer();
	return rpaligned_alloc(alignment, size);
}

void*
memalign(size_t alignment, size_t size) {
	initializer();
	return rpmemalign(alignment, size);
}

int
posix_memalign(void** memptr, size_t alignment, size_t size) {
	initializer();
	return rpposix_memalign(memptr, alignment, size);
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