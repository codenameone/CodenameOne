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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Properties;
import org.junit.jupiter.api.Test;

/// The backend's `/cn1-cors-proxy`, held to the protocol the JavaScript port's
/// network layer reads (the packaged servlet's, CORSProxy.java.template).
class CorsProxyRouteTest {
    private static final HttpServer.Handler UPSTREAM = new HttpServer.Handler() {
        public HttpServer.Response handle(HttpServer.Request request) {
            String path = request.getTarget();
            if (path.startsWith("/missing")) {
                return HttpServer.Response.text(404, "gone");
            }
            if (path.startsWith("/moved")) {
                return HttpServer.Response.text(302, "").header("Location", "/elsewhere");
            }
            return HttpServer.Response.text(200, "cookie=" + request.getHeader("Cookie")
                    + " origin=" + request.getHeader("Origin")
                    + " referer=" + request.getHeader("Referer"))
                    .header("Set-Cookie", "s=1")
                    .header("Content-Security-Policy", "default-src 'none'");
        }
    };

    private static Backend start(Properties settings) throws Exception {
        settings.setProperty(Config.SERVER_PORT, "0");
        settings.setProperty("cn1.corsProxy.enabled", "true");
        return Backend.builder(Config.of(settings, "test")).quiet().corsProxy()
                .handler(UPSTREAM).start();
    }

    private static HttpURLConnection get(Backend b, String path, String target) throws Exception {
        URL url = new URL("http://127.0.0.1:" + b.getServer().getPort() + path + "?_target="
                + URLEncoder.encode(target, "UTF-8"));
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setInstanceFollowRedirects(false);
        return c;
    }

    private static String body(HttpURLConnection c) throws Exception {
        InputStream in = c.getResponseCode() >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
        in.close();
        return new String(out.toByteArray(), "UTF-8");
    }

    @Test
    void speaksTheJavaScriptPortProtocol() throws Exception {
        Properties settings = new Properties();
        settings.setProperty("cn1.corsProxy.allowedTargets", "127.0.0.1");
        Backend b = start(settings);
        try {
            String up = "http://127.0.0.1:" + b.getServer().getPort();
            HttpURLConnection c = get(b, "/cn1-cors-proxy", up + "/data");
            c.setRequestProperty("X-CN1-Cookie", "a=b");
            c.setRequestProperty("Cookie", "session=the-servers-own");
            c.setRequestProperty("Origin", "http://page.example");
            c.setRequestProperty("Referer", "http://page.example/index.html");
            assertEquals(200, c.getResponseCode());
            assertEquals("cookie=a=b origin=null referer=null", body(c));
            assertEquals("s=1", c.getHeaderField("X-CN1-Set-Cookie"));
            assertNull(c.getHeaderField("Set-Cookie"));
            // The upstream CSP is replaced by the proxy's own sandbox.
            assertEquals("sandbox", c.getHeaderField("Content-Security-Policy"));
            assertEquals("no-store", c.getHeaderField("Cache-Control"));
            assertEquals("nosniff", c.getHeaderField("X-Content-Type-Options"));
            assertNull(c.getHeaderField("X-CN1-Status"));

            // The server's own cookie never travels, with or without X-CN1-Cookie.
            c = get(b, "/cn1-cors-proxy", up + "/data");
            c.setRequestProperty("Cookie", "session=the-servers-own");
            assertEquals("cookie=null origin=null referer=null", body(c));

            c = get(b, "/cn1-cors-proxy", up + "/missing");
            assertEquals(200, c.getResponseCode(), "a 404 upstream is a 200 to the client");
            assertEquals("404", c.getHeaderField("X-CN1-Status"));
            assertEquals("gone", body(c));

            c = get(b, "/cn1-cors-proxy", up + "/moved");
            assertEquals(200, c.getResponseCode(), "redirects are handed back, not followed");
            assertEquals("302", c.getHeaderField("X-CN1-Status"));
            assertEquals("/elsewhere", c.getHeaderField("X-CN1-Location"));
            assertNull(c.getHeaderField("Location"));

            assertEquals(403, get(b, "/cn1-cors-proxy", "http://other.example/").getResponseCode());
            assertEquals(400, get(b, "/cn1-cors-proxy", "file:///etc/passwd").getResponseCode());
        } finally {
            b.stop();
        }
    }

