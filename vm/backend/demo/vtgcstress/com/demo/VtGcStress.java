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
package com.demo;

import com.codename1.backend.HttpServer;
import com.codename1.backend.Tcp;

/**
 * Garbage collection against PARKED virtual threads, the shape that corrupted
 * the heap of a real server (BuildCloud, 2026-12): many request handlers each
 * build an object graph held only by their own locals, park on a socket read
 * into a Java array, and then check that the graph and the array survived.
 *
 * The upstream is a tiny server started on its own port, which answers after a
 * short delay so that every handler parks while the others allocate and the
 * collector runs. Any handler that finds a damaged object answers 500 with the
 * damage; the driver (vtgcstress.py) fails on any non-200 or a dead process.
 */
public class VtGcStress {
    static final int MAGIC = 0x5A5AC0DE;

    static final class Node {
        int magic = MAGIC;
        final int id;
        final int[] payload = new int[16];
        final String name;
        Node next;

        Node(int id) {
            this.id = id;
            for(int i = 0 ; i < payload.length ; i++) {
                payload[i] = id * 31 + i;
            }
            this.name = "n" + id;
        }

        String check() {
            if(magic != MAGIC) {
                return "magic " + Integer.toHexString(magic);
            }
            for(int i = 0 ; i < payload.length ; i++) {
                if(payload[i] != id * 31 + i) {
                    return "payload " + id + "[" + i + "]";
                }
            }
            if(!("n" + id).equals(name)) {
                return "name " + name;
            }
            return null;
        }
    }

    static String parkAndCheck(int upstreamPort, int seed) throws Exception {
        Node head = null;
        for(int i = 0 ; i < 200 ; i++) {
            Node n = new Node(seed * 1000 + i);
            n.next = head;
            head = n;
        }
        byte[] buffer = new byte[4096];
        for(int i = 0 ; i < buffer.length ; i++) {
            buffer[i] = (byte)0x7e;
        }
        Tcp tcp = Tcp.connect("127.0.0.1", upstreamPort, 5000);
        try {
            tcp.setReadTimeout(10000);
            byte[] ask = new byte[] {(byte)'x'};
            tcp.write(ask, 0, 1);
            int got = 0;
            while(got < 64) {
                int n = tcp.read(buffer, got, 64 - got);
                if(n <= 0) {
                    return "short read " + got;
                }
                got += n;
            }
            for(int i = 0 ; i < 64 ; i++) {
                if(buffer[i] != (byte)('A' + (i % 26))) {
                    return "read byte " + i;
                }
            }
            for(int i = 64 ; i < buffer.length ; i++) {
                if(buffer[i] != (byte)0x7e) {
                    return "buffer tail " + i;
                }
            }
        } finally {
            tcp.close();
        }
        int count = 0;
        for(Node n = head ; n != null ; n = n.next) {
            String bad = n.check();
            if(bad != null) {
                return bad;
            }
            count++;
        }
        return count == 200 ? null : "count " + count;
    }

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(args[0]);
        final int upstreamPort = Integer.parseInt(args[1]);
        final int[] seq = new int[1];
        HttpServer.start("127.0.0.1", port, 512, 8, new HttpServer.Handler() {
            public HttpServer.Response handle(HttpServer.Request request) throws Exception {
                int seed;
                synchronized(seq) {
                    seed = ++seq[0];
                }
                String bad = parkAndCheck(upstreamPort, seed);
                return bad == null ? HttpServer.Response.text(200, "ok")
                        : HttpServer.Response.text(500, bad);
            }
        });
        System.out.println("vtgcstress listening on " + port);
        while(true) {
            Thread.sleep(60000);
        }
    }
}
