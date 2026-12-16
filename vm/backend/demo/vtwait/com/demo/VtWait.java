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
package com.demo;

import com.codename1.backend.HttpServer;
import com.codename1.backend.WebClient;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * java.util.concurrent waits on virtual threads must not hold their host.
 *
 * Two hosts. "/" takes the one permit of a Semaphore and, holding it, makes an
 * outbound request to this server's "/slow", which sleeps -- so the holder
 * PARKS on I/O and needs a host to resume on. Every other "/" waits for the
 * permit. If that wait blocks the host's OS thread (Object.wait), two waiters
 * take both hosts, "/slow" never runs and the holder never resumes: every
 * request times out. With the wait napping, all of them finish.
 *
 * "/latch" does the same through a CountDownLatch the slow request counts down.
 *
 * "/queue", "/lock" and "/monitor" are the waits that sit directly on
 * Object.wait under a monitor -- a LinkedBlockingQueue take, a ReentrantLock
 * held across the outbound call, and a plain synchronized wait/notifyAll --
 * which blocked the host until Object.wait learned to nap on a virtual thread
 * holding only the monitor it waits on.
 *
 * Usage: VtWait PORT. vtwait.py drives it and exits 1 unless every request
 * answers 200 in time.
 */
public class VtWait {
    static final Semaphore ONE = new Semaphore(1);
    static final ReentrantLock LOCK = new ReentrantLock();
    static final Object MONITOR = new Object();
    static boolean monitorBusy;

    public static void main(String[] args) throws Exception {
        final int port = Integer.parseInt(args[0]);
        final WebClient client = new WebClient().setRequestTimeoutMillis(60000);
        final String slow = "http://127.0.0.1:" + port + "/slow";
        HttpServer.start("127.0.0.1", port, 512, 2, new HttpServer.Handler() {
            public HttpServer.Response handle(HttpServer.Request request) throws Exception {
                String target = request.getTarget();
                if (target.startsWith("/slow")) {
                    Thread.sleep(150);
                    return HttpServer.Response.text(200, "slow");
                }
                if (target.startsWith("/latch")) {
                    final CountDownLatch done = new CountDownLatch(1);
                    // The latch is counted down by a request on another virtual
                    // thread; this one waits for it like any await().
                    new Thread(new Runnable() {
                        public void run() {
                            try {
                                client.get(slow);
                            } catch (Exception ignored) {
                            }
                            done.countDown();
                        }
                    }).start();
                    done.await();
                    return HttpServer.Response.text(200, "latched");
                }
                if (target.startsWith("/timed")) {
                    // A one-shot timed wait must wait its whole timeout when not
                    // signalled (Condition.await reads any return as "timed out"),
                    // and return promptly when it is.
                    final ReentrantLock own = new ReentrantLock();
                    final Condition cond = own.newCondition();
                    long t0 = System.currentTimeMillis();
                    boolean signalled;
                    own.lock();
                    try {
                        signalled = cond.await(300, TimeUnit.MILLISECONDS);
                    } finally {
                        own.unlock();
                    }
                    long unsignalled = System.currentTimeMillis() - t0;
                    new Thread(new Runnable() {
                        public void run() {
                            own.lock();
                            try {
                                cond.signalAll();
                            } finally {
                                own.unlock();
                            }
                        }
                    }).start();
                    long t1 = System.currentTimeMillis();
                    boolean woke;
                    own.lock();
                    try {
                        woke = cond.await(5, TimeUnit.SECONDS);
                    } finally {
                        own.unlock();
                    }
                    long signalledMs = System.currentTimeMillis() - t1;
                    boolean ok = !signalled && unsignalled >= 295 && signalledMs < 4000;
                    return HttpServer.Response.text(ok ? 200 : 500, "unsignalled=" + signalled + "/"
                            + unsignalled + "ms signalled=" + woke + "/" + signalledMs + "ms");
                }
                if (target.startsWith("/queue")) {
                    final LinkedBlockingQueue<String> handoff = new LinkedBlockingQueue<String>();
                    new Thread(new Runnable() {
                        public void run() {
                            String got = "failed";
                            try {
                                got = "status " + client.get(slow).getStatus();
                            } catch (Exception ignored) {
                            }
                            handoff.offer(got);
                        }
                    }).start();
                    String got = handoff.poll(30, TimeUnit.SECONDS);
                    return HttpServer.Response.text(got == null ? 504 : 200, String.valueOf(got));
                }
                if (target.startsWith("/lock")) {
                    LOCK.lock();
                    try {
                        return HttpServer.Response.text(client.get(slow).getStatus(), "locked");
                    } finally {
                        LOCK.unlock();
                    }
                }
                if (target.startsWith("/monitor")) {
                    synchronized (MONITOR) {
                        while (monitorBusy) {
                            MONITOR.wait();
                        }
                        monitorBusy = true;
                    }
                    try {
                        return HttpServer.Response.text(client.get(slow).getStatus(), "monitor");
                    } finally {
                        synchronized (MONITOR) {
                            monitorBusy = false;
                            MONITOR.notifyAll();
                        }
                    }
                }
                ONE.acquire();
                try {
                    int status = client.get(slow).getStatus();
                    return HttpServer.Response.text(status, "ok");
                } finally {
                    ONE.release();
                }
            }
        });
        System.out.println("vtwait listening on " + port);
        while (true) {
            Thread.sleep(60000);
        }
    }
}
