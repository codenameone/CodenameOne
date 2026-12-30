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
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Snapshots carry the whole state and merge as replaying the operations would.
class CollabSnapshotTest {
    /// A replica plus every operation it produced.
    private static final class Peer {
        final CollabDocument doc;
        final List<Op> outbox = new ArrayList<Op>();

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
    void roundTripKeepsStateTombstonesAndSeq() {
        CollabDocument a = new CollabDocument("a");
        SharedText t = a.getText("body");
        t.insert(0, "x\ty\nz\\~w");
        t.remove(1, 2);
        a.getList("items").add("~");
        a.getList("items").add("two");
        a.getMap("meta").put("k\t1", "v");
        a.getMap("meta").put("gone", "x");
        a.getMap("meta").remove("gone");
        String snap = a.snapshot();
        assertTrue(snap.startsWith("collab-snapshot 1\n"));
        CollabDocument b = CollabDocument.fromSnapshot("a", snap);
        assertEquals(snap, b.snapshot());
        assertEquals(t.toString(), b.getText("body").toString());
        assertEquals("~", b.getList("items").get(0));
        assertNull(b.getMap("meta").get("gone"));
        assertEquals(a.getVersion(), b.getVersion());

        final List<Op> issued = new ArrayList<Op>();
        b.addListener(new CollabAdapter() {
            @Override
            public void localOperation(Op op) {
                issued.add(op);
            }
        });
        b.getText("body").insert(0, "q");
        long before = a.getVersion().get("a").longValue();
        assertEquals(before + 1, issued.get(0).getSeq());
        a.receive(issued.get(0));
        assertEquals(a.snapshot(), b.snapshot());
    }

    @Test
    void mergeFiresListenersForVisibleChanges() {
        CollabDocument a = new CollabDocument("a");
        a.getText("t").insert(0, "hello");
        a.getText("t").remove(0, 1);
        CollabDocument b = new CollabDocument("b");
        final StringBuilder heard = new StringBuilder();
        b.addListener(new CollabAdapter() {
            @Override
            public void inserted(SharedObject o, int index, String value, boolean remote) {
                assertTrue(remote);
                heard.insert(index, value);
            }
        });
        b.mergeSnapshot(a.snapshot());
        assertEquals("ello", heard.toString());
    }

    @Test
    void mergeIsIdempotent() {
        CollabDocument a = new CollabDocument("a");
        a.getText("t").insert(0, "abc");
        a.getMap("m").put("k", "1");
        CollabDocument b = new CollabDocument("b");
        b.getText("t").insert(0, "zz");
        String snap = a.snapshot();
        b.mergeSnapshot(snap);
        String once = b.snapshot();
        b.mergeSnapshot(snap);
        b.mergeSnapshot(b.snapshot());
        assertEquals(once, b.snapshot());
        a.mergeSnapshot(once);
        assertEquals(once, a.snapshot());
    }

    @Test
    void offlineOpOnTombstoneStillApplies() {
        Peer a = new Peer(new CollabDocument("a"));
        Peer b = new Peer(new CollabDocument("b"));
        a.doc.getText("t").insert(0, "abc");
        b.doc.receiveAll(a.outbox);
        a.doc.getText("t").remove(1, 1);
        String snap = a.doc.snapshot();
        b.doc.getText("t").insert(2, "X");
        CollabDocument c = CollabDocument.fromSnapshot("c", snap);
        c.receiveAll(b.outbox);
        a.doc.receiveAll(b.outbox);
        assertEquals("aXc", c.getText("t").toString());
        assertEquals(a.doc.snapshot(), c.snapshot());
        assertEquals(0, c.getPendingCount());
    }

    @Test
    void pendingOpsApplyOnceTheSnapshotSuppliesTheirRefs() {
        Peer a = new Peer(new CollabDocument("a"));
        a.doc.getText("t").insert(0, "ab");
        String snap = a.doc.snapshot();
        a.outbox.clear();
        a.doc.getText("t").insert(2, "c");
        CollabDocument c = new CollabDocument("c");
        c.receiveAll(a.outbox);
        assertEquals(1, c.getPendingCount());
        c.mergeSnapshot(snap);
        assertEquals(0, c.getPendingCount());
        assertEquals("abc", c.getText("t").toString());
    }

