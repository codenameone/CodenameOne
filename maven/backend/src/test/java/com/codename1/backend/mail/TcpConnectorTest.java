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
package com.codename1.backend.mail;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.io.StreamConnection;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.security.KeyStore;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLSocket;
import org.junit.jupiter.api.Test;

/// The CA file must reach a STARTTLS upgrade, not only an implicit TLS
/// connect: the shared protocol code only ever calls `startTls(host)`.
class TcpConnectorTest {

    @Test
    void startTlsTrustsTheConfiguredCaFile() throws Exception {
        File roots = File.createTempFile("roots", ".pem");
        roots.deleteOnExit();
        Files.write(roots.toPath(), bytes("root.pem"));
        assertTrue(handshake(new TcpConnector(roots.getAbsolutePath())));
    }

    @Test
    void withoutTheCaFileTheTestChainIsRefused() {
        assertThrows(IOException.class, () -> handshake(new TcpConnector(null)));
    }

    private static boolean handshake(TcpConnector connector) throws Exception {
        KeyStore store = KeyStore.getInstance("PKCS12");
        store.load(new ByteArrayInputStream(bytes("leaf.p12")), "changeit".toCharArray());
        KeyManagerFactory keys = KeyManagerFactory.getInstance(
                KeyManagerFactory.getDefaultAlgorithm());
        keys.init(store, "changeit".toCharArray());
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(keys.getKeyManagers(), null, null);
        try (SSLServerSocket server = (SSLServerSocket)
                context.getServerSocketFactory().createServerSocket(0)) {
            Thread accept = new Thread(() -> {
                try (java.net.Socket peer = server.accept()) {
                    ((SSLSocket) peer).startHandshake();
                    peer.getInputStream().read();
                } catch (IOException ignored) {
                    // The client hangs up after the handshake, or refuses it.
                }
            });
            accept.start();
            StreamConnection c = connector.connect("127.0.0.1", server.getLocalPort(), 5000);
            try {
                // The leaf names api.example.com; the name checked is the one given here.
                c.startTls("api.example.com");
                return c.isSecure();
            } finally {
                c.close();
                accept.join(5000);
            }
        }
    }

    private static byte[] bytes(String name) throws IOException {
        try (InputStream in = TcpConnectorTest.class.getResourceAsStream("/pki/" + name)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int n = in.read(buf); n > 0; n = in.read(buf)) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }
}
