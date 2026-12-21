/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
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
 *
 * ---------------------------------------------------------------------------
 * Object-reference validation for the on-device debugger.
 *
 * No reference reaching the debugger is trustworthy. The IDE echoes back
 * objectIDs it was handed earlier — which may since have been collected — and
 * a local slot can hold whatever the frame left there on a branch that never
 * ran. Dereferencing one of those crashes the app in the middle of a debugging
 * session, which is the "We had a signal 11" in issue #5333. A debugger is
 * allowed to say "unavailable"; it is not allowed to take the process down.
 *
 * Kept as plain C, separate from cn1_debugger.m, so the policy can be compiled
 * and exercised on a host rather than only on a device.
 * ---------------------------------------------------------------------------
 */

#include "cn1_globals.h"

#ifdef CN1_ON_DEVICE_DEBUG

#include <pthread.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include <mach/mach.h>

#define CN1_CLASS_REG_INITIAL_CAP 2048

static struct clazz** g_classById = NULL;
static int g_classByIdCap = 0;
static pthread_mutex_t g_classRegMutex = PTHREAD_MUTEX_INITIALIZER;

void cn1_debugger_register_class(int classId, struct clazz* cls) {
    if (classId < 0 || cls == NULL) return;
    pthread_mutex_lock(&g_classRegMutex); // cn1-blocking: g_classRegMutex guards the class registry array; holders never wait
    if (classId >= g_classByIdCap) {
        int newCap = g_classByIdCap == 0 ? CN1_CLASS_REG_INITIAL_CAP : g_classByIdCap * 2;
        while (classId >= newCap) newCap *= 2;
        struct clazz** n = (struct clazz**)realloc(g_classById,
                newCap * sizeof(struct clazz*));
        if (!n) { pthread_mutex_unlock(&g_classRegMutex); return; }
        memset(n + g_classByIdCap, 0,
               (newCap - g_classByIdCap) * sizeof(struct clazz*));
        g_classById = n;
        g_classByIdCap = newCap;
    }
    g_classById[classId] = cls;
    pthread_mutex_unlock(&g_classRegMutex);
}

/**
 * The clazz registered under a classId, or null.
 *
 * Exported because the on-device interpreter needs it from another translation
 * unit and with no debugger session attached -- it is how a pushed program's
 * `ldc SomeClass.class` and `instanceof` reach a real clazz. Overrides the weak
 * definition in cn1_reflect.
 */
struct clazz* cn1_reflect_clazz_for(int classId) {
    if (classId < 0) return NULL;
    pthread_mutex_lock(&g_classRegMutex); // cn1-blocking: g_classRegMutex guards the class registry array; holders never wait
    struct clazz* result = classId < g_classByIdCap ? g_classById[classId] : NULL;
    pthread_mutex_unlock(&g_classRegMutex);
    return result;
}

/**
 * Copies len bytes from a possibly-invalid address, returning 0 instead of
 * faulting when the address is not mapped.
 *
 * vm_read_overwrite has the kernel perform the copy, so an unmapped or
 * protected page comes back as a kern_return_t rather than a signal on this
 * thread. The cheap rejections come first — the null page and misaligned
 * pointers cover the overwhelmingly common garbage, which is small integers
 * read out of a slot that actually holds a primitive — so the syscall is only
 * paid for candidates that could plausibly be objects.
 */
int cn1_debugger_safe_read(const void* addr, void* dst, size_t len) {
    if (addr == NULL || dst == NULL || len == 0) return 0;
    uintptr_t a = (uintptr_t)addr;
    if (a < 0x1000) return 0;
    if ((a & (sizeof(void*) - 1)) != 0) return 0;
    vm_size_t got = 0;
    kern_return_t kr = vm_read_overwrite(mach_task_self(),
                                         (vm_address_t)a,
                                         (vm_size_t)len,
                                         (vm_address_t)dst,
                                         &got);
    return kr == KERN_SUCCESS && got == (vm_size_t)len;
}

/** Whether cls is the exact clazz registered for the classId it reports. */
static int cn1_is_registered_class(const struct clazz* cls, int classId) {
    return cls != NULL
        && classId >= 0
        && classId < g_classByIdCap
        && g_classById != NULL
        && g_classById[classId] == cls;
}

