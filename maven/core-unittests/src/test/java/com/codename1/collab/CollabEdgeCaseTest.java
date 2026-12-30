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
package com.codename1.collab;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Edge cases of undo, event origin, snapshots and conflicting kinds.
class CollabEdgeCaseTest {
    /// A replica plus every operation it produced.
    private static final class Peer {
        final CollabDocument doc;
        final List<Op> outbox = new ArrayList<Op>();

        Peer(String id) {
            this(new CollabDocument(id));
        }

        Peer(CollabDocument d) {
            doc = d;
            doc.addListener(new CollabAdapter() {
                @Override
                public void localOperation(Op op) {
                    outbox.add(op);
                }
            });
        }
    }

    @Test
    void removeRejectsARangeWhoseEndOverflows() {
        final SharedText t = new CollabDocument("a").getText("t");
        t.insert(0, "a");
        assertThrows(IndexOutOfBoundsException.class, () -> t.remove(1, Integer.MAX_VALUE));
        assertEquals("a", t.toString());
    }

    @Test
    void moveToAnInvalidIndexChangesNothing() {
        Peer a = new Peer("a");
        final SharedList l = a.doc.getList("l");
        l.add("A");
        l.add("B");
        a.outbox.clear();
        assertThrows(IndexOutOfBoundsException.class, () -> l.move(0, 2));
        assertEquals(Arrays.asList("A", "B"), l.toList());
        assertTrue(a.outbox.isEmpty());
        l.move(0, 1);
        assertEquals(Arrays.asList("B", "A"), l.toList());
    }

    @Test
    void loweringTheUndoLimitTrimsTheHistory() {
        CollabDocument d = new CollabDocument("a");
        SharedMap m = d.getMap("m");
        for (int i = 0; i < 5; i++) {
            m.put("k", "v" + i);
        }
        d.setUndoLimit(2);
        int undos = 0;
        while (d.canUndo()) {
            d.undo();
            undos++;
        }
        assertEquals(2, undos);
        assertEquals("v2", m.get("k"));
    }

    @Test
    void undoingTwoWritesOfOneKeyRestoresTheFirstState() {
        CollabDocument d = new CollabDocument("a");
        SharedMap m = d.getMap("m");
        m.put("k", "1");
        m.put("k", "2");
        d.undo();
        assertEquals("1", m.get("k"));
        d.undo();
        assertNull(m.get("k"));
        d.redo();
        assertEquals("1", m.get("k"));
        d.redo();
        assertEquals("2", m.get("k"));
    }

    @Test
    void undoingAGroupOfWritesToOneKeyRestoresTheFirstState() {
        CollabDocument d = new CollabDocument("a");
        SharedMap m = d.getMap("m");
        d.beginGroup();
        m.put("k", "1");
        m.put("k", "2");
        d.endGroup();
        d.undo();
        assertNull(m.get("k"));
        d.redo();
        assertEquals("2", m.get("k"));
    }

    @Test
    void anEditMadeWhileHandlingARemoteChangeIsReportedAsLocal() {
        Peer a = new Peer("a");
        final Peer b = new Peer("b");
        final Map<String, Boolean> origin = new HashMap<String, Boolean>();
        b.doc.addListener(new CollabAdapter() {
            @Override
            public void entryChanged(SharedMap m, String key, String oldValue, String newValue, boolean remote) {
                origin.put(key, Boolean.valueOf(remote));
                if ("k".equals(key)) {
                    m.put("derived", "v");
                }
            }
        });
        a.doc.getMap("m").put("k", "1");
        b.doc.receiveAll(a.outbox);
        assertEquals(Boolean.TRUE, origin.get("k"));
        assertEquals(Boolean.FALSE, origin.get("derived"));
    }

