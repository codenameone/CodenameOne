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
package com.codename1.io.link;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;

/// Two links joined back to back in memory: what one writes the other reads.
/// For tests and for a simulated device a driver can talk to without
/// hardware.
///
/// ```java
/// MemoryLink[] pair = MemoryLink.pair();
/// ByteLink tillSide = pair[0];
/// ByteLink deviceSide = pair[1]; // answer from a test thread
/// ```
public final class MemoryLink extends ByteLink {
    private final Pipe incoming;
    private final Pipe outgoing;
    private boolean closed;

    private MemoryLink(Pipe incoming, Pipe outgoing) {
        this.incoming = incoming;
        this.outgoing = outgoing;
    }

    /// Two connected links.
    ///
    /// #### Returns
    ///
    /// the two ends; either may be the device's
    public static MemoryLink[] pair() {
        Pipe a = new Pipe();
        Pipe b = new Pipe();
        return new MemoryLink[] {new MemoryLink(a, b), new MemoryLink(b, a)};
    }

    @Override
    public void open() {
        // Always connected.
    }

    @Override
    public boolean isOpen() {
        return !closed;
    }

    @Override
    public void write(byte[] data, int offset, int length) throws IOException {
        if (closed || outgoing.isClosed()) {
            throw new IOException("The link is closed");
        }
        byte[] copy = new byte[length];
        System.arraycopy(data, offset, copy, 0, length);
        outgoing.append(copy);
    }

    @Override
    public int read(byte[] buffer, int offset, int length, int timeout) throws IOException {
        long end = System.currentTimeMillis() + timeout;
        while (true) {
            if (closed) {
                throw new IOException("The link is closed");
            }
            int n = incoming.take(buffer, offset, length);
            if (n > 0) {
                return n;
            }
            if (incoming.isClosed()) {
                throw new IOException("The other end closed the link");
            }
            if (System.currentTimeMillis() >= end) {
                return 0;
            }
            pause(2);
        }
    }

    @Override
    public void close() {
        closed = true;
        outgoing.close();
        incoming.close();
    }

    /// One direction: an immutable byte array swapped atomically, so the
    /// writer's thread and the reader's need no lock.
    private static final class Pipe {
        private final AtomicReference<byte[]> data = new AtomicReference<byte[]>(new byte[0]);
        private final AtomicReference<Boolean> closed = new AtomicReference<Boolean>(Boolean.FALSE);

        void append(byte[] more) {
            while (true) {
                byte[] cur = data.get();
                byte[] next = new byte[cur.length + more.length];
                System.arraycopy(cur, 0, next, 0, cur.length);
                System.arraycopy(more, 0, next, cur.length, more.length);
                if (data.compareAndSet(cur, next)) {
                    return;
                }
            }
        }

        int take(byte[] buffer, int offset, int length) {
            while (true) {
                byte[] cur = data.get();
                if (cur.length == 0) {
                    return 0;
                }
                int n = Math.min(length, cur.length);
                byte[] rest = new byte[cur.length - n];
                System.arraycopy(cur, n, rest, 0, rest.length);
                if (data.compareAndSet(cur, rest)) {
                    System.arraycopy(cur, 0, buffer, offset, n);
                    return n;
                }
            }
        }

        void close() {
            closed.set(Boolean.TRUE);
        }

        boolean isClosed() {
            return closed.get().booleanValue();
        }
    }
}
