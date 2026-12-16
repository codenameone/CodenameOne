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
import java.awt.GraphicsEnvironment;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;

/**
 * Signs in through the user's default browser with a loopback redirect
 * (RFC 8252 section 7.3), as command-line tools do: listens on
 * {@code 127.0.0.1}, opens the browser at the authorization URL, and answers
 * the provider's redirect with a page telling the user to go back to the app.
 * The JavaSE port registers it with
 * {@link com.codename1.io.oidc.SystemBrowser#setLoopbackProvider(OidcLoopbackRedirect)}.
 */
public class JavaSEOidcLoopbackRedirect implements OidcLoopbackRedirect {

    /** Opens a URL in the default browser. */
    public interface Browser {
        void open(String url) throws Exception;
    }

    /** The longest request head read; anything longer is refused. */
    static final int MAX_HEAD = 16 * 1024;

    private final Browser browser;

    public JavaSEOidcLoopbackRedirect(Browser browser) {
        this.browser = browser;
    }

    @Override
    public boolean isSupported() {
        return !GraphicsEnvironment.isHeadless();
    }

    @Override
    public Listener listen(String host, int port, String path) throws IOException {
        ServerSocket server = new ServerSocket();
        try {
            server.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 8);
        } catch (IOException e) {
            server.close();
            throw e;
        }
        return new LoopbackListener(server, host, path, browser);
    }

    static final class LoopbackListener implements Listener {
        private final ServerSocket server;
        private final String origin;
        private final String path;
        private final Browser browser;
        private volatile boolean closed;

        LoopbackListener(ServerSocket server, String host, String path, Browser browser) {
            this.server = server;
            this.origin = "http://" + host + ":" + server.getLocalPort();
            this.path = path;
            this.browser = browser;
        }

        @Override
        public String getRedirectUri() {
            return origin + path;
        }

        @Override
        public String await(String authUrl, long timeoutMillis) throws IOException {
            try {
                browser.open(authUrl);
            } catch (Exception e) {
                throw new IOException("Couldn't open the browser: " + e.getMessage(), e);
            }
            long deadline = System.currentTimeMillis() + timeoutMillis;
            server.setSoTimeout(250);
            while (!closed) {
                if (System.currentTimeMillis() >= deadline) {
                    return null;
                }
                Socket socket;
                try {
                    socket = server.accept();
                } catch (SocketTimeoutException tick) {
                    continue;
                } catch (IOException e) {
                    if (closed) {
                        return null;
                    }
                    throw e;
                }
                try {
                    String target = answer(socket);
                    if (target != null) {
                        return origin + target;
                    }
                } catch (IOException oneBadRequest) {
                    // A request that breaks off is not the redirect; keep listening.
                } finally {
                    socket.close();
                }
            }
            return null;
        }

        /**
         * Reads one request and answers it. Returns its target when it is
         * the redirect (a GET to the path), else null.
         */
        String answer(Socket socket) throws IOException {
            socket.setSoTimeout(5000);
            String target = requestTarget(socket.getInputStream());
            OutputStream out = socket.getOutputStream();
            if (target == null) {
                respond(out, "404 Not Found", "Not found.");
                return null;
            }
            boolean failed = target.indexOf("?error=") >= 0 || target.indexOf("&error=") >= 0;
            respond(out, "200 OK", failed
                    ? page("Sign-in didn't finish", "Go back to the app to see why. You can close this tab.")
                    : page("You can close this tab", "Go back to the app to continue."));
            return target;
        }

        /** The target of a GET to {@link #path}, or null for anything else. */
        String requestTarget(InputStream in) throws IOException {
            String line = firstLine(readHead(in));
            if (line == null || !line.startsWith("GET ")) {
                return null;
            }
            int end = line.indexOf(' ', 4);
            if (end < 0) {
                return null;
            }
            String target = line.substring(4, end);
            int q = target.indexOf('?');
            String p = q < 0 ? target : target.substring(0, q);
            return p.equals(path) ? target : null;
        }

        @Override
        public void close() {
            closed = true;
            try {
                server.close();
            } catch (IOException ignored) {
                // Closing is best effort; the socket is gone either way.
            }
        }
    }

    static String readHead(InputStream in) throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int matched = 0;
        while (head.size() < MAX_HEAD) {
            int b = in.read();
            if (b < 0) {
                break;
            }
            head.write(b);
            matched = (b == (matched % 2 == 0 ? '\r' : '\n')) ? matched + 1 : (b == '\r' ? 1 : 0);
            if (matched == 4) {
                break;
            }
        }
        return new String(head.toByteArray(), "ISO-8859-1");
    }

    static String firstLine(String head) {
        int end = head.indexOf("\r\n");
        return end < 0 ? null : head.substring(0, end);
    }

    static String page(String heading, String text) {
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                + "<title>" + heading + "</title></head>"
                + "<body style=\"font-family:system-ui,sans-serif;max-width:32em;margin:4em auto;padding:0 1em\">"
                + "<h1 style=\"font-size:1.4em\">" + heading + "</h1><p>" + text + "</p></body></html>";
    }

    private static void respond(OutputStream out, String status, String body) throws IOException {
        byte[] bytes = body.getBytes("UTF-8");
        String head = "HTTP/1.1 " + status + "\r\n"
                + "Content-Type: text/html; charset=utf-8\r\n"
                + "Content-Length: " + bytes.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Referrer-Policy: no-referrer\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes("ISO-8859-1"));
        out.write(bytes);
        out.flush();
    }
}
