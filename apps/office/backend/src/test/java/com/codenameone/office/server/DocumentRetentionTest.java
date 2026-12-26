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

import com.codename1.backend.annotations.Autowired;
import com.codename1.backend.test.BackendTest;
import com.codenameone.office.api.AuditDto;
import com.codenameone.office.api.ContentDto;
import com.codenameone.office.api.DocumentDto;
import com.codenameone.office.api.PolicyDto;
import com.codenameone.office.server.account.Accounts;
import com.codenameone.office.server.documents.Documents;
import com.codenameone.office.server.policy.Policies;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Content in object storage, the retention purge, legal hold and the end-to-end default.
@BackendTest(properties = {
        "office.storage.url=file:",
        "office.storage.dir=target/retention-blobs"
})
class DocumentRetentionTest {
    @Autowired
    private Documents documents;
    @Autowired
    private Policies policies;
    @Autowired
    private Accounts accounts;

    private void policy(int retentionDays, boolean hold, boolean endToEnd) throws Exception {
        policies.update("root-retention@office.test", new PolicyDto("", "", "", "", "", "",
                "open", "", true, "allowed", "local", "", endToEnd, retentionDays, hold, "", ""));
    }

    @Test
    void contentLivesInObjectStorageAndRetentionPurgesUnlessHeld() throws Exception {
        String alice = Http.account(accounts, "alice-retention");
        policy(0, false, false);
        assertTrue(documents.usesObjectStorage());
        DocumentDto doc = documents.create(alice, "Kept", "aGVsbG8=", false);
        // every content version has a key of its own, under a directory per document
        File blob = new File("target/retention-blobs/office/documents/" + doc.id());
        assertTrue(stored(blob), "content goes to the store");
        assertEquals(6, doc.size());
        assertEquals("aGVsbG8=", documents.content(alice, doc.id()).data());
        documents.save(alice, doc.id(), new ContentDto("Kept", "d29ybGQ="));
        assertEquals("d29ybGQ=", documents.content(alice, doc.id()).data());

        Instant later = Instant.now().plusSeconds(40L * 86400L);
        assertEquals(0, documents.purgeBefore(later), "retention 0 keeps forever");
        policy(30, true, false);
        assertEquals(0, documents.purgeBefore(later), "legal hold suspends the purge");
        policy(30, false, false);
        assertEquals(0, documents.purgeBefore(Instant.now()), "nothing is old yet");
        assertEquals("d29ybGQ=", documents.content(alice, doc.id()).data(),
                "an untouched live document outlives retention");
        documents.purgeBefore(later);
        assertTrue(stored(blob), "retention never purges a live document");
        assertEquals("d29ybGQ=", documents.content(alice, doc.id()).data());

        documents.delete(alice, doc.id());
        assertTrue(stored(blob), "deleting moves to the trash and keeps the content");
        assertTrue(contains(documents.trash(alice), doc.id()));
        assertFalse(contains(documents.list(alice), doc.id()), "the listing excludes the trash");
        documents.restore(alice, doc.id());
        assertTrue(contains(documents.list(alice), doc.id()));
        assertFalse(contains(documents.trash(alice), doc.id()));

        documents.delete(alice, doc.id());
        policy(30, true, false);
        assertEquals(0, documents.purgeBefore(later), "legal hold keeps the trash too");
        policy(30, false, false);
        assertEquals(0, documents.purgeBefore(Instant.now()), "trashed just now");
        assertTrue(documents.purgeBefore(later) >= 1);
        assertFalse(stored(blob), "the purge removes the stored content");
        assertFalse(contains(documents.trash(alice), doc.id()));
        boolean trashed = false;
        boolean restored = false;
        boolean purged = false;
        for (AuditDto e : policies.audit()) {
            trashed |= Policies.TRASHED.equals(e.action()) && doc.id().equals(e.subject());
            restored |= Policies.RESTORED.equals(e.action()) && doc.id().equals(e.subject());
            purged |= Policies.PURGED.equals(e.action()) && doc.id().equals(e.subject());
        }
        assertTrue(trashed && restored && purged, "trash, restore and purge are audited");
        policy(0, false, false);
    }

    private static boolean contains(List<DocumentDto> list, String id) {
        for (DocumentDto d : list) {
            if (d.id().equals(id)) {
                return true;
            }
        }
        return false;
    }

    @Test
    void anEmptyNewDocumentFollowsTheEndToEndDefault() throws Exception {
        String carol = Http.account(accounts, "carol-retention");
        policy(0, false, true);
        assertTrue(documents.create(carol, "Sealed", "").endToEnd());
        policy(0, false, false);
        assertFalse(documents.create(carol, "Open", "").endToEnd());
    }

    // An end-to-end client creates an empty document to learn the id it seals under, then
    // saves into it; when a full account refused that save, deleting the empty one put an
    // "Encrypted document" nobody can open into the trash, one per attempt.
    @Test
    void deletingADocumentThatNeverHeldContentRemovesItAtOnce() throws Exception {
        String dave = Http.account(accounts, "dave-retention");
        policy(30, false, true);
        DocumentDto empty = documents.create(dave, "", "");
        documents.delete(dave, empty.id());
        assertFalse(contains(documents.trash(dave), empty.id()), "not in the trash");
        assertFalse(contains(documents.list(dave), empty.id()), "nor in the list");

        DocumentDto written = documents.create(dave, "", "");
        // the policy seals new documents, so what is saved is a sealed line
        documents.save(dave, written.id(), new ContentDto("", "RTEJaGVsbG8="));
        documents.delete(dave, written.id());
        assertTrue(contains(documents.trash(dave), written.id()), "content goes to the trash, to restore");

        policy(30, true, true);
        DocumentDto held = documents.create(dave, "", "");
        documents.delete(dave, held.id());
        assertTrue(contains(documents.trash(dave), held.id()), "a legal hold removes nothing");
        policy(0, false, false);
    }

    private static boolean stored(File dir) {
        File[] all = dir.listFiles();
        if (all != null) {
            for (File f : all) {
                if (f.getName().endsWith(".b64")) {
                    return true;
                }
            }
        }
        return false;
    }
}
