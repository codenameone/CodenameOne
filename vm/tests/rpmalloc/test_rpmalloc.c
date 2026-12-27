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
/* Blocks are allocated on one thread, checked and freed on another, while threads come and
 * go and the trim runs, which is what a ParparVM process does to its allocator. Every block
 * is filled with its own pattern, so memory handed out twice or unmapped under a live block
 * is seen. Then everything is freed, and what the process still holds is measured: upstream
 * kept every span another thread had freed, 250 MB here.
 *
 *     test_rpmalloc [seconds [threads]]        RpmallocTest runs it */
#include "rpmalloc.h"
#include <pthread.h>
#include <stdatomic.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

#define SLOTS 1024
struct block { size_t size; uint64_t tag; };
static _Atomic(struct block*) slots[SLOTS];
static _Atomic int done;
static _Atomic long allocs, frees, bad, threads;

static uint32_t next(uint32_t* s) { *s ^= *s << 13; *s ^= *s >> 17; *s ^= *s << 5; return *s; }

static size_t pick(uint32_t* s) {
    uint32_t r = next(s) % 100;
    if(r < 50) return sizeof(struct block) + next(s) % 2000;
    if(r < 75) return 2000 + next(s) % 60000;
    if(r < 98) return 60000 + next(s) % 900000;
    return 4200000 + next(s) % 600000;
}
/* The words of a block a check reads: its ends and one in each 4 KB. */
static void words(struct block* b, int write) {
    uint64_t* w = (uint64_t*)b;
    size_t n = b->size / 8, i;
    for(i = 2 ; i < n ; i += (i + 512 < n || i == n - 1) ? 512 : n - 1 - i) {
        if(write) w[i] = b->tag ^ i;
        else if(w[i] != (b->tag ^ i)) { atomic_fetch_add(&bad, 1); return; }
        if(i == n - 1) break;
    }
}
static void release(struct block* b) {
    if(b == 0) return;
    words(b, 0);
    atomic_fetch_add(&frees, 1);
    rpfree(b);
}
static void* allocator(void* arg) {
    uint32_t s = (uint32_t)(uintptr_t)arg * 2654435761u | 1;
    int i, count = 200 + next(&s) % 3000;
    rpmalloc_thread_initialize();
    for(i = 0 ; i < count && !atomic_load(&done) ; i++) {
        size_t size = pick(&s) & ~(size_t)7;
        struct block* b = rpmalloc(size);
        if(b == 0) { atomic_fetch_add(&bad, 1); break; }
        b->size = size; b->tag = ((uint64_t)next(&s) << 32) | (uint32_t)i;
        words(b, 1);
        atomic_fetch_add(&allocs, 1);
        release(atomic_exchange(&slots[next(&s) % SLOTS], b));
    }
    rpmalloc_thread_finalize(1);
    return 0;
}
static void* collector(void* arg) {
    uint32_t s = 77; (void)arg;
    rpmalloc_thread_initialize();
    while(!atomic_load(&done)) {
        int i;
        for(i = 0 ; i < 1500 ; i++) release(atomic_exchange(&slots[next(&s) % SLOTS], 0));
        rpmalloc_trim();
    }
    rpmalloc_thread_finalize(1);
    return 0;
}
static void* spawner(void* arg) {
    uintptr_t n = (uintptr_t)arg;
    while(!atomic_load(&done)) {
        pthread_t t;
        if(pthread_create(&t, 0, allocator, (void*)(n += 16)) != 0) { atomic_fetch_add(&bad, 1); break; }
        atomic_fetch_add(&threads, 1);
        pthread_join(t, 0);
    }
    return 0;
}
static long residentKb(void) {
    long pages = 0, all = 0; FILE* f = fopen("/proc/self/statm", "r");
    if(f == 0) return -1;
    if(fscanf(f, "%ld %ld", &all, &pages) != 2) pages = 0;
    fclose(f);
    return pages * (sysconf(_SC_PAGESIZE) / 1024);
}
int main(int argc, char** argv) {
    int seconds = argc > 1 ? atoi(argv[1]) : 10, spawners = argc > 2 ? atoi(argv[2]) : 8, i;
    pthread_t t[64], c[2];
    long loaded;
    if(spawners < 1 || spawners > 64) { fprintf(stderr, "1 to 64 threads\n"); return 2; }
    rpmalloc_initialize();
    for(i = 0 ; i < 2 ; i++) pthread_create(&c[i], 0, collector, 0);
    for(i = 0 ; i < spawners ; i++) pthread_create(&t[i], 0, spawner, (void*)(uintptr_t)(i + 1));
    sleep(seconds);
    atomic_store(&done, 1);
    for(i = 0 ; i < spawners ; i++) pthread_join(t[i], 0);
    for(i = 0 ; i < 2 ; i++) pthread_join(c[i], 0);
    loaded = residentKb();
    for(i = 0 ; i < SLOTS ; i++) release(atomic_exchange(&slots[i], 0));
    for(i = 0 ; i < 40 ; i++) rpmalloc_trim();
    printf("allocs=%ld frees=%ld threads=%ld bad=%ld loadedKb=%ld idleKb=%ld\n", atomic_load(&allocs),
           atomic_load(&frees), atomic_load(&threads), atomic_load(&bad), loaded, residentKb());
    return atomic_load(&bad) != 0 || atomic_load(&allocs) != atomic_load(&frees);
}
