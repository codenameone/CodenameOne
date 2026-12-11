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
package com.codename1.backend.mail;

import com.codename1.backend.Tcp;
import com.codename1.io.StreamConnection;
import com.codename1.mail.StreamConnector;

import java.io.IOException;

/// The server's [StreamConnector]: a [Tcp] connection that trusts `caFile`
/// instead of the system's certificate authorities when one is given.
///
/// The CA file has to reach every handshake, implicit TLS and STARTTLS alike.
/// The shared protocol code only ever calls `startTls(host)`, so the connection
/// it gets is wrapped, and that call is turned into `startTls(host, caFile)`.
public final class TcpConnector implements StreamConnector {
    private final String caFile;

    /// Creates a connector.
    ///
    /// #### Parameters
    ///
    /// - `caFile`: a certificate file to trust instead of the system's, or null
    public TcpConnector(String caFile) {
        this.caFile = caFile;
    }

    @Override
    public StreamConnection connect(String host, int port, int connectTimeoutMillis)
            throws IOException {
        Tcp tcp = Tcp.connect(host, port, connectTimeoutMillis);
        return caFile == null ? tcp : new CaConnection(tcp, caFile);
    }

    /// A Tcp whose handshake trusts the configured CA file.
    static final class CaConnection implements StreamConnection {
        private final Tcp tcp;
        private final String caFile;

        CaConnection(Tcp tcp, String caFile) {
            this.tcp = tcp;
            this.caFile = caFile;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            return tcp.read(buffer, offset, length);
        }

        @Override
        public void write(byte[] buffer, int offset, int length) throws IOException {
            tcp.write(buffer, offset, length);
        }

        @Override
        public void startTls(String host) throws IOException {
            tcp.startTls(host, caFile);
        }

        @Override
        public boolean isSecure() {
            return tcp.isSecure();
        }

        @Override
        public void setReadTimeout(int millis) throws IOException {
            tcp.setReadTimeout(millis);
        }

        @Override
        public void close() {
            tcp.close();
        }
    }
}
