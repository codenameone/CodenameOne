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

import com.codename1.io.Socket;
import com.codename1.io.StreamConnection;

import java.io.IOException;

/// The device's [StreamConnector]: a `com.codename1.io.Socket`, encrypted with
/// the platform's own certificate checks. Needs `Socket.isTlsSupported()`;
/// a browser has no raw sockets.
public final class SocketConnector implements StreamConnector {
    @Override
    public StreamConnection connect(String host, int port, int connectTimeoutMillis)
            throws IOException {
        return Socket.open(host, port, connectTimeoutMillis, false);
    }
}