/**
 * Returns obj's clazz, or NULL when obj is not a plausible Java object.
 *
 * Reads the class word without dereferencing obj, then requires that word to
 * point at a clazz that identifies itself. A fabricated pointer would have to
 * address readable memory whose first word addresses a readable clazz that
 * agrees with the registry about its own id — which random stack or heap bytes
 * do not.
 *
 * Array classes take the second branch. They are synthesised per dimension and
 * the primitive ones live in the runtime rather than in generated code, so
 * none of them run the registration constructor. An array clazz still names
 * its component type, and that component IS a registered class — which makes
 * the check just as exact without a second registry.
 */
struct clazz* cn1_debugger_class_of(JAVA_OBJECT obj) {
    if (obj == JAVA_NULL) return NULL;
    // A tagged immediate is a value, not an address: valueOf() encodes the value plus a
    // type code in the low three bits on every 64-bit target, which is the shipping iOS
    // shape. It has no header to read, and the alignment rejection below would otherwise
    // discard every boxed value the debugger was asked about. Resolved through CN1_CLASS_OF
    // so a new tagged type needs no edit here -- naming Integer directly was correct only
    // while Integer was the only tagged type, and would have silently reported a Long as an
    // Integer with a garbage value.
    if (CN1_IS_TAGGED(obj)) {
        return CN1_CLASS_OF(obj);
    }
    // The header holds a class INDEX into cn1ClazzById, not a pointer. The object is
    // untrusted, so the index is read safely and bounds-checked before it is used.
    uint16_t classIndex = 0;
    if (!cn1_debugger_safe_read(&obj->__cn1ClassId, &classIndex, sizeof(classIndex))) {
        return NULL;
    }
    // Compared as int: the count can be 65536 (a full 16-bit index space), which a
    // uint16_t cast would turn into 0 and so reject every object.
    if (classIndex == 0 || (int)classIndex >= cn1ClazzByIdCount) return NULL;
    struct clazz* cls = __atomic_load_n(&cn1ClazzById[classIndex], __ATOMIC_RELAXED);
    if (cls == NULL) return NULL;
    // Copied into raw bytes rather than a "struct clazz" local because the
    // struct has const-qualified members, which a local cannot be filled in
    // through.
    _Alignas(struct clazz) unsigned char raw[sizeof(struct clazz)];
    if (!cn1_debugger_safe_read(cls, raw, sizeof(raw))) return NULL;
    const struct clazz* header = (const struct clazz*)raw;
    if (cn1_is_registered_class(cls, header->classId)) {
        return cls;
    }
    if (header->isArray && header->arrayType != NULL) {
        _Alignas(struct clazz) unsigned char componentRaw[sizeof(struct clazz)];
        if (!cn1_debugger_safe_read(header->arrayType, componentRaw, sizeof(componentRaw))) {
            return NULL;
        }
        const struct clazz* component = (const struct clazz*)componentRaw;
        if (cn1_is_registered_class(header->arrayType, component->classId)) {
            return cls;
        }
    }
    return NULL;
}

/**
 * The scalar component of an array class, and how many dimensions deep it is.
 *
 * The runtime gives an array its own synthetic class, which carries no entry
 * in the symbol table -- that table describes the classes the translator
 * compiled, and the array classes are made up as needed. Reporting that
 * synthetic ID to the proxy left it with nothing to resolve, so every array
 * came back as Object[] whatever it held, and a flag saying "this is an array"
 * could not say how deeply.
 *
 * The depth comes from the class's own dimensions field rather than from
 * following arrayType: the generated layout points arrayType straight at the
 * scalar for every depth, so counting hops would call int[][] one-dimensional.
 * A chain is still walked if one ever appears, since a layout that nests is
 * cheap to tolerate and reading the target's memory is not something to make
 * assumptions about.
 */
struct clazz* cn1_debugger_array_component(struct clazz* arrayClass, int* dimsOut) {
    _Alignas(struct clazz) unsigned char raw[sizeof(struct clazz)];
    if (!cn1_debugger_safe_read(arrayClass, raw, sizeof(raw))) return NULL;
    const struct clazz* header = (const struct clazz*)raw;
    if (!header->isArray || header->arrayType == NULL) return NULL;

