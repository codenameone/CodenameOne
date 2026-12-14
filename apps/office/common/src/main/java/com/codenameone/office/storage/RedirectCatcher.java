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
package com.codenameone.office.storage;


import com.codename1.io.Socket;
import com.codename1.io.SocketConnection;
import com.codename1.io.oidc.SystemBrowser;
import com.codename1.ui.CN;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/// Where the browser hands an authorization back to the app. On a desktop that is a
/// one-shot listener on the loopback interface (`http://127.0.0.1:<port>`, RFC 8252
/// section 7.3): the sign-in page opens in the user's own browser, where their Google
/// or Microsoft session already lives, and nothing leaves the machine. On a phone it
/// is the app's own redirect scheme through [SystemBrowser], which uses
/// `ASWebAuthenticationSession` on iOS and Custom Tabs on Android.
/// In a browser it is the JavaScript port's own `oauth-redirect.html`
/// ([SystemBrowser#getPlatformRedirectUri()]): the sign-in opens in a popup and that page
/// hands the redirect back. Register that URI as a Google "Web application" client and
/// on Microsoft's "Single-page application" platform.
public abstract class RedirectCatcher {
    /// The redirect URI to register with the provider and send in the request.
    ///
    /// #### Returns
    ///
    /// the URI
    public abstract String redirectUri();

    /// Opens `authUrl` and blocks until the browser comes back. Call off the EDT.
    ///
    /// #### Parameters
    ///
    /// - `authUrl`: the authorization URL
    ///
    /// #### Returns
    ///
    /// the redirect URL, or a request target such as `/?code=...&state=...`
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the sign-in was cancelled or timed out
    public abstract String await(String authUrl) throws IOException;

    /// Gives up a sign-in that is waiting in [#await(String)], which then throws a
    /// cancelled [SignInException] and frees what it listened on. Does nothing when no
    /// sign-in is waiting or the platform's own sheet owns the wait.
    public void cancel() {
    }

    /// The catcher for this device: loopback on a desktop that can listen, the app's
    /// redirect scheme otherwise.
    ///
    /// #### Returns
    ///
    /// the catcher
    public static RedirectCatcher forDevice() {
        String custom = CN.getProperty("office.oauth.redirect", null);
        boolean defaultRedirect = custom == null || custom.length() == 0
                || custom.startsWith("http://127.0.0.1") || custom.startsWith("http://localhost");
        // A web build: the port's own redirect page answers the popup it opens, and the
        // build's loopback default means nothing in a browser.
        String platform = SystemBrowser.getPlatformRedirectUri();
        if (platform != null && defaultRedirect) {
            return new Scheme(platform);
        }
        if ((custom == null || custom.length() == 0 || custom.startsWith("http://127.0.0.1")
                || custom.startsWith("http://localhost")) && CN.isDesktop()
                && Socket.isLoopbackServerSocketSupported()) {
            int port = 47811;
            try {
                port = Integer.parseInt(CN.getProperty("office.oauth.loopbackPort", "47811"));
            } catch (NumberFormatException ignore) {
                port = 47811;
            }
            return new Loopback(port);
        }
        return new Scheme(custom == null || custom.length() == 0
                ? "com.codenameone.office:/oauth2redirect" : custom);
    }

    /// The app's redirect scheme, caught by the platform's sign-in sheet.
    static final class Scheme extends RedirectCatcher {
        private final String uri;

        Scheme(String uri) {
            this.uri = uri;
        }

        @Override
        public String redirectUri() {
            return uri;
        }

        @Override
        public String await(String authUrl) throws IOException {
            try {
                return SystemBrowser.authenticate(authUrl, uri).get();
            } catch (RuntimeException ex) { //NOPMD AvoidCatchingGenericException - AsyncResource reports a cancelled sheet as AsyncExecutionException
                throw new SignInException(SignInException.Kind.CANCELLED,
                        "Sign-in was cancelled or the browser could not open.", ex);
            }
        }
    }

    /// A one-shot HTTP listener on `127.0.0.1`.
    static final class Loopback extends RedirectCatcher {
        // the connection class is created by Socket with no arguments, so the waiting
        // sign-in and the request that answers it meet here; one sign-in at a time
        private static final Object LOCK = new Object();
        private static String received;
        private static boolean waiting;
        // each await is a generation; a cancel, or a newer await, ends the older one
        private static int generation;
        private static int cancelledUpTo;

        private final int port;

        Loopback(int port) {
            this.port = port;
        }

        @Override
        public String redirectUri() {
            return "http://127.0.0.1:" + port + "/";
        }

