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

import com.codename1.backend.Crypto;
import com.codename1.backend.Tcp;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.backend.test.LocalServerPort;
import com.codenameone.office.api.ContentDto;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.documents.Documents;
import com.codenameone.office.server.relay.DocTickets;
import com.codenameone.office.server.relay.RelayHub;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@BackendTest(webEnvironment = BackendTest.WebEnvironment.RANDOM_PORT)
class RelaySocketTest {
    private static final int TEXT = 0x1;
    private static final int CLOSE = 0x8;
    private static final String HELLO = "{\"type\":\"hello\",\"version\":\"\"}";
    private static final String SYNCED = "{\"type\":\"synced\"}";

    @LocalServerPort
    private int port;
    @Autowired
    private DocTickets tickets;
    @Autowired
    private Documents documents;
    @Autowired
    private Accounts accounts;
    @Autowired
    private RelayHub hub;

    private int opcode;
    private byte[] payload;

    /// An operation line as `OpCodec` writes one: kind, id, sequence, object,
    /// reference, key, value.
    private static String op(String id, String value) {
        // a replica numbers its operations 1, 2, 3...: here the id's clock is that number
        return "1\t" + id + "\t" + id.substring(0, id.indexOf('@')) + "\troot\t~\ttext\t" + value + "\n";
    }

    // reads past the log to synced: the hub holds the connection from then on
    private void untilSynced(Tcp t) throws IOException {
        do {
            readFrame(t);
        } while (!SYNCED.equals(text()));
    }

    private Tcp join(String username, String documentId, String role) throws IOException {
        Tcp connection = open("/ws/doc?ticket=" + tickets.issue(username, documentId).ticket());
        readFrame(connection);
        assertEquals("{\"type\":\"ready\",\"role\":\"" + role + "\"}", text());
        writeText(connection, HELLO);
        return connection;
    }

    @Test
    void editsReachTheOthersAreStoredOnceAndALateJoinerGetsThem() throws Exception {
        String alice = Http.account(accounts, "alice-relay");
        String bob = Http.account(accounts, "bob-relay");
        String carol = Http.account(accounts, "carol-relay");
        String id = documents.create(alice, "Notes", "").id();
        documents.share(alice, id, bob, Documents.EDITOR);
        documents.share(alice, id, carol, Documents.READER);

        Tcp a = join(alice, id, "owner");
        // alice hears she is alone before bob joins: her hello and bob's join race, and the
        // server answering hers after bob is in lists him (seen once in a full gate run)
        readFrame(a);
        assertEquals(SYNCED, text());
        readFrame(a);
        assertEquals("{\"type\":\"peers\",\"users\":[]}", text());
        Tcp b = join(bob, id, "editor");
        try {
            readFrame(b);
            assertEquals(SYNCED, text());
            // the newcomer hears who is here, the others hear of the newcomer
            readFrame(b);
            assertTrue(text().startsWith("{\"type\":\"peers\",\"users\":[\""), text());
            readFrame(a);
            assertTrue(text().startsWith("{\"type\":\"join\",\"user\":\""), text());

            // Two lines in one frame, long enough to need the 16-bit length.
            String first = op("1@alice-phone", "Hello, this is a line long enough to matter")
                    + op("2@alice-phone", "and a second one, so the frame is past 125 bytes");
            writeText(a, first);
            readFrame(b);
            assertEquals(first, text());
            // The sender hears that both are stored, and nothing else.
            readFrame(a);
            assertEquals("{\"type\":\"ack\",\"version\":{\"alice-phone\":2}}", text());
            writeText(a, "{\"type\":\"ping\"}");
            readFrame(a);
            assertEquals("{\"type\":\"pong\"}", text());

            // Bob repeats one Alice already sent, and adds his own: only his
            // own is stored and relayed.
            String mine = op("1@bob-laptop", "Bob was here");
            writeText(b, op("2@alice-phone", "and a second one, so the frame is past 125 bytes")
                    + mine);
            readFrame(a);
            assertEquals(mine, text());
            // a repeat is acked too: it is stored, by whoever sent it first
            readFrame(b);
            assertEquals("{\"type\":\"ack\",\"version\":{\"alice-phone\":2,\"bob-laptop\":1}}", text());

            // Presence goes to the others, with the sender's identity stated by the
            // server last, so a client cannot speak for someone else.
            String presence = "{\"type\":\"presence\",\"user\":\"mallory\",\"cursor\":12}";
            writeText(b, presence);
            readFrame(a);
            String relayed = text();
            assertTrue(relayed.startsWith("{\"type\":\"presence\",\"user\":\"mallory\",\"cursor\":12,\"user\":\""), relayed);
            assertTrue(!relayed.endsWith("\"mallory\"}"), relayed);

            // A late joiner gets the whole log, each op once, then synced.
            Tcp c = join(carol, id, "reader");
            try {
                readFrame(c);
                assertEquals(first + mine, text());
                readFrame(c);
                assertEquals(SYNCED, text());
                readFrame(c);
                assertTrue(text().startsWith("{\"type\":\"peers\""));
                // A reader may watch but not write.
                writeText(c, op("1@carol", "nope"));
                readFrame(c);
                assertEquals(CLOSE, opcode);
                assertEquals(4403, closeCode());
            } finally {
                c.close();
            }
            assertEquals(first + mine, documents.log(id));
        } finally {
            a.close();
            b.close();
        }
    }

