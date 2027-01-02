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
package com.codename1.backend;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/// Closes connections that were answered before everything the client sent was read.
///
/// A 413 goes out while the upload it refuses is still arriving. Closing a socket with
/// unread bytes, or one that bytes still arrive on, makes the kernel send a reset, and a
/// reset throws away what the client has received and not read yet: the answer. The client
/// reports a broken connection and never learns that its upload was too large.
///
/// So the sending half is closed first, which is the end of the answer, and what still
/// arrives is read and thrown away until the client closes or its time is up (RFC 9112,
/// 9.6). One thread of its own does this for every such connection of a server: a worker or
/// a virtual-thread host would wait on a client that owes nothing but its goodbye. It is
/// started for the first one and ends when there has been none for a while.
final class LingeringClose {
    /// How long a client may send nothing before its connection is closed.
    static final int IDLE_MILLIS = 5000;
    /// How long it may go on sending an upload that has been refused.
    static final int TOTAL_MILLIS = 30000;
    /// More than these at once are closed without the wait: the answer may be lost, and
    /// the descriptors are not held by clients that keep sending refused requests.
    static final int MAX_LINGERING = 1024;

    private static final int TICK_MILLIS = 500;
    private static final int TICKS_BEFORE_EXIT = 20;

    /// Counted down for each descriptor closed: until then it is a connection of the server.
    private final AtomicInteger openConnections;
    /// Descriptor to its two deadlines, {idle, total}. Under the lock of `this`, as is
    /// every read and close: a number closed by stop() while the thread reads from it would
    /// be another connection's.
    private final Map lingering = new HashMap();
    private Reactor reactor;
    private boolean stopped;

    LingeringClose(AtomicInteger openConnections) {
        this.openConnections = openConnections;
    }

    /// Takes over `fd`, which nobody else may use any more and no poller may watch.
    void begin(int fd) {
        // Said first, and outside the lock: the client has the end of its answer whatever
        // happens to the rest.
        ServerSocket.shutdownOutput(fd);
        synchronized (this) {
            if (!stopped && lingering.size() < MAX_LINGERING) {
                try {
                    ServerSocket.setBlocking(fd, false);
                    if (reactor == null) {
                        startThread();
                    }
                    reactor.add(fd, Reactor.READ);
                    long now = System.currentTimeMillis();
                    lingering.put(Integer.valueOf(fd),
                            new long[] {now + IDLE_MILLIS, now + TOTAL_MILLIS});
                    return;
                } catch (IOException err) {
                    // No poller, or it refused the descriptor: closed below, as it would
                    // have been without the wait.
                }
            }
        }
        close(fd);
    }

    /// Closes what is left, at the end of the server.
    synchronized void stop() {
        stopped = true;
        // The thread closes the poller when it sees this, within a tick.
        for (Object fd : new ArrayList(lingering.keySet())) {
            close(((Integer) fd).intValue());
        }
        lingering.clear();
    }

    private void startThread() throws IOException {
        final Reactor mine = Reactor.create();
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                drain(mine);
            }
        }, "cn1-lingering-close");
        thread.setDaemon(true);
        thread.start();
        reactor = mine;
    }

    private void drain(Reactor mine) {
        int[] ready = new int[64];
        byte[] discarded = new byte[65536];
        int idleTicks = 0;
        while (true) {
            int count = 0;
            boolean failed = false;
            try {
                count = mine.await(ready, TICK_MILLIS);
            } catch (IOException err) {
                failed = true;
            }
            synchronized (this) {
                for (int iter = 0 ; iter < count ; iter++) {
                    discard(mine, ready[iter], discarded);
                }
                closeExpired(mine, failed ? Long.MAX_VALUE : System.currentTimeMillis());
                idleTicks = lingering.isEmpty() ? idleTicks + 1 : 0;
                if (stopped || failed || idleTicks > TICKS_BEFORE_EXIT) {
                    // In one step with the decision, so that a begin() after it starts
                    // another thread and one before it is seen here.
                    reactor = null;
                    mine.close();
                    return;
                }
            }
        }
    }

    /// One read for each time it is ready, so that one fast client does not hold up the rest.
    private void discard(Reactor mine, int fd, byte[] into) {
        long[] deadlines = (long[]) lingering.get(Integer.valueOf(fd));
        if (deadlines == null) {
            return;
        }
        int n;
        try {
            n = ServerSocket.read(fd, into, 0, into.length);
        } catch (ServerSocket.TimeoutException err) {
            n = 0;              // nothing there after all
        } catch (IOException err) {
            n = -1;             // the client went away
        }
        if (n > 0) {
            deadlines[0] = System.currentTimeMillis() + IDLE_MILLIS;
        } else if (n < 0) {
            lingering.remove(Integer.valueOf(fd));
            mine.remove(fd);
            close(fd);
        }
    }

    private void closeExpired(Reactor mine, long now) {
        List expired = null;
        Iterator entries = lingering.entrySet().iterator();
        while (entries.hasNext()) {
            Map.Entry entry = (Map.Entry) entries.next();
            long[] deadlines = (long[]) entry.getValue();
            if (now >= deadlines[0] || now >= deadlines[1]) {
                if (expired == null) {
                    expired = new ArrayList();
                }
                expired.add(entry.getKey());
                entries.remove();
            }
        }
        if (expired != null) {
            for (Object key : expired) {
                int fd = ((Integer) key).intValue();
                mine.remove(fd);
                close(fd);
            }
        }
    }

    private void close(int fd) {
        ServerSocket.closeFd(fd);
        openConnections.decrementAndGet();
    }
}