    @Test
    void lateJoinerFromSnapshotConverges() {
        for (int seed = 1; seed <= 6; seed++) {
            fuzz(seed);
        }
    }

    private static void edit(Random r, Peer p) {
        int what = r.nextInt(10);
        if (what < 2) {
            p.doc.getMap("m").put("k" + r.nextInt(4), r.nextInt(3) == 0 ? null : "v" + r.nextInt(100));
            return;
        }
        SharedText t = p.doc.getText("t");
        if (what < 5 && t.length() > 0) {
            int at = r.nextInt(t.length());
            t.remove(at, Math.min(1 + r.nextInt(3), t.length() - at));
        } else {
            t.insert(r.nextInt(t.length() + 1), String.valueOf((char) ('a' + r.nextInt(26))));
        }
    }

    private static void fuzz(int seed) {
        Random r = new Random(seed);
        Peer[] peers = {new Peer(new CollabDocument("a")), new Peer(new CollabDocument("b")), null};
        List<Op> all = new ArrayList<Op>();
        for (int step = 0; step < 300; step++) {
            if (step == 150) {
                Peer src = peers[r.nextInt(2)];
                peers[2] = new Peer(CollabDocument.fromSnapshot("c", src.doc.snapshot()));
            }
            int live = peers[2] == null ? 2 : 3;
            edit(r, peers[r.nextInt(live)]);
            if (r.nextInt(8) == 0) {
                for (Peer p : peers) {
                    if (p != null) {
                        all.addAll(p.outbox);
                        p.outbox.clear();
                    }
                }
                for (int i = 0; i < live; i++) {
                    peers[i].doc.receiveAll(all);
                }
            }
        }
        for (Peer p : peers) {
            all.addAll(p.outbox);
        }
        String expect = null;
        for (Peer p : peers) {
            List<Op> shuffled = new ArrayList<Op>(all);
            Collections.shuffle(shuffled, r);
            p.doc.receiveAll(shuffled);
            assertEquals(0, p.doc.getPendingCount(), "seed " + seed);
            if (expect == null) {
                expect = p.doc.snapshot();
            } else {
                assertEquals(expect, p.doc.snapshot(), "seed " + seed);
            }
        }
        CollabDocument replayed = new CollabDocument("z");
        replayed.receiveAll(all);
        assertEquals(expect, replayed.snapshot(), "seed " + seed);
        assertEquals(peers[0].doc.getText("t").toString(), replayed.getText("t").toString());
    }

    // Waiting operations were rescanned whole on every receive; they are found by replica and
    // sequence number now, which must still apply a run delivered backwards and still drop
    // what a snapshot already holds.
    @Test
    void operationsDeliveredBackwardsApplyAndASnapshotDropsWhatItHolds() {
        Peer a = new Peer(new CollabDocument("a"));
        for (int i = 0; i < 500; i++) {
            a.doc.getText("t").insert(i, String.valueOf((char) ('a' + i % 26)));
        }
        List<Op> backwards = new ArrayList<Op>(a.outbox);
        Collections.reverse(backwards);
        CollabDocument c = new CollabDocument("c");
        c.receiveAll(backwards);
        assertEquals(0, c.getPendingCount());
        assertEquals(a.doc.getText("t").toString(), c.getText("t").toString());

        a.outbox.clear();
        a.doc.getText("t").insert(0, "x");
        a.doc.getText("t").insert(0, "y");
        CollabDocument d = new CollabDocument("d");
        d.receive(a.outbox.get(1));
        assertEquals(1, d.getPendingCount());
        d.mergeSnapshot(a.doc.snapshot());
        assertEquals(0, d.getPendingCount(), "the snapshot holds the waiting operation");
        assertEquals(a.doc.getText("t").toString(), d.getText("t").toString());
    }

    // A peer's counter near Long.MAX_VALUE made the next local counter wrap negative and sort
    // before its own origin.
    @Test
    void aCounterPastTheRangeIsRefused() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new OpId("a", Long.MAX_VALUE));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new OpId("a", 0));
        assertEquals(1L << 53, new OpId("a", 1L << 53).getCounter());
    }
}
