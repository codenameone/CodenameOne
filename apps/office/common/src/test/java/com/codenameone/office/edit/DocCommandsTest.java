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

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// The document's commands, held to the reference word processor's command catalog.
@CodenameOneTest
public class DocCommandsTest {
    static final class Doc {
        final PartEditors.DocEditor editor;
        final CommandSet set;
        final DocumentView view;
        final List<String> inserted = new ArrayList<String>();
        final List<com.codename1.ui.Component> built;

        Doc() throws Exception {
            editor = (PartEditors.DocEditor) PartEditors.open(PartKind.DOCUMENT, PartKind.DOCUMENT.empty());
            ToolStrips s = new ToolStrips(editor);
            built = s.build(() -> editor.undo(), () -> editor.redo(), k -> inserted.add(k.name()));
            set = s.getCommands();
            com.codenameone.office.commands.HostCommands.register(set, PartKind.DOCUMENT, new RecordingHost(inserted));
            view = editor.getView();
            Paragraph first = (Paragraph) view.getModel().getBlock(0);
            view.setCaret(new TextPosition(first.id, 0));
        }

        String run(String id, String arg) {
            assertNotNull(set.get(id), id);
            return set.run(id, arg);
        }
    }

    /// Every question a command asks is answered here; a message nobody expected fails the test
    /// rather than leaving a modal dialog up forever.
    @org.junit.jupiter.api.BeforeEach
    public void answerer() {
        Ask.setAnswers(new Ask.Answers() {
            @Override
            public String value(String title) {
                return null;
            }

            @Override
            public int choice(String title, String[] labels) {
                return -1;
            }

            @Override
            public void told(String title, String text) {
                throw new AssertionError("unexpected message: " + title + ": " + text);
            }
        });
    }

    /// Something a test runs on the event dispatch thread.
    interface EdtBody {
        void run() throws Exception;
    }

    /// Runs a test's body on the event dispatch thread, where the editor's listeners also run,
    /// and rethrows what it threw.
    static void onEdt(EdtBody body) throws Throwable {
        final Throwable[] failed = new Throwable[1];
        com.codename1.ui.CN.callSeriallyAndWait(() -> {
            try {
                body.run();
            } catch (Throwable t) {
                failed[0] = t;
            }
        });
        if (failed[0] != null) {
            throw failed[0];
        }
    }

    /// The most `todo` rows the parity table may hold.
    static final int TODO_CEILING = 0;

    @AfterEach
    public void reset() {
        Ask.setAnswers(null);
    }

    /// The document toolbar offers all four alignments; right alignment is the margin and is
    /// separate from the reading direction, so it leaves a paragraph left to right.
    @Test
    public void toolbarAlignsRightAndJustifies() throws Throwable {
        java.util.List<String> row = java.util.Arrays.asList(ToolStrips.DOC_ESSENTIALS);
        assertTrue(row.contains("para.alignRight"), "right align on the toolbar");
        assertTrue(row.contains("para.justify"), "justify on the toolbar");
        DocCommandsTest.onEdt(() -> {
            Doc d = new Doc();
            d.run("para.alignRight", null);
            Paragraph p = (Paragraph) d.view.getModel().getBlock(0);
            assertEquals(Paragraph.RIGHT, p.align);
            assertTrue(!d.view.isRightToLeftAtCaret(), "right align is not right to left");
            assertTrue(d.set.get("para.alignRight").isOn(), "button shows checked");
            d.run("para.justify", null);
            assertEquals(Paragraph.JUSTIFY, ((Paragraph) d.view.getModel().getBlock(0)).align);
        });
    }

