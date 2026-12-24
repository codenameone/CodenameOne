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
package com.codenameone.office.edit;

import com.codename1.collab.CollabDocument;
import com.codename1.collab.Op;
import com.codename1.collab.OpCodec;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.server.RelayTransport;
import com.codenameone.office.sync.CollabSession;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// [RelayTransport] against an in-memory stand-in for the server's relay that speaks
/// the same frames: `ready`, `hello`, the stored log, `synced`, relayed operation lines.
@CodenameOneTest
public class RelayTransportTest {
    /// The relay: a stored log, the connections, and a queue so no frame is delivered
    /// from inside another's handler.
    static final class Hub {
        final List<Op> log = new ArrayList<Op>();
        final List<Peer> peers = new ArrayList<Peer>();
        final ArrayDeque<Runnable> queue = new ArrayDeque<Runnable>();
        String snapshot;

        /// What the server does once its log is long: folds it into the snapshot.
        void compact() {
            CollabDocument d = snapshot == null ? new CollabDocument("server")
                    : CollabDocument.fromSnapshot("server", snapshot);
            d.receiveAll(log);
            snapshot = d.snapshot();
            log.clear();
        }

        void pump() {
            while (!queue.isEmpty()) {
                queue.poll().run();
            }
        }
    }

    /// One person's connection to the hub.
    static final class Peer implements RelayTransport.Socket, RelayTransport.Connector {
        final Hub hub;
        final String role;
        final List<String> sent = new ArrayList<String>();
        RelayTransport relay;
        int gen;
        int closedCode = -1;

        Peer(Hub hub, String role) {
            this.hub = hub;
            this.role = role;
        }

        @Override
        public void connect(final RelayTransport r, final int g) {
            relay = r;
            gen = g;
            hub.peers.add(this);
            hub.queue.add(() -> r.opened(g, this));
            hub.queue.add(() -> r.frame(g, "{\"type\":\"ready\",\"role\":\"" + role + "\"}"));
        }

        @Override
        public void send(final String text) {
            sent.add(text);
            if (text.startsWith("{")) {
                if (text.indexOf("hello") > 0) {
                    if (hub.snapshot != null) {
                        final String frame = "{\"type\":\"snapshot\",\"data\":\"" + json(hub.snapshot) + "\"}";
                        hub.queue.add(() -> relay.frame(gen, frame));
                    }
                    if (!hub.log.isEmpty()) {
                        final String all = OpCodec.encodeAll(new ArrayList<Op>(hub.log));
                        hub.queue.add(() -> relay.frame(gen, all));
                    }
                    hub.queue.add(() -> relay.frame(gen, "{\"type\":\"synced\"}"));
                }
                return;
            }
            hub.log.addAll(OpCodec.decodeAll(text));
            for (final Peer p : hub.peers) {
                if (p != this) {
                    hub.queue.add(() -> p.relay.frame(p.gen, text));
                }
            }
        }

        @Override
        public void close() {
            hub.peers.remove(this);
        }
    }

    /// A person with the document open: their copy of the file and editor.
    static final class Client implements RelayTransport.Listener {
        final OfficeFile file;
        final PartEditor editor;
        final RelayTransport relay;
        final Peer peer;
        int ended = -1;

        Client(Hub hub, byte[] stored, final String name, String role) throws Exception {
            file = OfficeFile.read(stored);
            editor = PartEditors.open(file.getRoot().getKind(), file.getRoot().getData());
            peer = new Peer(hub, role);
            relay = new RelayTransport(peer,
                    (snap, ops, owner) -> CollabSession.join(file, editor, name, null, snap, ops, owner), this);
        }

        DocumentModel model() {
            return ((PartEditors.DocEditor) editor).getModel();
        }

        @Override
        public void joined(CollabSession s, String role) {
        }

        @Override
        public void presence(Map<String, Object> presence) {
        }

        @Override
        public void ended(int code) {
            ended = code;
        }
    }

    private static byte[] freshDocument() throws Exception {
        OfficeFile f = new OfficeFile(PartKind.DOCUMENT, "Fresh");
        PartEditor e = PartEditors.open(PartKind.DOCUMENT, f.getRoot().getData());
        DocumentModel m = ((PartEditors.DocEditor) e).getModel();
        Paragraph p0 = (Paragraph) m.getDocument().blocks.get(0);
        m.insertText(new TextPosition(p0.id, 0), "Hello", null);
        f.setPartData("root", e.save());
        return f.toBytes();
    }

    private static void assertOnce(Client c) {
        assertEquals(1, c.model().size(), c.model().getDocument().plainText());
        assertEquals("Hello", c.model().getDocument().plainText().trim());
    }

    @Test
    public void twoPeopleOpeningAFreshDocumentSeeItOnce() throws Exception {
        byte[] stored = freshDocument();
        Hub hub = new Hub();
        Client owner = new Client(hub, stored, "o", "owner");
        Client editor = new Client(hub, stored, "e", "editor");
        // the editor gets there first and hears an empty log: it must wait, not seed
        editor.relay.start();
        hub.pump();
        assertNull(editor.relay.getSession());
        owner.relay.start();
        hub.pump();
        assertNotNull(owner.relay.getSession());
        assertNotNull(editor.relay.getSession());
        assertOnce(owner);
        assertOnce(editor);
        // and both open at once: the same
        Hub second = new Hub();
        Client o2 = new Client(second, stored, "o2", "owner");
        Client e2 = new Client(second, stored, "e2", "editor");
        o2.relay.start();
        e2.relay.start();
        second.pump();
        assertOnce(o2);
        assertOnce(e2);
        for (Client c : new Client[] {owner, editor, o2, e2}) {
            c.relay.stop();
        }
    }

