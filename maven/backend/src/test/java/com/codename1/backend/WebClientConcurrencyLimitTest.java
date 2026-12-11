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
package com.codename1.backend;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A burst through ONE client must not become a burst of connections. Found on the
/// native server: 100 concurrent APNs sends on one key opened 130 TLS connections,
/// where Spring's client multiplexes them over one.
class WebClientConcurrencyLimitTest {

    @Test
    @DisplayName("a burst of 30 requests runs at most the client's limit at once, and all succeed")
    void burstIsBounded() throws Exception {
        AtomicInteger now = new AtomicInteger();
        AtomicInteger peak = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", exchange -> {
            int in = now.incrementAndGet();
            peak.accumulateAndGet(in, Math::max);
            try {
                Thread.sleep(100);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            now.decrementAndGet();
            byte[] body = "ok".getBytes("UTF-8");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        WebClient client = new WebClient();
        try {
            assertEquals(WebClient.DEFAULT_MAX_CONCURRENT_REQUESTS, client.getMaxConcurrentRequests());
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
            AtomicReference<Throwable> failed = new AtomicReference<Throwable>();
            AtomicInteger ok = new AtomicInteger();
            List<Thread> threads = new ArrayList<Thread>();
            for (int i = 0; i < 30; i++) {
                Thread t = new Thread(() -> {
                    try {
                        if (client.get(url).getStatus() == 200) {
                            ok.incrementAndGet();
                        }
                    } catch (Throwable err) {
                        failed.compareAndSet(null, err);
                    }
                });
                threads.add(t);
                t.start();
            }
            for (Thread t : threads) {
                t.join(60000);
            }
            assertNull(failed.get(), "a request failed: " + failed.get());
            assertEquals(30, ok.get());
            assertTrue(peak.get() <= WebClient.DEFAULT_MAX_CONCURRENT_REQUESTS,
                    "the server saw " + peak.get() + " requests at once");
        } finally {
            client.close();
            server.stop(0);
        }
    }
}
