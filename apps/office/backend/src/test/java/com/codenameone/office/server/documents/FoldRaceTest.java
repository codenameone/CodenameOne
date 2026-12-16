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
package com.codenameone.office.server.documents;

import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codename1.collab.CollabAdapter;
import com.codename1.collab.CollabDocument;
import com.codename1.collab.Op;
import com.codename1.collab.OpCodec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A fold and an append that overlap: the operation committed between the fold's
/// read of the row and its write survives the fold and is applied exactly once.
@BackendTest
class FoldRaceTest {
    @Autowired
    private Documents documents;
    @Autowired
    private OfficeDocumentRepository repository;

    @AfterEach
    void noRace() {
        documents.setFoldRace(null);
    }

    private static String officeFile() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("manifest.txt"));
            zip.write("title Race\nroot document\n".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    /// Operation lines typing `first` and then `second`.
    private static List<String> typed(String first, String second) {
        CollabDocument doc = new CollabDocument("bob");
        List<Op> ops = new ArrayList<Op>();
        doc.addListener(new CollabAdapter() {
            @Override
            public void localOperation(Op op) {
                ops.add(op);
            }
        });
        doc.getText("t").insert(0, first);
        List<String> out = new ArrayList<String>();
        out.add(OpCodec.encodeAll(new ArrayList<Op>(ops)));
        ops.clear();
        doc.getText("t").insert(first.length(), second);
        out.add(OpCodec.encodeAll(ops));
        return out;
    }

    @Test
    void anOperationAppendedDuringAFoldIsKeptOnce() throws Exception {
        String id = documents.create("bob@office.test", "Race", officeFile(), false).id();
        List<String> lines = typed("Hello", " world");
        documents.appendOps(id, lines.get(0));
        boolean[] raced = new boolean[1];
        documents.setFoldRace(() -> {
            if (!raced[0]) {
                raced[0] = true;
                try {
                    assertEquals(lines.get(1), documents.appendOps(id, lines.get(1)));
                } catch (java.io.IOException e) {
                    throw new IllegalStateException(e);
                }
            }
        });
        documents.fold(id);
        assertTrue(raced[0], "the append landed inside the fold");
        documents.setFoldRace(null);

        OfficeDocument row = repository.findById(id);
        String log = row.getOps();
        Map<String, Long> covered = OpCodec.decodeVersion(row.getSnapshotVersion());
        // exactly once: every operation is either in the snapshot or in the log, never both
        for (Op op : OpCodec.decodeAll(lines.get(0) + lines.get(1))) {
            Long upTo = covered.get(op.getId().getReplica());
            boolean inSnapshot = upTo != null && op.getSeq() <= upTo.longValue();
            boolean inLog = log.contains("\t" + op.getId() + "\t");
            assertTrue(inSnapshot ^ inLog, "operation " + op.getId() + " is held exactly once");
        }
        CollabDocument merged = CollabDocument.fromSnapshot("reader", row.getSnapshot());
        merged.receiveAll(OpCodec.decodeAll(log));
        assertEquals("Hello world", merged.getText("t").toString());

        // the next fold merges whatever is left, and the stored file opens with all of it
        documents.fold(id);
        row = repository.findById(id);
        assertEquals("", row.getOps());
        String snapshot = CollabFold.snapshotOf(row.getData());
        assertNotNull(snapshot);
        assertEquals("Hello world", CollabDocument.fromSnapshot("reader", snapshot).getText("t").toString());
    }
}
