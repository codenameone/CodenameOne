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

package com.codename1.io;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/// Callback for establishment of a socket connection. Notice this callback
/// is always invoked on a new separate thread to allow uninterrupted IO.
public abstract class SocketConnection {
    /// Keeping member field so the GC won't collect these objects before the socket itself is collected.
    /// This can cause a problem since there's native reliance on these objects.
    InputStream input;
    OutputStream output;
    Object connection;
    private boolean secure;

    private int connectTimeout;
    private boolean connected;

    public SocketConnection() {

    }

    /// Creates a socket connection, setting the connect timeout.  Timeout of 0 is infinite.
    ///
    /// #### Parameters
    ///
    /// - `connectTimeout`: The connect timeout.  0 for infinite.
    ///
    public SocketConnection(int connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    /// Invoked in case of an error in the socket connection, this method is invoked off the EDT
    ///
    /// #### Parameters
    ///
    /// - `errorCode`: the error code
    ///
    /// - `message`: error message if applicable
    public abstract void connectionError(int errorCode, String message);

    /// Invoked when a socket connection is established, this method is invoked off the EDT
    ///
    /// #### Parameters
    ///
    /// - `is`: input stream for the socket
    ///
    /// - `os`: output stream for the socket
    public abstract void connectionEstablished(InputStream is, OutputStream os);

    /// Returns true if this connection is currently active
    ///
    /// #### Returns
    ///
    /// true if connected
    public boolean isConnected() {
        return connected;
    }

    void setConnected(boolean b) {
        connected = b;
    }

    /// Gets the connect timeout.
    ///
    /// #### Returns
    ///
    /// The connect timeout.  0 for infinite.
    public int getConnectTimeout() {
        return this.connectTimeout;
    }

    /// Sets the connect timeout.
    ///
    /// #### Parameters
    ///
    /// - `connectTimeout`: The connect timeout.  0 for infinite timeout.
    ///
    public void setConnectTimeout(int connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    /// True once the connection is encrypted, either because it was opened
    /// with [Socket#connectSecure(String, int, SocketConnection)] or after
    /// [#startTls(String)].
    ///
    /// #### Returns
    ///
    /// whether reads and writes are encrypted
    public boolean isSecure() {
        return secure;
    }

    void setSecure(boolean secure) {
        this.secure = secure;
    }

    /// Upgrades this connection to TLS in place, after the server has agreed to
    /// STARTTLS (SMTP, IMAP, XMPP...). Call it from the thread that reads the
    /// connection, right after consuming the server's agreement; the streams
    /// passed to [#connectionEstablished(InputStream, OutputStream)] keep
    /// working and are encrypted from then on. The certificate is verified
    /// against the platform trust store and `host`.
    ///
    /// #### Parameters
    ///
    /// - `host`: the name the server certificate must match
    ///
    /// #### Throws
    ///
    /// - `IOException`: if TLS is unsupported, the handshake fails, or the
    /// server sent more bytes after its agreement (the connection is closed)
    public void startTls(String host) throws IOException {
        if (connection == null || !connected) {
            throw new IOException("Not connected");
        }
        if (!Socket.isTlsSupported()) {
            throw new IOException("TLS sockets are not supported on this platform");
        }
        Socket.startTls(connection, input instanceof Socket.SocketInputStream
                ? (Socket.SocketInputStream) input : null, host);
        secure = true;
    }
}
