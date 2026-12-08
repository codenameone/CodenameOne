/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.tells;

import com.codename1.backend.Crypto;
import com.codename1.backend.Json;
import com.codename1.backend.Tcp;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.LocalServerPort;
import com.codenameone.examples.tells.account.Accounts;
import com.codenameone.examples.tells.table.RoyaleDirector;
import com.codenameone.examples.tells.table.TableTickets;
import com.codenameone.examples.tells.table.Timing;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Online play over the real table socket: the royale lobby, what each
/// player may see of the table, acting, chat and the WebRTC relay.
@BackendTest(webEnvironment = BackendTest.WebEnvironment.RANDOM_PORT)
class TableSocketTest {
    private static final int TEXT = 0x1;
    private static final int CLOSE = 0x8;

    @LocalServerPort
    private int port;
    @Autowired
    private TableTickets tickets;
    @Autowired
    private Accounts accounts;
    @Autowired
    private RoyaleDirector director;

    @AfterEach
    void slowDown() {
        director.setTiming(new Timing());
    }

    @Test
    void noTicketNoTable() throws Exception {
        Client stranger = new Client(open("/ws/table?ticket=0123456789abcdef"));
        try {
            stranger.read();
            assertEquals(CLOSE, stranger.opcode);
        } finally {
            stranger.close();
        }
    }

    @Test
    void twoPlayersSeeTheirOwnCardsOnlyAndCanTalk() throws Exception {
        // A field of two with no lobby wait: the royale starts as soon as
        // both have queued, with no bots, and the clock only moves on tick.
        Timing t = Timing.instant();
        t.field = 2;
        t.lobbyMillis = 60000;
        director.setTiming(t);
        String ann = Api.player(accounts, "ann");
        String bob = Api.player(accounts, "bob");
        Client a = connect(ann);
        Client b = connect(bob);
        try {
            a.send("{\"type\":\"queue\"}");
            a.until("lobby");
            b.send("{\"type\":\"queue\"}");
            assertEquals("ROYALE", a.until("start").get("kind"));
            b.until("start");
            director.tick(System.currentTimeMillis() + 10);
            Map sa = a.until("state");
            Map sb = b.until("state");
            int seatA = ((Number) sa.get("you")).intValue();
            int seatB = ((Number) sb.get("you")).intValue();
            List seatsSeenByA = (List) sa.get("seats");
            assertEquals(2, ((List) ((Map) seatsSeenByA.get(seatA)).get("cards")).size());
            assertEquals(0, ((List) ((Map) seatsSeenByA.get(seatB)).get("cards")).size());

            // Whoever is to act calls or checks; the other gets the news.
            int toAct = ((Number) sa.get("toAct")).intValue();
            Client actor = toAct == seatA ? a : b;
            Client other = actor == a ? b : a;
            Map mine = toAct == seatA ? sa : sb;
            Map legal = (Map) mine.get("legal");
            String action = ((Number) legal.get("toCall")).intValue() > 0 ? "CALL" : "CHECK";
            actor.send("{\"type\":\"act\",\"action\":\"" + action + "\"}");
            Map after = other.until("state");
            assertTrue(((List) after.get("events")).size() > 0);

            a.send("{\"type\":\"chat\",\"text\":\"nice hat\"}");
            Map chat = b.until("chat");
            assertEquals("nice hat", chat.get("text"));
            assertEquals(seatA, ((Number) chat.get("seat")).intValue());
            assertFalse(chat.containsKey("from"));
            a.send("{\"type\":\"signal\",\"seat\":" + seatB + ",\"kind\":\"offer\",\"data\":\"v=0\"}");
            Map signal = b.until("signal");
            assertEquals("offer", signal.get("kind"));
            // Peers are named by seat: no account name reaches another phone.
            assertEquals(seatA, ((Number) signal.get("seat")).intValue());
            assertFalse(signal.containsKey("from"));
            // A bot's seat, or one's own, reaches nobody.
            a.send("{\"type\":\"signal\",\"seat\":" + seatA + ",\"kind\":\"offer\",\"data\":\"x\"}");
        } finally {
            a.close();
            b.close();
        }
    }

