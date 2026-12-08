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

import java.io.IOException;

/// A blocking, bidirectional byte stream to a remote host that can be upgraded
/// to TLS in place.
///
/// This is the transport the line protocols (SMTP, IMAP, POP3, XMPP, IRC) are
/// written against, so that one implementation of each runs both in a client
/// application and on the Codename One backend. On a device the connection
/// comes from [Socket#open(String, int, int, boolean)]; on the backend it is
/// `com.codename1.backend.Tcp`.
///
/// A connection is used by one thread at a time. Every method blocks.
@com.codename1.impl.SharedWithBackend
public interface StreamConnection {
    /// Reads up to `length` bytes into `buffer`, blocking until at least one
    /// byte is available, the stream ends or the read timeout passes.
    ///
    /// #### Parameters
    ///
    /// - `buffer`: destination
    ///
    /// - `offset`: first index written
    ///
    /// - `length`: most bytes to read
    ///
    /// #### Returns
    ///
    /// the number of bytes read, or -1 at the end of the stream
    ///
    /// #### Throws
    ///
    /// - `IOException`: on a network error or when the read timeout passes
    int read(byte[] buffer, int offset, int length) throws IOException;

    /// Writes `length` bytes of `buffer` and flushes them.
    ///
    /// #### Parameters
    ///
    /// - `buffer`: source
    ///
    /// - `offset`: first index sent
    ///
    /// - `length`: number of bytes to send
    ///
    /// #### Throws
    ///
    /// - `IOException`: on a network error
    void write(byte[] buffer, int offset, int length) throws IOException;

    /// Upgrades the open connection to TLS, verifying the server certificate
    /// against the platform trust store and `host`.
    ///
    /// Call it right after the server agrees to STARTTLS (or immediately after
    /// connecting, for implicit TLS). The caller must have consumed the
    /// server's response line exactly: an implementation fails rather than
    /// carry plaintext bytes that arrived before the handshake into the
    /// encrypted session, since those are how a man in the middle injects
    /// commands.
    ///
    /// #### Parameters
    ///
    /// - `host`: the name the certificate must match
    ///
    /// #### Throws
    ///
    /// - `IOException`: when TLS is unsupported here or the handshake fails
    void startTls(String host) throws IOException;

    /// Returns true once [#startTls(String)] has succeeded.
    ///
    /// #### Returns
    ///
    /// whether the connection is encrypted
    boolean isSecure();

    /// Sets how long [#read(byte[], int, int)] waits for data before it throws.
    ///
    /// #### Parameters
    ///
    /// - `millis`: the timeout, 0 to wait forever
    ///
    /// #### Throws
    ///
    /// - `IOException`: if the timeout cannot be applied
    void setReadTimeout(int millis) throws IOException;

    /// Closes the connection. Closing twice is harmless.
    void close();
}