    int declared = header->dimensions;
    struct clazz* at = header->arrayType;
    /* Bounded rather than open: the chain is read out of the target's memory
     * and a corrupt arrayType must not spin here. */
    for (int hop = 1; hop <= 16 && at != NULL; hop++) {
        _Alignas(struct clazz) unsigned char componentRaw[sizeof(struct clazz)];
        if (!cn1_debugger_safe_read(at, componentRaw, sizeof(componentRaw))) return NULL;
        const struct clazz* component = (const struct clazz*)componentRaw;
        if (!component->isArray) {
            if (!cn1_is_registered_class(at, component->classId)) return NULL;
            /* Whichever is deeper. The generated layout declares the real
             * depth and reaches the scalar in one hop, so declared wins there;
             * the hop count only stands in for a nested layout that declares
             * nothing. */
            int dims = declared > hop ? declared : hop;
            if (dimsOut != NULL) *dimsOut = dims;
            return at;
        }
        at = component->arrayType;
    }
    return NULL;
}

int cn1_debugger_is_valid_object(JAVA_OBJECT obj) {
    return cn1_debugger_class_of(obj) != NULL;
}

/**
 * Whether a reference is a tagged immediate of ANY boxed type rather than a heap
 * object. An immediate has no object header, so no caller may compute a field
 * address from one.
 */
int cn1_debugger_is_tagged_value(JAVA_OBJECT obj) {
    return obj != JAVA_NULL && CN1_IS_TAGGED(obj);
}

/**
 * The value carried by a tagged INTEGER specifically. Returns 0 for a tagged value
 * of any other type, so a caller wanting the general case must use
 * {@code cn1_debugger_tagged_value} instead of assuming a tagged reference is an int.
 */
JAVA_INT cn1_debugger_tagged_int_value(JAVA_OBJECT obj) {
#if CN1_TAGGED_ACTIVE
    return CN1_TAG_CODE(obj) == CN1_TAG_INTEGER ? CN1_UNTAG_INT(obj) : 0;
#else
    // Tagged values are compiled out on 32-bit targets and under
    // -DCN1_DISABLE_TAGGED_INT, which also leaves CN1_UNTAG_INT undefined.
    // Every reference is then a real object and no caller reaches this.
    (void)obj;
    return 0;
#endif
}

/**
 * Decodes any tagged immediate into a JDWP-style type character and a 64-bit payload,
 * so the wire protocol can serve the single field each boxed type models without ever
 * dereferencing the reference. Floating point payloads are the IEEE bit patterns, which
 * is what the wire format carries. Returns 0 if obj is not a tagged immediate.
 */
int cn1_debugger_tagged_value(JAVA_OBJECT obj, char* typeChar, uint64_t* value) {
#if CN1_TAGGED_ACTIVE
    switch (CN1_TAG_CODE(obj)) {
        case CN1_TAG_INTEGER:
            *typeChar = 'I'; *value = (uint64_t)(uint32_t)CN1_UNTAG_INT(obj); return 1;
        case CN1_TAG_LONG:
            *typeChar = 'J'; *value = (uint64_t)CN1_UNTAG_LONG(obj); return 1;
        case CN1_TAG_DOUBLE:
            *typeChar = 'D'; *value = CN1_UNTAG_DOUBLE_BITS(obj); return 1;
        case CN1_TAG_FLOAT:
            *typeChar = 'F'; *value = (uint64_t)CN1_UNTAG_FLOAT_BITS(obj); return 1;
        case CN1_TAG_CHARACTER:
            *typeChar = 'C'; *value = (uint64_t)(uint32_t)CN1_UNTAG_CHAR(obj); return 1;
        case CN1_TAG_SHORT:
            *typeChar = 'S'; *value = (uint64_t)(uint32_t)CN1_UNTAG_SHORT(obj); return 1;
        default:
            return 0;
    }
#else
    (void)obj; (void)typeChar; (void)value;
    return 0;
#endif
}


/* --------------------------------------------------------------------- */
/* Object ids the debugger has handed out, and the GC roots that keep     */
/* them valid.                                                            */
/*                                                                        */
/* A registered class word proves a pointer LOOKS like an object of a     */
/* known class. It does not prove the allocation is live: full-page BiBOP */
/* reclamation resets the page cursor without clearing class words, and a */
/* legacy object goes to free() with its header intact. Validation alone  */
/* would therefore accept a collected object and the IDE's next field or  */
/* array read would touch freed memory.                                   */
/*                                                                        */
/* So this table is not only a record of what was issued, it is a root    */
/* set: cn1_debugger_mark_issued_roots is called from the collector's     */
/* root pass and marks every entry. An object stays alive for exactly as  */
/* long as an id for it can come back from the IDE, which turns the       */
/* membership check below from a heuristic into a guarantee.              */
/*                                                                        */
/* The roots are released, not permanent. Each entry records the          */
/* suspended threads it was obtained for, and resuming a thread drops the */
/* entries only it held -- so the objects a debugging session displays    */
/* are retained for the stop that displayed them and no longer.           */
/* --------------------------------------------------------------------- */

