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
import java.util.concurrent.Semaphore;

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
 * Usage: VtWait PORT. vtwait.py drives it and exits 1 unless every request
 * answers 200 in time.
 */
public class VtWait {
    static final Semaphore ONE = new Semaphore(1);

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
