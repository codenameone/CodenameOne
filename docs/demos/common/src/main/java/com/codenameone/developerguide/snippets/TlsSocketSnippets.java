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
package com.codenameone.developerguide.snippets;

import com.codename1.io.Socket;
import com.codename1.io.StreamConnection;

import java.io.IOException;

/// Snippets for encrypted sockets, included by the developer guide's sockets
/// section.
public class TlsSocketSnippets {
    String smtpStartTls() throws IOException {
        // tag::tls-socket-starttls[]
        if (!Socket.isTlsSupported()) {
            return null; // the browser has no raw sockets
        }
        // Blocking: run this on a background thread, never the EDT
        StreamConnection c = Socket.open("smtp.example.com", 587, 10000, false);
        c.setReadTimeout(30000);
        try {
            readLine(c);                     // 220 greeting
            writeLine(c, "EHLO client.example.com");
            readLine(c);                     // 250 capabilities
            writeLine(c, "STARTTLS");
            readLine(c);                     // 220 go ahead
            c.startTls("smtp.example.com");  // verifies the certificate and host
            writeLine(c, "EHLO client.example.com");
            return readLine(c);              // now encrypted, AUTH is offered
        } finally {
            c.close();
        }
        // end::tls-socket-starttls[]
    }

    void implicitTls() throws IOException {
        // tag::tls-socket-implicit[]
        StreamConnection imap = Socket.open("imap.example.com", 993, 10000, true);
        // end::tls-socket-implicit[]
        imap.close();
    }

    private static void writeLine(StreamConnection c, String line) throws IOException {
        byte[] b = (line + "\r\n").getBytes("UTF-8");
        c.write(b, 0, b.length);
    }

    // Reads one byte at a time so nothing past the line is consumed: bytes
    // buffered past a STARTTLS reply make startTls refuse the connection.
    private static String readLine(StreamConnection c) throws IOException {
        StringBuilder sb = new StringBuilder();
        byte[] one = new byte[1];
        while (c.read(one, 0, 1) == 1 && one[0] != '\n') {
            if (one[0] != '\r') {
                sb.append((char) one[0]);
            }
        }
        return sb.toString();
    }
}
