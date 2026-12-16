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

import com.codename1.io.Preferences;
import com.codename1.io.Socket;
import com.codename1.io.SocketConnection;
import com.codename1.security.Hash;
import com.codename1.ui.CN;
import com.codename1.util.Base64;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.Map;

/// Carries `google-drive-ops.js` messages to the Quantum Office browser extension in the
/// person's own browser (Safari or Firefox), whose background script runs the same script
/// with that browser's Google session. The app listens on `127.0.0.1` only, on a WebSocket;
/// the extension connects to it and keeps reconnecting while the browser runs.
///
/// #### Pairing
///
/// A connection is refused unless it comes from an extension origin (`moz-extension://` or
/// `safari-web-extension://`) and either presents the token this app handed out before, or
/// arrives while the person is on the connect step, which opens a pairing window
/// ([#startPairing(Runnable, PairingPrompt)]). The origin is a browser's word, and any
/// local program can claim it, so it is not what pairs: the first extension that greets in
/// the window is sent a six-digit code, which it shows on its toolbar button, and the app
/// asks the person whether the code their browser shows is the one the app shows. Only
/// that connection, and only once they confirm ([#confirmPairing(String)]), is given a new
/// random token, which both sides keep (the app in its preferences, the extension in its own
/// storage), so the pairing survives a restart of either. A code the person refuses, or
/// one that is not the code of the connection waiting, closes that connection and stores
/// nothing. The token cannot ship inside the extension: the `.xpi` and the appex are
/// signed, and a file changed per install would break the signature.
///
/// #### Messages
///
/// Text frames of JSON. The extension greets with `{type: "hello", token, browser}`. A known
/// token is answered `{type: "paired", token}` at once; in the pairing window the answer is
/// first `{type: "confirm", code}`, then `paired` once the person confirmed. Anything else is
/// answered `{type: "rejected"}` and the socket closes. Then
/// the app sends `{id, op, args}` and the extension answers `{id, ok, ...}` exactly as the
/// script does; `{type: "ping"}` every 10 seconds keeps a sleeping background awake and is
/// answered `{type: "pong"}`.
public final class ExtensionTransport implements GoogleTransport {
    private static final String TOKEN = "office.google.extension.token";
    private static final String BROWSER = "office.google.extension.browser";
    private static final String GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final int TIMEOUT = 120000;
    private static final int PING = 10000;
    private static final int SILENT = 35000;
    private static final int MAX_MESSAGE = 512 * 1024 * 1024;
    // how long a code waits for the person before the connection is refused
    private static final int CONFIRM_TIMEOUT = 5 * 60 * 1000;
    private static final ExtensionTransport INSTANCE = new ExtensionTransport();

    private final Object lock = new Object();
    // guarded by lock
    private Link active;
    private boolean pairing;
    private Runnable onPaired;
    private PairingPrompt prompt;
    // the connection waiting for the person to compare its code, and that code
    private Link candidate;
    private String candidateCode;
    // 1 confirmed, -1 refused, 0 not decided yet
    private int decision;
    private Socket.StopListening listening;
    private int listeningPort;
    private final Map<String, String[]> pending = new HashMap<String, String[]>();
    private String[] extraOrigins = new String[0];

    private ExtensionTransport() {
    }

    /// Asks the person to compare the code their browser's extension shows with the app's.
    public interface PairingPrompt {
        /// An extension greeted in the pairing window and shows this code; the person is to
        /// say whether their browser shows the same. Runs on the EDT.
        ///
        /// #### Parameters
        ///
        /// - `code`: six digits, as `123 456`
        void compare(String code);
    }

    /// The app's one extension transport.
    ///
    /// #### Returns
    ///
    /// the transport
    public static ExtensionTransport get() {
        return INSTANCE;
    }

    /// The port the extension connects to.
    ///
    /// #### Returns
    ///
    /// the port, from the `office.extension.port` property, 47812 by default
    public static int defaultPort() {
        try {
            return Integer.parseInt(CN.getProperty("office.extension.port", "47812"));
        } catch (NumberFormatException ex) {
            return 47812;
        }
    }

