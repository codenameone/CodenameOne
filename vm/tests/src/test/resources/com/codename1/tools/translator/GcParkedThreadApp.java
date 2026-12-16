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

/**
 * Threads that sit in a blocking wait while another thread allocates.
 *
 * <p>A pool's idle workers are exactly this: parked in {@code Object.wait} until
 * work arrives, for as long as the process lives, while the threads serving
 * requests allocate and the collector cycles. Each cycle has to scan the parked
 * threads' native stacks; doing it by signal-stopping them woke every idle thread
 * once per cycle and spun it in the stop handler, which on a one-core server was
 * most of the CPU it used. The collector now scans them from the capture they took
 * when they parked, and this program is what the gate counts the stops of.
 */
public class GcParkedThreadApp {
    static final Object LOCK = new Object();
    static boolean done;

    static boolean isDone() {
        synchronized (LOCK) {
            return done;
        }
    }

    public static void main(String[] args) throws Exception {
        int waiters = 12;
        int sleepers = 4;
        Thread[] threads = new Thread[waiters + sleepers];
        for (int i = 0; i < waiters; i++) {
            threads[i] = new Thread(new Runnable() {
                public void run() {
                    synchronized (LOCK) {
                        while (!done) {
                            try {
                                LOCK.wait();
                            } catch (InterruptedException e) {
                                return;
                            }
                        }
                    }
                }
            });
        }
        for (int i = 0; i < sleepers; i++) {
            threads[waiters + i] = new Thread(new Runnable() {
                public void run() {
                    while (!isDone()) {
                        try {
                            Thread.sleep(1000);
                        } catch (InterruptedException e) {
                            return;
                        }
                    }
                }
            });
        }
        for (int i = 0; i < threads.length; i++) {
            threads[i].start();
        }
        Thread.sleep(300);

        // Churn: short-lived garbage with a small live window, enough for dozens of
        // cycles in a few seconds on any host.
        long checksum = 0;
        long end = System.currentTimeMillis() + 4000;
        Object[] window = new Object[256];
        int n = 0;
        while (System.currentTimeMillis() < end) {
            for (int i = 0; i < 2000; i++) {
                int[] block = new int[64 + (n & 63)];
                block[0] = n;
                window[n & 255] = block;
                checksum += block.length;
                n++;
            }
        }
        synchronized (LOCK) {
            done = true;
            LOCK.notifyAll();
        }
        for (int i = 0; i < threads.length; i++) {
            threads[i].join();
        }
        System.out.println("PARKED_THREADS=" + threads.length);
        System.out.println("CHECKSUM=" + (checksum > 0));
        System.out.println("GC_PARKED_THREAD_DONE");
    }
}