#define CN1_ISSUED_INITIAL_CAP 4096u   /* power of two; open addressing */
#define CN1_ISSUED_MAX_OWNERS 4

/*
 * One entry per reference the debugger has handed to the proxy, carrying the
 * set of suspended threads it was obtained for.
 *
 * A set rather than a single owner because two stopped threads can expose the
 * same reference -- a shared singleton in both their locals, say. Keeping only
 * the first meant resuming that thread dropped the id while the other was
 * still parked and inspecting through it.
 *
 * Owner 0 means "not tied to a suspension" -- the java.lang.Thread objects the
 * thread list hands over -- and those survive until every thread runs again.
 */
struct issued_entry {
    uintptr_t key;
    int64_t owners[CN1_ISSUED_MAX_OWNERS];
    unsigned char ownerCount;
    /*
     * Claimed by the thread list rather than by a suspension. Recorded
     * separately from the owner set because the same reference can hold both:
     * a Thread object can be exposed first through a stopped thread's locals
     * and later by the thread list. Dropping the entry when that thread
     * resumes would then reject an id the live thread list still advertises.
     *
     * Stamped with the thread-list generation that claimed it rather than a
     * plain flag, so a refresh can tell "claimed by the list that is current"
     * from "claimed by a list that has been superseded" without clearing the
     * claims it is about to re-add. An IDE polling AllThreads on a running app
     * would otherwise pin every Thread object it ever saw, and their retained
     * graphs with them, for the session.
     */
    unsigned int listGen;
    /*
     * The references this one was reached through -- the Thread object whose
     * field the IDE expanded, say. A descendant carries no owner of its own
     * and no claim of its own, so without these links a thread-list refresh
     * would drop it even though the object it hangs off is still live and
     * still claimed, and every later request naming it would be rejected.
     *
     * A set, for the same reason the owners are: the same object can be
     * reached through two different threads' graphs. Keeping only the most
     * recent parent meant that when that one went away the child went with
     * it, while the IDE was still displaying the same id under the thread
     * that remained.
     */
    uintptr_t parents[CN1_ISSUED_MAX_OWNERS];
    unsigned char parentCount;
    /*
     * Set when more parents appeared than there are slots. Such an entry is
     * kept while any thread-list generation is current, since we can no longer
     * prove which graph reaches it -- keeping a root too long costs memory,
     * dropping one frees an object an id still names.
     */
    unsigned char parentOverflow;
    /* Scratch for the reachability sweep in end_thread_list. */
    unsigned char survives;
    /*
     * Set when more owners appeared than there are slots. Such an entry is
     * dropped as soon as any owner resumes, because we can no longer prove
     * another still holds it: reporting a reference as unavailable is a
     * display problem, accepting one whose object may have been reclaimed is
     * a read of freed memory.
     */
    unsigned char ownerOverflow;
};

/*
 * Thread-list generation. Bumped when the device starts building a thread
 * list; an entry stamped with the current value is claimed by the list the
 * IDE is holding now.
 */
static unsigned int g_listGen = 1;

static struct issued_entry* g_issued = NULL;
static unsigned g_issuedCap = 0;
static unsigned g_issuedCount = 0;
static pthread_mutex_t g_issuedMutex = PTHREAD_MUTEX_INITIALIZER;

static unsigned issued_slot(uintptr_t key, unsigned cap) {
    /* Pointers are aligned, so the low bits carry no entropy. */
    uintptr_t h = key >> 3;
    h ^= h >> 13;
    return (unsigned)(h & (cap - 1));
}

static struct issued_entry* issued_find(uintptr_t key);