    @Test
    void anOpenProxyRefusesTheServersOwnNetwork() throws Exception {
        Backend b = start(new Properties());
        try {
            String[] internal = {"http://127.0.0.1:" + b.getServer().getPort() + "/data",
                "http://localhost/", "http://169.254.169.254/latest/meta-data/",
                "http://10.1.2.3/", "http://192.168.0.1/", "http://[::1]/",
                "http://127.0.0.1./", "http://localhost./", "http://127.1/",
                "http://2130706433/", "http://0x7f.0.0.1/", "http://0177.0.0.1/",
                "http://[0:0:0:0:0:0:0:1]/", "http://[::127.0.0.1]/", "http://[::ffff:7f00:1]/"};
            for (String target : internal) {
                assertEquals(403, get(b, "/cn1-cors-proxy", target).getResponseCode(), target);
            }
        } finally {
            b.stop();
        }
    }

    @Test
    void servedBesideTheWebBuild() throws Exception {
        Properties settings = new Properties();
        settings.setProperty("cn1.corsProxy.allowedTargets", "127.0.0.1");
        settings.setProperty(Config.WEBAPP_PATH, "/app");
        Backend b = start(settings);
        try {
            String up = "http://127.0.0.1:" + b.getServer().getPort() + "/data";
            assertEquals(200, get(b, "/app/cn1-cors-proxy", up).getResponseCode());
            // The root path is the application's (UPSTREAM answers it), not the proxy's.
            HttpURLConnection root = get(b, "/cn1-cors-proxy", up);
            assertTrue(body(root).startsWith("cookie="));
            assertNull(root.getHeaderField("X-CN1-Set-Cookie"));
        } finally {
            b.stop();
        }
    }

    @Test
    void allowListMatchesOriginsHostsAndSuffixes() {
        CorsProxyRoute route = new CorsProxyRoute("/cn1-cors-proxy",
                CorsProxyRoute.parse("https://api.example.com/, cdn.example.net,*.example.org"), null);
        assertTrue(route.isAllowed("https://api.example.com/x", "api.example.com"));
        assertFalse(route.isAllowed("http://api.example.com/x", "api.example.com"));
        assertTrue(route.isAllowed("http://cdn.example.net:8080/x", "cdn.example.net:8080"));
        assertTrue(route.isAllowed("https://a.b.example.org/", "a.b.example.org"));
        assertFalse(route.isAllowed("https://example.org/", "example.org"));
        assertFalse(route.isAllowed("https://evil.com/", "evil.com"));
    }

    @Test
    void resolvedAddressesAreClassified() {
        byte[][] internal = {{127, 0, 0, 1}, {10, 0, 0, 1}, {(byte) 172, 20, 0, 1},
            {(byte) 192, (byte) 168, 1, 1}, {(byte) 169, (byte) 254, (byte) 169, (byte) 254},
            {100, 64, 0, 1}, {0, 0, 0, 0}, {(byte) 224, 0, 0, 1},
            v6(0, 1), v6(0xfd, 0), v6(0xfe, 0x80)};
        for (byte[] a : internal) {
            assertTrue(CorsProxyRoute.isInternalAddress(a), java.util.Arrays.toString(a));
        }
        byte[] mappedLoopback = new byte[16];
        mappedLoopback[10] = (byte) 0xff;
        mappedLoopback[11] = (byte) 0xff;
        mappedLoopback[12] = 127;
        mappedLoopback[15] = 1;
        assertTrue(CorsProxyRoute.isInternalAddress(mappedLoopback));
        assertFalse(CorsProxyRoute.isInternalAddress(new byte[] {93, (byte) 184, (byte) 216, 34}));
        assertFalse(CorsProxyRoute.isInternalAddress(v6(0x26, 0x06)));
    }

    /// A 16-byte address with the given first two bytes, or ::1 for (0, 1).
    private static byte[] v6(int first, int second) {
        byte[] a = new byte[16];
        if (first == 0) {
            a[15] = (byte) second;
        } else {
            a[0] = (byte) first;
            a[1] = (byte) second;
        }
        return a;
    }

    @Test
    void offUnlessTheBuildLinkedIt() throws Exception {
        Properties settings = new Properties();
        settings.setProperty(Config.SERVER_PORT, "0");
        Backend b = Backend.builder(Config.of(settings, "test")).quiet().corsProxy()
                .handler(new HttpServer.Handler() {
                    public HttpServer.Response handle(HttpServer.Request request) {
                        return HttpServer.Response.text(418, "app");
                    }
                }).start();
        try {
            // Linked but not enabled: the application answers the path.
            assertEquals(418, get(b, "/cn1-cors-proxy", "http://example.com/").getResponseCode());
        } finally {
            b.stop();
        }
    }
}