    /// Whether this device can listen for the extension: a desktop that binds loopback.
    ///
    /// #### Returns
    ///
    /// true when [#listen()] can work
    public static boolean isSupported() {
        return Socket.isLoopbackServerSocketSupported();
    }

    /// Starts listening on `127.0.0.1`, once. A port another program holds is left alone:
    /// the extension then never connects and the hidden browser carries every call.
    ///
    /// #### Returns
    ///
    /// true when listening
    public boolean listen() {
        return listen(defaultPort());
    }

    /// Starts listening on a given port, once.
    ///
    /// #### Parameters
    ///
    /// - `p`: the port
    ///
    /// #### Returns
    ///
    /// true when listening
    public boolean listen(int p) {
        synchronized (lock) {
            if (listening != null) {
                return true;
            }
        }
        if (!isSupported()) {
            return false;
        }
        Socket.StopListening s;
        try {
            s = Socket.listenLoopback(p, Conn.class);
        } catch (IllegalStateException ex) {
            com.codename1.io.Log.p("Browser extension: cannot listen on 127.0.0.1:" + p + ": " + ex.getMessage());
            return false;
        }
        synchronized (lock) {
            listening = s;
            listeningPort = p;
        }
        return true;
    }

    /// Stops listening and drops the extension's connection.
    public void stop() {
        Socket.StopListening s;
        Link l;
        synchronized (lock) {
            s = listening;
            listening = null;
            l = active;
            active = null;
        }
        if (s != null) {
            s.stop();
        }
        if (l != null) {
            l.close();
        }
    }

    /// The port listened on, or 0.
    ///
    /// #### Returns
    ///
    /// the port
    public int port() {
        synchronized (lock) {
            return listening == null ? 0 : listeningPort;
        }
    }

    /// Lets a test's page origin connect as an extension would.
    ///
    /// #### Parameters
    ///
    /// - `origins`: origins accepted besides the extension schemes
    public void allowOriginsForTest(String... origins) {
        synchronized (lock) {
            extraOrigins = origins == null ? new String[0] : origins;
        }
    }

    /// Whether an extension was paired with this app.
    ///
    /// #### Returns
    ///
    /// true when a token was handed out and not forgotten
    public boolean isPaired() {
        String t = Preferences.get(TOKEN, (String) null);
        return t != null && t.length() > 0;
    }

    /// Whether the paired extension is connected now.
    ///
    /// #### Returns
    ///
    /// true while its socket is open
    public boolean isConnected() {
        synchronized (lock) {
            return active != null;
        }
    }

    /// The browser the paired extension runs in, as it named itself.
    ///
    /// #### Returns
    ///
    /// `safari`, `firefox`, or null
    public String browser() {
        String b = Preferences.get(BROWSER, (String) null);
        return b == null || b.length() == 0 ? null : b;
    }

    /// Opens the pairing window with no one to ask: an extension that greets is sent a code
    /// and waits until [#confirmPairing(String)] or [#refusePairing()].
    ///
    /// #### Parameters
    ///
    /// - `paired`: run on the EDT once an extension paired
    public void startPairing(Runnable paired) {
        startPairing(paired, null);
    }

    /// Opens the pairing window: the next extension that greets the app is sent a code, the
    /// person is asked to compare it, and once they confirm it the extension is paired and
    /// `paired` runs on the EDT. Listening starts if it had not.
    ///
    /// #### Parameters
    ///
    /// - `paired`: run on the EDT once an extension paired
    /// - `ask`: shows the code and asks the person whether their browser shows the same
    public void startPairing(Runnable paired, PairingPrompt ask) {
        listen();
        synchronized (lock) {
            pairing = true;
            onPaired = paired;
            prompt = ask;
        }
    }

    /// Closes the pairing window without pairing; a connection waiting on its code is refused.
    public void stopPairing() {
        synchronized (lock) {
            pairing = false;
            onPaired = null;
            prompt = null;
            if (candidate != null) {
                decision = -1;
                lock.notifyAll();
            }
        }
    }