    /// A double tap on a page's top margin edits its header in place; the close command leaves.
    @Test
    public void headerModeEditsInPlace() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            Doc d = new Doc();
            assertTrue(!d.set.get("insert.closeHeader").isEnabled(), "nothing to close yet");
            d.view.editHeaderFooter(0, true);
            assertTrue(d.view.isEditingHeaderFooter());
            d.view.typeText("Acme");
            List<com.codename1.wordprocessing.Block> h = d.view.getModel().getDocument().headerFooters().header;
            assertEquals("Acme", ((com.codename1.wordprocessing.Paragraph) h.get(h.size() - 1)).text.plainText());
            d.set.run("insert.closeHeader", null);
            assertTrue(!d.view.isEditingHeaderFooter());
        });
    }

    /// Inserting a table puts the caret in its first cell, ready to type; it went below the
    /// table, so the first thing typed missed it.
    @Test
    public void anInsertedTableTakesTheCaret() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            Doc d = new Doc();
            DocInserts.table(d.view, 2, 2);
            d.view.typeText("x");
            com.codename1.wordprocessing.Table t = null;
            for (com.codename1.wordprocessing.Block b : d.view.getModel().getDocument().blocks) {
                if (b instanceof com.codename1.wordprocessing.Table) {
                    t = (com.codename1.wordprocessing.Table) b;
                }
            }
            assertTrue(t != null, "a table was inserted");
            assertEquals("x", t.cellText(0, 0), "typing went into the first cell");
        });
    }

    /// Versions, recovery, templates, advanced find, AutoSave and the dialogs over existing
    /// commands all change the document or the setting they name.
    @Test
    public void fileExtrasWork() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            Doc d = new Doc();
            com.codename1.wordprocessing.DocumentModel m = d.view.getModel();
            com.codename1.wordprocessing.Paragraph p = (com.codename1.wordprocessing.Paragraph) m.getBlock(0);
            m.replaceParagraph(p.withText(com.codename1.wordprocessing.RichText.of("Cat scatter cat")));
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("file.versions", "save first"));
            p = (com.codename1.wordprocessing.Paragraph) m.getBlock(0);
            m.replaceParagraph(p.withText(com.codename1.wordprocessing.RichText.of("Changed")));
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("file.saveTemplate", "fil-letter"));
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("file.versions", "restore 1"));
            org.junit.jupiter.api.Assertions.assertEquals("Cat scatter cat",
                    ((com.codename1.wordprocessing.Paragraph) m.getBlock(0)).text.plainText());
            org.junit.jupiter.api.Assertions.assertNotNull(d.set.run("file.versions", "restore 9"));
            d.view.setCaret(new com.codename1.wordprocessing.TextPosition(((com.codename1.wordprocessing.Paragraph) m.getBlock(0)).id, 1));
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("edit.advancedFind", "word:cat"));
            org.junit.jupiter.api.Assertions.assertEquals(12, d.view.getSelection()[0].offset);
            org.junit.jupiter.api.Assertions.assertNotNull(d.set.run("edit.advancedFind", "case:word:Dog"));
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("file.newFromTemplate", "fil-letter"));
            org.junit.jupiter.api.Assertions.assertEquals("Changed",
                    ((com.codename1.wordprocessing.Paragraph) m.getBlock(0)).text.plainText());
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("tools.templates", "delete fil-letter"));
            org.junit.jupiter.api.Assertions.assertNotNull(d.set.run("file.newFromTemplate", "fil-letter"));
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("file.recover", "yes"));
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("file.options", "autosave off"));
            org.junit.jupiter.api.Assertions.assertFalse(d.set.get("file.autosave").isOn());
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("file.autosave", "on"));
            org.junit.jupiter.api.Assertions.assertTrue(d.set.get("file.autosave").isOn());
            d.view.selectAll();
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("format.textEffects", "shadow"));
            org.junit.jupiter.api.Assertions.assertTrue(d.set.get("format.shadow").isOn());
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("format.fontDialog", "18 bold"));
            org.junit.jupiter.api.Assertions.assertTrue(d.set.get("format.bold").isOn());
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("list.define", "number a 3"));
            p = (com.codename1.wordprocessing.Paragraph) m.getBlock(0);
            org.junit.jupiter.api.Assertions.assertEquals(3, p.listStart);
            org.junit.jupiter.api.Assertions.assertEquals("lowerLetter", p.listFormat);
            org.junit.jupiter.api.Assertions.assertNotNull(d.set.run("edit.pasteSpecial", "bogus"));
            org.junit.jupiter.api.Assertions.assertNotNull(d.set.run("edit.clipboardPane", "99"));
        });
    }

    /// Compare and combine read the other version from a file and mark its differences as
    /// tracked changes; combine also keeps both sets of comments.
    @Test
    public void compareAndCombineMarkTheOtherVersion() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            Doc d = new Doc();
            com.codename1.wordprocessing.DocumentModel m = d.view.getModel();
            com.codename1.wordprocessing.Paragraph p = (com.codename1.wordprocessing.Paragraph) m.getBlock(0);
            m.replaceParagraph(p.withText(com.codename1.wordprocessing.RichText.of("The quick fox")));
            com.codename1.wordprocessing.Document other = m.getDocument().withBlock(0,
                    p.withText(com.codename1.wordprocessing.RichText.of("The slow fox")));
            String path = com.codename1.io.FileSystemStorage.getInstance().getAppHomePath() + "compare-other.cn1doc";
            java.io.OutputStream out = com.codename1.io.FileSystemStorage.getInstance().openOutputStream(path);
            other.write(out, com.codename1.wordprocessing.Document.Format.NATIVE);
            out.close();
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("review.compare", path));
            org.junit.jupiter.api.Assertions.assertEquals("The quick slow fox",
                    ((com.codename1.wordprocessing.Paragraph) m.getBlock(0)).text.plainText());
            org.junit.jupiter.api.Assertions.assertFalse(m.getRevisions().isEmpty());
            m.undo();
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("review.combine", path));
            org.junit.jupiter.api.Assertions.assertFalse(m.getRevisions().isEmpty());
            org.junit.jupiter.api.Assertions.assertNotNull(d.set.run("review.compare", "nothing.xyz"));
        });
    }

    /// Citations, captions, index and authority entries insert, and their tables build.
    @Test
    public void referencesBuildTheirTables() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            Doc d = new Doc();
            com.codename1.wordprocessing.DocumentModel m = d.view.getModel();
            com.codename1.wordprocessing.Paragraph p = (com.codename1.wordprocessing.Paragraph) m.getBlock(0);
            m.replaceParagraph(p.withText(com.codename1.wordprocessing.RichText.of("Sorting is old")));
            d.view.setCaret(new com.codename1.wordprocessing.TextPosition(p.id, 7));
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("references.citation", "Knuth; Sorting; 1968"));
            org.junit.jupiter.api.Assertions.assertEquals(1, m.getDocument().sources.size());
            org.junit.jupiter.api.Assertions.assertTrue(
                    ((com.codename1.wordprocessing.Paragraph) m.getBlock(0)).text.displayText().indexOf("(Knuth, 1968)") > 0);
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("references.citationStyle", "IEEE"));
            org.junit.jupiter.api.Assertions.assertTrue(
                    ((com.codename1.wordprocessing.Paragraph) m.getBlock(0)).text.displayText().indexOf("[1]") > 0);
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("references.markEntry", "sorting"));
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("references.markCitation", "Brown v. Board"));
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("references.caption", "Figure: A tree"));
            d.set.run("references.index", null);
            d.set.run("references.tableOfFigures", null);
            d.set.run("references.tableOfAuthorities", null);
            d.set.run("references.bibliography", null);
            com.codename1.wordprocessing.Document doc = m.getDocument();
            org.junit.jupiter.api.Assertions.assertTrue(com.codename1.wordprocessing.DocumentReferences.has(doc,
                    com.codename1.wordprocessing.DocumentReferences.INDEX));
            org.junit.jupiter.api.Assertions.assertTrue(com.codename1.wordprocessing.DocumentReferences.has(doc,
                    com.codename1.wordprocessing.DocumentReferences.TABLE_OF_FIGURES));
            org.junit.jupiter.api.Assertions.assertTrue(com.codename1.wordprocessing.DocumentReferences.has(doc,
                    com.codename1.wordprocessing.DocumentReferences.TABLE_OF_AUTHORITIES));
            org.junit.jupiter.api.Assertions.assertTrue(com.codename1.wordprocessing.DocumentReferences.has(doc,
                    com.codename1.wordprocessing.DocumentReferences.BIBLIOGRAPHY));
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("review.restrict", "readOnly"));
            org.junit.jupiter.api.Assertions.assertEquals("readOnly", m.getDocument().protection);
            org.junit.jupiter.api.Assertions.assertFalse(d.view.isEditable());
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("review.restrict", "none"));
            org.junit.jupiter.api.Assertions.assertEquals(2, DocReview.synonyms("Big").length > 0 ? 2 : 0);
            org.junit.jupiter.api.Assertions.assertEquals("Large", DocReview.synonyms("Big")[0]);
        });
    }

    /// Table formula fields add up the numbers beside their cell, as Word's do.
    @Test
    public void tableFormulasComputeAboveAndLeft() {
        com.codename1.wordprocessing.Table t = com.codename1.wordprocessing.Table.ofText("t",
                new String[][] {{"1", "2", ""}, {"3", "x", ""}, {"", "", ""}});
        assertEquals("4", DocTables.evaluate("=SUM(ABOVE)", t, 2, 0));
        assertEquals("3", DocTables.evaluate("=SUM(LEFT)", t, 0, 2));
        assertEquals("2", DocTables.evaluate("=AVERAGE(ABOVE)", t, 2, 0));
        assertEquals("1", DocTables.evaluate("=COUNT(ABOVE)", t, 2, 1));
        assertEquals("7", DocTables.evaluate("=7", t, 0, 0));
        assertEquals(null, DocTables.evaluate("=SUM(A1:B2)", t, 0, 0));
    }

    /// Reads `word-parity.txt`: catalog id, then `yes`, `todo` or `n/a: why`.
    static Map<String, String> parity() throws Exception {
        Map<String, String> out = new LinkedHashMap<String, String>();
        InputStream in = DocCommandsTest.class.getResourceAsStream("/word-parity.txt");
        assertNotNull(in, "word-parity.txt");
        BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String line;
        while ((line = r.readLine()) != null) {
            if (line.trim().length() == 0 || line.startsWith("#")) {
                continue;
            }
            int tab = line.indexOf('\t');
            out.put(line.substring(0, tab), line.substring(tab + 1).trim());
        }
        return out;
    }

    @Test
    public void everyCatalogCommandIsAccountedFor() throws Throwable {
        DocCommandsTest.onEdt(this::everyCatalogCommandIsAccountedForOnEdt);
    }

    private void everyCatalogCommandIsAccountedForOnEdt() throws Exception {
        Doc d = new Doc();
        Map<String, String> table = parity();
        List<String> wrong = new ArrayList<String>();
        int yes = 0;
        int na = 0;
        int todo = 0;
        for (Map.Entry<String, String> e : table.entrySet()) {
            boolean registered = d.set.get(e.getKey()) != null;
            String s = e.getValue();
            if ("yes".equals(s)) {
                yes++;
                if (!registered) {
                    wrong.add(e.getKey() + " is marked yes but not registered");
                }
            } else if (s.startsWith("n/a: ") && s.length() > 8) {
                na++;
                if (registered) {
                    wrong.add(e.getKey() + " is registered but marked n/a");
                }
            } else if ("todo".equals(s)) {
                todo++;
                if (registered) {
                    wrong.add(e.getKey() + " is registered; mark it yes");
                }
            } else {
                wrong.add(e.getKey() + ": unknown status " + s);
            }
        }
        System.out.println("word parity: " + yes + " yes, " + na + " n/a, " + todo + " todo of " + table.size());
        if (!wrong.isEmpty()) {
            fail(String.join("\n", wrong));
        }
        // a ratchet: lower it as rows are implemented; parity is reached when it is zero
        assertTrue(todo <= TODO_CEILING, todo + " rows are still todo; the ceiling is " + TODO_CEILING);
    }

    /// Line edges, soft breaks, Alt+X, F8 and Shift+F5 act on the text as the keys do.
    @Test
    public void navigateCommandsBreakConvertExtendAndGoBack() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            Doc d = new Doc();
            d.run("text.insert", "Ab cd. Ef");
            d.run("caret.home", null);
            assertEquals(0, d.view.getCaret().offset);
            d.run("caret.end", null);
            assertEquals(9, d.view.getCaret().offset);
            d.run("caret.pageDown", null);
            assertEquals(9, d.view.getCaret().offset, "a one page document's end");
            d.run("caret.pageUp", null);
            assertEquals(0, d.view.getCaret().offset);
            d.run("caret.docEnd", null);
            d.run("text.lineBreak", null);
            d.run("text.insert", "U+00e9");
            d.run("text.toggleUnicode", null);
            Paragraph p = (Paragraph) d.view.getModel().getBlock(0);
            assertEquals("Ab cd. Ef\n\u00e9", p.text.plainText());
            d.run("text.toggleUnicode", null);
            assertEquals("Ab cd. Ef\n00E9", p(d).text.plainText());
            d.view.setCaret(new TextPosition(p(d).id, 1));
            d.run("select.extend", null);
            TextPosition[] sel = d.view.getSelection();
            assertEquals(0, Math.min(sel[0].offset, sel[1].offset));
            assertEquals(2, Math.max(sel[0].offset, sel[1].offset));
            d.run("select.extend", null);
            sel = d.view.getSelection();
            assertEquals(6, Math.max(sel[0].offset, sel[1].offset), "the sentence");
            d.run("select.extend", null);
            sel = d.view.getSelection();
            assertEquals(14, Math.max(sel[0].offset, sel[1].offset), "the paragraph");
            d.view.setCaret(new TextPosition(p(d).id, 3));
            d.run("edit.goBack", null);
            assertEquals(11, d.view.getCaret().offset, "where the last edit began");
            boolean grid = d.view.isShowGridlines();
            d.run("view.gridlines", null);
            assertEquals(!grid, d.view.isShowGridlines());
        });
    }

    private static Paragraph p(Doc d) {
        return (Paragraph) d.view.getModel().getBlock(0);
    }

    /// The keyboard's verbs as commands move, delete and select exactly as the keys do.
    @Test
    public void caretCommandsMoveDeleteAndSelectByWord() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            Doc d = new Doc();
            assertEquals(null, d.run("text.insert", "Hello big world. Next one"));
            d.run("caret.docStart", null);
            d.run("caret.wordRight", null);
            assertEquals(6, d.view.getCaret().offset, "after Hello and its space");
            d.run("select.word", null);
            TextPosition[] sel = d.view.getSelection();
            assertEquals(6, sel[0].offset);
            assertEquals(9, sel[1].offset);
            d.run("caret.docEnd", null);
            d.run("text.deleteWordBack", null);
            Paragraph p = (Paragraph) d.view.getModel().getBlock(0);
            assertEquals("Hello big world. Next ", p.text.plainText());
            d.run("caret.wordLeft", null);
            d.run("select.sentence", null);
            sel = d.view.getSelection();
            assertEquals("Next ", p.text.plainText().substring(sel[0].offset, sel[1].offset));
            d.run("caret.docStart", null);
            d.run("text.newParagraph", null);
            assertEquals(2, DocWalk.paragraphs(d.view.getModel().getDocument()).size());
            d.run("caret.paraDown", null);
            d.run("select.paragraph", null);
            sel = d.view.getSelection();
            assertEquals(0, sel[0].offset);
        });
    }

    @Test
    public void formattingCommandsChangeTheModel() throws Throwable {
        DocCommandsTest.onEdt(this::formattingCommandsChangeTheModelOnEdt);
    }

    private void formattingCommandsChangeTheModelOnEdt() throws Exception {
        Doc d = new Doc();
        d.view.typeText("Hello world");
        d.view.selectAll();
        assertEquals(null, d.run("format.bold", null));
        assertTrue(d.view.getStyleAtCaret().bold || styleOfFirst(d).bold);
        assertEquals(null, d.run("format.size", "18"));
        assertEquals(18f, styleOfFirst(d).size, 0.01f);
        assertEquals(null, d.run("para.alignCenter", null));
        assertEquals(Paragraph.CENTER, d.view.getParagraphAtCaret().align);
        assertEquals(null, d.run("para.bullets", null));
        assertEquals(Paragraph.BULLET, d.view.getParagraphAtCaret().list);
    }

    @Test
    public void replaceAllIsOneUndoStep() throws Throwable {
        DocCommandsTest.onEdt(this::replaceAllIsOneUndoStepOnEdt);
    }

    private void replaceAllIsOneUndoStepOnEdt() throws Exception {
        Doc d = new Doc();
        d.view.typeText("cat and cat");
        assertEquals(null, d.run("edit.replaceAll", "cat=>dog"));
        assertEquals("dog and dog", d.view.getParagraphAtCaret().text.plainText());
        assertTrue(d.editor.undo());
        assertEquals("cat and cat", d.view.getParagraphAtCaret().text.plainText());
    }

    @Test
    public void layoutCommandsChangeThePage() throws Throwable {
        DocCommandsTest.onEdt(this::layoutCommandsChangeThePageOnEdt);
    }

    private void layoutCommandsChangeThePageOnEdt() throws Exception {
        Doc d = new Doc();
        float w = doc(d).page.width;
        assertEquals(null, d.run("layout.orientation", "landscape"));
        assertTrue(doc(d).page.width > doc(d).page.height);
        assertEquals(null, d.run("layout.columns", "2"));
        assertEquals(2, doc(d).page.columns);
        assertEquals(null, d.run("layout.margins", "36"));
        assertEquals(36f, doc(d).page.left, 0.01f);
        assertTrue(w > 0);
        assertEquals(null, d.run("references.footnoteNumbering", "i 3 section"));
        assertEquals(new com.codename1.wordprocessing.NoteNumbering(1, 1, 3, 0), doc(d).page.footnoteNumbering());
        assertEquals(null, d.run("references.endnoteNumbering", "A page"));
        assertEquals(4, doc(d).page.endnoteNumbering().format);
        assertEquals(2, doc(d).page.endnoteNumbering().restart);
        assertTrue(d.run("references.endnoteNumbering", "q") != null);
        assertEquals(null, d.run("references.footnoteNumbering", "1 page beneath"));
        assertEquals(1, doc(d).page.footnoteNumbering().position);
        assertEquals(null, d.run("references.endnoteNumbering", "A section-end"));
        assertEquals(2, doc(d).page.endnoteNumbering().position);
    }

    @Test
    public void insertAndReferences() throws Throwable {
        DocCommandsTest.onEdt(this::insertAndReferencesOnEdt);
    }

    private void insertAndReferencesOnEdt() throws Exception {
        Doc d = new Doc();
        d.view.typeText("Title");
        assertEquals(null, d.run("para.heading1", null));
        assertEquals(null, d.run("insert.footer", "Confidential"));
        assertEquals(1, doc(d).footer.size());
        assertEquals(null, d.run("insert.table", "2x3"));
        boolean table = false;
        for (com.codename1.wordprocessing.Block b : doc(d).blocks) {
            table |= b instanceof com.codename1.wordprocessing.Table;
        }
        assertTrue(table);
        d.view.setCaret(new TextPosition(((Paragraph) doc(d).blocks.get(0)).id, 0));
        assertEquals(null, d.run("references.toc", null));
        assertTrue(((Paragraph) doc(d).blocks.get(0)).style.startsWith("TOC"), "a table of contents went in");
        assertEquals(null, d.run("references.footnote", "A note"));
        final String[] told = new String[1];
        Ask.setAnswers(new Ask.Answers() {
            @Override
            public String value(String title) {
                return null;
            }

            @Override
            public int choice(String title, String[] labels) {
                return 0;
            }

            @Override
            public void told(String title, String text) {
                told[0] = text;
            }
        });
        assertEquals(null, d.run("review.wordCount", null));
        assertTrue(told[0] != null && told[0].contains("Words: "), String.valueOf(told[0]));
    }

    @Test
    public void trackChangesToggles() throws Throwable {
        DocCommandsTest.onEdt(this::trackChangesTogglesOnEdt);
    }

    private void trackChangesTogglesOnEdt() throws Exception {
        Doc d = new Doc();
        assertEquals(null, d.run("review.trackChanges", null));
        assertTrue(doc(d).trackChanges);
        d.view.typeText("new");
        assertEquals(null, d.run("review.acceptAll", null));
        assertTrue(d.editor.getView().getModel().getRevisions().isEmpty());
    }

    @Test
    public void tellMeFindsCommands() throws Throwable {
        DocCommandsTest.onEdt(this::tellMeFindsCommandsOnEdt);
    }

    private void tellMeFindsCommandsOnEdt() throws Exception {
        Doc d = new Doc();
        List<OfficeCommand> found = d.set.search("page break");
        assertTrue(!found.isEmpty() && "insert.pageBreak".equals(found.get(0).getId()), found.toString());
    }

    @Test
    public void dumpRegistered() throws Throwable {
        DocCommandsTest.onEdt(this::dumpRegisteredOnEdt);
    }

    private void dumpRegisteredOnEdt() throws Exception {
        Doc d = new Doc();
        StringBuilder sb = new StringBuilder();
        for (OfficeCommand c : d.set.all()) {
            sb.append(c.getId()).append('\n');
        }
        java.nio.file.Files.write(java.nio.file.Paths.get("target/registered-doc-commands.txt"),
                sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static com.codename1.wordprocessing.TextStyle styleOfFirst(Doc d) {
        Paragraph p = (Paragraph) doc(d).blocks.get(0);
        return p.text.styleAt(0);
    }

    /// Page color, page borders and the page number format set the document's page.
    @Test
    public void designCommandsSetThePage() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            Doc d = new Doc();
            assertEquals(null, d.run("design.pageColor", "#fff2cc"));
            assertEquals(0xfff2cc, doc(d).page.pageColor);
            assertEquals(null, d.run("design.pageBorders", "2, #1f4e79"));
            assertEquals(0x1f4e79, doc(d).page.borderColor);
            assertEquals(null, d.run("layout.pageNumberFormat", "i 3"));
            assertEquals(1, doc(d).page.numberFormat);
            assertEquals(3, doc(d).page.numberStart);
            assertEquals(null, d.run("design.pageColor", "none"));
            assertEquals(-1, doc(d).page.pageColor);
            assertTrue(d.run("design.pageBorders", "wide") != null);
        });
    }

    /// A column break splits the paragraph and starts the second half in the next column.
    @Test
    public void columnBreakSplitsIntoTheNextColumn() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            Doc d = new Doc();
            d.view.getModel().setDocument(new com.codename1.wordprocessing.Document(
                    java.util.Collections.<com.codename1.wordprocessing.Block>singletonList(
                            new Paragraph("cb", com.codename1.wordprocessing.RichText.of("Left Right"))),
                    com.codename1.wordprocessing.PageSpec.A4.withColumns(2, 36), "c", 10));
            d.view.setCaret(new TextPosition("cb", 5));
            assertEquals(null, d.run("text.columnBreak", null));
            assertEquals(2, doc(d).blocks.size());
            Paragraph second = (Paragraph) doc(d).blocks.get(1);
            assertTrue(second.columnBreak);
            assertTrue(!((Paragraph) doc(d).blocks.get(0)).columnBreak);
        });
    }

    /// Header and footer distance and line numbers set the document's page.
    @Test
    public void positionAndLineNumbersSetThePage() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            Doc d = new Doc();
            assertEquals(null, d.run("hf.position", "12, 14"));
            assertEquals(12f, doc(d).page.headerDistance, 0.01f);
            assertEquals(14f, doc(d).page.footerDistance, 0.01f);
            assertEquals(null, d.run("hf.position", "auto"));
            assertEquals(-1f, doc(d).page.headerDistance, 0.01f);
            assertTrue(d.run("hf.position", "far") != null);
            assertEquals(null, d.run("layout.lineNumbers", "5"));
            assertEquals(5, doc(d).page.lineNumbers);
            assertEquals(null, d.run("layout.lineNumbers", "none"));
            assertEquals(0, doc(d).page.lineNumbers);
            assertTrue(d.run("layout.lineNumbers", "-3") != null);
        });
    }

    /// Phonetic guides and enclosures format the selection; Asian typography, the grid and
    /// hyphenation set the page.
    @Test
    public void asianLayoutCommands() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            Doc d = new Doc();
            d.view.selectAll();
            assertEquals(null, d.run("format.phonetic", "kan"));
            assertEquals(null, d.run("format.enclose", "circle"));
            assertTrue(d.run("format.enclose", "star") != null);
            assertEquals(null, d.run("para.asianTypography", "compress on"));
            assertEquals(null, d.run("layout.hyphenation", "automatic"));
            assertEquals(null, d.run("layout.documentGrid", "36 40"));
            assertTrue(d.run("layout.documentGrid", "lots") != null);
            com.codename1.wordprocessing.PageSpec p = doc(d).page;
            assertEquals(36, p.linesPerPage);
            assertEquals(40, p.charsPerLine);
            assertTrue(p.has(com.codename1.wordprocessing.PageSpec.HYPHENATE));
            assertTrue(p.has(com.codename1.wordprocessing.PageSpec.COMPRESS_PUNCTUATION));
            assertEquals(null, d.run("layout.hyphenation", "none"));
            assertTrue(!doc(d).page.has(com.codename1.wordprocessing.PageSpec.HYPHENATE));
        });
    }

    @Test
    public void tableDrawingToolsAndCustomStyles() throws Throwable {
        onEdt(() -> {
            Doc d = new Doc();
            assertEquals(null, d.run("insert.table", "2x3"));
            int at = -1;
            for (int i = 0; i < doc(d).blocks.size(); i++) {
                if (doc(d).blocks.get(i) instanceof com.codename1.wordprocessing.Table) {
                    at = i;
                }
            }
            final int block = at;
            java.util.function.Supplier<com.codename1.wordprocessing.Table> t =
                    () -> (com.codename1.wordprocessing.Table) doc(d).blocks.get(block);
            Paragraph cell = (Paragraph) t.get().cell(0, 0).get(0);
            d.view.setCaret(new TextPosition(cell.id, 0));
            assertEquals(null, d.run("table.rtl", "on"));
            assertTrue(t.get().rtl());
            assertEquals(null, d.run("table.textDirection", "down"));
            assertEquals(com.codename1.wordprocessing.Table.CellFormat.TOP_TO_BOTTOM,
                    t.get().cellFormat(0, 0).textDirection);
            assertEquals(null, d.run("layout.textDirection", "up"));
            assertEquals(com.codename1.wordprocessing.Table.CellFormat.BOTTOM_TO_TOP,
                    t.get().cellFormat(0, 0).textDirection);
            assertTrue(d.run("table.textDirection", "sideways") != null);
            assertEquals(null, d.run("layout.textDirection", "horizontal"));
            assertEquals(com.codename1.wordprocessing.Table.CellFormat.HORIZONTAL,
                    t.get().cellFormat(0, 0).textDirection);
            assertEquals(null, d.run("layout.sectionRtl", "on"));
            assertTrue(doc(d).page.has(com.codename1.wordprocessing.PageSpec.RTL));
            assertEquals(null, d.run("layout.sectionRtl", "off"));
            assertTrue(!doc(d).page.has(com.codename1.wordprocessing.PageSpec.RTL));
            assertEquals(null, d.run("table.borderPainter", "1.5 ff0000"));
            assertEquals(0xff0000, t.get().cellFormat(0, 0).borderColor);
            assertTrue(d.run("table.borderPainter", "wide") != null);
            assertEquals(null, d.run("table.newStyle", "Ledger 112233 aabbcc -"));
            assertEquals("Ledger", t.get().style());
            assertEquals(0x112233, t.get().styleFill(0, 1));
            assertEquals(null, d.run("table.modifyStyle", "445566"));
            assertEquals(0x445566, t.get().customStyleColors()[0]);
            assertEquals(0xaabbcc, t.get().customStyleColors()[1]);
            assertEquals(null, d.run("table.deleteStyle", ""));
            assertEquals("", t.get().style());
            assertTrue(d.run("table.modifyStyle", "445566") != null);
            int cols = t.get().columns();
            assertEquals(null, d.run("table.eraser", "right"));
            assertEquals(2, t.get().span(0, 0).columns);
            assertEquals(null, d.run("table.draw", "vertical"));
            assertEquals(cols, t.get().columns(), "drawing through a merged cell splits it");
            assertEquals(null, d.run("table.draw", "vertical"));
            assertEquals(cols + 1, t.get().columns(), "drawing through a single cell adds a column");
            assertEquals(2, t.get().span(1, 0).columns);
            assertTrue(d.run("table.eraser", "down") != null, "cells of different widths stay apart");
            d.view.setCaret(new TextPosition(((Paragraph) t.get().cell(0, cols).get(0)).id, 0));
            assertEquals(null, d.run("table.eraser", "down"));
            assertEquals(2, t.get().span(0, cols).rows);
        });
    }

    private static com.codename1.wordprocessing.Document doc(Doc d) {
        return d.view.getModel().getDocument();
    }

    private static List<com.codename1.wordprocessing.Picture> drawings(Doc d) {
        List<com.codename1.wordprocessing.Picture> out = new ArrayList<com.codename1.wordprocessing.Picture>();
        for (Paragraph p : DocWalk.paragraphs(d.view.getModel().getDocument())) {
            for (int i = 0; i < p.text.length(); i++) {
                if (p.text.objectAt(i) instanceof com.codename1.wordprocessing.Picture
                        && ((com.codename1.wordprocessing.Picture) p.text.objectAt(i)).shape != null) {
                    out.add((com.codename1.wordprocessing.Picture) p.text.objectAt(i));
                }
            }
        }
        return out;
    }

    private static com.codename1.wordprocessing.DrawingGraphic graphic(Doc d, String kind) {
        for (com.codename1.wordprocessing.Picture p : drawings(d)) {
            if (p.shape.graphic != null && kind.equals(p.shape.graphic.kind)) {
                return p.shape.graphic;
            }
        }
        return null;
    }

    /// SmartArt and charts insert as drawings whose outline and data stay editable; ink drawn on
    /// the page becomes an ink drawing that erases, converts to shapes and hides.
    @Test
    public void smartArtChartsAndInk() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            Doc d = new Doc();
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("insert.smartArt", "Process"));
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("smartArt.addShape", "Four"));
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("smartArt.demote", "4"));
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("smartArt.layout", "Cycle"));
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("smartArt.colors", "Green"));
            com.codename1.wordprocessing.DrawingGraphic s = graphic(d, "smartart");
            assertEquals("Step one\nStep two\nStep three\n\tFour", s.body);
            assertEquals("cycle", s.style);
            assertEquals(2, s.color);
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("smartArt.promote", "4"));
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("smartArt.textPane", "A; >B; C"));
            assertEquals("A\n\tB\nC", graphic(d, "smartart").body);
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("smartArt.editShape", "2 Beta"));
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("smartArt.removeShape", "1"));
            assertEquals("Beta\nC", graphic(d, "smartart").body);
            org.junit.jupiter.api.Assertions.assertNotNull(d.set.run("smartArt.removeShape", "9"));
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("smartArt.textPane", "A; >B; C"));
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("smartArt.reset", null));
            assertEquals(1, graphic(d, "smartart").color);

            org.junit.jupiter.api.Assertions.assertNull(d.set.run("insert.chart", "Pie"));
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("chart.type", "Bar"));
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("chart.editData", ", X; a, 3; b, 4"));
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("chart.title", "Hello"));
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("chart.legend", "off"));
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("chart.dataLabels", "on"));
            com.codename1.wordprocessing.DrawingGraphic c = graphic(d, "chart");
            assertEquals("bar", c.style);
            assertEquals("\tX\na\t3\nb\t4", c.body);
            assertEquals("Hello", c.title);
            assertEquals(com.codename1.wordprocessing.DrawingGraphic.LABELS, c.flags);

            d.set.run("draw.pen", null);
            org.junit.jupiter.api.Assertions.assertTrue(d.view.isInking());
            DocGraphics g = new DocGraphics(d.view);
            g.stroke(0, new float[] {100, 90, 150, 90, 200, 90, 200, 120, 200, 150, 150, 150, 100, 150,
                100, 120, 100, 91});
            // the view lays out again on its own once it is on a form; here a markup switch does it
            d.view.setMarkup(DocumentView.MARKUP_SIMPLE);
            d.view.setMarkup(DocumentView.MARKUP_ALL);
            g.stroke(0, new float[] {110, 100, 130, 110, 140, 104});
            assertEquals(2, graphic(d, "ink").strokes().size());
            d.view.setMarkup(DocumentView.MARKUP_SIMPLE);
            d.view.setMarkup(DocumentView.MARKUP_ALL);
            g.erase(0, new float[] {130, 107});
            assertEquals(1, graphic(d, "ink").strokes().size(), "the eraser took the scribble");
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("draw.inkToShape", null));
            assertEquals(0, graphic(d, "ink").strokes().size());
            boolean rect = false;
            for (com.codename1.wordprocessing.Picture p : drawings(d)) {
                rect |= p.shape.graphic == null && "rect".equals(p.shape.geometry);
            }
            org.junit.jupiter.api.Assertions.assertTrue(rect, "the drawn rectangle became a shape");
            d.set.run("review.hideInk", null);
            org.junit.jupiter.api.Assertions.assertTrue(d.view.isInkHidden());
            d.set.run("draw.select", null);
            org.junit.jupiter.api.Assertions.assertFalse(d.view.isInking());

            org.junit.jupiter.api.Assertions.assertNull(d.set.run("arrange.rotation", "30"));
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("arrange.rotate", "right"));
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("shape.textDirection", null));
            boolean turned = false;
            for (com.codename1.wordprocessing.Picture p : drawings(d)) {
                turned |= p.shape.rotation == 120 && p.shape.verticalText;
            }
            org.junit.jupiter.api.Assertions.assertTrue(turned, "a drawing turned and its text vertical");
            assertEquals("A; >B", DocGraphics.toPane("A\n\tB"));
            assertEquals("\tX\na\t3", DocGraphics.fromRows(", X; a, 3"));
        });
    }

    /// The master-document commands: insert a linked sub-document from a file, update it after
    /// the file changes, keep it when the file is gone, list its chapters and unlink it.
    static String writeChapter(String name, String heading) throws Exception {
        java.util.List<com.codename1.wordprocessing.Block> b = new java.util.ArrayList<com.codename1.wordprocessing.Block>();
        b.add(new com.codename1.wordprocessing.Paragraph("h", com.codename1.wordprocessing.RichText.of(heading)).withStyle("Heading1"));
        b.add(new com.codename1.wordprocessing.Paragraph("t", com.codename1.wordprocessing.RichText.of("Text of " + heading)));
        String path = com.codename1.io.FileSystemStorage.getInstance().getAppHomePath() + name;
        java.io.OutputStream out = com.codename1.io.FileSystemStorage.getInstance().openOutputStream(path);
        try {
            new com.codename1.wordprocessing.Document(b, com.codename1.wordprocessing.PageSpec.A4, heading, 10).write(out, com.codename1.wordprocessing.Document.Format.ODT);
        } finally {
            out.close();
        }
        return path;
    }

    @Test
    public void subDocumentCommandsLinkUpdateAndUnlink() throws Throwable {
        onEdt(() -> {
            Doc d = new Doc();
            org.junit.jupiter.api.Assertions.assertFalse(d.set.get("subDocument.update").isEnabled());
            String path = writeChapter("sd-chapter1.odt", "Chapter One");
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("insert.subDocument", path));
            com.codename1.wordprocessing.Document doc = d.view.getModel().getDocument();
            java.util.List<com.codename1.wordprocessing.SubDocuments.Link> links = com.codename1.wordprocessing.SubDocuments.list(doc);
            assertEquals(1, links.size());
            assertTrue(doc.plainText().indexOf("Chapter One") >= 0, doc.plainText());
            assertTrue(d.set.get("subDocument.update").isEnabled());
            // the file changes; update shows it
            writeChapter("sd-chapter1.odt", "Chapter Renamed");
            String inside = doc.blocks.get(links.get(0).start + 1).id();
            d.view.setCaret(new com.codename1.wordprocessing.TextPosition(inside, 0));
            assertTrue(d.set.get("subDocument.unlink").isEnabled());
            assertTrue(d.view.getModel().isProtected(inside));
            DocSubDocuments sd = new DocSubDocuments(d.view);
            org.junit.jupiter.api.Assertions.assertNull(sd.update());
            doc = d.view.getModel().getDocument();
            assertTrue(doc.plainText().indexOf("Chapter Renamed") >= 0, doc.plainText());
            java.util.List<com.codename1.wordprocessing.TextPosition> targets = new java.util.ArrayList<com.codename1.wordprocessing.TextPosition>();
            assertEquals("[sd-chapter1.odt: Chapter Renamed]", sd.chapterLabels(targets).toString());
            // the file is gone: link and content stay
            com.codename1.io.FileSystemStorage.getInstance().delete(path);
            d.view.setCaret(targets.get(0));
            assertTrue(sd.update().indexOf("last content is kept") >= 0);
            doc = d.view.getModel().getDocument();
            assertEquals(1, com.codename1.wordprocessing.SubDocuments.list(doc).size());
            assertTrue(doc.plainText().indexOf("Chapter Renamed") >= 0);
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("subDocument.unlink", null));
            doc = d.view.getModel().getDocument();
            assertEquals(0, com.codename1.wordprocessing.SubDocuments.list(doc).size());
            org.junit.jupiter.api.Assertions.assertFalse(d.view.getModel().isProtected(targets.get(0).paragraphId));
        });
    }

    /// Relative links resolve against the open document, folding every "..", and Open goes
    /// through the app's opener rather than the platform.
    @Test
    public void subDocumentLinksResolveAgainstTheDocumentAndOpenInTheApp() throws Throwable {
        onEdt(() -> {
            Doc d = new Doc();
            DocSubDocuments sd = new DocSubDocuments(d.view);
            d.view.putClientProperty(DocSubDocuments.PATH, "file:///home/me/books/novel.odm");
            assertEquals("file:///home/me/books/ch1.odt", sd.resolve("../ch1.odt"), "beside an OpenDocument file");
            assertEquals("file:///home/me/ch1.odt", sd.resolve("../../ch1.odt"), "a folder up");
            assertEquals("file:///home/me/books/novel.odm/Pictures/a.odt", sd.resolve("Pictures/a.odt"));
            d.view.putClientProperty(DocSubDocuments.PATH, "file:///home/me/books/novel.docx");
            assertEquals("file:///home/me/ch1.docx", sd.resolve("..\\ch1.docx"), "Word resolves against the folder");
            assertEquals("file:///home/me/books/parts/ch2.docx", sd.resolve("./parts/x/../ch2.docx"));
            assertEquals("C:\\docs\\a.docx", sd.resolve("C:\\docs\\a.docx"), "absolute paths as they are");
            String path = writeChapter("sd-open.odt", "Opened");
            org.junit.jupiter.api.Assertions.assertNull(d.set.run("insert.subDocument", path));
            com.codename1.wordprocessing.Document doc = d.view.getModel().getDocument();
            com.codename1.wordprocessing.SubDocuments.Link l = com.codename1.wordprocessing.SubDocuments.list(doc).get(0);
            final java.util.List<String> opened = new java.util.ArrayList<String>();
            d.view.putClientProperty(DocSubDocuments.OPENER, (java.util.function.Function<String, String>) p -> {
                opened.add(p);
                return null;
            });
            org.junit.jupiter.api.Assertions.assertNull(sd.open(l));
            assertEquals("[" + path + "]", opened.toString(), "opened in the app, by its resolved path");
            com.codename1.io.FileSystemStorage.getInstance().delete(path);
        });
    }
}
