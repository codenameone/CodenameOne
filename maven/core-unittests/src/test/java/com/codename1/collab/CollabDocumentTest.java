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
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Replicas that receive the same operations converge, whatever the order.
class CollabDocumentTest {
    /// A replica plus the operations it produced and has not yet sent.
    private static final class Peer {
        final CollabDocument doc;
        final List<Op> outbox = new ArrayList<Op>();

        Peer(String id) {
            doc = new CollabDocument(id);
            doc.addListener(new CollabAdapter() {
                @Override
                public void localOperation(Op op) {
                    outbox.add(op);
                }
            });
        }
    }

    private static void exchange(Peer a, Peer b) {
        List<Op> fromA = new ArrayList<Op>(a.outbox);
        List<Op> fromB = new ArrayList<Op>(b.outbox);
        a.outbox.clear();
        b.outbox.clear();
        b.doc.receiveAll(fromA);
        a.doc.receiveAll(fromB);
    }

    @Test
    void concurrentInsertsAtTheSameSpotKeepBothAndAgree() {
        Peer a = new Peer("a");
        Peer b = new Peer("b");
        a.doc.getText("t").insert(0, "Hello world");
        exchange(a, b);
        a.doc.getText("t").insert(5, " there");
        b.doc.getText("t").insert(5, ", dear");
        exchange(a, b);
        assertEquals(a.doc.getText("t").toString(), b.doc.getText("t").toString());
        String s = a.doc.getText("t").toString();
        assertTrue(s.contains(" there"), s);
        assertTrue(s.contains(", dear"), s);
        assertTrue(s.startsWith("Hello"), s);
        assertTrue(s.endsWith(" world"), s);
    }

    @Test
    void deleteAndInsertInTheSameRangeConverge() {
        Peer a = new Peer("a");
        Peer b = new Peer("b");
        a.doc.getText("t").insert(0, "abcdef");
        exchange(a, b);
        a.doc.getText("t").remove(1, 4);
        b.doc.getText("t").insert(3, "XY");
        exchange(a, b);
        assertEquals("aXYf", a.doc.getText("t").toString());
        assertEquals("aXYf", b.doc.getText("t").toString());
    }

    @Test
    void mapLastWriterWinsTheSameOnEveryReplica() {
        Peer a = new Peer("a");
        Peer b = new Peer("b");
        a.doc.getMap("m").put("k", "fromA");
        b.doc.getMap("m").put("k", "fromB");
        exchange(a, b);
        assertEquals(a.doc.getMap("m").get("k"), b.doc.getMap("m").get("k"));
        a.doc.getMap("m").remove("k");
        exchange(a, b);
        assertNull(b.doc.getMap("m").get("k"));
        assertTrue(b.doc.getMap("m").keys().isEmpty());
    }

    @Test
    void operationsArrivingOutOfOrderWaitForTheirDependencies() {
        Peer a = new Peer("a");
        a.doc.getText("t").insert(0, "xyz");
        a.doc.getList("l").add("one");
        List<Op> ops = new ArrayList<Op>(a.outbox);
        Collections.reverse(ops);
        CollabDocument b = new CollabDocument("b");
        for (int i = 0; i < ops.size() - 1; i++) {
            b.receive(ops.get(i));
        }
        assertTrue(b.getPendingCount() > 0);
        b.receive(ops.get(ops.size() - 1));
        assertEquals(0, b.getPendingCount());
        assertEquals("xyz", b.getText("t").toString());
        assertEquals("one", b.getList("l").get(0));
        b.receiveAll(ops);
        assertEquals("xyz", b.getText("t").toString());
    }

    @Test
    void undoRevertsOnlyTheLocalStepAndRedoRestoresIt() {
        Peer a = new Peer("a");
        Peer b = new Peer("b");
        SharedText ta = a.doc.getText("t");
        ta.insert(0, "one ");
        exchange(a, b);
        b.doc.getText("t").insert(4, "two");
        ta.insert(0, ">> ");
        exchange(a, b);
        a.doc.undo();
        exchange(a, b);
        assertEquals("one two", ta.toString());
        assertEquals("one two", b.doc.getText("t").toString());
        assertTrue(a.doc.canRedo());
        a.doc.redo();
        exchange(a, b);
        assertEquals(">> one two", b.doc.getText("t").toString());
        a.doc.beginGroup();
        ta.remove(0, 3);
        a.doc.getMap("m").put("bold", "true");
        a.doc.endGroup();
        a.doc.undo();
        assertEquals(">> one two", ta.toString());
        assertNull(a.doc.getMap("m").get("bold"));
    }

