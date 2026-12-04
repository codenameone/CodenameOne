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
package com.codenameone.office.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.codename1.collab.Op;
import com.codename1.collab.OpCodec;
import com.codename1.collab.OpId;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.RichText;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/// Named versions placed in the operation history, and per-paragraph attribution.
public class VersionHistoryTest {
    private static Document doc(String... idText) {
        List<Block> b = new ArrayList<Block>();
        for (int i = 0; i < idText.length; i += 2) {
            b.add(new Paragraph(idText[i], RichText.of(idText[i + 1])));
        }
        return new Document(b, null, null, 10);
    }

    @Test
    public void versionMetadataSurvivesTheFile() throws Exception {
        OfficeFile f = new OfficeFile(PartKind.DOCUMENT, "Report");
        f.addVersion(new VersionStore.Version("Draft", 1000L, new byte[] {1}));
        f.addVersion(new VersionStore.Version("Shared", 2000L, new byte[] {2}, "Ann Lee", VersionStore.SHARE,
                "a=3,b b=7"));
        List<VersionStore.Version> back = OfficeFile.read(f.toBytes()).getVersions();
        assertEquals(2, back.size());
        assertEquals(VersionStore.MANUAL, back.get(0).kind);
        assertNull(back.get(0).author);
        assertNull(back.get(0).clock);
        assertEquals("Shared", back.get(1).name);
        assertEquals("Ann Lee", back.get(1).author);
        assertEquals(VersionStore.SHARE, back.get(1).kind);
        assertEquals("a=3,b b=7", back.get(1).clock);
    }

    @Test
    public void clockRoundTrips() {
        Map<String, Long> c = new HashMap<String, Long>();
        c.put("bob", Long.valueOf(4));
        c.put("al ice", Long.valueOf(12));
        String s = VersionHistory.encodeClock(c);
        assertEquals("al ice=12,bob=4", s);
        assertEquals(c, VersionHistory.decodeClock(s));
    }

    @Test
    public void changedParagraphsNameTheirLastEditorAndVersion() throws Exception {
        List<Op> log = new ArrayList<Op>();
        log.add(new Op(new OpId("alice", 1), 1, "root/block", Op.SET, null, "p2", "x"));
        log.add(new Op(new OpId("bob", 1), 1, "root/t/p2", Op.INSERT, null, null, "y"));
        log.add(new Op(new OpId("alice", 2), 2, "root/t/p1", Op.INSERT, null, null, "z"));
        OfficeFile f = new OfficeFile(PartKind.DOCUMENT, "Report");
        f.setCollabLog(OpCodec.encodeAll(log));
        List<Op> history = OfficeFile.read(f.toBytes()).getHistory();
        assertEquals(3, history.size());
        List<VersionStore.Version> versions = new ArrayList<VersionStore.Version>();
        versions.add(new VersionStore.Version("v1", 1000L, new byte[0], null, null, "alice=1"));
        versions.add(new VersionStore.Version("v2", 2000L, new byte[0], null, null, "alice=1,bob=1"));
        List<VersionHistory.Change> changes = VersionHistory.compare(doc("p1", "One", "p2", "Two"),
                doc("p1", "One", "p2", "Two edited", "p3", "New"), history, versions);
        assertEquals(2, changes.size());
        assertEquals("p2", changes.get(0).blockId);
        assertEquals("Two", changes.get(0).before);
        assertEquals("bob", changes.get(0).author);
        assertEquals(2000L, changes.get(0).when);
        assertNull(changes.get(1).before);
        assertNull(changes.get(1).author);
        assertEquals(-1L, changes.get(1).when);
    }

    @Test
    public void replicaNamesRoundTripAndNameTheAuthor() throws Exception {
        OfficeFile f = new OfficeFile(PartKind.DOCUMENT, "Report");
        f.putReplicaName("k3x9abc", "ann@example.com");
        f.addVersion(new VersionStore.Version("Shared", 2000L, new byte[] {2}, "k3x9abc", VersionStore.SHARE, null));
        OfficeFile back = OfficeFile.read(f.toBytes());
        Map<String, String> names = back.getReplicaNames();
        assertEquals("ann@example.com", names.get("k3x9abc"));
        assertEquals("ann@example.com", VersionHistory.authorName(back.getVersions().get(0).author, names, null));
        assertEquals("You", VersionHistory.authorName("zz9", names, "zz9"));
        assertEquals("Someone", VersionHistory.authorName("zz9", names, "other1"));
        assertEquals("Ann Lee", VersionHistory.authorName("Ann Lee", names, null));
        assertNull(VersionHistory.authorName(null, names, null));
    }
}
