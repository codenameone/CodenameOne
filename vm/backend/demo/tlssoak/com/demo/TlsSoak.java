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
