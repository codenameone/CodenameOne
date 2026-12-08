/*
 * Copyright (c) 2012-2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation. Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License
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
package com.codename1.impl.javase;

import com.codename1.io.oidc.OidcLoopbackRedirect;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The JavaSE loopback listener, on real sockets: it answers the provider's
 * redirect to its path, ignores everything else, and stops when closed or
 * when its time is up.
 */
public class JavaSEOidcLoopbackRedirectTest {

    /**
     * A browser that makes the given requests, in order, to the listener's
     * port. Like a real one it returns at once and loads on its own thread.
     */
    private static final class FakeBrowser implements JavaSEOidcLoopbackRedirect.Browser {
        final List<String> opened = new ArrayList<String>();
        final List<String> responses = Collections.synchronizedList(new ArrayList<String>());
        String[] requests = new String[0];
        int port;
        Thread loading;

        public void open(String url) {
            opened.add(url);
            loading = new Thread(new Runnable() {
                public void run() {
                    try {
                        for (String r : requests) {
                            responses.add(send(port, r));
                        }
                    } catch (IOException e) {
                        responses.add("FAILED " + e);
                    }
                }
            });
            loading.start();
        }

        void finish() throws InterruptedException {
            loading.join(5000);
        }
    }

    private static String send(int port, String request) throws IOException {
        Socket s = new Socket("127.0.0.1", port);
        try {
            OutputStream out = s.getOutputStream();
            out.write(request.getBytes("ISO-8859-1"));
            out.flush();
            InputStream in = s.getInputStream();
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                b.write(buf, 0, n);
            }
            return new String(b.toByteArray(), "UTF-8");
        } finally {
            s.close();
        }
    }

    private static String get(String target) {
        return "GET " + target + " HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n";
    }

    @Test
    public void theRedirectIsAnsweredAndReturned() throws Exception {
        FakeBrowser browser = new FakeBrowser();
        OidcLoopbackRedirect.Listener l = new JavaSEOidcLoopbackRedirect(browser).listen("127.0.0.1", 0, "/cb");
        try {
            String uri = l.getRedirectUri();
            assertTrue(uri.matches("http://127\\.0\\.0\\.1:\\d+/cb"), uri);
            browser.port = Integer.parseInt(uri.substring("http://127.0.0.1:".length(), uri.length() - 3));
            browser.requests = new String[]{get("/favicon.ico"), "POST /cb HTTP/1.1\r\n\r\n",
                    get("/cb?code=abc&state=xyz")};
            String result = l.await("https://idp.example/auth?x=1", 5000);
            assertEquals(uri + "?code=abc&state=xyz", result);
            browser.finish();
            assertEquals("https://idp.example/auth?x=1", browser.opened.get(0));
            assertTrue(browser.responses.get(0).startsWith("HTTP/1.1 404"), browser.responses.get(0));
            assertTrue(browser.responses.get(1).startsWith("HTTP/1.1 404"), "only a GET is the redirect");
            String page = browser.responses.get(2);
            assertTrue(page.startsWith("HTTP/1.1 200 OK"), page);
            assertTrue(page.contains("Cache-Control: no-store"));
            assertTrue(page.contains("You can close this tab"), page);
        } finally {
            l.close();
        }
    }

    @Test
    public void aRefusalSaysSignInDidNotFinish() throws Exception {
        FakeBrowser browser = new FakeBrowser();
        OidcLoopbackRedirect.Listener l = new JavaSEOidcLoopbackRedirect(browser).listen("localhost", 0, "/");
        try {
            String uri = l.getRedirectUri();
            assertTrue(uri.startsWith("http://localhost:"), "the redirect keeps the host it was given");
            browser.port = Integer.parseInt(uri.substring("http://localhost:".length(), uri.length() - 1));
            browser.requests = new String[]{get("/?error=access_denied&state=s")};
            assertEquals(uri + "?error=access_denied&state=s", l.await("https://idp.example/auth", 5000));
            browser.finish();
            assertTrue(browser.responses.get(0).contains("Sign-in didn't finish"));
        } finally {
            l.close();
        }
    }

    @Test
    public void closingEndsTheWait() throws Exception {
        final OidcLoopbackRedirect.Listener l = new JavaSEOidcLoopbackRedirect(new FakeBrowser())
                .listen("127.0.0.1", 0, "/cb");
        new Thread(new Runnable() {
            public void run() {
                try {
                    Thread.sleep(300);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                l.close();
            }
        }).start();
        long start = System.currentTimeMillis();
        assertNull(l.await("https://idp.example/auth", 60000));
        assertTrue(System.currentTimeMillis() - start < 10000);
        l.close();
    }

    @Test
    public void theWaitEndsAtItsTimeout() throws Exception {
        OidcLoopbackRedirect.Listener l = new JavaSEOidcLoopbackRedirect(new FakeBrowser()).listen("127.0.0.1", 0, "/cb");
        try {
            assertNull(l.await("https://idp.example/auth", 600));
        } finally {
            l.close();
        }
    }

    @Test
    public void aBrowserThatCannotOpenIsAnError() throws Exception {
        OidcLoopbackRedirect.Listener l = new JavaSEOidcLoopbackRedirect(new JavaSEOidcLoopbackRedirect.Browser() {
            public void open(String url) throws Exception {
                throw new IllegalStateException("no browser");
            }
        }).listen("127.0.0.1", 0, "/cb");
        try {
            l.await("https://idp.example/auth", 5000);
            fail("expected an IOException");
        } catch (IOException e) {
            assertTrue(e.getMessage().contains("no browser"), e.getMessage());
        } finally {
            l.close();
        }
    }

    @Test
    public void theHeadIsReadUpToItsBlankLineAndNoFurther() throws Exception {
        String head = JavaSEOidcLoopbackRedirect.readHead(new ByteArrayInputStream(
                "GET /cb HTTP/1.1\r\nHost: x\r\n\r\nBODY".getBytes("ISO-8859-1")));
        assertEquals("GET /cb HTTP/1.1\r\nHost: x\r\n\r\n", head);
        assertEquals("GET /cb HTTP/1.1", JavaSEOidcLoopbackRedirect.firstLine(head));
        assertNull(JavaSEOidcLoopbackRedirect.firstLine("GET /cb"));
        byte[] huge = new byte[JavaSEOidcLoopbackRedirect.MAX_HEAD * 2];
        java.util.Arrays.fill(huge, (byte) 'a');
        assertEquals(JavaSEOidcLoopbackRedirect.MAX_HEAD,
                JavaSEOidcLoopbackRedirect.readHead(new ByteArrayInputStream(huge)).length());
    }
}
