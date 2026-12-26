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

import com.codename1.backend.ResponseStatusException;
import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codenameone.office.api.ContentDto;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.documents.Documents;
import com.codenameone.office.server.documents.OfficeDocument;
import com.codenameone.office.server.documents.OfficeDocumentRepository;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// An end-to-end encrypted document: the server stores sealed lines verbatim, refuses
/// plain operation lines, never compacts, and refuses to process the content.
@BackendTest
class EndToEndStoreTest {
    private static final String MARKER = "ZebraPlaintextMarker";

    @Autowired
    private Documents documents;
    @Autowired
    private OfficeDocumentRepository repository;
    @Autowired
    private Accounts accounts;

    @Test
    void sealedLinesAreStoredAsTheyAreAndPlainOnesRefused() throws Exception {
        String alice = Http.account(accounts, "alice-e2ee");
        String id = documents.create(alice, "Untitled", "", true).id();
        String sealed = "E1\t3@r1\t1\talice\tops\t1\tAAAA\tBBBB\tCCCC";
        String plain = "i\t4@r1\tdoc\t" + MARKER;
        assertEquals(sealed + "\n", documents.appendOps(id, sealed + "\n" + plain));
        // the same id again is a duplicate
        assertEquals("", documents.appendOps(id, sealed));
        OfficeDocument stored = repository.findById(id);
        assertTrue(stored.isEndToEnd());
        assertFalse((stored.getOps() + stored.getSnapshot() + stored.getData()).indexOf(MARKER) >= 0);
        Documents.compact(stored);
        assertEquals("", stored.getSnapshot());
        try {
            documents.requireProcessable(alice, id);
            fail("an end-to-end encrypted document must not be processed");
        } catch (RuntimeException expected) {
            assertTrue(String.valueOf(expected.getMessage()).indexOf("end-to-end encrypted") >= 0);
        }
        // explicit: the organization's default is another test's to set, and a database
        // server keeps it from one test class to the next
        String legacy = documents.create(alice, "Legacy", "", false).id();
        assertFalse(documents.requireProcessable(alice, legacy).isEndToEnd());
    }

    // A client that had not yet learned a document was end-to-end encrypted -- content kept on
    // the device while the account was full, sent after a restart -- uploaded it in the clear,
    // and the server stored it. Content for such a document must be a sealed line.
    @Test
    void plainContentIsRefusedForAnEncryptedDocument() throws Exception {
        String bo = Http.account(accounts, "bo-e2ee");
        String id = documents.create(bo, "Untitled", "", true).id();
        String plain = java.util.Base64.getEncoder().encodeToString(("PK" + MARKER).getBytes("UTF-8"));
        try {
            documents.save(bo, id, new ContentDto("", plain));
            fail("plain content was stored for an end-to-end encrypted document");
        } catch (ResponseStatusException expected) {
            assertEquals(400, expected.getStatus());
        }
        assertFalse(String.valueOf(documents.content(bo, id).data()).indexOf(plain) >= 0);
        try {
            documents.create(bo, "Untitled", plain, true);
            fail("an encrypted document was created with plain content");
        } catch (ResponseStatusException expected) {
            assertEquals(400, expected.getStatus());
        }
        String sealed = java.util.Base64.getEncoder().encodeToString("E1\t1@r1\tAAAA".getBytes("UTF-8"));
        documents.save(bo, id, new ContentDto("", sealed));
        assertEquals(sealed, documents.content(bo, id).data());
    }
}
