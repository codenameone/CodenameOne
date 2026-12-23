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

/**
 * Driver for deferred finalization (cn1GcDeferFinalizers in cn1_globals.m).
 *
 * <p>Every Holder dies in the same cycle as the Payload it alone references, and its
 * finalize() reads that Payload. A collector that runs finalizers inline in the sweep can
 * reclaim the Payload first; the verifier build poisons a reclaimed slot, so the finalizer
 * then reads poison instead of the value it was built with and counts it as BAD. With the
 * deferral, the Payload survives the cycle that finds the Holder dead, the finalizer reads
 * intact values, and the Holder is reclaimed later without being finalized twice.</p>
 *
 * <p>Whether the inline sweep reaches a page-heap Payload before its Holder depends on the
 * order pages were retired in, so a faulted run could miss the defect five times running
 * (it did, on an arm64 runner). Every eighth Holder therefore also owns an array too large
 * for the page heap, and the sweep frees legacy blocks before it walks a single page: with
 * finalizers inline, every such Holder swept in the cycle that freed its array reads
 * reclaimed memory, whatever the page order.</p>
 */
public class FinalizerReachApp {
    // The Holder also reaches a second Payload through a WeakReference that only it holds.
    // That reference is discovered while the deferred Holder's subtree is traced, after the
    // cycle's reference pass, so it must still be processed: get() answers either null or
    // the intact object, never a reclaimed slot.
    static final int ROUNDS = 400;
    static final int PER_ROUND = 500;
    // Longs, so the array is past CN1_BIBOP_MAX_OBJECT (2048 bytes) and lives on the legacy heap.
    static final int BIG = 300;
    static final byte[] seen = new byte[ROUNDS * PER_ROUND];
    static int finalized;
    static int bad;
    static int twice;
    static long checksum;

    static class Payload {
        long v;
        long w;
    }

    static class Holder {
        int id;
        long expect;
        Payload p;
        // Raw: ParparVM's java.lang.ref.WeakReference is not generic.
        java.lang.ref.WeakReference weak;
        long[] big;

        protected void finalize() {
            synchronized (FinalizerReachApp.class) {
                finalized++;
                if (seen[id] != 0) {
                    twice++;
                }
                seen[id] = 1;
                Payload q = p;
                if (q == null || q.v != expect || q.w != ~expect) {
                    bad++;
                }
                Payload r = weak == null ? null : (Payload) weak.get();
                if (r != null && (r.v != -expect || r.w != expect)) {
                    bad++;
                }
                long[] b = big;
                // The length first: a reclaimed block's is poison, and indexing by it would throw.
                if (b != null && (b.length != BIG || b[0] != expect || b[BIG - 1] != ~expect)) {
                    bad++;
                }
            }
        }
    }

    public static void main(String[] args) throws Exception {
        Holder keep = null;
        for (int r = 0; r < ROUNDS; r++) {
            for (int i = 0; i < PER_ROUND; i++) {
                int id = r * PER_ROUND + i;
                Holder h = new Holder();
                Payload p = new Payload();
                p.v = id * 7919L;
                p.w = ~p.v;
                h.id = id;
                h.expect = p.v;
                h.p = p;
                Payload side = new Payload();
                side.v = -p.v;
                side.w = p.v;
                h.weak = new java.lang.ref.WeakReference(side);
                if ((i & 7) == 0) {
                    h.big = new long[BIG];
                    h.big[0] = p.v;
                    h.big[BIG - 1] = ~p.v;
                }
                checksum += h.p.v;
                if ((i & 63) == 0) {
                    keep = h;
                }
            }
            if ((r & 7) == 0) {
                System.gc();
            }
        }
        for (int i = 0; i < 20; i++) {
            System.gc();
            Thread.sleep(20);
        }
        System.out.println("RESULT=" + checksum);
        synchronized (FinalizerReachApp.class) {
            System.out.println("FINALIZED=" + finalized + " BAD=" + bad + " TWICE=" + twice
                    + " KEEP=" + (keep != null ? keep.id : -1) + " SUM=" + checksum);
        }
    }
}