/* Adds an owner to an entry, ignoring duplicates. */
static void entry_add_owner(struct issued_entry* e, int64_t owner) {
    if (owner == 0) { e->listGen = g_listGen; return; }
    for (unsigned i = 0; i < e->ownerCount; i++) {
        if (e->owners[i] == owner) return;
    }
    if (e->ownerCount < CN1_ISSUED_MAX_OWNERS) {
        e->owners[e->ownerCount++] = owner;
    } else {
        e->ownerOverflow = 1;
    }
}

/* Adds a parent to an entry, ignoring duplicates. */
static void entry_add_parent(struct issued_entry* e, uintptr_t parent) {
    if (parent == 0) return;
    for (unsigned i = 0; i < e->parentCount; i++) {
        if (e->parents[i] == parent) return;
    }
    if (e->parentCount < CN1_ISSUED_MAX_OWNERS) {
        e->parents[e->parentCount++] = parent;
    } else {
        e->parentOverflow = 1;
    }
}

/* Finds or creates the entry for key in a table known to have room. */
static struct issued_entry* issued_put(struct issued_entry* table, unsigned cap,
                                       uintptr_t key, int* created) {
    unsigned i = issued_slot(key, cap);
    for (unsigned n = 0; n < cap; n++) {
        unsigned at = (i + n) & (cap - 1);
        if (table[at].key == key) { *created = 0; return &table[at]; }
        if (table[at].key == 0) {
            memset(&table[at], 0, sizeof(table[at]));
            table[at].key = key;
            *created = 1;
            return &table[at];
        }
    }
    *created = 0;
    return NULL;
}

/* Grows past a 3/4 load factor. Returns 0 only if the allocation fails. */
static int issued_reserve(void) {
    if (g_issued != NULL && (g_issuedCount + 1) * 4 < g_issuedCap * 3) {
        return 1;
    }
    unsigned newCap = g_issuedCap ? g_issuedCap * 2 : CN1_ISSUED_INITIAL_CAP;
    struct issued_entry* grown =
        (struct issued_entry*)calloc(newCap, sizeof(struct issued_entry));
    if (!grown) return 0;
    for (unsigned i = 0; i < g_issuedCap; i++) {
        if (g_issued[i].key != 0) {
            int created = 0;
            struct issued_entry* moved =
                issued_put(grown, newCap, g_issued[i].key, &created);
            if (moved) *moved = g_issued[i];
        }
    }
    free(g_issued);
    g_issued = grown;
    g_issuedCap = newCap;
    return 1;
}

int cn1_debugger_note_issued_for(JAVA_OBJECT obj, int64_t owner) {
    if (obj == JAVA_NULL) return 1;   /* null needs no record */
    int ok;
    pthread_mutex_lock(&g_issuedMutex); // cn1-blocking: g_issuedMutex guards the issued-object table; holders only touch C memory and never wait
    ok = issued_reserve();
    if (ok) {
        int created = 0;
        struct issued_entry* e =
            issued_put(g_issued, g_issuedCap, (uintptr_t)obj, &created);
        if (e) {
            entry_add_owner(e, owner);
            g_issuedCount += (unsigned)created;
        } else {
            ok = 0;
        }
    }
    pthread_mutex_unlock(&g_issuedMutex);
    /* The table grows, so this only fails when the allocation does. A caller
     * that cannot record a reference must report null rather than hand over an
     * id that every later request would refuse -- a reference the IDE can see
     * but cannot expand is worse than one it never saw. */
    return ok;
}

int cn1_debugger_note_issued(JAVA_OBJECT obj) {
    return cn1_debugger_note_issued_for(obj, 0);
}

/**
 * Records a reference reached through another, giving it the parent's whole
 * claim rather than one owner of it.
 *
 * Two stopped threads can own the object the IDE is expanding. Attributing the
 * nested references to only the first meant resuming that thread deleted them
 * while the second was still parked and able to reach the same tree, so an
 * already-expanded object went unavailable underneath it.
 */
