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
package com.codename1.io.link;

import com.codename1.io.Socket;
import com.codename1.io.SocketConnection;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.atomic.AtomicReference;

/// A TCP connection to a device on the local network: a receipt printer on
/// port 9100, a ZVT or nexo terminal on its configured port.
///
/// Needs [Socket#isSupported()]: the desktop ports, Android and iOS. A web
/// page cannot open raw sockets.
public class TcpLink extends StreamLink {
    private final String host;
    private final int port;
    private int connectTimeout = 10000;

    /// #### Parameters
    ///
    /// - `host`: the device's address
    ///
    /// - `port`: its port
    public TcpLink(String host, int port) {
        this.host = host;
        this.port = port;
    }

    /// How long [#open()] waits for the connection. Defaults to ten seconds.
    ///
    /// #### Parameters
    ///
    /// - `connectTimeout`: the limit in milliseconds
    public void setConnectTimeout(int connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    @Override
    public void open() throws IOException {
        checkNotEdt();
        if (isOpen()) {
            return;
        }
        if (!Socket.isSupported()) {
            throw new IOException("This platform has no TCP sockets");
        }
        // Answered on the socket's thread.
        final AtomicReference<Object> result = new AtomicReference<Object>();
        SocketConnection sc = new SocketConnection() {
            @Override
            public void connectionError(int errorCode, String message) {
                result.compareAndSet(null, new IOException("Cannot reach " + host + ":" + port + ": " + message));
            }

            @Override
            public void connectionEstablished(InputStream is, OutputStream os) {
                if (!result.compareAndSet(null, new Object[] {is, os})) {
                    closeQuietly(is, os);
                }
            }
        };
        sc.setConnectTimeout(connectTimeout);
        Socket.connect(host, port, sc);
        long end = System.currentTimeMillis() + connectTimeout + 1000L;
        while (result.get() == null && System.currentTimeMillis() < end) {
            pause(10);
        }
        Object r = result.getAndSet(new IOException("timed out"));
        if (r instanceof Object[]) {
            Object[] streams = (Object[]) r;
            setStreams((InputStream) streams[0], (OutputStream) streams[1]);
            return;
        }
        // A connection that lands after this is closed by the callback.
        throw r instanceof IOException && !"timed out".equals(((IOException) r).getMessage())
                ? (IOException) r : new IOException("Timed out connecting to " + host + ":" + port);
    }

    private static void closeQuietly(InputStream is, OutputStream os) {
        try {
            is.close();
        } catch (IOException e) {
            // late connection, discarded
        }
        try {
            os.close();
        } catch (IOException e) {
            // late connection, discarded
        }
    }
}
