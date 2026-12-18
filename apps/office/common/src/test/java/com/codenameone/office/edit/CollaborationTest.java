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

import com.codename1.art.ShapeNode;
import com.codename1.collab.Op;
import com.codename1.presentation.ShapeElement;
import com.codename1.spreadsheet.Sheet;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.geom.GeneralPath;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.sync.CollabSession;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Two replicas of one file: the first makes it collaborative, the second opens the
/// saved bytes, both edit before hearing from the other, then they exchange operations.
@CodenameOneTest
public class CollaborationTest {
    /// One replica: its file, editor and session, and the operations it has sent.
    static final class Replica {
        final OfficeFile file;
        final PartEditor editor;
        final CollabSession session;
        final List<Op> outbox = new ArrayList<Op>();

        Replica(OfficeFile file, String name) throws Exception {
            this.file = file;
            editor = PartEditors.open(file.getRoot().getKind(), file.getRoot().getData(), file.getMarkup());
            session = CollabSession.start(file, editor, name, null);
            assertNotNull(session);
            session.setTransport(ops -> outbox.addAll(ops));
        }

        void hear(Replica other) {
            session.receive(new ArrayList<Op>(other.outbox));
        }
    }

    private static Replica[] pair(PartKind kind) throws Exception {
        OfficeFile f = new OfficeFile(kind, "Shared");
        Replica a = new Replica(f, "a");
        a.file.setPartData("root", a.editor.save());
        a.session.prepareSave();
        Replica b = new Replica(OfficeFile.read(a.file.toBytes()), "b");
        return new Replica[] {a, b};
    }

    private static void exchange(Replica a, Replica b) {
        List<Op> fromA = new ArrayList<Op>(a.outbox);
        List<Op> fromB = new ArrayList<Op>(b.outbox);
        a.session.receive(fromB);
        b.session.receive(fromA);
    }

    private interface Body {
        void run() throws Exception;
    }

    /// The source pane parses on the EDT a moment after it changes; a test that edits the
    /// model from its own thread raced that parse and failed now and then in the full suite.
    /// The app only ever touches a document on the EDT, so these tests do too.
    private static void onEdt(final Body b) throws Exception {
        final Exception[] failed = new Exception[1];
        final Error[] broke = new Error[1];
        com.codename1.ui.Display.getInstance().callSeriallyAndWait(() -> {
            try {
                b.run();
            } catch (Exception e) {
                failed[0] = e;
            } catch (Error e) {
                broke[0] = e;
            }
        });
        if (broke[0] != null) {
            throw broke[0];
        }
        if (failed[0] != null) {
            throw failed[0];
        }
    }

    private static Sheet sheet(Replica r) {
        return ((PartEditors.SheetEditor) r.editor).getWorkbook().getSheet(0);
    }

    /// Saving straight after opening, before the source pane has loaded its text,
    /// keeps the document: an untouched source pane never overwrites the page.
    @Test
    public void savingBeforeTheSourcePaneLoadsKeepsTheDocument() throws Exception {
        onEdt(this::savingBeforeTheSourcePaneLoadsKeepsTheDocumentOnEdt);
    }

    private void savingBeforeTheSourcePaneLoadsKeepsTheDocumentOnEdt() throws Exception {
        String src = "# Guide\n\nIntro text.\n";
        for (int i = 0; i < 20; i++) {
            OfficeFile f = Imports.read("guide.md", src.getBytes("UTF-8"));
            Replica a = new Replica(f, "a" + i);
            assertEquals(src, new String(a.editor.save(), "UTF-8"));
        }
    }

    /// An editor opened over a document an encrypted drive session already filled loads
    /// that content rather than seeding its own empty file into it.
    @Test
    public void anEditorAttachedToAFilledDocumentLoadsItAndSeedsNothing() throws Exception {
        onEdt(() -> {
            Replica a = new Replica(new OfficeFile(PartKind.SHEET, "S"), "a");
            sheet(a).setCellValue(0, 0, "top");
            com.codename1.collab.CollabDocument filled = new com.codename1.collab.CollabDocument("j");
            filled.receiveAll(new ArrayList<Op>(a.session.getDocument().getLog()));
            OfficeFile jf = new OfficeFile(PartKind.SHEET, "Joined");
            PartEditor ed = PartEditors.open(PartKind.SHEET, jf.getRoot().getData(), jf.getMarkup());
            CollabSession s = CollabSession.attach(jf, ed, filled);
            assertNotNull(s);
            assertEquals("top", ((PartEditors.SheetEditor) ed).getWorkbook().getSheet(0).getCellValue(0, 0));
            // loading may create shared objects this replica had not seen, never a second
            // copy of the content: the joined editor saves what the owner's saves
            // entry by entry: a zip stamps each entry with the time it was written, and two
            // saves either side of a two-second tick differ in that alone
            assertEquals(entries(a.editor.save()), entries(ed.save()));
        });
    }