int cn1_debugger_note_issued_inheriting(JAVA_OBJECT obj, JAVA_OBJECT parent) {
    if (obj == JAVA_NULL) return 1;
    int ok;
    pthread_mutex_lock(&g_issuedMutex); // cn1-blocking: g_issuedMutex guards the issued-object table; holders only touch C memory and never wait
    ok = issued_reserve();
    if (ok) {
        struct issued_entry* from = issued_find((uintptr_t)parent);
        int created = 0;
        struct issued_entry* e =
            issued_put(g_issued, g_issuedCap, (uintptr_t)obj, &created);
        if (e) {
            g_issuedCount += (unsigned)created;
            if (from != NULL) {
                for (unsigned i = 0; i < from->ownerCount; i++) {
                    entry_add_owner(e, from->owners[i]);
                }
                if (from->listGen > e->listGen) e->listGen = from->listGen;
                entry_add_parent(e, (uintptr_t)parent);
                if (from->ownerOverflow) e->ownerOverflow = 1;
            }
        } else {
            ok = 0;
        }
    }
    pthread_mutex_unlock(&g_issuedMutex);
    return ok;
}

/* Locates an entry, or NULL. Caller holds the mutex. */
static struct issued_entry* issued_find(uintptr_t key) {
    if (g_issued == NULL) return NULL;
    unsigned i = issued_slot(key, g_issuedCap);
    for (unsigned n = 0; n < g_issuedCap; n++) {
        unsigned at = (i + n) & (g_issuedCap - 1);
        if (g_issued[at].key == key) return &g_issued[at];
        if (g_issued[at].key == 0) return NULL;
    }
    return NULL;
}

int cn1_debugger_was_issued(JAVA_OBJECT obj) {
    if (obj == JAVA_NULL) return 0;
    pthread_mutex_lock(&g_issuedMutex); // cn1-blocking: g_issuedMutex guards the issued-object table; holders only touch C memory and never wait
    int found = issued_find((uintptr_t)obj) != NULL;
    pthread_mutex_unlock(&g_issuedMutex);
    return found;
}

int64_t cn1_debugger_owner_of(JAVA_OBJECT obj) {
    if (obj == JAVA_NULL) return 0;
    pthread_mutex_lock(&g_issuedMutex); // cn1-blocking: g_issuedMutex guards the issued-object table; holders only touch C memory and never wait
    struct issued_entry* e = issued_find((uintptr_t)obj);
    int64_t owner = (e != NULL && e->ownerCount > 0) ? e->owners[0] : 0;
    pthread_mutex_unlock(&g_issuedMutex);
    return owner;
}

void cn1_debugger_forget_issued(void) {
    pthread_mutex_lock(&g_issuedMutex); // cn1-blocking: g_issuedMutex guards the issued-object table; holders only touch C memory and never wait
    if (g_issued != NULL) {
        memset(g_issued, 0, g_issuedCap * sizeof(struct issued_entry));
    }
    g_issuedCount = 0;
    pthread_mutex_unlock(&g_issuedMutex);
}

/*
 * Whether an entry survives the given owner resuming.
 *
 * The owner is removed first, unconditionally. Returning early for an entry
 * the thread list also claims used to leave the resumed thread in the owner
 * set, and a later refresh then kept the entry alive on the strength of that
 * stale owner -- so once the thread died, the object and everything it reached
 * stayed rooted for the rest of the session. Survival and owner removal are
 * separate questions.
 */
static int entry_survives_resume(struct issued_entry* e, int64_t owner) {
    unsigned remaining = 0;
    for (unsigned i = 0; i < e->ownerCount; i++) {
        if (e->owners[i] != owner) {
            e->owners[remaining++] = e->owners[i];
        }
    }
    e->ownerCount = (unsigned char)remaining;

    if (e->listGen == g_listGen) return 1; /* the thread list still claims it */
    if (e->ownerOverflow) return 0;        /* cannot prove another owner remains */
    return remaining > 0;                  /* another suspension still holds it */
}

/**
 * Opens a new thread-list generation.
 *
 * Called before a refresh records the current set. Claims are not cleared
 * here: the refresh is about to re-advertise most of the same Thread objects,
 * and clearing first meant everything reached *through* one -- a field the IDE
 * had expanded -- lost its claim with no way to get it back, since only the
 * top-level Thread objects are re-issued. Stamping a new generation instead
 * lets end_thread_list tell what the current list still claims from what only
 * an older one did.
 */
/*
 * Extends the survives marks along the parent links until nothing more can be
 * added. Anything hanging off something that survives survives too, however
 * many hops down -- a field of a field of a live Thread object is no less
 * reachable for the extra hop. Iterated because the table is in no particular
 * order, so a chain is discovered one hop per pass.
 */