    /// The code the connection waiting to be paired shows, or null when none waits.
    ///
    /// #### Returns
    ///
    /// six digits, as `123 456`
    public String pendingCode() {
        synchronized (lock) {
            return candidate == null ? null : candidateCode;
        }
    }

    /// The person says their browser shows this code. Pairs the waiting connection when it is
    /// that connection's code; any other code refuses it.
    ///
    /// #### Parameters
    ///
    /// - `code`: the code the person confirmed, as the prompt showed it
    ///
    /// #### Returns
    ///
    /// true when the waiting connection is paired
    public boolean confirmPairing(String code) {
        synchronized (lock) {
            if (candidate == null || decision != 0) {
                return false;
            }
            boolean ok = code != null && constantTimeEquals(candidateCode, code);
            decision = ok ? 1 : -1;
            lock.notifyAll();
            return ok;
        }
    }

    /// The person says their browser shows another code, or none: the waiting connection is
    /// refused, and the window stays open for their own extension.
    public void refusePairing() {
        synchronized (lock) {
            if (candidate != null && decision == 0) {
                decision = -1;
                lock.notifyAll();
            }
        }
    }

    /// Forgets the pairing and drops the connection; the extension is refused until it is
    /// paired again. The browser's own Google session is left alone.
    public void unpair() {
        Preferences.delete(TOKEN);
        Preferences.delete(BROWSER);
        Link l;
        synchronized (lock) {
            l = active;
            active = null;
        }
        if (l != null) {
            l.sendQuietly("{\"type\":\"unpaired\"}");
            l.close();
        }
    }

    @Override
    public void reset() {
        Link l;
        synchronized (lock) {
            l = active;
        }
        if (l != null) {
            // the extension reads the page key again on its next call
            l.sendQuietly("{\"type\":\"reset\"}");
        }
    }

    @Override
    public void signOut(String signOutPage) {
        unpair();
    }

    @Override
    public String exchange(String request) throws IOException {
        Map<String, Object> m = HiddenBrowserTransport.parse(request);
        Object idv = m == null ? null : m.get("id");
        final String id = idv instanceof Number ? String.valueOf(((Number) idv).longValue()) : String.valueOf(idv);
        final String[] slot = new String[2];
        Link l;
        synchronized (lock) {
            l = active;
            if (l == null) {
                throw new IOException("The browser extension is not connected.");
            }
            pending.put(id, slot);
        }
        try {
            l.send(request);
            final long end = System.currentTimeMillis() + TIMEOUT;
            Runnable wait = new Runnable() {
                @Override
                public void run() {
                    synchronized (lock) {
                        while (slot[0] == null && slot[1] == null && System.currentTimeMillis() < end) {
                            try {
                                lock.wait(250);
                            } catch (InterruptedException ex) {
                                Thread.currentThread().interrupt();
                                return;
                            }
                        }
                    }
                }
            };
            if (CN.isEdt()) {
                CN.invokeAndBlock(wait);
            } else {
                wait.run();
            }
            synchronized (lock) {
                if (slot[0] != null) {
                    return slot[0];
                }
            }
            // a request that went out is never sent again elsewhere: update and create
            // are not safe to repeat
            throw new IOException(slot[1] != null ? slot[1] : "The browser did not answer in time.");
        } finally {
            synchronized (lock) {
                pending.remove(id);
            }
        }
    }

    // ---- the connection ---------------------------------------------------------------

    private boolean originAllowed(String origin) {
        if (origin == null) {
            return false;
        }
        if (origin.regionMatches(true, 0, "moz-extension://", 0, 16)
                || origin.regionMatches(true, 0, "safari-web-extension://", 0, 23)) {
            return true;
        }
        synchronized (lock) {
            for (String o : extraOrigins) {
                if (o.equals(origin)) {
                    return true;
                }
            }
        }
        return false;
    }