    @Test
    void listMoveAndIdAnchors() {
        CollabDocument d = new CollabDocument("a");
        SharedList l = d.getList("slides");
        l.add("s1");
        l.add("s2");
        l.add("s3");
        OpId anchor = l.idAt(2);
        l.move(0, 2);
        assertEquals("[s2, s3, s1]", l.toList().toString());
        assertEquals(1, l.indexOf(anchor));
        SharedText t = d.getText("t");
        t.insert(0, "abc");
        OpId b = t.idAt(1);
        t.remove(1, 1);
        assertEquals(1, t.indexOf(b));
    }

    @Test
    void codecRoundTripsAwkwardValues() {
        CollabDocument d = new CollabDocument("r-1");
        d.getText("t").insert(0, "a\tb\nc\\d");
        d.getMap("m").put("~", "~");
        d.getMap("m").put("x", "~tilde");
        String text = OpCodec.encodeAll(d.getLog());
        CollabDocument copy = new CollabDocument("r-2");
        copy.receiveAll(OpCodec.decodeAll(text));
        assertEquals("a\tb\nc\\d", copy.getText("t").toString());
        assertEquals("~", copy.getMap("m").get("~"));
        assertEquals("~tilde", copy.getMap("m").get("x"));
        Map<String, Long> v = OpCodec.decodeVersion(OpCodec.encodeVersion(d.getVersion()));
        assertEquals(d.getVersion(), v);
        assertTrue(d.opsSince(v).isEmpty());
        assertFalse(d.opsSince(null).isEmpty());
    }

    @Test
    void randomConcurrentEditsConverge() {
        for (int seed = 1; seed <= 40; seed++) {
            Random r = new Random(seed);
            Peer[] peers = {new Peer("a"), new Peer("b"), new Peer("c")};
            List<Op> all = new ArrayList<Op>();
            for (int round = 0; round < 30; round++) {
                for (int p = 0; p < peers.length; p++) {
                    Peer peer = peers[p];
                    int edits = r.nextInt(4);
                    for (int e = 0; e < edits; e++) {
                        randomEdit(peer.doc, r);
                    }
                    all.addAll(peer.outbox);
                    peer.outbox.clear();
                }
                if (r.nextInt(3) == 0) {
                    // partial sync: one peer catches up on a shuffled copy
                    Peer target = peers[r.nextInt(peers.length)];
                    List<Op> copy = new ArrayList<Op>(all);
                    Collections.shuffle(copy, r);
                    target.doc.receiveAll(copy);
                    target.outbox.clear();
                }
            }
            for (int p = 0; p < peers.length; p++) {
                List<Op> copy = new ArrayList<Op>(all);
                Collections.shuffle(copy, r);
                peers[p].doc.receiveAll(copy);
                assertEquals(0, peers[p].doc.getPendingCount(), "seed " + seed);
            }
            for (int p = 1; p < peers.length; p++) {
                assertEquals(peers[0].doc.getText("t").toString(), peers[p].doc.getText("t").toString(), "seed " + seed);
                assertEquals(peers[0].doc.getList("l").toList(), peers[p].doc.getList("l").toList(), "seed " + seed);
                assertEquals(peers[0].doc.getMap("m").get("k"), peers[p].doc.getMap("m").get("k"), "seed " + seed);
            }
        }
    }

    @Test
    void syncThroughVersionVectorsIsExactEvenWithReorderingAndReload() {
        Peer a = new Peer("a");
        Peer b = new Peer("b");
        a.doc.getText("t").insert(0, "base");
        exchange(a, b);
        b.doc.getText("t").insert(4, "!");
        List<Op> fromB = new ArrayList<Op>(b.outbox);
        b.outbox.clear();
        // a inserts after b's character, then writes an unrelated map entry
        a.doc.receiveAll(fromB);
        a.doc.getText("t").insert(5, "?");
        a.doc.getMap("m").put("k", "v");
        List<Op> fromA = new ArrayList<Op>(a.outbox);
        a.outbox.clear();
        // c hears a's later ops before b's: the map entry must wait for seq order
        CollabDocument c = new CollabDocument("c");
        c.receiveAll(a.doc.opsSince(null).subList(0, 1));
        for (int i = fromA.size() - 1; i >= 0; i--) {
            c.receive(fromA.get(i));
        }
        // only a's first operation can apply; the version must not claim the rest
        assertEquals(Long.valueOf(1), c.getVersion().get("a"));
        assertTrue(c.getPendingCount() > 0);
        // d syncs from c only, then c is reloaded from its log
        CollabDocument d = new CollabDocument("d");
        d.receiveAll(c.opsSince(d.getVersion()));
        CollabDocument c2 = new CollabDocument("c");
        c2.receiveAll(OpCodec.decodeAll(OpCodec.encodeAll(c.getLog())));
        c2.receiveAll(b.doc.opsSince(c2.getVersion()));
        c2.receiveAll(a.doc.opsSince(c2.getVersion()));
        d.receiveAll(c2.opsSince(d.getVersion()));
        assertEquals(a.doc.getText("t").toString(), d.getText("t").toString());
        assertEquals("base!?", d.getText("t").toString());
        assertEquals("v", d.getMap("m").get("k"));
        assertEquals(a.doc.getVersion(), d.getVersion());
    }