    @Test
    public void markdownSourceAndPageEditorsConverge() throws Exception {
        onEdt(this::markdownSourceAndPageEditorsConvergeOnEdt);
    }

    private void markdownSourceAndPageEditorsConvergeOnEdt() throws Exception {
        String src = "# Guide\n\nIntro text.\n\nSecond paragraph.\n\nLast one.\n";
        OfficeFile f = Imports.read("guide.md", src.getBytes("UTF-8"));
        assertEquals("md", f.getMarkup());
        Replica a = new Replica(f, "a");
        a.session.prepareSave();
        Replica b = new Replica(OfficeFile.read(a.file.toBytes()), "b");
        assertEquals("md", b.file.getMarkup());
        DocumentModel am = ((PartEditors.DocEditor) a.editor).getModel();
        DocumentModel bm = ((PartEditors.DocEditor) b.editor).getModel();
        // a types in the source pane: bold markup and a new paragraph
        String edited = "# Guide\n\nIntro text, now **bold**.\n\nSecond paragraph.\n\nAdded in source.\n\nLast one.\n";
        new com.codename1.wordprocessing.DocumentReconciler(com.codename1.wordprocessing.Document.Format.MARKDOWN)
                .apply(am, com.codename1.wordprocessing.Document.fromString(edited,
                        com.codename1.wordprocessing.Document.Format.MARKDOWN));
        // b, at the same time, types on the page in a paragraph a left alone
        Paragraph last = (Paragraph) bm.getDocument().blocks.get(bm.size() - 1);
        bm.insertText(new TextPosition(last.id, 0), "Truly the ", null);
        exchange(a, b);
        String aText = am.getDocument().toString(com.codename1.wordprocessing.Document.Format.MARKDOWN);
        String bText = bm.getDocument().toString(com.codename1.wordprocessing.Document.Format.MARKDOWN);
        assertEquals(aText, bText);
        assertTrue(aText.contains("now **bold**."), aText);
        assertTrue(aText.contains("Added in source."), aText);
        assertTrue(aText.contains("Truly the Last one."), aText);
        // the file saved is the markup itself
        assertEquals(aText, new String(b.editor.save(), "UTF-8"));
    }

    @Test
    public void markdownDocumentsRefuseFormattingTheFormatLacks() throws Exception {
        onEdt(this::markdownDocumentsRefuseFormattingTheFormatLacksOnEdt);
    }

    private void markdownDocumentsRefuseFormattingTheFormatLacksOnEdt() throws Exception {
        OfficeFile f = Imports.read("notes.md", "Plain words here.\n".getBytes("UTF-8"));
        PartEditors.DocEditor ed = (PartEditors.DocEditor) PartEditors.open(f.getRoot().getKind(),
                f.getRoot().getData(), f.getMarkup());
        DocumentModel m = ed.getModel();
        Paragraph p0 = (Paragraph) m.getDocument().blocks.get(0);
        m.setBlock(0, p0.withAlign(Paragraph.CENTER));
        assertFalse(Paragraph.CENTER.equals(((Paragraph) m.getDocument().blocks.get(0)).align));
        assertFalse(ed.getProfile().allows(com.codename1.wordprocessing.MarkupProfile.Feature.UNDERLINE));
    }

    @Test
    public void sheetsConvergeAcrossARowInsert() throws Exception {
        Replica[] p = pair(PartKind.SHEET);
        Sheet a = sheet(p[0]);
        Sheet b = sheet(p[1]);
        a.setCellValue(0, 0, "top");
        a.setCellValue(2, 1, Double.valueOf(5));
        exchange(p[0], p[1]);
        p[0].outbox.clear();
        p[1].outbox.clear();
        // a inserts a row above while b types into the row that moves
        a.insertRows(0, 1);
        b.setCellFormula(2, 2, "=B3*2");
        exchange(p[0], p[1]);
        for (Sheet s : new Sheet[] {a, b}) {
            assertEquals("top", s.getCellValue(1, 0));
            assertEquals(5.0, ((Number) s.getCellValue(3, 1)).doubleValue(), 0);
            assertEquals("=B4*2", s.getCellFormula(3, 2));
        }
    }