    @Test
    void aNestedReceiveKeepsTheOuterChangeRemote() {
        CollabDocument a = new CollabDocument("a");
        a.getMap("m").put("k1", "1");
        a.getMap("m").put("k2", "2");
        String snap = a.snapshot();
        Peer c = new Peer("c");
        c.doc.getMap("other").put("x", "1");
        final List<Op> fromC = new ArrayList<Op>(c.outbox);
        final CollabDocument b = new CollabDocument("b");
        final Map<String, Boolean> origin = new HashMap<String, Boolean>();
        b.addListener(new CollabAdapter() {
            @Override
            public void entryChanged(SharedMap m, String key, String oldValue, String newValue, boolean remote) {
                origin.put(m.getName() + "." + key, Boolean.valueOf(remote));
                if ("k1".equals(key)) {
                    b.receiveAll(fromC);
                }
            }
        });
        b.mergeSnapshot(snap);
        assertEquals(Boolean.TRUE, origin.get("m.k1"));
        assertEquals(Boolean.TRUE, origin.get("other.x"));
        assertEquals(Boolean.TRUE, origin.get("m.k2"));
    }

    @Test
    void aReplicaReloadedFromItsOwnSnapshotNeverReusesAnId() {
        Peer a = new Peer("a");
        SharedText t = a.doc.getText("t");
        t.insert(0, "ab");
        t.remove(1, 1);
        Peer b = new Peer("b");
        b.doc.receiveAll(a.outbox);
        Peer a2 = new Peer(CollabDocument.fromSnapshot("a", a.doc.snapshot()));
        a2.doc.getText("t").insert(1, "z");
        b.doc.receiveAll(a2.outbox);
        assertEquals("az", a2.doc.getText("t").toString());
        assertEquals("az", b.doc.getText("t").toString());
    }

    @Test
    void aSnapshotClockPastTheCounterRangeIsRefused() {
        final String snap = new CollabDocument("a").snapshot().replace("c\t0\n", "c\t" + Long.MAX_VALUE + "\n");
        assertTrue(snap.contains("c\t" + Long.MAX_VALUE));
        assertThrows(IllegalArgumentException.class, () -> CollabDocument.fromSnapshot("b", snap));
    }

    @Test
    void listenersCanLookUpAnObjectReplacedByASnapshot() {
        CollabDocument a = new CollabDocument("a");
        a.getList("x").add("p");
        CollabDocument b = new CollabDocument("b");
        b.getText("x").insert(0, "hi");
        final CollabDocument target = b;
        final List<String> heard = new ArrayList<String>();
        b.addListener(new CollabAdapter() {
            @Override
            public void inserted(SharedObject o, int index, String value, boolean remote) {
                heard.add(target.getList(o.getName()).getName());
            }
        });
        b.mergeSnapshot(a.snapshot());
        assertFalse(heard.isEmpty());
        assertEquals(3, b.getList("x").size());
    }

    /// Three replicas create one name as three kinds; the text has the smallest
    /// creator, so it wins, and the list's element must survive the map that sat
    /// between them on some replicas.
    private static List<List<Op>> threeKinds() {
        Peer a = new Peer("a");
        Peer b = new Peer("b");
        Peer c = new Peer("c");
        a.doc.getText("x");
        b.doc.getMap("x").put("k", "v");
        c.doc.getList("x").add("q");
        List<List<Op>> out = new ArrayList<List<Op>>();
        out.add(a.outbox);
        out.add(b.outbox);
        out.add(c.outbox);
        return out;
    }

    @Test
    void anObjectRebuiltThroughAnIntermediateKindKeepsEveryOperation() {
        List<List<Op>> ops = threeKinds();
        CollabDocument cba = new CollabDocument("d");
        cba.receiveAll(ops.get(2));
        cba.receiveAll(ops.get(1));
        cba.receiveAll(ops.get(0));
        CollabDocument cab = new CollabDocument("e");
        cab.receiveAll(ops.get(2));
        cab.receiveAll(ops.get(0));
        cab.receiveAll(ops.get(1));
        assertEquals("q", cab.getText("x").toString());
        assertEquals("q", cba.getText("x").toString());
        assertEquals(cab.snapshot(), cba.snapshot());

        CollabDocument half = new CollabDocument("f");
        half.receiveAll(ops.get(2));
        half.receiveAll(ops.get(1));
        CollabDocument loaded = CollabDocument.fromSnapshot("g", half.snapshot());
        loaded.receiveAll(ops.get(0));
        assertEquals("q", loaded.getText("x").toString());
        assertEquals(cab.snapshot(), loaded.snapshot());
    }

