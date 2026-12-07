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
 * Driver for deferred finalization under ordinary allocation pressure: no explicit
 * System.gc(), several threads allocating at once, so the collector's own cycles --
 * minor, major and concurrent -- decide when things die. Every Holder a thread still
 * uses has held set; a finalizer that sees it set ran on a live object, which is how
 * a finalizer that frees native memory corrupts a running app. A finalizer that finds
 * its Payload damaged ran after the sweep reclaimed what it reaches.
 */
public class FinalizerLiveApp {
    static final Object LOCK = new Object();
    static int finalized;
    static int live;
    static int bad;

    static final class Payload {
        int v;
        int w;
        int[] pad = new int[6];
    }

    static final class Holder {
        boolean held;
        int id;
        Payload p;

        protected void finalize() {
            synchronized (LOCK) {
                finalized++;
                if (held) {
                    live++;
                }
                Payload q = p;
                if (q == null || q.v != id || q.w != ~id || q.pad == null || q.pad.length != 6) {
                    bad++;
                }
            }
        }
    }

    static final class Worker extends Thread {
        final int base;
        long sum;

        Worker(int base) {
            this.base = base;
        }

        public void run() {
            Holder[] ring = new Holder[256];
            int next = base;
            int[] scratch = new int[64];
            for (int round = 0; round < 6000; round++) {
                // A compute-only stretch every few rounds on ONE worker (the others keep
                // the collector busy meanwhile): no allocation, so no
                // safepoint, and a collector waiting on this thread past its bound
                // force-stops it with a signal and releases it early. What it then
                // allocates while that cycle is still marking must be judged live.
                if (base == 0 && (round & 31) == 0) {
                    int acc = round;
                    for (int s = 0; s < 20000000; s++) {
                        acc = acc * 1103515245 + 12345;
                        scratch[s & 63] ^= acc;
                    }
                    sum += scratch[round & 63];
                }
                for (int k = 0; k < 64; k++) {
                    int slot = next & 255;
                    Holder old = ring[slot];
                    if (old != null) {
                        sum += old.p.v;
                        old.held = false;
                    }
                    Holder h = new Holder();
                    h.id = next;
                    Payload p = new Payload();
                    p.v = next;
                    p.w = ~next;
                    h.p = p;
                    h.held = true;
                    ring[slot] = h;
                    next++;
                    // Garbage that is not finalizable, so cycles come from pressure.
                    Object[] junk = new Object[8];
                    junk[0] = p;
                    sum += junk.length;
                }
            }
            for (int i = 0; i < ring.length; i++) {
                if (ring[i] != null) {
                    sum += ring[i].id;
                    // The ring dies with this thread: its Holders become garbage here.
                    ring[i].held = false;
                }
            }
        }
    }

    public static void main(String[] args) throws Exception {
        Worker[] ws = new Worker[3];
        for (int i = 0; i < ws.length; i++) {
            ws[i] = new Worker(i << 24);
            ws[i].start();
        }
        long sum = 0;
        for (int i = 0; i < ws.length; i++) {
            ws[i].join();
            sum += ws[i].sum;
        }
        // Let the queue drain: cycles keep running on the allocation below.
        for (int i = 0; i < 200; i++) {
            Object[] churn = new Object[4096];
            sum += churn.length;
            Thread.sleep(5);
        }
        System.out.println("RESULT=" + sum);
        synchronized (LOCK) {
            System.out.println("FINALIZED=" + finalized + " LIVE=" + live + " BAD=" + bad);
        }
    }
}
