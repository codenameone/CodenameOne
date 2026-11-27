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

import com.codename1.collab.CollabDocument;
import com.codename1.collab.Op;
import com.codename1.collab.OpCodec;
import com.codenameone.office.server.documents.Documents;
import com.codenameone.office.server.documents.OfficeDocument;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The server folds a long log into a snapshot, and a replica loading the snapshot
/// plus what came after ends where one replaying everything does.
public class DocumentCompactionTest {
    @Test
    public void compactionKeepsEveryEditAndOfflineEditsStillApply() {
        CollabDocument alice = new CollabDocument("alice");
        List<Op> sent = new ArrayList<Op>();
        alice.addListener(new com.codename1.collab.CollabAdapter() {
            @Override
            public void localOperation(Op op) {
                sent.add(op);
            }
        });
        alice.getText("t").insert(0, "Hello world");
        // bob saw all of it, then went offline and deleted "world"
        CollabDocument bob = new CollabDocument("bob");
        bob.receiveAll(sent);
        List<Op> offline = new ArrayList<Op>();
        bob.addListener(new com.codename1.collab.CollabAdapter() {
            @Override
            public void localOperation(Op op) {
                offline.add(op);
            }
        });
        // meanwhile alice deletes "Hello " and the server compacts
        alice.getText("t").remove(0, 6);
        assertEquals("world", alice.getText("t").toString());
        OfficeDocument stored = new OfficeDocument();
        stored.setOps(OpCodec.encodeAll(sent));
        Documents.compact(stored);
        assertEquals("", stored.getOps());
        assertTrue(stored.getSnapshot().startsWith("collab-snapshot"));
        bob.getText("t").remove(5, 6);
        // bob's deletes refer to characters the snapshot keeps as tombstones
        CollabDocument late = CollabDocument.fromSnapshot("carol", stored.getSnapshot());
        late.receiveAll(offline);
        assertEquals(0, late.getPendingCount());
        // alice removed "Hello ", bob "world": both survive the compaction
        assertEquals("", late.getText("t").toString());
    }
}
