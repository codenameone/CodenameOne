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
import com.codename1.testing.junit.CodenameOneTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The app's side of the browser extension, against a fake extension speaking raw
/// WebSocket (masked client frames, as a browser sends them): a web page is refused, an
/// unpaired extension is refused outside the pairing window and paired inside it, the
/// token it was given is accepted later and a wrong one is not, operations are relayed
/// both ways (a reply of megabytes included), a conflict arrives as a conflict, and a
/// request the extension took and then lost fails rather than going elsewhere.
@CodenameOneTest
public class ExtensionTransportTest {
    private int port;

    @BeforeEach
    public void up() throws Exception {
        ExtensionTransport.get().stop();
        ExtensionTransport.get().unpair();
        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort();
        }
        assertTrue(ExtensionTransport.get().listen(port), "listening on 127.0.0.1");
    }

    @AfterEach
    public void down() {
        ExtensionTransport.get().stopPairing();
        ExtensionTransport.get().unpair();
        ExtensionTransport.get().stop();
        Preferences.delete("office.google.web.connected");
        Preferences.delete("office.google.web.account");
    }

    /// A fake extension: one WebSocket client connection.
    static final class Client implements AutoCloseable {
        final Socket socket;
        final InputStream in;
        final OutputStream out;
        final String status;

        Client(int port, String origin) throws IOException {
            // the listener binds on its own thread, a moment after listen() returns
            Socket s = null;
            for (int i = 0; s == null; i++) {
                try {
                    s = new Socket("127.0.0.1", port);
                } catch (java.net.ConnectException ex) {
                    if (i > 50) {
                        throw ex;
                    }
                    try {
                        Thread.sleep(100);
                    } catch (InterruptedException ie) {
                        throw new IOException(ie);
                    }
                }
            }
            socket = s;
            socket.setSoTimeout(20000);
            in = socket.getInputStream();
            out = socket.getOutputStream();
            String key = Base64.getEncoder().encodeToString("0123456789abcdef".getBytes(StandardCharsets.US_ASCII));
            out.write(("GET / HTTP/1.1\r\nHost: 127.0.0.1:" + port + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                    + "Sec-WebSocket-Key: " + key + "\r\nSec-WebSocket-Version: 13\r\nOrigin: " + origin + "\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            out.flush();
            StringBuilder head = new StringBuilder();
            while (!head.toString().endsWith("\r\n\r\n")) {
                int c = in.read();
                if (c < 0) {
                    break;
                }
                head.append((char) c);
            }
            status = head.toString();
        }

        boolean upgraded() throws Exception {
            if (!status.startsWith("HTTP/1.1 101")) {
                return false;
            }
            java.security.MessageDigest sha = java.security.MessageDigest.getInstance("SHA-1");
            String key = Base64.getEncoder().encodeToString("0123456789abcdef".getBytes(StandardCharsets.US_ASCII));
            String expect = Base64.getEncoder().encodeToString(sha.digest((key
                    + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII)));
            return status.contains("Sec-WebSocket-Accept: " + expect + "\r\n");
        }

        // a masked text message, split in two frames when asked
        void send(String text, boolean fragmented) throws IOException {
            byte[] data = text.getBytes(StandardCharsets.UTF_8);
            if (fragmented && data.length > 4) {
                int half = data.length / 2;
                frame(0x01, false, java.util.Arrays.copyOfRange(data, 0, half));
                frame(0x00, true, java.util.Arrays.copyOfRange(data, half, data.length));
            } else {
                frame(0x01, true, data);
            }
        }

        void frame(int opcode, boolean fin, byte[] data) throws IOException {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            b.write((fin ? 0x80 : 0) | opcode);
            int n = data.length;
            if (n < 126) {
                b.write(0x80 | n);
            } else if (n < 65536) {
                b.write(0x80 | 126);
                b.write(n >> 8);
                b.write(n);
            } else {
                b.write(0x80 | 127);
                for (int s = 56; s >= 0; s -= 8) {
                    b.write(s >= 32 ? 0 : (n >>> s) & 0xff);
                }
            }
            byte[] mask = {0x11, 0x22, 0x33, 0x44};
            b.write(mask);
            for (int i = 0; i < n; i++) {
                b.write(data[i] ^ mask[i & 3]);
            }
            out.write(b.toByteArray());
            out.flush();
        }

        private int next() throws IOException {
            int c = in.read();
            if (c < 0) {
                throw new IOException("closed");
            }
            return c;
        }

        /// The next text message from the app, or null on close.
        String read() throws IOException {
            while (true) {
                int b0 = in.read();
                if (b0 < 0) {
                    return null;
                }
                int b1 = next();
                assertEquals(0, b1 & 0x80, "the server never masks");
                long len = b1 & 0x7f;
                if (len == 126) {
                    len = (next() << 8) | next();
                } else if (len == 127) {
                    len = 0;
                    for (int i = 0; i < 8; i++) {
                        len = (len << 8) | next();
                    }
                }
                byte[] p = new byte[(int) len];
                int at = 0;
                while (at < p.length) {
                    int r = in.read(p, at, p.length - at);
                    if (r < 0) {
                        return null;
                    }
                    at += r;
                }
                int op = b0 & 0x0f;
                if (op == 8) {
                    return null;
                }
                if (op == 1) {
                    return new String(p, StandardCharsets.UTF_8);
                }
            }
        }

        // the next message that is not the keep-alive ping
        String message() throws IOException {
            String m = read();
            while (m != null && m.contains("\"type\":\"ping\"")) {
                m = read();
            }
            return m;
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }

    private static String hello(String token) {
        return "{\"type\":\"hello\",\"browser\":\"firefox\",\"token\":" + (token == null ? "null" : "\"" + token + "\"") + "}";
    }

    private static String codeOf(String confirm) {
        Map<String, Object> m = HiddenBrowserTransport.parse(confirm);
        assertNotNull(m, confirm);
        assertEquals("confirm", m.get("type"), confirm);
        String code = String.valueOf(m.get("code"));
        assertTrue(code.matches("[0-9]{3} [0-9]{3}"), code);
        return code;
    }

    private static String tokenOf(String paired) {
        Map<String, Object> m = HiddenBrowserTransport.parse(paired);
        assertNotNull(m, paired);
        assertEquals("paired", m.get("type"), paired);
        return String.valueOf(m.get("token"));
    }

    @Test
    public void theHandshakeAnswersWhatABrowserChecks() throws Exception {
        // RFC 6455 section 1.3; a browser closes a socket whose accept value differs
        assertEquals("s3pPLMBiTxaQ9kYGzzhZRbK+xOo=", ExtensionTransport.acceptKey("dGhlIHNhbXBsZSBub25jZQ=="));
    }

    @Test
    public void aWebPageIsRefusedBeforeAnyMessage() throws Exception {
        ExtensionTransport.get().startPairing(null);
        try (Client c = new Client(port, "http://evil.example")) {
            assertTrue(c.status.startsWith("HTTP/1.1 403"), c.status);
        }
        try (Client c = new Client(port, "https://drive.google.com")) {
            assertTrue(c.status.startsWith("HTTP/1.1 403"), "a Google page is not the extension either: " + c.status);
        }
        assertFalse(ExtensionTransport.get().isPaired(), "nothing was paired by a page");
    }

    @Test
    public void pairingOnlyInsideTheWindowAndOnlyWithTheToken() throws Exception {
        // outside the window, an unpaired extension is refused and closed
        try (Client c = new Client(port, "moz-extension://4f1c2e9a-0000-4000-8000-000000000001")) {
            assertTrue(c.upgraded(), c.status);
            c.send(hello(null), false);
            assertTrue(c.read().contains("\"rejected\""));
            assertEquals(null, c.read(), "closed after refusing");
        }
        assertFalse(ExtensionTransport.get().isConnected());

        // inside it, the first extension that greets is shown a code, and paired once the
        // person confirms that code
        final AtomicBoolean paired = new AtomicBoolean();
        final java.util.concurrent.atomic.AtomicReference<String> asked =
                new java.util.concurrent.atomic.AtomicReference<String>();
        ExtensionTransport.get().startPairing(() -> paired.set(true), asked::set);
        String token;
        try (Client c = new Client(port, "safari-web-extension://AB12CD34-0000-4000-8000-000000000002")) {
            assertTrue(c.upgraded(), c.status);
            c.send(hello(null), true);
            String code = codeOf(c.read());
            waitFor(() -> asked.get() != null);
            assertEquals(code, asked.get(), "the app asks about the code the extension shows");
            assertFalse(ExtensionTransport.get().isPaired(), "nothing paired before the person confirms");
            assertTrue(ExtensionTransport.get().confirmPairing(code));
            token = tokenOf(c.read());
            assertTrue(token.length() >= 32, token);
            waitFor(paired::get);
            assertTrue(ExtensionTransport.get().isPaired());
            assertTrue(ExtensionTransport.get().isConnected());
            assertEquals("firefox", ExtensionTransport.get().browser());
        }
        // a closed socket is noticed by the missing answer to the ping
        waitFor(() -> !ExtensionTransport.get().isConnected(), 60000);

        // the window closed with the pairing: a wrong token is refused
        try (Client c = new Client(port, "moz-extension://4f1c2e9a-0000-4000-8000-000000000003")) {
            c.send(hello("0" + token.substring(1)), false);
            assertTrue(c.read().contains("\"rejected\""));
        }
        // and the right one is let in again, as after the browser restarts
        try (Client c = new Client(port, "moz-extension://4f1c2e9a-0000-4000-8000-000000000001")) {
            c.send(hello(token), false);
            assertEquals(token, tokenOf(c.read()));
            waitFor(ExtensionTransport.get()::isConnected);
        }
    }

    @Test
    public void aWrongCodeIsRefusedAndStoresNothing() throws Exception {
        ExtensionTransport.get().startPairing(null);
        try (Client c = new Client(port, "moz-extension://4f1c2e9a-0000-4000-8000-000000000010")) {
            c.send(hello(null), false);
            String code = codeOf(c.read());
            waitFor(() -> code.equals(ExtensionTransport.get().pendingCode()));
            String wrong = code.equals("000 000") ? "000 001" : "000 000";
            assertFalse(ExtensionTransport.get().confirmPairing(wrong), "another code pairs nothing");
            assertTrue(c.read().contains("\"rejected\""));
            assertEquals(null, c.read(), "closed after refusing");
        }
        assertFalse(ExtensionTransport.get().isPaired());
        assertFalse(ExtensionTransport.get().isConnected());
        assertEquals(null, Preferences.get("office.google.extension.token", (String) null));
        // the window stays open for the person's own extension, which they refuse too
        try (Client c = new Client(port, "moz-extension://4f1c2e9a-0000-4000-8000-000000000011")) {
            c.send(hello(null), false);
            String code = codeOf(c.read());
            waitFor(() -> code.equals(ExtensionTransport.get().pendingCode()));
            ExtensionTransport.get().refusePairing();
            assertTrue(c.read().contains("\"rejected\""));
            assertFalse(ExtensionTransport.get().confirmPairing(code), "a refused code is spent");
        }
        assertFalse(ExtensionTransport.get().isPaired());
    }

    @Test
    public void aSecondExtensionWaitsOutTheFirstsCode() throws Exception {
        ExtensionTransport.get().startPairing(null);
        try (Client a = new Client(port, "moz-extension://4f1c2e9a-0000-4000-8000-000000000012")) {
            a.send(hello(null), false);
            String code = codeOf(a.read());
            try (Client b = new Client(port, "moz-extension://4f1c2e9a-0000-4000-8000-000000000013")) {
                b.send(hello(null), false);
                assertTrue(b.read().contains("\"rejected\""), "one code at a time");
            }
            assertTrue(ExtensionTransport.get().confirmPairing(code));
            tokenOf(a.read());
        }
    }

    @Test
    public void thePairingSurvivesARestart() throws Exception {
        String token;
        try (Client c = pairedClient()) {
            token = String.valueOf(Preferences.get("office.google.extension.token", (String) null));
            assertTrue(token.length() >= 32, token);
        }
        // the app quits and starts again: no window, no code, and the stored token lets the
        // extension straight back in
        ExtensionTransport.get().stop();
        assertTrue(ExtensionTransport.get().listen(port));
        assertTrue(ExtensionTransport.get().isPaired());
        try (Client c = new Client(port, "moz-extension://4f1c2e9a-0000-4000-8000-000000000009")) {
            c.send(hello(token), false);
            assertEquals(token, tokenOf(c.read()));
            waitFor(ExtensionTransport.get()::isConnected);
        }
        // and unpairing in Settings forgets it
        ExtensionTransport.get().unpair();
        assertFalse(ExtensionTransport.get().isPaired());
        try (Client c = new Client(port, "moz-extension://4f1c2e9a-0000-4000-8000-000000000009")) {
            c.send(hello(token), false);
            assertTrue(c.read().contains("\"rejected\""));
        }
    }

    // a fake extension, paired in the window
    private Client pairedClient() throws Exception {
        ExtensionTransport.get().startPairing(null);
        Client c = new Client(port, "moz-extension://4f1c2e9a-0000-4000-8000-000000000009");
        c.send(hello(null), false);
        assertTrue(ExtensionTransport.get().confirmPairing(codeOf(c.read())));
        tokenOf(c.read());
        waitFor(ExtensionTransport.get()::isConnected);
        return c;
    }

    private static void waitFor(java.util.function.BooleanSupplier ok) throws InterruptedException {
        waitFor(ok, 20000);
    }

    private static void waitFor(java.util.function.BooleanSupplier ok, long ms) throws InterruptedException {
        long end = System.currentTimeMillis() + ms;
        while (!ok.getAsBoolean()) {
            assertTrue(System.currentTimeMillis() < end, "timed out");
            Thread.sleep(50);
        }
    }

    @Test
    public void operationsAreRelayedAndAConflictStaysAConflict() throws Exception {
        Preferences.set("office.google.web.connected", true);
        GoogleWebSession.useHosts("https://drive.google.com/drive/my-drive",
                "https://accounts.google.com/ServiceLogin?continue=", "https://accounts.google.com/Logout",
                "https://clients6.google.com", "https://docs.google.com");
        try (final Client c = pairedClient()) {
            assertTrue(GoogleWebSession.get().viaExtension());
            // the fake extension answers: an account, a large export, and a conflict
            CompletableFuture<Void> ext = CompletableFuture.runAsync(() -> {
                try {
                    for (int i = 0; i < 3; i++) {
                        Map<String, Object> m = HiddenBrowserTransport.parse(c.message());
                        Object id = m.get("id");
                        String op = String.valueOf(m.get("op"));
                        String reply;
                        if ("account".equals(op)) {
                            reply = "{\"id\":" + id + ",\"ok\":true,\"result\":{\"email\":\"pat@example.com\"}}";
                        } else if ("export".equals(op)) {
                            byte[] big = new byte[3 * 1024 * 1024];
                            for (int k = 0; k < big.length; k++) {
                                big[k] = (byte) k;
                            }
                            reply = "{\"id\":" + id + ",\"ok\":true,\"result\":{\"data\":\""
                                    + Base64.getEncoder().encodeToString(big) + "\",\"file\":{\"id\":\"DOC9\","
                                    + "\"name\":\"Big.docx\",\"mimeType\":\"application/vnd.openxmlformats-officedocument."
                                    + "wordprocessingml.document\",\"version\":\"4\",\"canEdit\":true}}}";
                        } else {
                            assertEquals("update", op);
                            assertEquals("4", String.valueOf(((Map<?, ?>) m.get("args")).get("expectVersion")));
                            reply = "{\"id\":" + id + ",\"ok\":false,\"error\":{\"code\":\"conflict\",\"status\":0,"
                                    + "\"message\":\"The file is at version 6, not 4.\"}}";
                        }
                        c.send(reply, reply.length() > 1000);
                    }
                } catch (IOException ex) {
                    throw new RuntimeException(ex);
                }
            });
            GoogleDriveProvider drive = GoogleWebSession.get().provider(false);
            assertEquals("pat@example.com", drive.account());
            byte[] got = drive.load("DOC9");
            assertEquals(3 * 1024 * 1024, got.length);
            assertEquals((byte) 12345, got[12345]);
            assertThrows(RevisionConflictException.class, () -> drive.saveAs("DOC9", "Big.docx", new byte[] {1, 2, 3}));
            ext.get(20, TimeUnit.SECONDS);
        }
    }

    @Test
    public void aRequestTheExtensionLostFailsAndIsNotSentElsewhere() throws Exception {
        Client c = pairedClient();
        CompletableFuture<String> call = CompletableFuture.supplyAsync(() -> {
            try {
                return ExtensionTransport.get().exchange("{\"id\":41,\"op\":\"create\",\"args\":{}}");
            } catch (IOException ex) {
                return "failed: " + ex.getMessage();
            }
        });
        assertTrue(c.message().contains("\"op\":\"create\""));
        c.close();
        String r = call.get(20, TimeUnit.SECONDS);
        assertTrue(r.startsWith("failed: ") && r.contains("disconnected"), r);
        assertFalse(ExtensionTransport.get().isConnected());
        assertThrows(IOException.class, () -> ExtensionTransport.get().exchange("{\"id\":42,\"op\":\"list\"}"),
                "not connected: the caller's chooser goes to the hidden browser instead");
    }

    @Test
    public void signingOutUnpairsAndLeavesTheBrowserAlone() throws Exception {
        try (Client c = pairedClient()) {
            ExtensionTransport.get().signOut("https://accounts.google.com/Logout");
            assertTrue(c.message().contains("\"unpaired\""), "the extension forgets its token");
            assertFalse(ExtensionTransport.get().isPaired());
            assertFalse(ExtensionTransport.get().isConnected());
        }
    }
}