    /// One person on two devices is one person to the others: closing the document on one
    /// device is not leaving it. The others were told they had left, and lost the cursor and
    /// avatar of somebody still editing.
    @Test
    void aPersonLeavesWhenTheirLastDeviceDoes() throws Exception {
        String alice = Http.account(accounts, "alice-two");
        String bob = Http.account(accounts, "bob-two");
        String id = documents.create(alice, "Two devices", "").id();
        documents.share(alice, id, bob, Documents.EDITOR);
        int before = hub.connections();
        Tcp phone = join(alice, id, "owner");
        Tcp laptop = null;
        Tcp b = null;
        try {
            readFrame(phone);
            assertEquals(SYNCED, text());
            readFrame(phone);
            assertEquals("{\"type\":\"peers\",\"users\":[]}", text());
            laptop = join(alice, id, "owner");
            readFrame(laptop);
            assertEquals(SYNCED, text());
            readFrame(laptop);
            assertTrue(text().startsWith("{\"type\":\"peers\""), text());
            b = join(bob, id, "editor");
            readFrame(b);
            assertEquals(SYNCED, text());
            readFrame(b);
            assertTrue(text().startsWith("{\"type\":\"peers\""), text());

            phone.close();
            phone = null;
            // the hub tells the others under the same lock it drops the connection in, so
            // once it is down to two anything it had to say has been sent
            waitForConnections(before + 2);
            writeText(b, "{\"type\":\"ping\"}");
            readFrame(b);
            assertEquals("{\"type\":\"pong\"}", text(), "alice is still here on her laptop");

            laptop.close();
            laptop = null;
            readFrame(b);
            assertEquals("{\"type\":\"leave\",\"user\":\"" + alice + "\"}", text());
        } finally {
            for (Tcp t : new Tcp[] {phone, laptop, b}) {
                if (t != null) {
                    t.close();
                }
            }
        }
    }

    private void waitForConnections(int n) throws InterruptedException {
        long until = System.currentTimeMillis() + 10000;
        while (hub.connections() != n && System.currentTimeMillis() < until) {
            Thread.sleep(20);
        }
        assertEquals(n, hub.connections(), "the closed connection is gone");
    }

