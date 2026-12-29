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

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// [WebClient#setFollowRedirects]: `/3` redirects to `/2`, on to `/0`, which
/// answers 200.
class WebClientRedirectTest {
    private final List<String> seen = new CopyOnWriteArrayList<String>();
    private HttpServer server;
    private String base;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            seen.add(path);
            int left = "/bad".equals(path) ? -1 : Integer.parseInt(path.substring(1));
            if (left != 0) {
                exchange.getResponseHeaders().set("Location",
                        left < 0 ? "ftp://example.invalid/x" : "/" + (left - 1));
            }
            if (left == 9) {
                // More than a client reads of any response.
                exchange.getResponseHeaders().set("Location", "/0");
                exchange.sendResponseHeaders(302, 1L << 40);
                exchange.getResponseBody().write(new byte[70000]);
                exchange.getResponseBody().flush();
                return;
            }
            exchange.sendResponseHeaders(left == 0 ? 200 : 302, -1);
            exchange.close();
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private Web.Result get(WebClient client, String path, List<String> headers)
            throws IOException {
        try {
            return client.request("GET", base + path, headers, null);
        } finally {
            client.close();
        }
    }

    /// The rest of the body never comes: a client that reads it fails.
    @Test
    void theBodyOfAFollowedRedirectIsNotRead() throws Exception {
        assertEquals(200, get(new WebClient().setFollowRedirects(3).setReadTimeoutMillis(2000), "/9",
                Collections.<String>emptyList()).getStatus());
    }

    @Test
    void zeroHandsTheRedirectBack() throws Exception {
        Web.Result result = get(new WebClient().setFollowRedirects(0), "/3", null);
        assertEquals(302, result.getStatus());
        assertEquals("/2", result.getHeader("Location"));
        assertEquals(Collections.singletonList("/3"), seen);
    }

    @Test
    void followsUpToTheLimitAndFailsPastIt() throws Exception {
        assertEquals(200, get(new WebClient().setFollowRedirects(3), "/3", null).getStatus());
        assertEquals(4, seen.size());
        seen.clear();
        IOException err = assertThrows(IOException.class,
                () -> get(new WebClient().setFollowRedirects(2), "/3", null));
        assertTrue(err.getMessage().contains("redirects"), err.getMessage());
        assertEquals(3, seen.size());
    }

    @Test
    void neverFollowsOutOfHttp() {
        assertThrows(IOException.class,
                () -> get(new WebClient().setFollowRedirects(3), "/bad", null));
    }

    @Test
    void aLimitDoesNotMakeARequestWithHeadersFollow() throws Exception {
        assertEquals(302, get(new WebClient().setFollowRedirects(3), "/1",
                Collections.singletonList("X-Token: secret")).getStatus());
        assertEquals(1, seen.size());
    }

    @Test
    void theDefaultStillFollows() throws Exception {
        assertEquals(-1, new WebClient().getFollowRedirects());
        assertEquals(200, get(new WebClient(), "/3", null).getStatus());
    }

    @Test
    void refusesANegativeLimit() {
        assertThrows(IllegalArgumentException.class, () -> new WebClient().setFollowRedirects(-1));
    }
}