    // the greeting: the known token, or, while the pairing window is open, a code the
    // person confirms; null when refused
    private String admit(Link l, Map<String, Object> hello) throws IOException {
        Object t = hello == null ? null : hello.get("token");
        String known = Preferences.get(TOKEN, (String) null);
        String browser = hello == null || hello.get("browser") == null ? null : String.valueOf(hello.get("browser"));
        boolean knownToken = known != null && known.length() > 0 && t != null
                && constantTimeEquals(known, String.valueOf(t));
        Runnable paired = null;
        String token = null;
        if (knownToken) {
            token = known;
        } else {
            String code;
            PairingPrompt ask;
            synchronized (lock) {
                if (!pairing || candidate != null) {
                    // outside the window, or another extension is being compared
                    com.codename1.io.Log.p("Browser extension: refused an unpaired greeting ("
                            + (pairing ? "another code is waiting" : "not pairing") + ")");
                    return null;
                }
                candidate = l;
                candidateCode = newCode();
                decision = 0;
                code = candidateCode;
                ask = prompt;
            }
            boolean ok = false;
            try {
                l.send("{\"type\":\"confirm\",\"code\":\"" + code + "\"}");
                if (ask != null) {
                    CN.callSerially(() -> ask.compare(code));
                }
                long end = System.currentTimeMillis() + CONFIRM_TIMEOUT;
                synchronized (lock) {
                    while (decision == 0 && System.currentTimeMillis() < end && l.isOpen()) {
                        try {
                            lock.wait(250);
                        } catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                    ok = decision == 1 && pairing;
                    if (ok) {
                        pairing = false;
                        paired = onPaired;
                        onPaired = null;
                        prompt = null;
                    }
                }
            } finally {
                synchronized (lock) {
                    candidate = null;
                    candidateCode = null;
                    decision = 0;
                }
            }
            if (!ok) {
                return null;
            }
            token = newToken();
        }
        synchronized (lock) {
            if (active != null && active != l) { //NOPMD CompareObjectsWithEquals - the same connection
                active.close();
            }
            active = l;
        }
        if (!token.equals(known)) {
            Preferences.set(TOKEN, token);
        }
        if (browser != null) {
            Preferences.set(BROWSER, browser);
        }
        if (paired != null) {
            CN.callSerially(paired);
        }
        return token;
    }

    // six random digits, grouped as people read them
    private static String newCode() {
        byte[] b = com.codename1.security.SecureRandom.bytes(4);
        long v = ((b[0] & 0xffL) << 24 | (b[1] & 0xffL) << 16 | (b[2] & 0xffL) << 8 | (b[3] & 0xffL)) % 1000000L;
        StringBuilder s = new StringBuilder();
        s.append(v);
        while (s.length() < 6) {
            s.insert(0, '0');
        }
        return s.substring(0, 3) + " " + s.substring(3);
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a.length() != b.length()) {
            return false;
        }
        int d = 0;
        for (int i = 0; i < a.length(); i++) {
            d |= a.charAt(i) ^ b.charAt(i);
        }
        return d == 0;
    }

    private static String newToken() {
        byte[] b = com.codename1.security.SecureRandom.bytes(24);
        StringBuilder s = new StringBuilder();
        for (byte x : b) {
            int v = x & 0xff;
            s.append(Character.forDigit(v >> 4, 16)).append(Character.forDigit(v & 15, 16));
        }
        return s.toString();
    }

    private void received(Link l, String text) {
        Map<String, Object> m = HiddenBrowserTransport.parse(text);
        if (m == null) {
            return;
        }
        Object type = m.get("type");
        if ("ping".equals(type)) {
            l.sendQuietly("{\"type\":\"pong\"}");
            return;
        }
        if (type != null) {
            return;
        }
        Object idv = m.get("id");
        String id = idv instanceof Number ? String.valueOf(((Number) idv).longValue()) : String.valueOf(idv);
        synchronized (lock) {
            String[] slot = pending.get(id);
            if (slot != null) {
                slot[0] = text;
                lock.notifyAll();
            }
        }
    }

    private void dropped(Link l) {
        synchronized (lock) {
            if (active == l) { //NOPMD CompareObjectsWithEquals - the same connection
                active = null;
                for (String[] slot : pending.values()) {
                    if (slot[0] == null) {
                        slot[1] = "The browser extension disconnected before it answered.";
                    }
                }
                lock.notifyAll();
            }
        }
    }