    @Test
    public void seedingOnceNeverDuplicatesContent() throws Exception {
        OfficeFile f = new OfficeFile(PartKind.DOCUMENT, "Seed");
        PartEditor first = PartEditors.open(PartKind.DOCUMENT, f.getRoot().getData());
        DocumentModel m = ((PartEditors.DocEditor) first).getModel();
        Paragraph p0 = (Paragraph) m.getDocument().blocks.get(0);
        m.insertText(new TextPosition(p0.id, 0), "Hello", null);
        f.setPartData("root", first.save());
        Replica[] p = new Replica[] {new Replica(f, "a"), null};
        p[0].session.prepareSave();
        p[1] = new Replica(OfficeFile.read(p[0].file.toBytes()), "b");
        exchange(p[0], p[1]);
        for (Replica r : p) {
            DocumentModel dm = ((PartEditors.DocEditor) r.editor).getModel();
            assertEquals(1, dm.size());
            assertEquals("Hello", dm.getDocument().plainText().trim());
        }
    }

    /// A file an Office server folded a live session into opens with that session's
    /// edits, not with the parts it was first uploaded with; saving it keeps them, and an
    /// owner seeding a new server from it publishes them as operations.
    @Test
    public void aFileTheServerFoldedOpensWithTheLiveEdits() throws Exception {
        onEdt(() -> {
            Replica a = new Replica(new OfficeFile(PartKind.DOCUMENT, "Folded"), "a");
            a.file.setPartData("root", a.editor.save());
            a.session.prepareSave();
            // what was uploaded: the empty document and its seed
            byte[] uploaded = a.file.toBytes();
            DocumentModel am = ((PartEditors.DocEditor) a.editor).getModel();
            String pid = ((Paragraph) am.getDocument().blocks.get(0)).id;
            am.insertText(new TextPosition(pid, 0), "Typed live", null);
            // the server's fold: every operation the relay stored, as a snapshot
            com.codename1.collab.CollabDocument server = new com.codename1.collab.CollabDocument("server");
            server.receiveAll(new ArrayList<Op>(a.session.getDocument().getLog()));
            OfficeFile stored = OfficeFile.read(uploaded);
            stored.setCollabSnapshot(server.snapshot());
            OfficeFile reader = OfficeFile.read(stored.toBytes());
            PartEditor ed = PartEditors.open(PartKind.DOCUMENT, reader.getRoot().getData(), reader.getMarkup());
            CollabSession s = CollabSession.start(reader, ed, "reader", null);
            assertNotNull(s);
            DocumentModel rm = ((PartEditors.DocEditor) ed).getModel();
            assertEquals("Typed live", rm.getDocument().plainText().trim());

            // a save from that session keeps what the snapshot holds
            reader.setPartData("root", ed.save());
            s.prepareSave();
            OfficeFile again = OfficeFile.read(reader.toBytes());
            PartEditor ed2 = PartEditors.open(PartKind.DOCUMENT, again.getRoot().getData(), again.getMarkup());
            assertNotNull(CollabSession.start(again, ed2, "again", null));
            assertEquals("Typed live",
                    ((PartEditors.DocEditor) ed2).getModel().getDocument().plainText().trim());

            // an owner seeding a server that holds nothing publishes the content as operations
            OfficeFile seedFile = OfficeFile.read(stored.toBytes());
            PartEditor ed3 = PartEditors.open(PartKind.DOCUMENT, seedFile.getRoot().getData(), seedFile.getMarkup());
            CollabSession seeded = CollabSession.join(seedFile, ed3, "owner", null, null,
                    new ArrayList<Op>(), true);
            assertNotNull(seeded);
            com.codename1.collab.CollabDocument joiner = new com.codename1.collab.CollabDocument("j");
            joiner.receiveAll(new ArrayList<Op>(seeded.getDocument().getLog()));
            OfficeFile jf = new OfficeFile(PartKind.DOCUMENT, "Joined");
            PartEditor ed4 = PartEditors.open(PartKind.DOCUMENT, jf.getRoot().getData(), jf.getMarkup());
            assertNotNull(CollabSession.attach(jf, ed4, joiner));
            assertEquals("Typed live",
                    ((PartEditors.DocEditor) ed4).getModel().getDocument().plainText().trim());
        });
    }

