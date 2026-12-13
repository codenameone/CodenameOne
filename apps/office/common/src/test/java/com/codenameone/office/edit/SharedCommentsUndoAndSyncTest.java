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

import com.codename1.collab.Op;
import com.codename1.testing.junit.CodenameOneTest;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.ui.CommentStore;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A comment is an edit like any other in every editor: adding, replying, resolving and
/// deleting are each one undo step, undoing back to the saved state shows the file as
/// saved, and the threads reach a collaborator through the editor's collaboration sync.
@CodenameOneTest
public class SharedCommentsUndoAndSyncTest {
    private static final PartKind[] KINDS = {PartKind.DOCUMENT, PartKind.SHEET, PartKind.DECK, PartKind.DRAWING};
    private static final String[] NAMES = {"docs", "sheets", "slides", "draw"};

    // the threads as text, to compare two states or two replicas
    private static String dump(CommentStore store) {
        StringBuilder b = new StringBuilder();
        for (CommentStore.Thread t : store.threads()) {
            b.append('[').append(t.anchor).append(t.resolved ? " resolved" : "");
            for (CommentStore.Entry e : t.entries) {
                b.append(" | ").append(e.author).append(": ").append(e.text);
            }
            b.append(']');
        }
        return b.toString();
    }

    @Test
    public void everyCommentChangeIsOneUndoStep() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.installTheme();
        for (int k = 0; k < KINDS.length; k++) {
            String n = NAMES[k];
            PartEditor ed = PartEditors.open(KINDS[k], KINDS[k].empty());
            SharedCommentsAndPrintTest.select(ed);
            CommentStore store = CommentStores.of(ed);
            int saved = ed.getEditState();
            String empty = dump(store);

            String id = store.add("Check this number");
            assertNotNull(id, n);
            String added = dump(store);
            assertEquals(CommentStores.author(), store.threads().get(0).entries.get(0).author,
                    n + ": a new comment is not signed with the user's name");
            assertTrue(ed.getEditState() != saved, n + ": adding a comment does not mark the file edited");
            assertTrue(store.reply(id, "Confirmed"), n);
            String replied = dump(store);
            assertTrue(store.setResolved(id, true), n);
            String resolved = dump(store);
            assertTrue(store.delete(id), n);
            assertEquals(empty, dump(store), n);

            assertTrue(ed.undo(), n + ": nothing to undo after a delete");
            assertEquals(resolved, dump(store), n + ": undo did not bring the deleted thread back");
            assertTrue(ed.undo(), n);
            assertEquals(replied, dump(store), n + ": undo did not take back the resolve");
            assertTrue(ed.undo(), n);
            assertEquals(added, dump(store), n + ": undo did not take back the reply");
            assertTrue(ed.undo(), n);
            assertEquals(empty, dump(store), n + ": undo did not take back the comment");
            assertEquals(saved, ed.getEditState(), n + ": undoing to the saved state leaves the file edited");
            assertTrue(ed.redo(), n);
            assertEquals(added, dump(store), n + ": redo did not bring the comment back");
        }
    }

    private static final class Peer {
        final CollaborationTest.Replica r;
        final CommentStore store;

        Peer(CollaborationTest.Replica r) {
            this.r = r;
            this.store = CommentStores.of(r.editor);
        }
    }

    private static void exchange(Peer a, Peer b) {
        List<Op> fromA = new ArrayList<Op>(a.r.outbox);
        List<Op> fromB = new ArrayList<Op>(b.r.outbox);
        a.r.outbox.clear();
        b.r.outbox.clear();
        a.r.session.receive(fromB);
        b.r.session.receive(fromA);
    }

    @Test
    public void commentsConvergeBetweenCollaborators() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.installTheme();
        for (int k = 0; k < KINDS.length; k++) {
            String n = NAMES[k];
            OfficeFile f = new OfficeFile(KINDS[k], "Shared");
            CollaborationTest.Replica ra = new CollaborationTest.Replica(f, "a");
            SharedCommentsAndPrintTest.select(ra.editor);
            ra.file.setPartData("root", ra.editor.save());
            ra.session.prepareSave();
            Peer a = new Peer(ra);
            Peer b = new Peer(new CollaborationTest.Replica(OfficeFile.read(ra.file.toBytes()), "b"));
            SharedCommentsAndPrintTest.select(b.r.editor);
            a.r.outbox.clear();

            String id = a.store.add("Is this final?");
            assertNotNull(id, n);
            exchange(a, b);
            assertEquals(dump(a.store), dump(b.store), n + ": a new thread did not reach the collaborator");
            assertEquals(1, b.store.threads().size(), n);

            String there = b.store.threads().get(0).id;
            assertTrue(b.store.reply(there, "Yes, signed off"), n);
            assertTrue(a.store.setResolved(id, true), n);
            exchange(a, b);
            assertEquals(dump(a.store), dump(b.store), n + ": concurrent reply and resolve diverged");
            assertEquals(2, a.store.threads().get(0).entries.size(), n + ": the reply did not arrive");

            assertTrue(b.store.delete(there), n);
            exchange(a, b);
            assertTrue(a.store.threads().isEmpty(), n + ": the delete did not reach the collaborator");
            assertFalse(dump(b.store).length() > 0, n);
        }
    }

    @Test
    public void aCollaboratorsCommentIsNotInTheLocalUndoStack() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.installTheme();
        for (int k = 0; k < KINDS.length; k++) {
            String n = NAMES[k];
            OfficeFile f = new OfficeFile(KINDS[k], "Shared");
            CollaborationTest.Replica ra = new CollaborationTest.Replica(f, "a");
            SharedCommentsAndPrintTest.select(ra.editor);
            ra.file.setPartData("root", ra.editor.save());
            ra.session.prepareSave();
            Peer a = new Peer(ra);
            Peer b = new Peer(new CollaborationTest.Replica(OfficeFile.read(ra.file.toBytes()), "b"));
            // b edits nothing of its own, so anything on its undo stacks came from a
            a.r.outbox.clear();
            b.r.outbox.clear();
            assertFalse(b.r.session.undo(), n + ": a freshly opened replica has something to undo");
            assertFalse(b.r.editor.undo(), n + ": a freshly opened editor has something to undo");

            assertNotNull(a.store.add("Is this final?"), n);
            exchange(a, b);
            String arrived = dump(b.store);
            assertEquals(dump(a.store), arrived, n + ": the thread did not reach the collaborator");
            assertTrue(b.r.outbox.isEmpty(), n + ": applying a collaborator's comment issued local operations");
            // undo is per person: b did nothing, so b's undo has nothing to take back
            assertFalse(b.r.session.undo(), n + ": a collaborator's comment is on the local undo stack");
            assertEquals(arrived, dump(b.store), n + ": local undo removed a collaborator's comment");
            // the editor's own model history records every applied change, a collaborator's text
            // and cells too; in a collaborative file the app routes undo through the session, so
            // that stack is never the one a person undoes from
            exchange(a, b);
            assertEquals(arrived, dump(a.store), n + ": b's undo reached the author's thread");

        }
    }

    @Test
    public void aDocsThreadQuotesTheTextItIsOn() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.installTheme();
        PartEditor ed = PartEditors.open(PartKind.DOCUMENT, PartKind.DOCUMENT.empty());
        SharedCommentsAndPrintTest.select(ed);
        CommentStore store = CommentStores.of(ed);
        String id = store.add("Source?");
        assertEquals("\"Quarterly results look strong\"", CommentStore.find(store, id).anchor);
    }
}