    // the ping that keeps an idle extension background awake, and notices one that is gone:
    // a socket closed by the browser is not reported by every port's stream, so a link that
    // has not answered a ping for 35 seconds is dropped
    private void keepAlive(final Link l) {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                while (l.isOpen()) {
                    com.codename1.io.Util.sleep(PING);
                    if (System.currentTimeMillis() - l.lastHeard() > SILENT) {
                        dropped(l);
                        l.close();
                        return;
                    }
                    if (l.isOpen()) {
                        l.sendQuietly("{\"type\":\"ping\"}");
                    }
                }
            }
        }, "office-extension-ping");
        t.setDaemon(true);
        t.start();
    }

    /// One WebSocket connection (RFC 6455, server side): text frames, fragmented or not,
    /// masked by the client; ping, pong and close.
    static final class Link {
        private final InputStream in;
        private final OutputStream out;
        private final Object writeLock = new Object();
        // guarded by writeLock
        private boolean open = true;
        private long heard = System.currentTimeMillis();

        Link(InputStream in, OutputStream out) {
            this.in = in;
            this.out = out;
        }

        long lastHeard() {
            synchronized (writeLock) {
                return heard;
            }
        }

        boolean isOpen() {
            synchronized (writeLock) {
                return open;
            }
        }

        void send(String text) throws IOException {
            frame(1, text.getBytes("UTF-8"));
        }

        void sendQuietly(String text) {
            try {
                send(text);
            } catch (IOException ex) {
                close();
            }
        }

        void frame(int opcode, byte[] data) throws IOException {
            synchronized (writeLock) {
                if (!open) {
                    throw new IOException("The browser extension disconnected.");
                }
                int n = data.length;
                out.write(0x80 | opcode);
                if (n < 126) {
                    out.write(n);
                } else if (n < 65536) {
                    out.write(126);
                    out.write(n >> 8);
                    out.write(n);
                } else {
                    out.write(127);
                    for (int s = 56; s >= 0; s -= 8) {
                        out.write(s >= 32 ? 0 : (n >>> s) & 0xff);
                    }
                }
                out.write(data);
                out.flush();
            }
        }

        void close() {
            synchronized (writeLock) {
                if (!open) {
                    return;
                }
                try {
                    out.write(0x88);
                    out.write(0);
                    out.flush();
                } catch (IOException ignore) {
                    // the other side is gone already
                }
                open = false;
                try {
                    out.close();
                } catch (IOException ignore) {
                    // already closed
                }
                try {
                    in.close();
                } catch (IOException ignore) {
                    // already closed
                }
            }
        }

        private int byteIn() throws IOException {
            int b = in.read();
            if (b < 0) {
                throw new IOException("closed");
            }
            return b;
        }

        /// The next whole text message, or null when the connection closed.
        String read() throws IOException {
            ByteArrayOutputStream message = new ByteArrayOutputStream();
            while (true) {
                int b0;
                int b = in.read();
                if (b < 0) {
                    return null;
                }
                b0 = b;
                int b1 = byteIn();
                synchronized (writeLock) {
                    heard = System.currentTimeMillis();
                }
                long len = b1 & 0x7f;
                if (len == 126) {
                    len = (byteIn() << 8) | byteIn();
                } else if (len == 127) {
                    len = 0;
                    for (int i = 0; i < 8; i++) {
                        len = (len << 8) | byteIn();
                    }
                }
                if (len < 0 || len + message.size() > MAX_MESSAGE) {
                    return null;
                }
                byte[] mask = new byte[4];
                boolean masked = (b1 & 0x80) != 0;
                if (masked) {
                    for (int i = 0; i < 4; i++) {
                        mask[i] = (byte) byteIn();
                    }
                }
                byte[] payload = new byte[(int) len];
                int at = 0;
                while (at < payload.length) {
                    int r = in.read(payload, at, payload.length - at);
                    if (r < 0) {
                        return null;
                    }
                    at += r;
                }
                if (masked) {
                    for (int i = 0; i < payload.length; i++) {
                        payload[i] ^= mask[i & 3];
                    }
                }
                int opcode = b0 & 0x0f;
                if (opcode == 8) {
                    return null;
                }
                if (opcode == 9) {
                    frame(10, payload);
                    continue;
                }
                if (opcode == 10) {
                    continue;
                }
                message.write(payload, 0, payload.length);
                if ((b0 & 0x80) != 0) {
                    return new String(message.toByteArray(), "UTF-8");
                }
            }
        }
    }

    // the HTTP request that opens the socket: its header lines, by name
    private static Map<String, String> requestHeaders(InputStream in) throws IOException {
        Map<String, String> h = new HashMap<String, String>();
        StringBuilder line = new StringBuilder();
        boolean first = true;
        int total = 0;
        while (total < 16384) {
            int c = in.read();
            if (c < 0) {
                return null;
            }
            total++;
            if (c == '\r') {
                continue;
            }
            if (c != '\n') {
                line.append((char) c);
                continue;
            }
            String s = line.toString();
            line.setLength(0);
            if (s.length() == 0) {
                return h;
            }
            if (first) {
                first = false;
                h.put(":request", s);
                continue;
            }
            int colon = s.indexOf(':');
            if (colon > 0) {
                h.put(asciiLower(s.substring(0, colon).trim()), s.substring(colon + 1).trim());
            }
        }
        return null;
    }

    private static String asciiLower(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return b.toString();
    }

    static String acceptKey(String key) throws IOException {
        Hash sha = Hash.create(Hash.SHA1);
        sha.update((key + GUID).getBytes("UTF-8"));
        return Base64.encodeNoNewline(sha.digest());
    }

    private void serve(InputStream is, OutputStream os) throws IOException {
        Map<String, String> h = requestHeaders(is);
        String key = h == null ? null : h.get("sec-websocket-key");
        String upgrade = h == null ? null : h.get("upgrade");
        String req = h == null ? null : h.get(":request");
        if (key == null || upgrade == null || !upgrade.equalsIgnoreCase("websocket")
                || req == null || !req.startsWith("GET ") || !originAllowed(h.get("origin"))) {
            // a web page, or anything that is not the extension
            com.codename1.io.Log.p("Browser extension: refused a connection from "
                    + (h == null ? "an unreadable request" : String.valueOf(h.get("origin")) + " (" + req + ")"));
            os.write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes("UTF-8"));
            os.flush();
            return;
        }
        os.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                + "Sec-WebSocket-Accept: " + acceptKey(key) + "\r\n\r\n").getBytes("UTF-8"));
        os.flush();
        Link l = new Link(is, os);
        try {
            Map<String, Object> hello = HiddenBrowserTransport.parse(l.read());
            if (hello == null || !"hello".equals(hello.get("type"))) {
                com.codename1.io.Log.p("Browser extension: no greeting");
                return;
            }
            String token = admit(l, hello);
            if (token == null) {
                l.sendQuietly("{\"type\":\"rejected\"}");
                return;
            }
            l.send("{\"type\":\"paired\",\"token\":\"" + token + "\"}");
            keepAlive(l);
            String text = l.read();
            while (text != null) {
                received(l, text);
                text = l.read();
            }
        } finally {
            dropped(l);
            l.close();
        }
    }

    /// One connection to the listener, made by `Socket` with no arguments.
    public static final class Conn extends SocketConnection {
        @Override
        public void connectionError(int errorCode, String message) {
            // one failed connection; the extension tries again
        }

        @Override
        public void connectionEstablished(InputStream is, OutputStream os) {
            try {
                INSTANCE.serve(is, os);
            } catch (IOException ex) {
                // the browser went away mid-message; it reconnects
                com.codename1.io.Log.p("Browser extension: connection ended: " + ex);
            } catch (RuntimeException ex) {
                com.codename1.io.Log.e(ex);
            } finally {
                try {
                    os.close();
                } catch (IOException ignore) {
                    // already closed
                }
            }
        }
    }
}