    @Test
    void aPrivateTableStartsWhenTheHostSaysSo() throws Exception {
        director.setTiming(Timing.instant());
        String host = Api.player(accounts, "host");
        String pal = Api.player(accounts, "pal");
        Client h = connect(host);
        Client p = connect(pal);
        try {
            h.send("{\"type\":\"open\"}");
            String code = (String) h.until("room").get("code");
            assertEquals(6, code.length());
            p.send("{\"type\":\"join\",\"code\":\"NOSUCH\"}");
            assertEquals("No table with that code", p.until("error").get("message"));
            p.send("{\"type\":\"join\",\"code\":\"" + code + "\"}");
            assertEquals(2, ((List) p.until("room").get("players")).size());
            p.send("{\"type\":\"start\"}");
            assertEquals("You are not hosting a table", p.until("error").get("message"));
            h.send("{\"type\":\"start\"}");
            Map start = p.until("start");
            assertEquals("PRIVATE", start.get("kind"));
            // Two friends get two bots so it is a game.
            assertEquals(4, ((Number) start.get("field")).intValue());
        } finally {
            h.close();
            p.close();
        }
    }

    // ---- a minimal WebSocket client ---------------------------------------

    private Client connect(String username) throws Exception {
        Client c = new Client(open("/ws/table?ticket=" + tickets.issue(username).ticket()));
        c.until("ready");
        return c;
    }

    private Tcp open(String target) throws IOException {
        Tcp connection = Tcp.connect("127.0.0.1", port, 5000);
        byte[] request = ascii("GET " + target + " HTTP/1.1\r\nHost: 127.0.0.1\r\n"
                + "Upgrade: websocket\r\nConnection: Upgrade\r\n"
                + "Sec-WebSocket-Version: 13\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\n\r\n");
        connection.write(request, 0, request.length);
        StringBuilder head = new StringBuilder();
        int ending = 0;
        while (head.length() < 8192 && ending < 4) {
            int c = readByte(connection);
            if (c < 0) {
                break;
            }
            head.append((char) c);
            ending = c == (ending % 2 == 0 ? '\r' : '\n') ? ending + 1 : (c == '\r' ? 1 : 0);
        }
        assertTrue(head.toString().startsWith("HTTP/1.1 101"), head.toString());
        return connection;
    }

    private static final class Client {
        final Tcp tcp;
        int opcode;
        byte[] payload;

        Client(Tcp tcp) {
            this.tcp = tcp;
        }

        void read() throws IOException {
            int first = readByte(tcp);
            if (first < 0) {
                throw new IOException("the connection ended with no frame");
            }
            opcode = first & 0xf;
            int length = readByte(tcp) & 0x7f;
            if (length == 126) {
                length = (readByte(tcp) << 8) | readByte(tcp);
            } else if (length == 127) {
                length = 0;
                for (int i = 0; i < 8; i++) {
                    length = (length << 8) | readByte(tcp);
                }
            }
            payload = new byte[length];
            int got = 0;
            while (got < length) {
                int r = tcp.read(payload, got, length - got);
                if (r <= 0) {
                    throw new IOException("the connection ended after " + got + " of " + length);
                }
                got += r;
            }
        }

        /// Reads frames until one of this type arrives, skipping the rest.
        Map until(String type) throws IOException {
            for (int i = 0; i < 200; i++) {
                read();
                if (opcode == CLOSE) {
                    throw new IOException("closed while waiting for " + type);
                }
                if (opcode == TEXT) {
                    Map m = Json.parseObject(new String(payload, "UTF-8"));
                    if (type.equals(m.get("type"))) {
                        return m;
                    }
                }
            }
            throw new IOException("no " + type + " frame");
        }

        void send(String text) throws IOException {
            byte[] body = text.getBytes("UTF-8");
            byte[] mask = Crypto.randomBytes(4);
            int head = body.length < 126 ? 2 : 4;
            byte[] frame = new byte[head + 4 + body.length];
            frame[0] = (byte) (0x80 | TEXT);
            if (body.length < 126) {
                frame[1] = (byte) (0x80 | body.length);
            } else {
                frame[1] = (byte) (0x80 | 126);
                frame[2] = (byte) (body.length >> 8);
                frame[3] = (byte) body.length;
            }
            System.arraycopy(mask, 0, frame, head, 4);
            for (int i = 0; i < body.length; i++) {
                frame[head + 4 + i] = (byte) (body[i] ^ mask[i & 3]);
            }
            tcp.write(frame, 0, frame.length);
        }

        void close() {
            tcp.close();
        }
    }

    private static int readByte(Tcp connection) throws IOException {
        byte[] one = new byte[1];
        int read = connection.read(one, 0, 1);
        return read <= 0 ? -1 : one[0] & 0xff;
    }

    private static byte[] ascii(String value) {
        byte[] out = new byte[value.length()];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) value.charAt(i);
        }
        return out;
    }
}
