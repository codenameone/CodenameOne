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
package com.demo;

import com.codename1.backend.Backend;
import com.codename1.backend.Config;
import com.codename1.backend.DataSource;
import com.codename1.backend.orm.EntityManager;
import com.codename1.backend.HttpServer;
import com.codename1.backend.WebSocket;
import com.codename1.backend.WebSocketSession;

import java.io.IOException;
import java.util.Properties;

/// A TLS server with a websocket echo and a plain route, run with very few
/// workers. Held open, idle TLS websockets must not stop the server answering:
/// with a worker pool they did (the 2026-12-08 BuildCloud outage); on virtual
/// threads each costs a parked thread. tests/tls-soak.py drives it.
public class TlsSoak {
    public static void main(String[] args) throws Exception {
        String cert = args[0];
        String key = args[1];
        int port = args.length > 2 ? Integer.parseInt(args[2]) : 0;
        Backend backend = Backend.builder(Config.of(new Properties(), "test"))
                .quiet().host("127.0.0.1").port(port).workers(2).tls(cert, key)
                .handler(new HttpServer.Handler() {
                    public HttpServer.Response handle(HttpServer.Request request) {
                        return HttpServer.Response.text(200, "ok");
                    }
                })
                .webSockets(new Backend.WebSocketEndpoints() {
                    public void register(HttpServer.WebSocketRegistry registry,
                                         DataSource dataSource, EntityManager entities) {
                        registry.fallback(new HttpServer.WebSocketHandler() {
                            public WebSocket open(HttpServer.Request request) {
                                return new Echo();
                            }
                        });
                    }
                }).start();
        System.out.println("TLSSOAK_PORT=" + backend.getServer().getPort());
        System.out.flush();
        backend.awaitTermination();
    }

    static final class Echo implements WebSocket {
        public void onOpen(WebSocketSession session) {
        }

        public void onText(WebSocketSession session, String message) throws IOException {
            session.sendText(message);
        }

        public void onBinary(WebSocketSession session, byte[] message, int offset, int length)
                throws IOException {
            session.sendBinary(message, offset, length);
        }
    }
}