        @Override
        public String await(String authUrl) throws IOException {
            int mine;
            synchronized (LOCK) {
                received = null;
                waiting = true;
                mine = ++generation;
                LOCK.notifyAll();
            }
            final int me = mine;
            Socket.StopListening stop;
            // a sign-in just cancelled frees the port a moment later
            stop = null;
            IllegalStateException busy = null;
            for (int tries = 0; stop == null && tries < 10; tries++) {
                try {
                    stop = Socket.listenLoopback(port, Conn.class);
                } catch (IllegalStateException ex) {
                    busy = ex;
                    com.codename1.io.Util.sleep(200);
                }
            }
            if (stop == null) {
                IllegalStateException ex = busy;
                throw new SignInException(SignInException.Kind.PORT_BUSY,
                        "This device cannot receive the sign-in on 127.0.0.1:" + port + ".", ex);
            }
            try {
                CN.execute(authUrl);
                long deadline = System.currentTimeMillis() + 5L * 60000L;
                synchronized (LOCK) {
                    while (received == null && cancelledUpTo < me && generation == me) {
                        long left = deadline - System.currentTimeMillis();
                        if (left <= 0) {
                            throw new SignInException(SignInException.Kind.TIMEOUT, "Sign-in timed out: the browser did not come back "
                                    + "within five minutes.");
                        }
                        try {
                            LOCK.wait(left);
                        } catch (InterruptedException ex) {
                            throw new SignInException(SignInException.Kind.CANCELLED, "Sign-in was interrupted.", ex);
                        }
                    }
                    if (received == null) {
                        throw new SignInException(SignInException.Kind.CANCELLED, "Sign-in was cancelled.");
                    }
                    return received;
                }
            } finally {
                synchronized (LOCK) {
                    if (generation == me) {
                        waiting = false;
                    }
                }
                stop.stop();
            }
        }

        @Override
        public void cancel() {
            synchronized (LOCK) {
                cancelledUpTo = generation;
                LOCK.notifyAll();
            }
        }

        /// Hands a request target to the waiting sign-in.
        ///
        /// #### Parameters
        ///
        /// - `target`: the request target, such as `/?code=x&state=y`
        ///
        /// #### Returns
        ///
        /// true when a sign-in was waiting and took it
        static boolean deliver(String target) {
            synchronized (LOCK) {
                if (!waiting || received != null) {
                    return false;
                }
                received = target;
                LOCK.notifyAll();
                return true;
            }
        }

        /// The request line's target, from the first line of an HTTP request.
        static String target(String requestLine) {
            if (requestLine == null) {
                return null;
            }
            int a = requestLine.indexOf(' ');
            int b = a < 0 ? -1 : requestLine.indexOf(' ', a + 1);
            if (a < 0 || b < 0 || !requestLine.startsWith("GET ")) {
                return null;
            }
            return requestLine.substring(a + 1, b);
        }

        /// One connection to the listener.
        public static final class Conn extends SocketConnection {
            @Override
            public void connectionError(int errorCode, String message) {
                // the browser gave up on one connection; the sign-in keeps waiting
            }

            @Override
            public void connectionEstablished(InputStream is, OutputStream os) {
                try {
                    StringBuilder line = new StringBuilder();
                    int c = is.read();
                    while (c >= 0 && c != '\n' && line.length() < 8192) {
                        if (c != '\r') {
                            line.append((char) c);
                        }
                        c = is.read();
                    }
                    String t = target(line.toString());
                    boolean answer = t != null && !t.startsWith("/favicon")
                            && (t.indexOf("code=") >= 0 || t.indexOf("error=") >= 0);
                    String body = answer
                            ? "<!doctype html><title>Quantum Office</title><p>You are signed in. "
                            + "You can close this tab and return to Quantum Office.</p>"
                            : "Not found";
                    String head = (answer ? "HTTP/1.1 200 OK" : "HTTP/1.1 404 Not Found")
                            + "\r\nContent-Type: text/html; charset=utf-8\r\nConnection: close\r\n"
                            + "Content-Length: " + body.getBytes("UTF-8").length + "\r\n\r\n";
                    os.write((head + body).getBytes("UTF-8"));
                    os.flush();
                    if (answer) {
                        deliver(t);
                    }
                } catch (IOException ex) {
                    com.codename1.io.Log.e(ex);
                } finally {
                    try {
                        os.close();
                    } catch (IOException ignore) {
                        // already closed by the browser
                    }
                }
            }
        }
    }
}