    /// Access that changes without the hub being told, as it does when it came
    /// through a group, still ends an open connection's right to write.
    @Test
    void aRoleLostBehindAnOpenConnectionStopsItsWrites() throws Exception {
        String alice = Http.account(accounts, "alice-revoke");
        String bob = Http.account(accounts, "bob-revoke");
        String id = documents.create(alice, "Minutes", "").id();
        documents.share(alice, id, bob, Documents.EDITOR);
        Tcp b = join(bob, id, "editor");
        try {
            readFrame(b);
            assertEquals(SYNCED, text());
            readFrame(b);
            assertTrue(text().startsWith("{\"type\":\"peers\""), text());
            String before = op("1@bob-desk", "written as an editor");
            writeText(b, before);
            readFrame(b);
            assertEquals("{\"type\":\"ack\",\"version\":{\"bob-desk\":1}}", text());

            // straight to the store, so nothing closes the connection for us. Bob may
            // still read it: the app is told to reconnect and learn its new role, never
            // that the document was taken from it
            documents.share(alice, id, bob, Documents.READER);
            writeText(b, op("2@bob-desk", "written after the downgrade"));
            readFrame(b);
            assertEquals(CLOSE, opcode);
            assertEquals(RelayHub.CHANGED_CLOSE, closeCode());
            assertEquals(before, documents.log(id));
        } finally {
            b.close();
        }
        // and with the access gone altogether, the session ends
        documents.share(alice, id, bob, Documents.EDITOR);
        Tcp again = join(bob, id, "editor");
        try {
            untilSynced(again);
            documents.unshare(alice, id, bob);
            writeText(again, op("3@bob-desk", "written after the unshare"));
            do {
                readFrame(again); // past the peers frame
                if (opcode != CLOSE) {
                    assertTrue(text().startsWith("{\"type\":\"peers\""), text());
                }
            } while (opcode != CLOSE);
            assertEquals(4403, closeCode());
        } finally {
            again.close();
        }
    }

    /// Renaming a document is a save with a new title, and it reaches nobody else: the
    /// relay carries edits and presence, and the title is neither. Everyone with the
    /// document open is told the stored title, once per change; an end-to-end document's
    /// is sealed, and each app opens it.
    @Test
    void aRenameReachesEveryoneWithItOpen() throws Exception {
        String alice = Http.account(accounts, "alice-rename");
        String bob = Http.account(accounts, "bob-rename");
        String id = documents.create(alice, "Minutes", "").id();
        documents.share(alice, id, bob, Documents.EDITOR);
        Tcp a = join(alice, id, "owner");
        Tcp b = join(bob, id, "editor");
        try {
            untilSynced(a);
            untilSynced(b);
            documents.save(alice, id, new ContentDto("Board minutes", null));
            for (Tcp t : new Tcp[] {a, b}) {
                assertEquals("{\"type\":\"title\",\"title\":\"Board minutes\"}", pastPresence(t));
            }
            // a save that keeps the title says nothing
            documents.save(alice, id, new ContentDto("Board minutes", null));
            writeText(b, "{\"type\":\"ping\"}");
            assertEquals("{\"type\":\"pong\"}", pastPresence(b), "no second title frame");
        } finally {
            a.close();
            b.close();
        }
    }

    /// An end-to-end document's title is a sealed envelope of several lines; the frame keeps
    /// every character of it, or the apps cannot open it and show the envelope instead.
    @Test
    void aSealedTitleCrossesWhole() throws Exception {
        String sealed = "E1 1@title 1 al@office.example\ntitle 2 AbC+/=\r\n\"q\"\\\t\u0001";
        String frame = RelayHub.titleFrame(sealed);
        assertEquals(-1, frame.indexOf('\n'), frame);
        Object parsed = com.codename1.backend.Json.parseObject(frame).get("title");
        assertEquals(sealed, parsed);
    }

    // the next frame that is not about who is here
    private String pastPresence(Tcp t) throws IOException {
        while (true) {
            readFrame(t);
            String s = text();
            if (!s.startsWith("{\"type\":\"peers\"") && !s.startsWith("{\"type\":\"join\"")) {
                return s;
            }
        }
    }