    @Test
    void aListElementAcceptedByAWinningTextKeepsIndicesCharacterBased() {
        Peer a = new Peer("a");
        Peer b = new Peer("b");
        a.doc.getText("x");
        b.doc.getList("x").add("hello");
        b.doc.receiveAll(a.outbox);
        a.doc.receiveAll(b.outbox);
        a.outbox.clear();
        b.outbox.clear();
        for (Peer p : new Peer[] {a, b}) {
            SharedText t = p.doc.getText("x");
            assertEquals(t.toString().length(), t.length());
        }
        a.doc.getText("x").insert(a.doc.getText("x").length(), "!");
        b.doc.receiveAll(a.outbox);
        assertEquals(a.doc.getText("x").toString(), b.doc.getText("x").toString());
        assertEquals(a.doc.getText("x").length(), a.doc.getText("x").toString().length());
        assertEquals(a.doc.snapshot(), b.doc.snapshot());
    }

    @Test
    void anElementHiddenByATextShowsWhenAListTakesTheNameOver() {
        Peer a = new Peer("a");
        Peer b = new Peer("b");
        Peer c = new Peer("c");
        a.doc.getList("x");
        b.doc.getText("x");
        c.doc.receiveAll(a.outbox);
        c.outbox.clear();
        c.doc.getList("x").add("hello");
        CollabDocument textFirst = new CollabDocument("d");
        textFirst.receiveAll(b.outbox);
        textFirst.receiveAll(c.outbox);
        assertEquals("", textFirst.getText("x").toString());
        textFirst.receiveAll(a.outbox);
        CollabDocument listFirst = new CollabDocument("e");
        listFirst.receiveAll(a.outbox);
        listFirst.receiveAll(c.outbox);
        listFirst.receiveAll(b.outbox);
        assertEquals(Arrays.asList("hello"), textFirst.getList("x").toList());
        assertEquals(textFirst.snapshot(), listFirst.snapshot());
    }
    @Test
    void aSnapshotLineWithAnUnknownTagIsSkipped() {
        CollabDocument a = new CollabDocument("a");
        a.getMap("m").put("k", "1");
        final String snap = a.snapshot();
        assertEquals("1", CollabDocument.fromSnapshot("b", snap + "zz\tfrom a newer writer\n").getMap("m").get("k"));
        assertThrows(IllegalArgumentException.class, () -> CollabDocument.fromSnapshot("b", snap + "c\t1\t2\n"));
    }

    /// Listeners that record what they are told, in order.
    private static CollabAdapter recorder(final List<String> into) {
        return new CollabAdapter() {
            @Override
            public void inserted(SharedObject o, int index, String value, boolean remote) {
                into.add("+" + index + value);
            }

            @Override
            public void entryChanged(SharedMap m, String key, String oldValue, String newValue, boolean remote) {
                into.add(key + "=" + newValue);
            }
        };
    }

    @Test
    void everyListenerHearsChangesInOrder() {
        CollabDocument d = new CollabDocument("a");
        final SharedMap m = d.getMap("m");
        d.addListener(new CollabAdapter() {
            @Override
            public void entryChanged(SharedMap map, String key, String oldValue, String newValue, boolean remote) {
                if ("1".equals(newValue)) {
                    m.put("k", "2");
                }
            }
        });
        List<String> heard = new ArrayList<String>();
        d.addListener(recorder(heard));
        m.put("k", "1");
        assertEquals(Arrays.asList("k=1", "k=2"), heard);
    }

    @Test
    void textInsertedByAListenerIsReported() {
        CollabDocument d = new CollabDocument("a");
        final SharedText t = d.getText("t");
        final StringBuilder mirror = new StringBuilder();
        d.addListener(new CollabAdapter() {
            private boolean done;

            @Override
            public void inserted(SharedObject o, int index, String value, boolean remote) {
                if (!done) {
                    done = true;
                    t.insert(t.length(), "x");
                }
            }
        });
        d.addListener(new CollabAdapter() {
            @Override
            public void inserted(SharedObject o, int index, String value, boolean remote) {
                mirror.insert(index, value);
            }
        });
        d.beginGroup();
        t.insert(0, "a");
        t.insert(0, "b");
        d.endGroup();
        assertEquals("bax", t.toString());
        assertEquals("bax", mirror.toString());
    }