    @Test
    void undoingAMapWriteLeavesALaterRemoteWriteAlone() {
        Peer a = new Peer("a");
        Peer b = new Peer("b");
        a.doc.getMap("m").put("k", "1");
        exchange(a, b);
        b.doc.getMap("m").put("k", "2");
        exchange(a, b);
        a.doc.undo();
        exchange(a, b);
        assertEquals("2", a.doc.getMap("m").get("k"));
        assertEquals("2", b.doc.getMap("m").get("k"));
    }

    @Test
    void textChangesReachListenersAsRuns() {
        final List<String> events = new ArrayList<String>();
        CollabDocument d = new CollabDocument("a");
        CollabListener l = new CollabAdapter() {
            @Override
            public void inserted(SharedObject object, int index, String value, boolean remote) {
                events.add("+" + index + ":" + value + (remote ? "r" : ""));
            }

            @Override
            public void deleted(SharedObject object, int index, String value, boolean remote) {
                events.add("-" + index + ":" + value + (remote ? "r" : ""));
            }
        };
        d.addListener(l);
        SharedText t = d.getText("t");
        t.insert(0, "hello world");
        t.remove(5, 6);
        CollabDocument e = new CollabDocument("b");
        e.addListener(l);
        e.receiveAll(d.getLog());
        assertEquals("[+0:hello world, -5: world, +0:hello worldr, -5: worldr]", events.toString());
    }

    @Test
    void concurrentCreatesOfOneNameAgreeOnAKind() {
        Peer a = new Peer("a");
        Peer b = new Peer("b");
        a.doc.getText("x").insert(0, "text");
        b.doc.getMap("x").put("k", "v");
        exchange(a, b);
        assertEquals(0, a.doc.getPendingCount());
        assertEquals(0, b.doc.getPendingCount());
        assertEquals(a.doc.getVersion(), b.doc.getVersion());
        boolean aText = isText(a.doc, "x");
        assertEquals(aText, isText(b.doc, "x"));
        if (aText) {
            assertEquals("text", b.doc.getText("x").toString());
        } else {
            assertEquals("v", a.doc.getMap("x").get("k"));
        }
    }

    private static boolean isText(CollabDocument d, String name) {
        try {
            d.getText(name);
            return true;
        } catch (IllegalStateException e) {
            return false;
        }
    }

    @Test
    void largeTextStaysConsistentAcrossBlocks() {
        CollabDocument d = new CollabDocument("a");
        SharedText t = d.getText("t");
        StringBuilder expect = new StringBuilder();
        Random r = new Random(7);
        for (int i = 0; i < 3000; i++) {
            int at = r.nextInt(expect.length() + 1);
            String c = String.valueOf((char) ('a' + r.nextInt(26)));
            t.insert(at, c);
            expect.insert(at, c);
            if (i % 5 == 0 && expect.length() > 2) {
                int del = r.nextInt(expect.length() - 1);
                t.remove(del, 2);
                expect.delete(del, del + 2);
            }
        }
        assertEquals(expect.toString(), t.toString());
        for (int i = 0; i < expect.length(); i += 97) {
            assertEquals(i, t.indexOf(t.idAt(i)));
        }
        CollabDocument copy = new CollabDocument("b");
        copy.receiveAll(d.getLog());
        assertEquals(expect.toString(), copy.getText("t").toString());
    }

    private static void randomEdit(CollabDocument d, Random r) {
        SharedText t = d.getText("t");
        SharedList l = d.getList("l");
        switch (r.nextInt(6)) {
            case 0:
            case 1:
                t.insert(r.nextInt(t.length() + 1), String.valueOf((char) ('a' + r.nextInt(26))));
                break;
            case 2:
                if (t.length() > 0) {
                    int at = r.nextInt(t.length());
                    t.remove(at, Math.min(1 + r.nextInt(3), t.length() - at));
                }
                break;
            case 3:
                l.insert(r.nextInt(l.size() + 1), "v" + r.nextInt(100));
                break;
            case 4:
                d.getMap("m").put("k", "v" + r.nextInt(100));
                break;
            default:
                if (d.canUndo()) {
                    d.undo();
                }
                break;
        }
    }
}