    /// Turning server processing on or off changes the document's form under everyone
    /// who has it open: they reconnect, and nobody is told it was taken from them.
    @Test
    void aDocumentThatChangesFormReconnectsEveryone() throws Exception {
        String alice = Http.account(accounts, "alice-convert");
        String bob = Http.account(accounts, "bob-convert");
        String id = documents.create(alice, "Minutes", "").id();
        documents.share(alice, id, bob, Documents.EDITOR);
        Tcp a = join(alice, id, "owner");
        Tcp b = join(bob, id, "editor");
        try {
            untilSynced(a);
            untilSynced(b);
            hub.reconnectDocument(id);
            for (Tcp t : new Tcp[] {a, b}) {
                do {
                    readFrame(t);
                } while (opcode != CLOSE);
                assertEquals(RelayHub.CHANGED_CLOSE, closeCode());
            }
        } finally {
            a.close();
            b.close();
        }
        Tcp c = join(bob, id, "editor");
        try {
            untilSynced(c);
            hub.dropDocument(id);
            do {
                readFrame(c);
            } while (opcode != CLOSE);
            assertEquals(4403, closeCode(), "a deleted document still ends the session");
        } finally {
            c.close();
        }
    }

    @Test
    void noTicketOrNoAccessNoChannel() throws Exception {
        String[] paths = {"/ws/doc", "/ws/doc?ticket=", "/ws/doc?ticket=0123456789abcdef"};
        for (String path : paths) {
            Tcp stranger = open(path);
            try {
                readFrame(stranger);
                assertEquals(CLOSE, opcode, path);
                assertEquals(4401, closeCode());
            } finally {
                stranger.close();
            }
        }
        // A ticket for a document the user has no part in opens nothing.
        String alice = Http.account(accounts, "alice-stranger");
        String mallory = Http.account(accounts, "mallory-stranger");
        String id = documents.create(alice, "Private", "").id();
        Tcp sneaky = open("/ws/doc?ticket=" + tickets.issue(mallory, id).ticket());
        try {
            readFrame(sneaky);
            assertEquals(CLOSE, opcode);
            assertEquals(4403, closeCode());
        } finally {
            sneaky.close();
        }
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

    private String text() throws IOException {
        assertEquals(TEXT, opcode);
        return new String(payload, "UTF-8");
    }

    private int closeCode() {
        return payload.length < 2 ? -1 : ((payload[0] & 0xff) << 8) | (payload[1] & 0xff);
    }

    private void readFrame(Tcp connection) throws IOException {
        int first = readByte(connection);
        if (first < 0) {
            throw new IOException("the connection ended with no frame");
        }
        opcode = first & 0xf;
        int length = readByte(connection) & 0x7f;
        if (length == 126) {
            length = (readByte(connection) << 8) | readByte(connection);
        }
        payload = new byte[length];
        int got = 0;
        while (got < length) {
            int read = connection.read(payload, got, length - got);
            if (read <= 0) {
                throw new IOException("the connection ended after " + got + " of " + length);
            }
            got += read;
        }
    }

    /// A masked text frame, with the 16-bit length form past 125 bytes.
    private static void writeText(Tcp connection, String text) throws IOException {
        byte[] body = text.getBytes("UTF-8");
        byte[] mask = Crypto.randomBytes(4);
        int head = body.length > 125 ? 4 : 2;
        byte[] frame = new byte[head + 4 + body.length];
        frame[0] = (byte) (0x80 | TEXT);
        if (head == 4) {
            frame[1] = (byte) (0x80 | 126);
            frame[2] = (byte) (body.length >> 8);
            frame[3] = (byte) body.length;
        } else {
            frame[1] = (byte) (0x80 | body.length);
        }
        System.arraycopy(mask, 0, frame, head, 4);
        for (int iter = 0; iter < body.length; iter++) {
            frame[head + 4 + iter] = (byte) (body[iter] ^ mask[iter & 3]);
        }
        connection.write(frame, 0, frame.length);
    }

    private static int readByte(Tcp connection) throws IOException {
        byte[] one = new byte[1];
        int read = connection.read(one, 0, 1);
        return read <= 0 ? -1 : one[0] & 0xff;
    }

    private static byte[] ascii(String value) {
        byte[] out = new byte[value.length()];
        for (int iter = 0; iter < out.length; iter++) {
            out[iter] = (byte) value.charAt(iter);
        }
        return out;
    }
}