    @Test
    void anEditMadeWhileASnapshotLoadsGetsAFreshNumber() {
        Peer old = new Peer("a");
        old.doc.getMap("m").put("k", "1");
        old.doc.getMap("m").put("j", "1");
        long used = old.doc.getVersion().get("a").longValue();
        final CollabDocument back = new CollabDocument("a");
        final List<Op> sent = new ArrayList<Op>();
        back.addListener(new CollabAdapter() {
            @Override
            public void localOperation(Op op) {
                sent.add(op);
            }

            @Override
            public void entryChanged(SharedMap map, String key, String oldValue, String newValue, boolean remote) {
                if (remote && "k".equals(key)) {
                    map.put("seen", "yes");
                }
            }
        });
        back.mergeSnapshot(old.doc.snapshot());
        assertEquals(1, sent.size());
        assertEquals(used + 1, sent.get(0).getSeq());
        old.doc.receiveAll(sent);
        assertEquals("yes", back.getMap("m").get("seen"));
    }

    // The delivery of c's operation from inside the listener used to empty a's waiting
    // operations and start a new set, which the outer pass then threw away with k4 in it.
    @Test
    void aListenerMayDeliverWhileWaitingOperationsApply() {
        Peer a = new Peer("a");
        for (int i = 0; i < 5; i++) {
            a.doc.getMap("m").put("k" + i, "v");
        }
        final Peer c = new Peer("c");
        c.doc.receive(a.outbox.get(0));
        c.doc.getMap("m").put("c", "v");
        final List<Op> all = new ArrayList<Op>(a.outbox);
        assertEquals(6, all.size());
        final CollabDocument b = new CollabDocument("b");
        b.addListener(new CollabAdapter() {
            @Override
            public void entryChanged(SharedMap map, String key, String oldValue, String newValue, boolean remote) {
                if ("k1".equals(key)) {
                    b.receive(c.outbox.get(0));
                    b.receive(all.get(5));
                }
            }
        });
        b.receive(all.get(0));
        b.receive(all.get(2));
        b.receive(all.get(3));
        b.receive(all.get(1));
        b.receive(all.get(4));
        assertEquals(6, b.getMap("m").keys().size());
        assertEquals(0, b.getPendingCount());
    }

    /// Undoing the delete brings the character back under a new id; undoing the insert after
    /// it has to find that one.
    @Test
    void undoGoesPastAnUndoneDelete() {
        CollabDocument d = new CollabDocument("a");
        SharedText t = d.getText("t");
        t.insert(0, "x");
        t.remove(0, 1);
        d.undo();
        assertEquals("x", t.toString());
        d.undo();
        assertEquals("", t.toString());
        assertFalse(d.canUndo());
        d.redo();
        assertEquals("x", t.toString());
        d.redo();
        assertEquals("", t.toString());
        for (int i = 0; i < 3; i++) {
            d.undo();
            assertEquals("x", t.toString());
            d.undo();
            assertEquals("", t.toString());
            d.redo();
            d.redo();
        }
    }

    /// Every character is an operation, so an emoji is two, and half of one has no UTF-8 form.
    @Test
    void emojiSurviveAnUtf8Wire() {
        Peer a = new Peer("a");
        String said = "x\ud83d\ude00y\\u0041";
        a.doc.getText("t").insert(0, said);
        CollabDocument b = new CollabDocument("b");
        for (Op op : a.outbox) {
            b.receive(OpCodec.decode(utf8(OpCodec.encode(op))));
        }
        assertEquals(said, b.getText("t").toString());
        assertEquals(said, CollabDocument.fromSnapshot("c", utf8(a.doc.snapshot())).getText("t").toString());
        assertThrows(IllegalArgumentException.class, () -> OpCodec.decode("0\ta:1\t1\tt\t~\t~\t\\u12"));
    }

    private static String utf8(String s) {
        return new String(s.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                java.nio.charset.StandardCharsets.UTF_8);
    }

