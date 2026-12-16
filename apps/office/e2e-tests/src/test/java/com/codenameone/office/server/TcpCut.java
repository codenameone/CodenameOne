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
package com.codenameone.office.server;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;

/// A TCP relay in front of the server whose cable can be pulled: `cut` drops every
/// connection through it and refuses new ones, as a device losing its network does;
/// `restore` takes connections again on the same port.
final class TcpCut {
    /// The port clients connect to.
    final int port;
    private final int target;
    private final List<Socket> open = new ArrayList<Socket>();
    private ServerSocket server;

    TcpCut(int target) throws IOException {
        this.target = target;
        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort();
        }
        restore();
    }

    /// Takes connections again.
    synchronized void restore() throws IOException {
        if (server != null) {
            return;
        }
        final ServerSocket s = new ServerSocket();
        s.setReuseAddress(true);
        s.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), port));
        server = s;
        Thread t = new Thread(() -> {
            while (true) {
                Socket in;
                try {
                    in = s.accept();
                } catch (IOException closed) {
                    return;
                }
                try {
                    Socket out = new Socket(InetAddress.getLoopbackAddress(), target);
                    synchronized (TcpCut.this) {
                        open.add(in);
                        open.add(out);
                    }
                    pump(in, out);
                    pump(out, in);
                } catch (IOException refused) {
                    close(in);
                }
            }
        }, "tcp-cut-accept");
        t.setDaemon(true);
        t.start();
    }

    /// Drops every connection and refuses new ones.
    synchronized void cut() {
        close(server);
        server = null;
        for (Socket s : open) {
            close(s);
        }
        open.clear();
    }

    private static void pump(final Socket from, final Socket to) {
        Thread t = new Thread(() -> {
            byte[] buf = new byte[16384];
            try {
                InputStream i = from.getInputStream();
                OutputStream o = to.getOutputStream();
                int n;
                while ((n = i.read(buf)) > 0) {
                    o.write(buf, 0, n);
                    o.flush();
                }
            } catch (IOException gone) {
                // either side closed
            }
            close(from);
            close(to);
        }, "tcp-cut-pump");
        t.setDaemon(true);
        t.start();
    }

    private static void close(java.io.Closeable c) {
        try {
            if (c != null) {
                c.close();
            }
        } catch (IOException ignored) {
            // closing anyway
        }
    }
}
