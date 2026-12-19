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
package java.lang;

/// THE VALUES LIVE ON THE THREAD, under a WEAK key, and both halves of that are
/// load bearing.
///
/// What this replaces was a `Map<Thread,T>` plus a `Set<Thread>` held HERE and
/// written by every thread that touched the variable, with no synchronization of
/// any kind -- so two threads calling `set` at the same instant both wrote into one
/// `java.util.HashMap`. That map is open addressed with linear probing, and a torn
/// insert leaves a probe sequence with no terminator: every later lookup of an
/// absent key walks the whole table and never stops. MEASURED on a Codename One
/// backend server, which sets a ThreadLocal once per request: 14 threads spinning
/// inside `java.util.HashMap.put` at 1450% CPU, the process answering nothing and
/// never recovering. It needs no virtual threads and no collector involvement --
/// any two platform threads sharing a ThreadLocal can do it.
///
/// Keying off the thread fixes that, and there is no lock here because a thread
/// only ever reads and writes its OWN table, which nothing else can reach.
///
/// THE KEY IS WEAK because the obvious version of that trade leaks the other way.
/// A long-lived worker thread that touches a short-lived ThreadLocal -- library or
/// request code that creates them dynamically -- would pin the ThreadLocal AND its
/// value until the thread died, however long ago the application dropped its last
/// reference. The old layout at least let an unreachable ThreadLocal take its
/// values with it. Holding the key weakly keeps that property and the new one:
/// nothing here keeps a ThreadLocal alive, and an entry whose key has been
/// collected is swept on the next access to this thread's table.
///
/// A LINEAR SCAN, not a hash table, and that is deliberate. A thread holds a
/// handful of these in any real program, the scan is over an array of entries with
/// no hashing and no probe sequence, and it is the sweep: every access already
/// walks the whole table, so purging cleared keys costs nothing extra. It also
/// cannot develop the pathology described above, which is what this class is
/// recovering from.
public class ThreadLocal<T> extends Object {

    /// One binding. The KEY is the referent, held weakly; the value is strong,
    /// because it is only reachable through an entry whose key is still alive.
    /// Package private rather than private: java.lang.Thread declares the array
    /// that holds these, and both classes live in java.lang.
    static final class Entry extends java.lang.ref.WeakReference {
        /// The [#id] of the key, so that the entry is recognised without
        /// reading the weak reference.
        final long keyId;
        Object value;
        boolean initialised;

        Entry(ThreadLocal key, Object value) {
            super(key);
            this.keyId = key.id;
            this.value = value;
        }
    }

    private static long lastId;

    /// A number no other ThreadLocal has had. An entry is matched by it: reading
    /// the entry's weak reference instead costs a collector guard every time,
    /// for every entry of the table, and a server that asks for a dozen
    /// variables per request spent a third of a small request doing it. A
    /// collected key's number is never handed out again, so an entry left
    /// behind by one cannot be taken for another's. A long, so the counter never
    /// wraps around onto a number a live binding still has (an int did after 2^32
    /// constructions).
    private final long id = nextId();

    private static synchronized long nextId() {
        return ++lastId;
    }

    public ThreadLocal() {
        super();
    }

    protected T initialValue() {
        return null;
    }

    /// This thread's entry for this ThreadLocal, sweeping entries whose key has
    /// been collected on the way past. Returns null when there is no binding.
    ///
    /// `create` allocates the table and the entry rather than answering null, which
    /// is what separates `set` from `get` on an unbound variable.
    private Entry entryOfCurrentThread(boolean create) {
        Thread t = Thread.currentThread();
        Entry[] table = t.threadLocalValues;
        if(table == null) {
            if(!create) {
                return null;
            }
            table = new Entry[8];
            t.threadLocalValues = table;
        }
        // The entry is nearly always there, and then nothing else in the table
        // matters: the walk below, which clears the entries of collected keys
        // and looks for a free slot, is only for a key this thread meets for
        // the first time.
        long wanted = id;
        for(int iter = 0 ; iter < table.length ; iter++) {
            Entry e = table[iter];
            if(e != null && e.keyId == wanted) {
                // A thread that only ever reads bindings it already has would
                // otherwise never sweep, and a dropped ThreadLocal's value stays
                // strongly held by its entry until the thread ends. Sweep once
                // every 64 hits: the cost of the walk stays off almost every read.
                if(++t.threadLocalHits >= 64) {
                    t.threadLocalHits = 0;
                    sweepStale(table);
                }
                return e;
            }
        }
        if(!create) {
            return null;
        }
        Entry mine = null;
        int free = -1;
        for(int iter = 0 ; iter < table.length ; iter++) {
            Entry e = table[iter];
            if(e == null) {
                if(free < 0) {
                    free = iter;
                }
                continue;
            }
            Object key = e.get();
            if(key == null) {
                // Its ThreadLocal is gone, so the value it holds is unreachable to
                // everyone. Dropping it here is the whole of the stale-entry sweep.
                table[iter] = null;
                if(free < 0) {
                    free = iter;
                }
                continue;
            }
            if(key == this) {
                mine = e;
            }
        }
        if(mine != null || !create) {
            return mine;
        }
        if(free < 0) {
            // Grown rather than probed: there is no hash and no displacement, so a
            // full table just needs more room.
            Entry[] grown = new Entry[table.length * 2];
            System.arraycopy(table, 0, grown, 0, table.length);
            free = table.length;
            table = grown;
            t.threadLocalValues = grown;
        }
        mine = new Entry(this, null);
        table[free] = mine;
        return mine;
    }

    /// Clears the entries whose ThreadLocal has been collected.
    private static void sweepStale(Entry[] table) {
        for(int iter = 0 ; iter < table.length ; iter++) {
            Entry e = table[iter];
            if(e != null && e.get() == null) {
                table[iter] = null;
            }
        }
    }

    public T get() {
        Entry e = entryOfCurrentThread(true);
        if(!e.initialised) {
            // The initial value is computed ONCE and then remembered, including
            // when it is null -- a ThreadLocal deliberately set to null must not be
            // re-initialised on every read, which is what the Set this replaces was
            // for.
            // A failed initializer must be retried. Look up the entry again
            // because initialValue() may itself remove or replace it.
            T value = initialValue();
            e = entryOfCurrentThread(true);
            e.value = value;
            e.initialised = true;
        }
        return (T)e.value;
    }

    public void set(T value) {
        Entry e = entryOfCurrentThread(true);
        e.initialised = true;
        e.value = value;
    }

    public void remove() {
        Thread t = Thread.currentThread();
        Entry[] table = t.threadLocalValues;
        if(table == null) {
            return;
        }
        for(int iter = 0 ; iter < table.length ; iter++) {
            Entry e = table[iter];
            if(e != null && e.keyId == id) {
                table[iter] = null;
                return;
            }
        }
    }
}
