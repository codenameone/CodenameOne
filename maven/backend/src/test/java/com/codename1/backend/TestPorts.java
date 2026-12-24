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
package com.codename1.backend;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

/// Ports for servers that have to be told their address before they start.
public final class TestPorts {
    /// Below what Linux and macOS give outgoing connections and port 0. One of those was
    /// free when it was asked for, and another process's by the time the server bound it.
    private static final int FIRST = 20000;
    private static final int COUNT = 12000;
    private static final AtomicInteger NEXT = new AtomicInteger(ThreadLocalRandom.current().nextInt(COUNT));

    private TestPorts() {
    }

    /// A port nothing listens on, a different one each time.
    public static int free() throws IOException {
        for (int attempt = 0 ; attempt < COUNT ; attempt++) {
            int port = FIRST + (NEXT.getAndIncrement() & 0x7fffffff) % COUNT;
            // Both: macOS allows either beside the other.
            try (ServerSocket all = new ServerSocket()) {
                all.bind(new InetSocketAddress(port));
            } catch (IOException taken) {
                continue;
            }
            try (ServerSocket loopback = new ServerSocket()) {
                loopback.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), port));
                return port;
            } catch (IOException taken) {
                continue;
            }
        }
        throw new IOException("no free port");
    }
}