    @Test
    public void editsCrossAndALateJoinerLoadsTheLog() throws Exception {
        byte[] stored = freshDocument();
        Hub hub = new Hub();
        Client owner = new Client(hub, stored, "o", "owner");
        owner.relay.start();
        hub.pump();
        Client editor = new Client(hub, stored, "e", "editor");
        editor.relay.start();
        hub.pump();
        assertOnce(editor);
        Paragraph p = (Paragraph) editor.model().getDocument().blocks.get(0);
        editor.model().insertText(new TextPosition(p.id, 5), "!", null);
        hub.pump();
        assertEquals("Hello!", owner.model().getDocument().plainText().trim());
        // a reader hears it all and sends nothing
        Client reader = new Client(hub, stored, "r", "reader");
        reader.relay.start();
        hub.pump();
        assertEquals("Hello!", reader.model().getDocument().plainText().trim());
        for (String s : reader.peer.sent) {
            assertTrue(s.startsWith("{"), s);
        }
        for (Client c : new Client[] {owner, editor, reader}) {
            c.relay.stop();
        }
    }

    static String json(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') {
                sb.append('\\').append(c);
            } else if (c == '\n') {
                sb.append("\\n");
            } else if (c == '\t') {
                sb.append("\\t");
            } else if (c < 0x20) {
                sb.append(String.format("\\u%04x", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    @Test
    public void aLateJoinerStartsFromTheCompactedSnapshot() throws Exception {
        byte[] stored = freshDocument();
        Hub hub = new Hub();
        Client owner = new Client(hub, stored, "o", "owner");
        owner.relay.start();
        hub.pump();
        Paragraph p = (Paragraph) owner.model().getDocument().blocks.get(0);
        owner.model().insertText(new TextPosition(p.id, 5), "!", null);
        hub.pump();
        hub.compact();
        assertTrue(hub.log.isEmpty());
        owner.model().insertText(new TextPosition(p.id, 6), "?", null);
        hub.pump();
        // the snapshot, then the one operation after it
        Client late = new Client(hub, stored, "l", "editor");
        late.relay.start();
        hub.pump();
        assertEquals("Hello!?", late.model().getDocument().plainText().trim());
        Paragraph q = (Paragraph) late.model().getDocument().blocks.get(0);
        late.model().insertText(new TextPosition(q.id, 0), ">", null);
        hub.pump();
        assertEquals(">Hello!?", owner.model().getDocument().plainText().trim());
        for (Client c : new Client[] {owner, late}) {
            c.relay.stop();
        }
    }

    @Test
    public void onlyTheOwnerSeedsAnEmptyLog() throws Exception {
        OfficeFile f = OfficeFile.read(freshDocument());
        PartEditor e = PartEditors.open(f.getRoot().getKind(), f.getRoot().getData());
        assertNull(CollabSession.join(f, e, "x", null, null, new ArrayList<Op>(), false));
        CollabSession s = CollabSession.join(f, e, "y", null, null, new ArrayList<Op>(), true);
        assertNotNull(s);
        List<Op> out = new ArrayList<Op>();
        s.setTransport(out::addAll);
        assertFalse(out.isEmpty());
    }

    @Test
    public void refusedChannelEnds() throws Exception {
        Hub hub = new Hub();
        Client c = new Client(hub, freshDocument(), "c", "editor");
        c.relay.start();
        hub.pump();
        c.relay.closed(c.peer.gen, 4403);
        assertEquals(4403, c.ended);
        assertTrue(hub.peers.isEmpty());
    }

    @Test
    public void fullStorageStopsTheReconnectLoop() throws Exception {
        Hub hub = new Hub();
        Client c = new Client(hub, freshDocument(), "c", "editor");
        final List<Integer> scheduled = new ArrayList<Integer>();
        c.relay.setScheduler((millis, r) -> scheduled.add(millis));
        c.relay.start();
        hub.pump();
        c.relay.closed(c.peer.gen, 4413);
        hub.pump();
        assertTrue(scheduled.isEmpty(), "no reconnect is scheduled for a full account");
        assertEquals("storage-full", c.relay.getState());
        assertTrue(c.relay.isPausedForStorage());
        assertEquals(-1, c.ended, "the channel is paused, not ended");

        // room again: one reconnect, at once, and the loop is not resumed on a timer
        com.codenameone.office.server.StorageSpace.freed();
        hub.pump();
        assertTrue(!c.relay.isPausedForStorage());
        assertTrue(scheduled.isEmpty());

        // a dropped connection still reconnects on the timer, as before
        c.relay.closed(c.peer.gen, 1006);
        assertEquals(1, scheduled.size());
        c.relay.stop();
    }
}
