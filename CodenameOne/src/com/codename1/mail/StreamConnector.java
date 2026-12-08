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
package com.codename1.mail;

import com.codename1.io.StreamConnection;

import java.io.IOException;

/// Opens the plain TCP connection a mail protocol runs over. The protocol code
/// upgrades it to TLS itself, through [StreamConnection#startTls(String)], so
/// implicit TLS and STARTTLS share one path.
///
/// On a device, [SocketConnector] opens a `com.codename1.io.Socket`. The server
/// supplies its own, which also honours a custom certificate authority.
@com.codename1.impl.SharedWithBackend
public interface StreamConnector {
    /// Opens a connection. Blocking.
    ///
    /// #### Parameters
    ///
    /// - `host`: the server
    ///
    /// - `port`: the port
    ///
    /// - `connectTimeoutMillis`: how long to wait for the connection
    ///
    /// #### Returns
    ///
    /// the open, unencrypted connection
    ///
    /// #### Throws
    ///
    /// - `IOException`: if it cannot connect
    StreamConnection connect(String host, int port, int connectTimeoutMillis) throws IOException;
}
