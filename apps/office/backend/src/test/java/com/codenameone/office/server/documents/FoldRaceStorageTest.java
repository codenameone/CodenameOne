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
import com.codenameone.office.api.ContentDto;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// A fold and an upload that overlap, with content kept in OfficeStorage: the row
/// holds only a stub naming the content's length, so an upload of the same length
/// leaves the stub as it was. The fold's compare-and-set must still see the upload
/// (through the row's content version) and fold into it rather than overwrite it.
@BackendTest(properties = {
        "office.storage.url=file:",
        "office.storage.dir=target/foldrace-blobs"
})
class FoldRaceStorageTest {
    @Autowired
    private Documents documents;

    @Autowired
    private OfficeDocumentRepository rows;

    @AfterEach
    void noRace() {
        documents.setFoldRace(null);
        documents.setFoldWrittenRace(null);
        documents.setSaveRace(null);
    }

    private static String officeFile(String marker) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("manifest.txt"));
            zip.write("title Race\nroot document\n".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            // an entry the fold carries over untouched, so it shows which upload is stored
            zip.putNextEntry(new ZipEntry("marker.txt"));
            zip.write(marker.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    private static String marker(String base64) throws Exception {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(base64)))) {
            for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
                if (e.getName().equals("marker.txt")) {
                    ByteArrayOutputStream b = new ByteArrayOutputStream();
                    byte[] buf = new byte[512];
                    for (int n = zip.read(buf); n > 0; n = zip.read(buf)) {
                        b.write(buf, 0, n);
                    }
                    return new String(b.toByteArray(), StandardCharsets.UTF_8);
                }
            }
        }
        return "";
    }

    private static String typed(String text) {
        CollabDocument doc = new CollabDocument("bob");
        List<Op> ops = new ArrayList<Op>();
        doc.addListener(new CollabAdapter() {
            @Override
            public void localOperation(Op op) {
                ops.add(op);
            }
        });
        doc.getText("t").insert(0, text);
        return OpCodec.encodeAll(ops);
    }

    @Test
    void aSameLengthUploadDuringAFoldIsNotOverwritten() throws Exception {
        assertTrue(documents.usesObjectStorage());
        String owner = "bob@office.test";
        String original = officeFile("first");
        String upload = officeFile("other");
        assertEquals(original.length(), upload.length(), "the stub cannot tell the two apart");
        String id = documents.create(owner, "Race", original, false).id();
        documents.appendOps(id, typed("Hello"));
        boolean[] raced = new boolean[1];
        documents.setFoldRace(() -> {
            if (!raced[0]) {
                raced[0] = true;
                try {
                    documents.save(owner, id, new ContentDto("Race", upload));
                } catch (java.io.IOException e) {
                    throw new IllegalStateException(e);
                }
            }
        });
        documents.fold(id);
        assertTrue(raced[0], "the upload landed inside the fold");
        documents.setFoldRace(null);

        String stored = documents.content(owner, id).data();
        assertEquals("other", marker(stored), "the upload survives the fold");
    }

    /// A fold landing between an upload's read of the row and its write: the upload
    /// once wrote the whole row back, putting the log the fold had merged and trimmed
    /// back in and dropping the snapshot it wrote.
    @Test
    void aFoldDuringAnUploadIsNotUndone() throws Exception {
        // SQLite opens every transaction with BEGIN IMMEDIATE, so a fold cannot commit
        // while a save is open there and this race exists only on a database server
        assumeTrue(System.getenv("CN1_DATASOURCE_URL") != null,
                "needs a database server (apps/office/scripts/test-on-database.sh)");
        String owner = "bob@office.test";
        String id = documents.create(owner, "Race", officeFile("first"), false).id();
        documents.appendOps(id, typed("Hello"));
        long before = rows.findById(id).getContentVersion();
        boolean[] raced = new boolean[1];
        Throwable[] failed = new Throwable[1];
        documents.setSaveRace(() -> {
            if (!raced[0]) {
                raced[0] = true;
                // Another thread, so the fold commits in a transaction and persistence
                // session of its own while the save's is open.
                Thread other = new Thread(() -> {
                    try {
                        documents.fold(id);
                    } catch (Throwable e) {
                        failed[0] = e;
                    }
                });
                other.start();
                try {
                    other.join(30000);
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }
        });
        documents.save(owner, id, new ContentDto("Race", officeFile("other")));
        assertTrue(raced[0], "the fold landed inside the upload");
        assertNull(failed[0], "the fold ran");
        documents.setSaveRace(null);

        // Two writes of the content from one version: a save written over the fold kept
        // the fold's version number, so a third writer that read the fold's row could
        // not tell the upload had replaced it (a stub of the same length is identical).
        assertEquals(before + 2, rows.findById(id).getContentVersion(), "both content writes are counted");
        assertEquals("", documents.log(id), "the log the fold merged stays merged");
        assertTrue(documents.snapshot(id).length() > 0, "the fold's snapshot survives the upload");
        assertEquals("other", marker(documents.content(owner, id).data()), "the upload is stored");
    }

    /// An upload landing right after a fold's row write: the fold once wrote its file
    /// after the row, over the upload's file, so the row named the upload while the
    /// file held the fold.
    @Test
    void anUploadAfterAFoldsRowWriteKeepsItsFile() throws Exception {
        String owner = "bob@office.test";
        String id = documents.create(owner, "Race", officeFile("first"), false).id();
        documents.appendOps(id, typed("Hello"));
        String upload = officeFile("other");
        boolean[] raced = new boolean[1];
        documents.setFoldWrittenRace(() -> {
            if (!raced[0]) {
                raced[0] = true;
                try {
                    documents.save(owner, id, new ContentDto("Race", upload));
                } catch (java.io.IOException e) {
                    throw new IllegalStateException(e);
                }
            }
        });
        documents.fold(id);
        assertTrue(raced[0], "the upload landed inside the fold");
        documents.setFoldWrittenRace(null);

        assertEquals("other", marker(documents.content(owner, id).data()), "the upload's file survives the fold");
    }

    /// Every content version is a file of its own, and a write removes the one it
    /// replaced, so the store holds one file per document however often it is saved.
    @Test
    void replacedContentIsRemoved() throws Exception {
        String owner = "bob@office.test";
        String id = documents.create(owner, "Race", officeFile("first"), false).id();
        documents.save(owner, id, new ContentDto("Race", officeFile("other")));
        documents.appendOps(id, typed("Hello"));
        documents.fold(id);
        java.io.File dir = new java.io.File("target/foldrace-blobs");
        int[] files = new int[1];
        try (java.util.stream.Stream<java.nio.file.Path> walk = java.nio.file.Files.walk(dir.toPath())) {
            walk.forEach(f -> {
                if (f.toString().contains(id) && f.toString().endsWith(".b64")) {
                    files[0]++;
                }
            });
        }
        assertEquals(1, files[0], "only the current content is stored");
        assertEquals("other", marker(documents.content(owner, id).data()));
    }
}