static void issued_propagate_parents(unsigned cap) {
    int changed = 1;
    while (changed) {
        changed = 0;
        for (unsigned i = 0; i < cap; i++) {
            struct issued_entry* e = &g_issued[i];
            if (e->key == 0 || e->survives) continue;
            if (e->parentOverflow) {
                /* Too many graphs reached it to say which; assume one of them
                 * still does rather than reject an id in use. */
                e->survives = 1;
                changed = 1;
                continue;
            }
            for (unsigned j = 0; j < e->parentCount; j++) {
                struct issued_entry* parent = issued_find(e->parents[j]);
                if (parent != NULL && parent->survives) {
                    e->survives = 1;
                    changed = 1;
                    break;
                }
            }
        }
    }
}

void cn1_debugger_begin_thread_list(void) {
    pthread_mutex_lock(&g_issuedMutex); // cn1-blocking: g_issuedMutex guards the issued-object table; holders only touch C memory and never wait
    g_listGen++;
    if (g_listGen == 0) g_listGen = 1;   /* 0 means "never claimed" */
    pthread_mutex_unlock(&g_issuedMutex);
}

/**
 * Closes the generation opened by begin_thread_list and drops what nothing
 * claims any more.
 *
 * An entry survives if a suspension owns it, if the list just built claims it,
 * or if it hangs off something that survives -- reached transitively, since a
 * field of a field of a live Thread object is no less reachable for the extra
 * hop. Everything else is released, which frees the GC roots holding dead
 * Thread objects and the graphs they retain.
 */
void cn1_debugger_end_thread_list(void) {
    pthread_mutex_lock(&g_issuedMutex); // cn1-blocking: g_issuedMutex guards the issued-object table; holders only touch C memory and never wait
    if (g_issued != NULL) {
        unsigned cap = g_issuedCap;
        for (unsigned i = 0; i < cap; i++) {
            g_issued[i].survives = 0;
        }
        /* Entries that stand on their own, then whatever hangs off them.
         * Iterated to a fixpoint because a chain is discovered one hop per
         * pass and the table is in no particular order. */
        for (unsigned i = 0; i < cap; i++) {
            struct issued_entry* e = &g_issued[i];
            if (e->key == 0) continue;
            if (e->ownerCount > 0 || e->ownerOverflow || e->listGen == g_listGen) {
                e->survives = 1;
            }
        }
        issued_propagate_parents(cap);
        struct issued_entry* kept =
            (struct issued_entry*)calloc(cap, sizeof(struct issued_entry));
        if (kept) {
            unsigned keptCount = 0;
            for (unsigned i = 0; i < cap; i++) {
                if (g_issued[i].key == 0 || !g_issued[i].survives) continue;
                int created = 0;
                struct issued_entry* moved =
                    issued_put(kept, cap, g_issued[i].key, &created);
                if (moved) { *moved = g_issued[i]; keptCount += (unsigned)created; }
            }
            free(g_issued);
            g_issued = kept;
            g_issuedCount = keptCount;
        }
        /* Out of memory: leave the table as it was. Keeping a root too long
         * costs memory; dropping one frees an object an id still names. */
    }
    pthread_mutex_unlock(&g_issuedMutex);
}

void cn1_debugger_forget_issued_for(int64_t owner) {
    if (owner == 0) return;
    pthread_mutex_lock(&g_issuedMutex); // cn1-blocking: g_issuedMutex guards the issued-object table; holders only touch C memory and never wait
    if (g_issued != NULL) {
        /* Rebuilt rather than tombstoned: deletion from a linear probe would
         * otherwise cut the chains that later lookups walk. */
        unsigned cap = g_issuedCap;
        struct issued_entry* kept =
            (struct issued_entry*)calloc(cap, sizeof(struct issued_entry));
        if (kept) {
            unsigned keptCount = 0;
            /* Two passes, because what an entry hangs off may be anywhere in
             * the table. A descendant kept by a thread-list refresh carries no
             * owner of its own and a generation stamp from before that refresh,
             * so judging it on its own account alone dropped it the moment any
             * thread resumed -- while the Thread object it hangs off was still
             * being advertised. */
            for (unsigned i = 0; i < cap; i++) {
                g_issued[i].survives =
                    g_issued[i].key != 0 && entry_survives_resume(&g_issued[i], owner);
            }
            issued_propagate_parents(cap);
            for (unsigned i = 0; i < cap; i++) {
                if (g_issued[i].key == 0 || !g_issued[i].survives) continue;
                int created = 0;
                struct issued_entry* moved =
                    issued_put(kept, cap, g_issued[i].key, &created);
                if (moved) { *moved = g_issued[i]; keptCount += (unsigned)created; }
            }
            free(g_issued);
            g_issued = kept;
            g_issuedCount = keptCount;
        } else {
            /* Out of memory: drop everything rather than keep ids we can no
             * longer prove belong to a still-parked thread. */
            memset(g_issued, 0, cap * sizeof(struct issued_entry));
            g_issuedCount = 0;
        }
    }
    pthread_mutex_unlock(&g_issuedMutex);
}

