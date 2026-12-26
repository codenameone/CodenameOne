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
        // the role the next connection is given: the owner can change it mid-session
        String role;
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
        String title;
        final List<String> states = new ArrayList<String>();
        final List<String> roles = new ArrayList<String>();

        Client(Hub hub, byte[] stored, final String name, String role) throws Exception {
            this(hub, stored, name, role, null);
        }

        Client(Hub hub, byte[] stored, final String name, String role, final com.codenameone.office.sync.OpLog log)
                throws Exception {
            file = OfficeFile.read(stored);
            editor = PartEditors.open(file.getRoot().getKind(), file.getRoot().getData());
            peer = new Peer(hub, role);
            relay = new RelayTransport(peer,
                    (snap, ops, owner) -> CollabSession.join(file, editor, name, log, snap, ops, owner), this);
        }

        @Override
        public void state(String state) {
            states.add(state);
        }

        @Override
        public void roleChanged(String role) {
            roles.add(role);
        }

        DocumentModel model() {
            return ((PartEditors.DocEditor) editor).getModel();
        }

        @Override
        public void joined(CollabSession s, String role) {
        }

        @Override
        public void presence(Map<String, Object> presence) {
            if ("title".equals(presence.get("type"))) {
                title = (String) presence.get("title");
            }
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

    /// New key state for an open document reconnects it: the server sends its log again,
    /// and what the old state could not open arrives once more, while edits keep crossing.
    @Test
    public void rekeyReconnectsAndHearsTheLogAgain() throws Exception {
        byte[] stored = freshDocument();
        Hub hub = new Hub();
        Client owner = new Client(hub, stored, "o", "owner");
        owner.relay.start();
        hub.pump();
        Client editor = new Client(hub, stored, "e", "editor");
        editor.relay.start();
        hub.pump();
        int before = owner.peer.gen;
        int hellos = 0;
        for (String t : owner.peer.sent) {
            hellos += t.indexOf("hello") > 0 ? 1 : 0;
        }
        owner.relay.rekey(null);
        hub.pump();
        assertTrue(owner.peer.gen > before, "a new connection");
        int after = 0;
        for (String t : owner.peer.sent) {
            after += t.indexOf("hello") > 0 ? 1 : 0;
        }
        assertEquals(hellos + 1, after, "which asked for the log again");
        assertEquals(1, hub.peers.stream().filter(x -> x == owner.peer).count(), "the old one closed");
        Paragraph p = (Paragraph) editor.model().getDocument().blocks.get(0);
        editor.model().insertText(new TextPosition(p.id, 5), "!", null);
        hub.pump();
        assertEquals("Hello!", owner.model().getDocument().plainText().trim());
        assertEquals("live", owner.relay.getState());
        owner.relay.stop();
        editor.relay.stop();
    }

    /// A sealed frame this replica cannot open -- a member added from another device, whom
    /// its key state does not know -- asks for fresh keys, once until a frame opens again:
    /// a frame from someone who is no member at all must not reconnect forever.
    @Test
    public void anUnreadableFrameAsksForFreshKeysOnce() throws Exception {
        Hub hub = new Hub();
        Client owner = new Client(hub, freshDocument(), "o", "owner");
        owner.relay.start();
        hub.pump();
        Paragraph p = (Paragraph) owner.model().getDocument().blocks.get(0);
        owner.model().insertText(new TextPosition(p.id, 5), "!", null);
        hub.pump();
        String mine = owner.peer.sent.get(owner.peer.sent.size() - 1);
        assertFalse(mine.startsWith("{"), mine);

        com.codenameone.office.e2ee.DocumentCrypto crypto = new com.codenameone.office.e2ee.DocumentCrypto(
                "doc-stale", com.codenameone.office.e2ee.DeviceIdentity.generate("o"));
        crypto.createFirstEpoch();
        owner.relay.setCrypto(crypto, "o");
        final int[] asked = new int[1];
        owner.relay.setOnStaleKeys(() -> asked[0]++);
        com.codenameone.office.e2ee.DocumentCrypto theirs = new com.codenameone.office.e2ee.DocumentCrypto(
                "doc-stale", com.codenameone.office.e2ee.DeviceIdentity.generate("mallory"));
        theirs.createFirstEpoch();
        String stranger = theirs.sealOps(OpCodec.decodeAll(mine));
        owner.relay.frame(owner.peer.gen, stranger);
        assertEquals(1, asked[0], "fresh keys were asked for");
        owner.relay.frame(owner.peer.gen, stranger);
        assertEquals(1, asked[0], "and not again while nothing opens");

        owner.relay.frame(owner.peer.gen, crypto.sealOps(OpCodec.decodeAll(mine)));
        owner.relay.frame(owner.peer.gen, stranger);
        assertEquals(2, asked[0], "a frame that opened lets the next stale one ask");
        assertEquals("Hello!", owner.model().getDocument().plainText().trim());
        owner.relay.stop();
    }

    /// The server says the document changed form (4409): nothing was taken from anyone,
    /// so the channel reconnects -- through the refresh when one is set, which finds the
    /// new form and rekeys -- and edits keep crossing. 4403 alone ends the session.
    private static int opLines(Peer p) {
        int n = 0;
        for (String s : p.sent) {
            if (!s.startsWith("{")) {
                n++;
            }
        }
        return n;
    }

    /// Someone the document is shared with to view typed anyway. Their edit went into the
    /// offline log and was counted as unsaved, so the status read "Saving..." forever, and the
    /// moment the owner made them an editor the reconnect sent it to everyone. Now it is never
    /// logged or counted, and a copy that holds such an edit opens again from the server
    /// instead of sending what the server lacks.
    @Test
    public void aViewersEditIsNeverLoggedAndNeverSentOnceTheyMayEdit() throws Exception {
        byte[] stored = freshDocument();
        Hub hub = new Hub();
        Client owner = new Client(hub, stored, "o", "owner");
        owner.relay.start();
        hub.pump();
        com.codenameone.office.sync.OpLog log = new com.codenameone.office.sync.OpLog("viewer-" + System.nanoTime());
        Client viewer = new Client(hub, stored, "v", "reader", log);
        viewer.relay.start();
        hub.pump();
        // what loading itself created is the replica's own and goes out if they may edit later
        int loaded = log.size();
        assertFalse(viewer.relay.getSession().isStrayed(), "opening is not an edit");
        Paragraph p = (Paragraph) viewer.model().getDocument().blocks.get(0);
        viewer.model().insertText(new TextPosition(p.id, 5), " zzz", null);
        hub.pump();
        assertEquals(loaded, log.size(), "nothing typed by a viewer goes into the offline log");
        assertEquals(loaded, viewer.relay.getSession().unacknowledged(), "or waits to be saved");
        assertTrue(viewer.relay.getSession().isStrayed());

        int held = hub.log.size();
        viewer.peer.role = "editor";
        viewer.relay.closed(viewer.peer.gen, RelayTransport.CHANGED);
        hub.pump();
        assertEquals(java.util.Collections.singletonList("editor"), viewer.roles, "the new role is told");
        assertEquals(RelayTransport.REOPEN, viewer.relay.getState(), "the copy opens again: " + viewer.states);
        assertEquals(0, opLines(viewer.peer), "and sent nothing");
        assertEquals("Hello", owner.model().getDocument().plainText().trim());
        assertEquals(held, hub.log.size(), "the server took nothing");
        owner.relay.stop();
    }

    /// A viewer who typed nothing and is made an editor goes on live, and their edits cross.
    @Test
    public void aViewerMadeAnEditorEditsAtOnce() throws Exception {
        byte[] stored = freshDocument();
        Hub hub = new Hub();
        Client owner = new Client(hub, stored, "o", "owner");
        owner.relay.start();
        hub.pump();
        Client viewer = new Client(hub, stored, "v", "reader");
        viewer.relay.start();
        hub.pump();
        viewer.peer.role = "editor";
        viewer.relay.closed(viewer.peer.gen, RelayTransport.CHANGED);
        hub.pump();
        assertEquals("live", viewer.relay.getState());
        Paragraph p = (Paragraph) viewer.model().getDocument().blocks.get(0);
        viewer.model().insertText(new TextPosition(p.id, 5), "!", null);
        hub.pump();
        assertEquals("Hello!", owner.model().getDocument().plainText().trim());
        // and back to viewing: the next edit stays here
        viewer.peer.role = "reader";
        viewer.relay.closed(viewer.peer.gen, RelayTransport.CHANGED);
        hub.pump();
        assertEquals(java.util.Arrays.asList("editor", "reader"), viewer.roles);
        viewer.model().insertText(new TextPosition(p.id, 6), "?", null);
        hub.pump();
        assertEquals("Hello!", owner.model().getDocument().plainText().trim());
        owner.relay.stop();
        viewer.relay.stop();
    }

    @Test
    public void aChangedDocumentReconnectsAndOnlyRevocationEnds() throws Exception {
        byte[] stored = freshDocument();
        Hub hub = new Hub();
        Client owner = new Client(hub, stored, "o", "owner");
        owner.relay.start();
        hub.pump();
        Client editor = new Client(hub, stored, "e", "editor");
        editor.relay.start();
        hub.pump();

        // no refresh set: it simply reconnects
        int before = editor.peer.gen;
        editor.relay.closed(editor.peer.gen, RelayTransport.CHANGED);
        hub.pump();
        assertTrue(editor.peer.gen > before, "reconnected");
        assertEquals(-1, editor.ended, "and was not ended");

        // with one, the refresh decides, and its rekey reconnects
        final int[] refreshed = new int[1];
        owner.relay.setOnChanged(() -> {
            refreshed[0]++;
            owner.relay.rekey(null);
        });
        before = owner.peer.gen;
        owner.relay.closed(owner.peer.gen, RelayTransport.CHANGED);
        hub.pump();
        assertEquals(1, refreshed[0]);
        assertTrue(owner.peer.gen > before, "the rekey reconnected");
        assertEquals(-1, owner.ended);
        Paragraph p = (Paragraph) editor.model().getDocument().blocks.get(0);
        editor.model().insertText(new TextPosition(p.id, 5), "!", null);
        hub.pump();
        assertEquals("Hello!", owner.model().getDocument().plainText().trim());
        assertEquals("live", owner.relay.getState());
        assertEquals("live", editor.relay.getState());

        // revocation ends it, and nothing reconnects
        before = editor.peer.gen;
        editor.relay.closed(editor.peer.gen, 4403);
        hub.pump();
        assertEquals(4403, editor.ended);
        assertEquals(before, editor.peer.gen, "no reconnect after a revocation");
        owner.relay.stop();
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

    /// Somebody renamed the document while it is open here. The relay dropped the frame the
    /// server sends for it, so the title stayed the old one, and this copy's next save sent the
    /// old name back. It reaches live editing, which hands it to the app, not to the avatars.
    @Test
    public void aRenameByAnotherReachesTheOpenCopy() throws Exception {
        Hub hub = new Hub();
        Client c = new Client(hub, freshDocument(), "c", "owner");
        c.relay.start();
        hub.pump();
        c.relay.frame(c.peer.gen, "{\"type\":\"title\",\"title\":\"Board minutes\"}");
        assertEquals("Board minutes", c.title, "the relay hands the title on");

        com.codename1.ui.Form f = new com.codename1.ui.Form(new com.codename1.ui.layouts.BorderLayout());
        com.codename1.ui.Container slot = new com.codename1.ui.Container();
        f.add(com.codename1.ui.layouts.BorderLayout.NORTH, slot);
        com.codenameone.office.server.LiveEditing live =
                new com.codenameone.office.server.LiveEditing(f, slot, c.editor, new CollabSession[1]);
        final String[] got = new String[1];
        live.setOnRetitled(t -> got[0] = t);
        Map<String, Object> frame = new java.util.HashMap<String, Object>();
        frame.put("type", "title");
        frame.put("title", "Board minutes");
        live.presence(frame);
        assertEquals("Board minutes", got[0], "and live editing gives it to the app");
    }

    private static boolean shows(com.codename1.ui.Container c, String text) {
        for (int i = 0; i < c.getComponentCount(); i++) {
            com.codename1.ui.Component k = c.getComponentAt(i);
            if (k instanceof com.codename1.ui.Label && text.equals(((com.codename1.ui.Label) k).getText())) {
                return true;
            }
            if (k instanceof com.codename1.ui.Container && shows((com.codename1.ui.Container) k, text)) {
                return true;
            }
        }
        return false;
    }

    /// The live bar of someone shared in to view said "Saving..." from their first keystroke
    /// on, and the app was never told they could not edit. It now says "View only", tells the
    /// app as they join, and again whenever the owner changes their access.
    @Test
    public void theLiveBarSaysViewOnlyAndTheAppIsToldEachChange() throws Exception {
        final Hub hub = new Hub();
        final byte[] stored = freshDocument();
        Client owner = new Client(hub, stored, "o", "owner");
        owner.relay.start();
        hub.pump();
        final List<Boolean> told = new ArrayList<Boolean>();
        final com.codename1.ui.Container[] slot = new com.codename1.ui.Container[1];
        final Peer[] peer = new Peer[1];
        final RelayTransport[] relay = new RelayTransport[1];
        final PartEditor[] ed = new PartEditor[1];
        com.codenameone.office.UserInput.onEdt(() -> {
            try {
                final OfficeFile file = OfficeFile.read(stored);
                ed[0] = PartEditors.open(file.getRoot().getKind(), file.getRoot().getData());
                com.codename1.ui.Form f = new com.codename1.ui.Form(new com.codename1.ui.layouts.BorderLayout());
                slot[0] = new com.codename1.ui.Container();
                f.add(com.codename1.ui.layouts.BorderLayout.NORTH, slot[0]);
                f.add(com.codename1.ui.layouts.BorderLayout.CENTER, ed[0].getComponent());
                f.show();
                CollabSession[] session = new CollabSession[1];
                com.codenameone.office.server.LiveEditing live =
                        new com.codenameone.office.server.LiveEditing(f, slot[0], ed[0], session);
                live.setOnViewOnly(told::add);
                peer[0] = new Peer(hub, "reader");
                relay[0] = new RelayTransport(peer[0],
                        (snap, ops, own) -> CollabSession.join(file, ed[0], "v", null, snap, ops, own), live);
                live.start(relay[0]);
                hub.pump();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        com.codenameone.office.UserInput.settle();
        com.codenameone.office.UserInput.onEdt(() -> {
            assertEquals(java.util.Collections.singletonList(Boolean.TRUE), told, "told as they join");
            assertTrue(shows(slot[0], com.codenameone.office.server.LiveEditing.VIEW_ONLY), "the bar says so");
            assertFalse(shows(slot[0], "Saving..."));
            peer[0].role = "editor";
            relay[0].closed(peer[0].gen, RelayTransport.CHANGED);
            hub.pump();
        });
        com.codenameone.office.UserInput.settle();
        com.codenameone.office.UserInput.onEdt(() -> {
            assertEquals(java.util.Arrays.asList(Boolean.TRUE, Boolean.FALSE), told, "and when it changes");
            relay[0].stop();
        });
        owner.relay.stop();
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
