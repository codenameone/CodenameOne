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
 */

/// Loops the translator runs parked (LoopParking): every way out of one must resume the
/// thread before anything else runs. Each static method below with a primitive or
/// primitive-array signature is frameless, so its loop qualifies unless it says why not;
/// BulkGeneratedCodeChecks asserts which ones carry CN1_LOOP_PARK in the generated C.
public class ParkedLoopApp {
    /// Parked; reads past the end when n > a.length, throwing from inside the loop.
    static int sumBytes(byte[] a, int n) {
        int s = 0;
        for (int i = 0; i < n; i++) {
            s = s * 31 + a[i];
        }
        return s;
    }

    /// Parked; the handler is outside the loop, in the same method.
    static int sumOrMinusOne(int[] a, int n) {
        try {
            int s = 0;
            for (int i = 0; i < n; i++) {
                s += a[i];
            }
            return s;
        } catch (ArrayIndexOutOfBoundsException e) {
            return -1 - a.length;
        }
    }

    /// Parked; return from inside the loop.
    static int indexOf(int[] a, int v) {
        for (int i = 0; i < a.length; i++) {
            if (a[i] == v) {
                return i;
            }
        }
        return -1;
    }

    /// Parked; plain and labeled break out of a nest (only the outer loop is bracketed).
    static long nested(int[] a, int stop) {
        long s = 0;
        outer:
        for (int i = 0; i < a.length; i++) {
            for (int j = 0; j < a.length; j++) {
                if (a[i] + a[j] == stop) {
                    break outer;
                }
                if (j > i) {
                    break;
                }
                s += (long) a[i] * a[j];
            }
        }
        return s;
    }

    /// Parked; the array is null, so the first access throws NullPointerException.
    static int sumNull(int[] a, int n) {
        int s = 0;
        for (int i = 0; i < n; i++) {
            s += a[i];
        }
        return s;
    }

    /// NOT parked: allocates in the loop.
    static int allocating(int n) {
        int s = 0;
        for (int i = 0; i < n; i++) {
            int[] t = new int[2];
            t[0] = i;
            s += t[0];
        }
        return s;
    }

    static final class Holder {
        int[] data;
        Holder next;
    }

    /// NOT parked: loads a reference from the heap (getfield of a reference) in the loop.
    static int walk(Holder h) {
        int s = 0;
        while (h != null) {
            s += h.data.length;
            h = h.next;
        }
        return s;
    }

    /// Parked, and long enough that collections land inside it.
    static long hash(byte[] a, int rounds) {
        long h = 0xcbf29ce484222325L;
        for (int r = 0; r < rounds; r++) {
            for (int i = 0; i < a.length; i++) {
                h ^= a[i] & 0xff;
                h *= 0x100000001b3L;
            }
        }
        return h;
    }

    /// The array is a stack temporary inside the loop: `(pickA ? a : b)[i]` merges two
    /// ALOADs on the operand stack before every load. Both locals must be kept live.
    static long pickHash(byte[] a, byte[] b, boolean pickA, int rounds) {
        long h = 0xcbf29ce484222325L;
        for (int r = 0; r < rounds; r++) {
            for (int i = 0; i < a.length; i++) {
                h ^= (pickA ? a : b)[i];
                h *= 0x100000001b3L;
            }
        }
        return h;
    }

    /// Parked; `(pickA ? a : b).length` does not fuse, so the length is the plain
    /// ARRAYLENGTH, and with the chosen array null it throws from inside the loop.
    static int pickLength(int[] a, int[] b, boolean pickA, int n) {
        int s = 0;
        for (int i = 0; i < n; i++) {
            s += (pickA ? a : b).length;
        }
        return s;
    }

    /// Parked, and it has no exit: the index check is the only way out. The array must
    /// still be kept live (CN1_LOOP_KEEP on the back-edge), since there is no exit to
    /// keep it at.
    static int sumToEnd(int[] a) {
        int s = 0;
        int i = 0;
        for (;;) {
            s += a[i++];
        }
    }