    @Test
    public void concurrentTypingInOneParagraphKeepsBoth() throws Exception {
        Replica[] p = pair(PartKind.DOCUMENT);
        DocumentModel a = ((PartEditors.DocEditor) p[0].editor).getModel();
        DocumentModel b = ((PartEditors.DocEditor) p[1].editor).getModel();
        String id = ((Paragraph) a.getDocument().blocks.get(0)).id;
        a.insertText(new TextPosition(id, 0), "Hello world", null);
        exchange(p[0], p[1]);
        p[0].outbox.clear();
        p[1].outbox.clear();
        a.insertText(new TextPosition(id, 5), ",", null);
        b.insertText(new TextPosition(id, 11), "!", null);
        TextPosition end = b.splitParagraph(new TextPosition(id, 12));
        b.insertText(end, "Second", null);
        exchange(p[0], p[1]);
        assertEquals(a.getDocument().plainText(), b.getDocument().plainText());
        assertTrue(a.getDocument().plainText().contains("Hello, world!"), a.getDocument().plainText());
        assertEquals(2, a.size());
        assertEquals(2, b.size());
        // undo is per person: b's undo removes b's paragraph and leaves a's comma
        p[0].outbox.clear();
        p[1].outbox.clear();
        assertTrue(p[1].session.undo());
        exchange(p[0], p[1]);
        assertEquals(a.getDocument().plainText(), b.getDocument().plainText());
        assertTrue(a.getDocument().plainText().contains("Hello,"), a.getDocument().plainText());
    }

    @Test
    public void decksMergeEditsToDifferentShapes() throws Exception {
        Replica[] p = pair(PartKind.DECK);
        com.codename1.presentation.PresentationModel a = ((PartEditors.DeckEditor) p[0].editor).getModel();
        com.codename1.presentation.PresentationModel b = ((PartEditors.DeckEditor) p[1].editor).getModel();
        a.addElement(0, ShapeElement.textBox(a.newId('e'), 10, 10, 100, 50, null));
        b.addElement(0, ShapeElement.textBox(b.newId('e'), 200, 10, 100, 50, null));
        b.addSlide(1);
        exchange(p[0], p[1]);
        assertEquals(2, a.getSlideCount());
        assertEquals(2, b.getSlideCount());
        assertEquals(a.getSlide(0).elements.size(), b.getSlide(0).elements.size());
        assertEquals(2, a.getSlide(0).elements.size());
    }

    @Test
    public void aDeckSizeReachesTheOtherReplica() throws Exception {
        Replica[] p = pair(PartKind.DECK);
        com.codename1.presentation.PresentationModel a = ((PartEditors.DeckEditor) p[0].editor).getModel();
        com.codename1.presentation.PresentationModel b = ((PartEditors.DeckEditor) p[1].editor).getModel();
        a.setPresentation(a.getPresentation().withSize(720, 540));
        exchange(p[0], p[1]);
        assertEquals(720f, b.getPresentation().width, 0.01f);
        assertEquals(540f, b.getPresentation().height, 0.01f);
    }

    private static GeneralPath square(float at) {
        GeneralPath p = new GeneralPath();
        p.moveTo(at, at);
        p.lineTo(at + 50, at);
        p.lineTo(at + 50, at + 50);
        p.closePath();
        return p;
    }

    @Test
    public void drawingsMergeNewShapes() throws Exception {
        Replica[] p = pair(PartKind.DRAWING);
        com.codename1.art.ArtModel a = ((PartEditors.DrawingEditor) p[0].editor).getModel();
        com.codename1.art.ArtModel b = ((PartEditors.DrawingEditor) p[1].editor).getModel();
        a.add(new ShapeNode(square(10)));
        b.add(new ShapeNode(square(200)));
        exchange(p[0], p[1]);
        assertEquals(2, a.getDocument().getRoot().getChildren().size());
        assertEquals(2, b.getDocument().getRoot().getChildren().size());
        assertFalse(a.getDocument().getRoot().getChildren().get(0).getId()
                .equals(a.getDocument().getRoot().getChildren().get(1).getId()));
    }

    private static java.util.Map<String, String> entries(byte[] zip) throws java.io.IOException {
        java.util.Map<String, String> out = new java.util.TreeMap<String, String>();
        java.util.zip.ZipInputStream in = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(zip));
        try {
            for (java.util.zip.ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
                java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                for (int n = in.read(buf); n > 0; n = in.read(buf)) {
                    b.write(buf, 0, n);
                }
                out.put(e.getName(), new String(b.toByteArray(), "UTF-8"));
            }
        } finally {
            in.close();
        }
        return out;
    }
}
