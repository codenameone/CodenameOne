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
package com.codename1.io;

import com.codename1.junit.UITestBase;
import com.codename1.testing.TestCodenameOneImplementation.TestSocket;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/// The TLS half of the socket API and the blocking [StreamConnection] form the
/// mail and chat protocols are written against.
class SocketTlsTest extends UITestBase {

    @BeforeEach
    void initSockets() {
        implementation.clearSockets();
        implementation.setSocketAvailable(true);
        implementation.setSocketTlsAvailable(true);
    }

    @Test
    void tlsUnsupportedIsReportedAndRefused() {
        implementation.setSocketTlsAvailable(false);
        assertFalse(Socket.isTlsSupported());
        assertThrows(IllegalStateException.class, () -> Socket.connectSecure("mail.example.com", 993, new Recorder()));
        implementation.registerSocket("mail.example.com", 993);
        IOException e = assertThrows(IOException.class, () -> Socket.open("mail.example.com", 993, 0, true));
        assertTrue(e.getMessage().contains("TLS"));
    }

    @Test
    void connectSecureHandshakesBeforeCallback() throws Exception {
        TestSocket socket = implementation.registerSocket("mail.example.com", 993);
        Recorder rec = new Recorder();
        Socket.connectSecure("mail.example.com", 993, rec);
        assertTrue(rec.done.await(2, TimeUnit.SECONDS));
        assertNull(rec.error.get());
        assertEquals("mail.example.com", socket.getTlsHost());
        assertTrue(rec.isSecure());
        assertTrue(rec.isConnected());
    }

    @Test
    void connectSecureHandshakeFailureReportsError() throws Exception {
        TestSocket socket = implementation.registerSocket("mail.example.com", 993);
        socket.failTls("certificate does not match");
        Recorder rec = new Recorder();
        Socket.connectSecure("mail.example.com", 993, rec);
        assertTrue(rec.done.await(2, TimeUnit.SECONDS));
        assertEquals("certificate does not match", rec.error.get());
        assertFalse(rec.isConnected());
        assertFalse(socket.isConnected());
    }

    @Test
    void startTlsUpgradesAnOpenCallbackConnection() throws Exception {
        TestSocket socket = implementation.registerSocket("mail.example.com", 587);
        Recorder rec = new Recorder();
        Socket.connect("mail.example.com", 587, rec);
        assertTrue(rec.done.await(2, TimeUnit.SECONDS));
        assertFalse(rec.isSecure());
        rec.startTls("mail.example.com");
        assertTrue(rec.isSecure());
        assertEquals("mail.example.com", socket.getTlsHost());
    }

    @Test
    void startTlsRefusesPlaintextQueuedAfterTheReply() throws Exception {
        TestSocket socket = implementation.registerSocket("mail.example.com", 587);
        StreamConnection c = Socket.open("mail.example.com", 587, 0, false);
        // One read delivers the agreement and an injected command together.
        socket.enqueue("220 go ahead\r\nINJECTED\r\n");
        byte[] buf = new byte[14];
        assertEquals(14, c.read(buf, 0, buf.length));
        assertEquals("220 go ahead\r\n", new String(buf, StandardCharsets.US_ASCII));
        IOException e = assertThrows(IOException.class, () -> c.startTls("mail.example.com"));
        assertTrue(e.getMessage().contains("Plaintext"));
        assertNull(socket.getTlsHost());
        assertFalse(socket.isConnected());
        assertFalse(c.isSecure());
    }

    @Test
    void openReadsWritesAndUpgrades() throws Exception {
        TestSocket socket = implementation.registerSocket("chat.example.com", 6697);
        StreamConnection c = Socket.open("chat.example.com", 6697, 0, true);
        assertTrue(c.isSecure());
        assertEquals("chat.example.com", socket.getTlsHost());
        c.write("NICK a\r\n".getBytes(StandardCharsets.US_ASCII), 0, 8);
        assertEquals("NICK a\r\n", new String(socket.getOutboundMessages().get(0), StandardCharsets.US_ASCII));
        socket.enqueue("PING x");
        byte[] buf = new byte[16];
        assertEquals(6, c.read(buf, 0, buf.length));
        c.close();
        assertFalse(socket.isConnected());
    }

    @Test
    void readTimeoutThrowsAndIsPassedToThePort() throws Exception {
        TestSocket socket = implementation.registerSocket("chat.example.com", 6667);
        StreamConnection c = Socket.open("chat.example.com", 6667, 0, false);
        c.setReadTimeout(50);
        assertEquals(50, socket.getReadTimeout());
        IOException e = assertThrows(IOException.class, () -> c.read(new byte[4], 0, 4));
        assertTrue(e.getMessage().contains("timed out"));
        // The connection survives a timeout.
        socket.enqueue("ok");
        assertEquals(2, c.read(new byte[4], 0, 4));
    }

    @Test
    void openFailsWhenTheHostIsUnreachable() {
        assertThrows(IOException.class, () -> Socket.open("nowhere.example.com", 1, 0, false));
    }

    static final class Recorder extends SocketConnection {
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<String> error = new AtomicReference<String>();

        @Override
        public void connectionError(int errorCode, String message) {
            error.set(message);
            done.countDown();
        }

        @Override
        public void connectionEstablished(InputStream is, OutputStream os) {
            done.countDown();
        }
    }
}