/**
 * Marks every issued reference as a GC root.
 *
 * The references are copied out under the lock and marked after releasing it.
 * gcMarkObject takes no lock the debugger also takes, so marking in place
 * would work today -- but a command handler can hold ParparVM's critical
 * section while recording an id (the thread list does), so holding this mutex
 * across collector code is one collector change away from a lock-order
 * inversion, and it would present as a device hanging mid-session. The copy
 * costs one allocation per collection while a debugger is attached.
 *
 * Marking under the lock is the fallback when that allocation fails: missing
 * a root would free an object the IDE still holds an id for, which is the
 * failure this whole mechanism exists to prevent.
 */
void cn1_debugger_mark_issued_roots(struct ThreadLocalData* threadStateData) {
    pthread_mutex_lock(&g_issuedMutex); // cn1-blocking: g_issuedMutex guards the issued-object table; holders only touch C memory and never wait
    if (g_issued == NULL || g_issuedCount == 0) {
        pthread_mutex_unlock(&g_issuedMutex);
        return;
    }
    JAVA_OBJECT* batch = (JAVA_OBJECT*)malloc(g_issuedCount * sizeof(JAVA_OBJECT));
    unsigned n = 0;
    for (unsigned i = 0; i < g_issuedCap; i++) {
        uintptr_t key = g_issued[i].key;
        if (key == 0) continue;
        JAVA_OBJECT obj = (JAVA_OBJECT)key;
        /* A tagged int is a value, not an allocation; there is nothing to
         * mark and gcMarkObject would read a header that does not exist. */
        if (CN1_IS_TAGGED(obj)) continue;
        if (batch != NULL) {
            if (n < g_issuedCount) batch[n++] = obj;
        } else {
            gcMarkObject(threadStateData, obj, JAVA_FALSE);
        }
    }
    pthread_mutex_unlock(&g_issuedMutex);
    if (batch != NULL) {
        for (unsigned i = 0; i < n; i++) {
            gcMarkObject(threadStateData, batch[i], JAVA_FALSE);
        }
        free(batch);
    }
}

/**
 * Resolves an objectID that arrived from the IDE.
 *
 * Stricter than cn1_debugger_class_of, which answers "is this shaped like a
 * live object" for a value the runtime just read itself. A wire id has also to
 * be one this debugger issued since the last resume.
 */
struct clazz* cn1_debugger_class_of_wire_id(JAVA_OBJECT obj) {
    if (obj == JAVA_NULL) return NULL;
    /* A tagged int is a value; there is no allocation to outlive anything. */
    if (CN1_IS_TAGGED(obj)) return cn1_debugger_class_of(obj);
    if (!cn1_debugger_was_issued(obj)) return NULL;
    return cn1_debugger_class_of(obj);
}

/**
 * Whether a local is in scope at a given source line.
 *
 * {0, 0} is "always live" — the class file carried no scope for it, or the
 * translator synthesised it from a store opcode. A zero endLine means the
 * scope runs to the end of the method. A line of 0 (the frame has not recorded
 * one yet) shows everything rather than nothing, so a stop before the first
 * line-number store still lists locals.
 *
 * Without this, a slot two disjoint scopes share reports both occupants at
 * every breakpoint, and the one the code has not reached displays whatever the
 * other scope left in its own storage.
 */
int cn1_debugger_var_in_scope(const struct cn1_var_entry* v, int line) {
    if (v == NULL) return 0;
    if (v->startLine <= 0) return 1;
    if (line <= 0) return 1;
    if (line < v->startLine) return 0;
    if (v->endLine > 0 && line >= v->endLine) return 0;
    return 1;
}

#endif // CN1_ON_DEVICE_DEBUG