    /// What a listener edits in answer to an undo belongs to it: redo puts the text back.
    @Test
    void redoRestoresAStepAListenerAnswered() {
        final CollabDocument d = new CollabDocument("a");
        final SharedText t = d.getText("t");
        final SharedMap m = d.getMap("m");
        t.insert(0, "hello");
        d.addListener(new CollabAdapter() {
            @Override
            public void deleted(SharedObject object, int index, String value, boolean remote) {
                m.put("n", "1");
            }
        });
        d.undo();
        assertEquals("", t.toString());
        assertEquals("1", m.get("n"));
        d.redo();
        assertEquals("hello", t.toString());
        assertNull(m.get("n"));
    }

    @Test
    void aLocalCreateReleasesWhatWaitedForIt() {
        Peer a = new Peer("a");
        a.doc.getMap("m");
        Peer b = new Peer("b");
        b.doc.receiveAll(a.outbox);
        b.outbox.clear();
        b.doc.getMap("m").put("k", "v");
        assertEquals(1, b.outbox.size());
        CollabDocument c = new CollabDocument("c");
        c.receive(b.outbox.get(0));
        assertEquals(1, c.getPendingCount());
        assertEquals("v", c.getMap("m").get("k"));
        assertEquals(0, c.getPendingCount());
        c.receiveAll(a.outbox);
        c.receiveAll(b.outbox);
        assertEquals(0, c.getPendingCount());
    }

    /// A listener that edits hears of an undo or redo once all of it is done, not between two
    /// of its edits, where it would answer a text that is about to change.
    @Test
    void aListenerThatRewritesTextSurvivesUndoAndRedo() {
        CollabDocument d = new CollabDocument("a");
        final SharedText t = d.getText("t");
        d.addListener(new CollabAdapter() {
            @Override
            public void inserted(SharedObject object, int index, String value, boolean remote) {
                int at = t.toString().indexOf("bc");
                if (at >= 0) {
                    t.replace(at, 2, "Q");
                }
            }
        });
        t.insert(0, "a");
        t.insert(1, "bc");
        assertEquals("aQ", t.toString());
        for (int i = 0; i < 4; i++) {
            d.undo();
            d.redo();
            assertEquals("aQ", t.toString());
        }
    }

    @Test
    void anEditAfterANestedRedoCanBeUndone() {
        final CollabDocument doc = new CollabDocument("a");
        final SharedMap m = doc.getMap("m");
        m.put("k", "1");
        final boolean[] done = new boolean[1];
        doc.addListener(new CollabAdapter() {
            @Override
            public void entryChanged(SharedMap map, String key, String before, String now, boolean remote) {
                if (!done[0] && now == null) {
                    done[0] = true;
                    doc.redo();
                    map.put("derived", "yes");
                }
            }
        });
        doc.undo();
        assertEquals("1", m.get("k"));
        doc.undo();
        assertNull(m.get("k"));
        assertNull(m.get("derived"));
    }

    @Test
    void anIdWithHalfACharacterIsRefused() {
        for (String bad : new String[] {"a\ud800", "\udc00a", "a\ud800b"}) {
            assertFalse(OpId.isValidReplica(bad));
        }
        assertTrue(OpId.isValidReplica("a\ud83d\ude00b"));
    }

    @Test
    void aChangeOfAReplacedObjectIsNotReported() {
        // the list "x" of b loses to the text "x" of a, which was created first
        CollabDocument a = new CollabDocument("a");
        a.getText("x").insert(0, "T");
        CollabDocument b = new CollabDocument("b");
        b.getText("other").insert(0, "zz");
        b.getList("x").add("L");
        final CollabDocument c = new CollabDocument("c");
        c.addListener(new CollabAdapter() {
            @Override
            public void inserted(SharedObject object, int index, String value, boolean remote) {
                if (object instanceof SharedList) {
                    assertEquals(object, c.getList(object.getName()));
                }
            }
        });
        // both arrive while a group is open, so what happened is told afterwards
        c.beginGroup();
        c.receiveAll(b.getLog());
        c.receiveAll(a.getLog());
        c.endGroup();
        // the text takes over what the list held
        assertEquals("LT", c.getText("x").toString());
    }
}
