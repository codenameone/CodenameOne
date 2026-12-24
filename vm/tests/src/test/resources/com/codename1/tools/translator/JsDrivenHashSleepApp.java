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
 * Pins what a body that suspends at a synchronous call site gives back.
 *
 * hashCode() call sites are emitted synchronous and drive a generator
 * implementation (JavascriptSuspensionAnalysis.isDrivenSignature). A synchronized
 * hashCode() that sleeps cannot sleep there, so the driver fails with its named
 * error. The frame it abandons owns the receiver's monitor: a synchronized method
 * releases it in a JavaScript finally, a synchronized block in a catch-any handler,
 * and left suspended the frame runs neither, keeps the monitor for good, and every
 * other thread that locks the key waits for ever. The SQLite callback in port.js
 * reaches the same driver.
 *
 * Bits:
 *   1  map.put on the synchronized-method key threw
 *   2  the throwable carries the driver's message
 *   4  another thread could lock that key afterwards
 *   8  map.put on the synchronized-block key failed with the driver's message
 *  16  another thread could lock that key afterwards
 *  32  another thread could lock the key whose synchronized block kept catching
 *      the driver's error and sleeping again -- more often than the driver throws
 *      it, so the frame is abandoned with its catch-any handler never run
 *  64  a hashCode() that wait()s on a monitor its CALLER holds fails with the
 *      driver's message, and the caller still owns that monitor afterwards: a wait
 *      that released it first left the caller's notifyAll and monitorexit to throw
 *      IllegalMonitorStateException
 * 128  another thread could lock that monitor afterwards
 *
 * result == 255 means all held.
 */
public class JsDrivenHashSleepApp {
    public static volatile int result;
    static volatile boolean locked;

    static final class Key {
        public synchronized int hashCode() {
            try {
                Thread.sleep(1);
            } catch (InterruptedException e) {
                return 0;
            }
            return 42;
        }

        public boolean equals(Object o) {
            return o == this;
        }
    }

    /// The same, holding the monitor through a synchronized BLOCK, which releases it in
    /// a catch-any handler rather than in a JavaScript finally.
    static final class BlockKey {
        public int hashCode() {
            synchronized (this) {
                try {
                    Thread.sleep(1);
                } catch (InterruptedException e) {
                    return 0;
                }
                return 43;
            }
        }

        public boolean equals(Object o) {
            return o == this;
        }
    }

    static volatile boolean blockLocked;

    /// A body that swallows the driver's error and blocks again, twenty times, inside a
    /// synchronized BLOCK. The driver gives up on it before it gets out, so the
    /// catch-any handler that would release the monitor never runs.
    static final class CatchingKey {
        public int hashCode() {
            synchronized (this) {
                for (int i = 0; i < 20; i++) {
                    try {
                        Thread.sleep(1);
                    } catch (Throwable t) {
                        // Swallowed: the frame keeps trying to block.
                    }
                }
                // Never reached while the driver gives up first (20 blocks against its bound,
                // cn1_ivsUnwind's 16): if it is, the monitor was released by this body's own
                // monitorexit, and bit 32 no longer says anything about cn1_ivsRelease.
                catchingFinished = true;
                return 44;
            }
        }

        public boolean equals(Object o) {
            return o == this;
        }
    }

    static volatile boolean catchingLocked;
    static volatile boolean catchingFinished;

    /// Waits on a monitor the code calling hashCode() already holds.
    static final class WaitKey {
        final Object outer;

        WaitKey(Object outer) {
            this.outer = outer;
        }

        public int hashCode() {
            synchronized (outer) {
                try {
                    outer.wait(1);
                } catch (InterruptedException e) {
                    return 0;
                }
                return 45;
            }
        }

        public boolean equals(Object o) {
            return o == this;
        }
    }

    static volatile boolean outerLocked;

    public static void main(String[] args) throws Exception {
        final Key key = new Key();
        java.util.HashMap<Object, Object> map = new java.util.HashMap<Object, Object>();
        try {
            map.put(key, "v");
        } catch (Throwable t) {
            result |= 1;
            String message = t.getMessage();
            if (message != null && message.indexOf("sync virtual dispatch reached a blocking method") >= 0) {
                result |= 2;
            }
        }
        Thread other = new Thread() {
            public void run() {
                synchronized (key) {
                    locked = true;
                }
            }
        };
        // A leaked monitor leaves this thread blocked; it must not keep the run alive.
        other.setDaemon(true);
        other.start();
        for (int i = 0; i < 500 && !locked; i++) {
            Thread.sleep(2);
        }
        if (locked) {
            result |= 4;
        }
        final BlockKey blockKey = new BlockKey();
        try {
            map.put(blockKey, "v");
        } catch (Throwable t) {
            String message = t.getMessage();
            if (message != null && message.indexOf("sync virtual dispatch reached a blocking method") >= 0) {
                result |= 8;
            }
        }
        Thread blockOther = new Thread() {
            public void run() {
                synchronized (blockKey) {
                    blockLocked = true;
                }
            }
        };
        blockOther.setDaemon(true);
        blockOther.start();
        for (int i = 0; i < 500 && !blockLocked; i++) {
            Thread.sleep(2);
        }
        if (blockLocked) {
            result |= 16;
        }
        final CatchingKey catchingKey = new CatchingKey();
        try {
            map.put(catchingKey, "v");
        } catch (Throwable t) {
            // Expected: the driver's error.
        }
        Thread catchingOther = new Thread() {
            public void run() {
                synchronized (catchingKey) {
                    catchingLocked = true;
                }
            }
        };
        catchingOther.setDaemon(true);
        catchingOther.start();
        for (int i = 0; i < 500 && !catchingLocked; i++) {
            Thread.sleep(2);
        }
        if (catchingLocked && !catchingFinished) {
            result |= 32;
        }
        final Object outer = new Object();
        boolean waitFailed = false;
        boolean stillOwned = false;
        try {
            synchronized (outer) {
                try {
                    map.put(new WaitKey(outer), "v");
                } catch (Throwable t) {
                    String message = t.getMessage();
                    waitFailed = message != null
                            && message.indexOf("sync virtual dispatch reached a blocking method") >= 0;
                }
                outer.notifyAll();
                stillOwned = true;
            }
        } catch (Throwable t) {
            stillOwned = false;
        }
        if (waitFailed && stillOwned) {
            result |= 64;
        }
        Thread outerOther = new Thread() {
            public void run() {
                synchronized (outer) {
                    outerLocked = true;
                }
            }
        };
        outerOther.setDaemon(true);
        outerOther.start();
        for (int i = 0; i < 500 && !outerLocked; i++) {
            Thread.sleep(2);
        }
        if (outerLocked) {
            result |= 128;
        }
    }
}