    /// Parked as ONE region, and the loop exits, but the inner cycle `k == trap` enters
    /// has no exit of its own: the index check is its only way out, so no path from it
    /// reaches the outer loop's exit keeps. Its back-edge needs a CN1_LOOP_KEEP too.
    /// (`trap` is an int: an array compare there fuses into a check the region refuses.)
    static int scanToEnd(int[] a, int trap, int n) {
        int s = 0;
        for (int k = 0; k < n; k++) {
            if (k == trap) {
                int i = 0;
                for (;;) {
                    s += a[i++];
                }
            }
            s += a[k];
        }
        return s;
    }

    public static void fixtureMain(String[] args) throws Exception {
        byte[] b = new byte[100];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) (i * 7);
        }
        System.out.println("sum=" + sumBytes(b, 100));
        try {
            sumBytes(b, 1000);
            System.out.println("no throw");
        } catch (ArrayIndexOutOfBoundsException e) {
            // The thread must be active again: allocate and collect right here.
            Object[] junk = new Object[1000];
            for (int i = 0; i < junk.length; i++) {
                junk[i] = "s" + i;
            }
            System.gc();
            System.out.println("aioobe caught " + junk[999]);
        }
        int[] a = new int[50];
        for (int i = 0; i < a.length; i++) {
            a[i] = i + 1;
        }
        System.out.println("sumOrMinusOne=" + sumOrMinusOne(a, 50) + "," + sumOrMinusOne(a, 51));
        System.out.println("indexOf=" + indexOf(a, 17) + "," + indexOf(a, 99));
        try {
            System.out.println("sumToEnd=" + sumToEnd(a));
        } catch (ArrayIndexOutOfBoundsException e) {
            System.out.println("sumToEnd ran off the end " + new StringBuilder("ok").append(a.length));
        }
        System.out.println("scanToEnd=" + scanToEnd(a, -1, 4));
        try {
            System.out.println("scanToEnd=" + scanToEnd(a, 2, 4));
        } catch (ArrayIndexOutOfBoundsException e) {
            System.out.println("scanToEnd ran off the end " + new StringBuilder("ok").append(a.length));
        }
        System.out.println("nested=" + nested(a, 40) + "," + nested(a, 1000));
        try {
            sumNull(null, 3);
            System.out.println("no npe");
        } catch (NullPointerException e) {
            System.out.println("npe caught " + new StringBuilder("ok").append(sumNull(a, 0)));
        }
        System.out.println("pickLength=" + pickLength(a, null, true, 4));
        try {
            pickLength(a, null, false, 4);
            System.out.println("no length npe");
        } catch (NullPointerException e) {
            System.out.println("length npe caught " + new StringBuilder("ok").append(pickLength(a, a, false, 0)));
        }
        System.out.println("allocating=" + allocating(100));
        Holder h = null;
        for (int i = 0; i < 10; i++) {
            Holder n = new Holder();
            n.data = new int[i];
            n.next = h;
            h = n;
        }
        System.out.println("walk=" + walk(h));
        stress();
        stressTemporaries();
    }

    static byte[] fresh(int n, int seed) {
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) {
            b[i] = (byte) (i * seed + (i >> 7));
        }
        return b;
    }

    /// A parked loop over a TEMPORARY: hash(fresh(..)) leaves the array reachable from
    /// nothing but the parked frame, where the compiler may hold only a pointer into
    /// its data. Other threads force collections and overwrite whatever is freed, so
    /// a collection that misses the array changes the hash.
    static void stressTemporaries() throws Exception {
        final int[] sizes = {256 * 1024 + 3, 200, 4096 + 1};
        final long[] expect = new long[sizes.length];
        final long[] expectAlt = new long[sizes.length];
        final long[] expectB = new long[sizes.length];
        for (int s = 0; s < sizes.length; s++) {
            expect[s] = hash(fresh(sizes[s], s + 5), 4);
            expectAlt[s] = pickHash(fresh(sizes[s], s + 9), fresh(sizes[s], s + 5), true, 4);
            expectB[s] = pickHash(fresh(sizes[s], s + 9), fresh(sizes[s], s + 5), false, 4);
        }
        final java.util.concurrent.atomic.AtomicBoolean stop = new java.util.concurrent.atomic.AtomicBoolean();
        final java.util.concurrent.atomic.AtomicInteger bad = new java.util.concurrent.atomic.AtomicInteger();
        Thread[] users = new Thread[3];
        for (int t = 0; t < users.length; t++) {
            final int id = t;
            users[t] = new Thread(() -> {
                int rounds = id == 0 ? 40 : 4000;
                for (int k = 0; k < rounds; k++) {
                    if (hash(fresh(sizes[id], id + 5), 4) != expect[id]) {
                        bad.incrementAndGet();
                    }
                    // Both arrays are temporaries reachable only from this frame, and
                    // the loop reads them through a stack-merged ternary.
                    byte[] other = fresh(sizes[id], id + 5);
                    if (pickHash(fresh(sizes[id], id + 9), other, (k & 1) == 0, 4) != ((k & 1) == 0 ? expectAlt[id] : expectB[id])) {
                        bad.incrementAndGet();
                    }
                }
            });
        }
        Thread smash = new Thread(() -> {
            int round = 0;
            while (!stop.get()) {
                byte[] big = new byte[256 * 1024 + 3];
                java.util.Arrays.fill(big, (byte) 0x5a);
                byte[][] small = new byte[64][];
                for (int i = 0; i < small.length; i++) {
                    small[i] = new byte[i % 2 == 0 ? 200 : 4097];
                    java.util.Arrays.fill(small[i], (byte) 0xa5);
                }
                if ((++round & 7) == 0) {
                    System.gc();
                }
            }
        });
        smash.start();
        for (Thread t : users) {
            t.start();
        }
        for (Thread t : users) {
            t.join();
        }
        stop.set(true);
        smash.join();
        System.out.println("temporaries ok=" + (bad.get() == 0));
    }

    /// Several threads run parked loops over arrays only their stacks hold while two
    /// others churn and mutate a shared object graph; every result must match the
    /// single-threaded one and the graph must still be intact.
    static void stress() throws Exception {
        final byte[][] inputs = new byte[4][];
        final long[] expect = new long[4];
        for (int t = 0; t < 4; t++) {
            inputs[t] = new byte[256 * 1024 + t];
            for (int i = 0; i < inputs[t].length; i++) {
                inputs[t][i] = (byte) (i * (t + 3));
            }
            expect[t] = hash(inputs[t], 8);
        }
        final long[] got = new long[4];
        final java.util.concurrent.atomic.AtomicBoolean stop = new java.util.concurrent.atomic.AtomicBoolean();
        Thread[] hashers = new Thread[4];
        for (int t = 0; t < 4; t++) {
            final int id = t;
            hashers[t] = new Thread(() -> {
                byte[] mine = inputs[id];
                inputs[id] = null;
                long r = 0;
                for (int k = 0; k < 12; k++) {
                    r = hash(mine, 8);
                    if (r != expect[id]) {
                        break;
                    }
                }
                got[id] = r;
            });
        }
        final Holder[] roots = new Holder[64];
        Thread[] churn = new Thread[2];
        final int[] churnRounds = new int[2];
        for (int c = 0; c < 2; c++) {
            final int id = c;
            churn[c] = new Thread(() -> {
                int round = 0;
                while (!stop.get() || round < 20) {
                    for (int i = id; i < roots.length; i += 2) {
                        Holder n = new Holder();
                        n.data = new int[1 + (round + i) % 32];
                        n.data[0] = i;
                        n.next = roots[i];
                        if (n.next != null && n.next.next != null) {
                            n.next.next = null;
                        }
                        roots[i] = n;
                    }
                    round++;
                    // Collections, not just allocation: a verifier run of this stress
                    // must see many cycles land inside the parked loops.
                    if ((round & 31) == 0) {
                        System.gc();
                    }
                }
                churnRounds[id] = round;
            });
        }
        for (Thread t : churn) {
            t.start();
        }
        for (Thread t : hashers) {
            t.start();
        }
        for (Thread t : hashers) {
            t.join();
        }
        stop.set(true);
        for (Thread t : churn) {
            t.join();
        }
        boolean ok = true;
        for (int t = 0; t < 4; t++) {
            ok &= got[t] == expect[t];
        }
        for (int i = 0; i < roots.length; i++) {
            for (Holder n = roots[i]; n != null; n = n.next) {
                ok &= n.data[0] == i;
            }
        }
        System.out.println("stress ok=" + ok);
    }
}
