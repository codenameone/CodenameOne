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
 * Driver for the resume inside the StringBuilder lock (cn1BuilderLock in cn1_globals.m).
 *
 * <p>Several threads hammer ONE StringBuilder: an insert at the front moves the whole
 * buffer while holding the builder's lock word, so the others spin on it, and a spinning
 * thread that sees the collector's block parks right there and goes active again when it
 * lifts. The main thread asks for a collection continuously, so a new cycle's block lands
 * inside that resume's window. Each worker stores fresh objects into an OLD array after
 * every operation -- what a minor cycle reaches only through the remembered set -- so a
 * thread that slips out of the hold there does the damage a stop-the-world cycle cannot
 * see.</p>
 *
 * <p>The builder's contents depend on the interleaving, so the result counts only what
 * every thread does a fixed number of times. On the JVM an unsynchronized StringBuilder
 * shared by threads may throw; the operations catch that, and the result never reads
 * whether one did.</p>
 */
public class GcBuilderLockResumeApp {
    static class Filler {
        long a, b, c, d;
    }

    static final int WORKERS = 3;
    static final int OPS = 3000;
    static final int MIN_LENGTH = 100000;
    static final int MAX_LENGTH = 200000;
    static final String TEXT = "abcdefghijklmnopqrstuvwxyz0123456789";
    static final StringBuilder shared = new StringBuilder();
    static final Object[][] sinks = new Object[WORKERS][16];
    static final long[] sums = new long[WORKERS];
    static final long[] copiedChars = new long[WORKERS];
    static final java.util.concurrent.atomic.AtomicInteger finished = new java.util.concurrent.atomic.AtomicInteger();
    static long collections;

    public static void main(String[] args) throws Exception {
        while (shared.length() < MIN_LENGTH) {
            shared.append(TEXT);
        }
        Thread[] workers = new Thread[WORKERS];
        for (int w = 0; w < WORKERS; w++) {
            final int id = w;
            workers[w] = new Thread(new Runnable() {
                public void run() {
                    work(id);
                    finished.incrementAndGet();
                }
            });
        }
        for (int w = 0; w < WORKERS; w++) {
            workers[w].start();
        }
        while (finished.get() < WORKERS) {
            System.gc();
            collections++;
            Object[] churn = new Object[64];
            for (int i = 0; i < churn.length; i++) {
                churn[i] = new Filler();
            }
        }
        for (int w = 0; w < WORKERS; w++) {
            workers[w].join();
        }
        long checksum = 0;
        for (int w = 0; w < WORKERS; w++) {
            for (int i = 0; i < 16; i++) {
                Filler f = (Filler) sinks[w][i];
                checksum += f.a + f.b + f.c + f.d;
            }
            checksum += sums[w];
        }
        System.out.println("RESULT=" + checksum);
        System.out.println("[COLLECTIONS] " + collections + " length=" + shared.length()
                + " copied=" + (copiedChars[0] + copiedChars[1] + copiedChars[2]));
        System.out.println("GC_BUILDER_LOCK_RESUME_APP_DONE");
    }

    static void work(int id) {
        Object[] sink = sinks[id];
        long sum = 0;
        long copied = 0;
        for (int op = 0; op < OPS; op++) {
            for (int k = 0; k < 4; k++) {
                try {
                    if (shared.length() > MAX_LENGTH) {
                        shared.setLength(MIN_LENGTH);
                    } else if (k == 0) {
                        shared.insert(0, TEXT);
                    } else if (k == 2) {
                        copied += shared.toString().length();
                    } else {
                        shared.append(TEXT).append(op);
                    }
                } catch (RuntimeException ignored) {
                    // A JVM StringBuilder shared without a lock may throw; see the class comment.
                }
            }
            for (int i = 0; i < 8; i++) {
                Filler f = new Filler();
                f.a = op;
                f.b = i;
                f.c = id;
                sink[(op * 8 + i) & 15] = f;
            }
            sum += op;
        }
        sums[id] = sum;
        copiedChars[id] = copied;
    }
}
