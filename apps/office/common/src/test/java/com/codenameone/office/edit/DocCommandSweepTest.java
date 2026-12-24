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
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Note;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.Table;
import com.codename1.wordprocessing.TextPosition;
import com.codename1.wordprocessing.TextStyle;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.OfficeCommand;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.fail;

/// Runs every document command against a document that has something of everything, from several
/// places, and fails on one that throws, or that changes nothing and says nothing from every place.
@CodenameOneTest
public class DocCommandSweepTest {
    /// Commands that only open the platform's file chooser, which a test cannot answer, and the
    /// clipboard commands: on the JavaSE port the clipboard is the machine's own, written later on
    /// the AWT thread, and a test has no business overwriting what the developer copied.
    private static final Set<String> FILE_PICKERS = new HashSet<String>(Arrays.asList(
            // print to the machine's real printer on the JavaSE port: a test never prints
            "file.print", "file.printMarkup",
            // opens the device camera; the words it reads are tested in PageLayoutTest
            "insert.photoText",
            "insert.picture", "insert.textFromFile", "edit.cut", "edit.copy", "edit.paste", "edit.pasteText",
            "edit.pasteMerge", "edit.pasteFormat",
            // read aloud speaks through the machine's own voice on the JavaSE port (macOS `say`): a
            // test never talks, and a hung voice once held the test fork open for half an hour
            "review.readAloud",
            // the command palette is a window over the editor, which would wait here for a person
            "tools.search",
            // compare and combine open the other version through the file chooser; DocCommandsTest
            // runs them on a file given as their argument
            "review.compare", "review.combine",
            // linking a sub-document picks its file; DocCommandsTest links one given as the argument
            "insert.subDocument",
            // offered only to a server's administrator, which the sweep's unsigned app is not;
            // PrivacyPolicyClientTest covers what it decides
            "file.serverSettings", "file.audit", "file.administration",
            // offered only when signed in to a server; AccountDeletionTest covers the deletion
            "file.signOut", "file.deleteAccount",
            // asks the device for a fingerprint, which a test machine has none of; IdentityGateTest
            "file.privacyMode"));

    /// Copying formatting only feeds pasting it, which the sweep runs after a copy.
    /// The ink tools only switch what a drag on the page does, hiding ink only changes what is
    /// painted, and replay plays ink back in a window of its own; DocCommandsTest draws, erases and
    /// hides with them.
    private static final Set<String> STATE_ONLY = new HashSet<String>(Arrays.asList("edit.copyFormat",
            "draw.select", "draw.pen", "draw.pencil", "draw.highlighter", "draw.eraser", "draw.lasso",
            "draw.replay", "review.hideInk", "tools.autocorrect", "view.newWindow",
            // numerals change only how digits are painted, a key binding only what a key runs;
            // DocCustomizeTest checks both
            "view.numeral", "tools.customizeKeyboard",
            // closing the header and footer mode only changes what typing edits; DocCommandsTest
            // enters the mode, types into the header and closes it
            "insert.closeHeader"));

    private final List<String> told = new ArrayList<String>();

    /// What a command needs done first: something to redo, something on the clipboard, a copied format.
    private static void prepare(DocCommandsTest.Doc d, String id) {
        if ("layout.linkToPrevious".equals(id)) {
            // linking needs a section that has a previous one
            DocumentModel m = d.view.getModel();
            m.insertBlock(0, new com.codename1.wordprocessing.SectionBreak(m.newId('s'),
                    com.codename1.wordprocessing.PageSpec.A4, true));
        }
        if ("hf.previous".equals(id) || "hf.next".equals(id)) {
            // stepping between sections needs a second one with a paragraph on each side
            DocumentModel m = d.view.getModel();
            int at = "hf.next".equals(id) ? m.getDocument().blocks.size() : 0;
            m.insertBlock(at, new com.codename1.wordprocessing.SectionBreak(m.newId('s'),
                    com.codename1.wordprocessing.PageSpec.A4, true));
            m.insertBlock(at + ("hf.next".equals(id) ? 1 : 0), new Paragraph(m.newId('p'),
                    com.codename1.wordprocessing.RichText.of("Other section")));
        }
        if ("view.printLayout".equals(id)) {
            d.set.run("view.webLayout", null);
        }
        if ("view.vertical".equals(id)) {
            d.set.run("view.sideToSide", null);
        }
        if ("edit.repeat".equals(id)) {
            d.set.run("format.bold", null);
        }
        if ("edit.redo".equals(id)) {
            DocumentModel m = d.view.getModel();
            Paragraph p = starting(m.getDocument(), "Heading");
            m.insertText(new TextPosition(p.id, 0), "x", TextStyle.DEFAULT);
            m.undo();
        }
        // closing the outline needs it open, expanding a heading needs it collapsed, and
        // left-to-right needs a paragraph that runs right to left
        if ("outline.close".equals(id)) {
            d.set.run("view.outline", null);
        }
        if ("outline.expand".equals(id)) {
            d.set.run("outline.collapse", null);
        }
        if ("para.ltr".equals(id)) {
            d.set.run("para.rtl", null);
        }
        if ("edit.undoTo".equals(id)) {
            // undoing several steps needs them: the sweep answers "2"
            DocumentModel m = d.view.getModel();
            Paragraph p = starting(m.getDocument(), "Heading");
            m.insertText(new TextPosition(p.id, 0), "x", TextStyle.DEFAULT);
            m.insertText(new TextPosition(p.id, 0), "y", TextStyle.DEFAULT);
        }
        if (id.startsWith("section.") && !"section.insert".equals(id)) {
            // a named section that holds the caret
            // goTo is answered "2", and starts from the heading, outside it
            d.set.run("section.insert", "section.goTo".equals(id) ? "2" : "Terms");
            if ("section.goTo".equals(id)) {
                d.view.setCaret(new TextPosition(starting(d.view.getModel().getDocument(), "Heading").id, 0));
            }
        }
        if (id.startsWith("subDocument.")) {
            // a linked chapter, with the caret inside it
            try {
                String path = DocCommandsTest.writeChapter("sweep-chapter.odt", "Sweep Chapter");
                d.set.run("insert.subDocument", path);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            Document doc = d.view.getModel().getDocument();
            java.util.List<com.codename1.wordprocessing.SubDocuments.Link> links =
                    com.codename1.wordprocessing.SubDocuments.list(doc);
            // the chapter list moves the caret to a chapter, so it starts outside one
            d.view.setCaret("subDocument.chapters".equals(id)
                    ? new TextPosition(starting(doc, "Heading").id, 0)
                    : new TextPosition(doc.blocks.get(links.get(0).start + 1).id(), 0));
        }
        if (com.codenameone.office.ui.CommentCommands.VIEW.equals(id) && d.editor.getComponent().getComponentForm() == null) {
            // the pane docks in the editor's form
            com.codename1.ui.Form f = new com.codename1.ui.Form("doc", new com.codename1.ui.layouts.BorderLayout());
            f.add(com.codename1.ui.layouts.BorderLayout.CENTER, d.editor.getComponent());
            f.show();
        }
    }

    // the sweep runs File > AutoSave once, which turns the person's setting off; left
    // off, every later class that waits for an autosave waited for nothing
    private final boolean autosave = com.codename1.io.Preferences.get(DocFileExtras.AUTOSAVE, true);

    @AfterEach
    public void reset() {
        Ask.setAnswers(null);
        com.codename1.io.Preferences.set(DocFileExtras.AUTOSAVE, autosave);
    }

    /// A heading, a table of contents, a header and footer, paragraphs with a footnote, a
    /// comment, a link, a tracked insertion and a stale date field, a list, and a table.
    static DocCommandsTest.Doc fixture() throws Exception {
        DocCommandsTest.Doc d = new DocCommandsTest.Doc();
        DocumentModel m = d.view.getModel();
        Paragraph first = (Paragraph) m.getBlock(0);
        m.replaceParagraph(first.withText(RichText.of("Heading", TextStyle.DEFAULT)).withStyle("Heading1"));
        RichText bodyText = new RichText.Builder().append("The quick ", TextStyle.DEFAULT)
                .append("brown", TextStyle.DEFAULT.withLink("https://example.com"))
                .append(" fox jumps.", TextStyle.DEFAULT).build();
        Paragraph body = new Paragraph(m.newId('p'), bodyText);
        Paragraph second = new Paragraph(m.newId('p'), new RichText.Builder()
                .append("Second paragraph here, dated ", TextStyle.DEFAULT)
                .append(new com.codename1.wordprocessing.Field("DATE", "1 January 2000", false), TextStyle.DEFAULT)
                .build()).withAlign(Paragraph.JUSTIFY);
        Paragraph item = new Paragraph(m.newId('p'), RichText.of("Zebra item", TextStyle.DEFAULT))
                .withList(Paragraph.NUMBERED, 1);
        m.insertBlock(1, body);
        m.insertBlock(2, second);
        m.insertBlock(3, item);
        List<Table.Merge> merged = new ArrayList<Table.Merge>();
        merged.add(new Table.Merge(1, 0, 1, 2));
        m.insertBlock(4, Table.ofText(m.newId('t'), new String[][] {{"b", "a"}, {"d", "c"}}).withMerges(merged));
        Paragraph after = new Paragraph(m.newId('p'), RichText.of("After the table.", TextStyle.DEFAULT));
        m.insertBlock(5, after);
        // a picture, for the picture and arrange commands
        m.insertObject(new TextPosition(after.id, after.text.length()),
                com.codename1.wordprocessing.Picture.linked(m.newId('i'), "https://example.com/a.png", 40, 30, null));
        // a shape with text, after the picture, for the shape and WordArt commands
        m.insertObject(new TextPosition(after.id, after.text.length() + 1),
                com.codename1.wordprocessing.Picture.shape(m.newId('i'),
                        com.codename1.wordprocessing.DrawingShape.of("rect").withText("Shape"), 60, 40));
        // SmartArt, a chart and ink with a rectangle drawn in it, for their own commands
        com.codename1.wordprocessing.DrawingGraphic[] graphics = {
            com.codename1.wordprocessing.DrawingGraphic.smartArt("list", 1, "One\n\tTwo\nThree"),
            com.codename1.wordprocessing.DrawingGraphic.chart("column", "T", "\tS\nA\t1\nB\t2", 0),
            com.codename1.wordprocessing.DrawingGraphic.ink().withStroke("pen", 0, 1, new float[] {0, 0, 40, 0,
                40, 20, 0, 20, 0, 1})};
        for (int i = 0; i < graphics.length; i++) {
            m.insertObject(new TextPosition(after.id, after.text.length() + 2 + i),
                    com.codename1.wordprocessing.Picture.shape(m.newId('i'),
                            com.codename1.wordprocessing.DrawingShape.of(graphics[i]), 120, 60));
        }
        List<Block> note = new ArrayList<Block>();
        note.add(new Paragraph(m.newId('p'), RichText.of("A note.", TextStyle.DEFAULT)));
        m.insertObject(new TextPosition(body.id, body.text.length()), new Note(m.newId('n'), Note.FOOTNOTE, null, note));
        m.addComment(new TextPosition(body.id, 4), new TextPosition(body.id, 9), "Check this");
        m.setTrackChanges(true);
        m.insertText(new TextPosition(second.id, 0), "New ", TextStyle.DEFAULT);
        m.setTrackChanges(false);
        d.set.run("insert.header", "Report");
        d.set.run("insert.footer", "Confidential");
        d.view.setCaret(new TextPosition(first.id, 0));
        d.set.run("references.toc", null);
        d.view.setFitWidth(false);
        d.view.setZoom(1.5f);
        return d;
    }

    private static Paragraph starting(Document doc, String prefix) {
        for (Paragraph p : DocWalk.paragraphs(doc)) {
            if (p.text.plainText().startsWith(prefix) && !p.style.startsWith(DocTabs.TOC_STYLE)) {
                return p;
            }
        }
        throw new AssertionError(prefix);
    }

    /// The places a command is tried from.
    private static final int PLACES = 9;

    private static void place(DocCommandsTest.Doc d, int where) {
        Document doc = d.view.getModel().getDocument();
        Paragraph body = starting(doc, "The quick");
        Paragraph second = starting(doc, "New Second");
        switch (where) {
            case 0:
                // the linked word
                d.view.setSelection(new TextPosition(body.id, 10), new TextPosition(body.id, 15));
                break;
            case 1:
                // in the comment
                d.view.setCaret(new TextPosition(body.id, 6));
                break;
            case 2:
                // in the tracked insertion, in a justified paragraph
                d.view.setCaret(new TextPosition(second.id, 2));
                break;
            case 3:
                d.view.setCaret(new TextPosition(starting(doc, "b").id, 1));
                break;
            case 4:
                d.view.setCaret(new TextPosition(starting(doc, "Heading").id, 3));
                break;
            case 5:
                d.view.setCaret(new TextPosition(starting(doc, "Zebra item").id, 2));
                break;
            case 6:
                d.view.setSelection(new TextPosition(body.id, 0), new TextPosition(starting(doc, "Zebra item").id, 4));
                break;
            case 7:
                d.view.setSelection(new TextPosition(starting(doc, "b").id, 0), new TextPosition(starting(doc, "a").id, 1));
                break;
            default:
                // in the merged cell
                d.view.setCaret(new TextPosition(starting(doc, "d").id, 0));
                break;
        }
    }

    private static String fingerprint(DocCommandsTest.Doc d) {
        DocumentView v = d.view;
        TextPosition[] sel = v.getSelection();
        TextPosition c = v.getCaret();
        StringBuilder on = new StringBuilder();
        for (OfficeCommand x : d.set.all()) {
            on.append(x.isToggle() && x.isOn() ? '1' : '0');
        }
        return (com.codenameone.office.ui.FindBar.current() == null ? "-" : "find") + v.getZoom() + "|" + v.isFitWidth() + "|" + v.isEditable() + "|" + v.hasBlockSelection() + "|"
                + (c == null ? "" : c.paragraphId + ":" + c.offset) + "|"
                + (sel == null ? "" : sel[0].paragraphId + ":" + sel[0].offset + "-" + sel[1].paragraphId + ":"
                + sel[1].offset) + "|" + on + "|" + d.inserted.size();
    }

    // A command that opens a modal window waits for a person, and in a test it waits forever: one
    // held a gate for six hours. The sweep runs inside a serial call, where a modal's event loop
    // runs no further serial calls, so nothing on the EDT can close it; failing the test after a
    // bound is what turns that hang into a named failure. Exempt such a command in FILE_PICKERS.
    @Test
    @org.junit.jupiter.api.Timeout(value = 300, threadMode = org.junit.jupiter.api.Timeout.ThreadMode.SEPARATE_THREAD)
    public void everyCommandDoesSomething() throws Throwable {
        DocCommandsTest.onEdt(this::everyCommandDoesSomethingOnEdt);
    }

    private void everyCommandDoesSomethingOnEdt() throws Exception {
        Ask.setAnswers(new Ask.Answers() {
            @Override
            public String value(String title) {
                return "2";
            }

            @Override
            public int choice(String title, String[] labels) {
                // a confirmation to replace the document is accepted, so the command is
                // seen doing its work; every other choice takes the last answer
                return "Replace".equals(labels[0]) ? 0 : labels.length - 1;
            }

            @Override
            public void told(String title, String text) {
                told.add(title + ": " + text);
            }
        });
        DocCommandsTest.Doc d = fixture();
        Document start = d.view.getModel().getDocument();
        boolean fit = d.view.isFitWidth();
        float zoom = d.view.getZoom();
        List<String> ids = new ArrayList<String>();
        for (OfficeCommand c : d.set.all()) {
            ids.add(c.getId());
        }
        List<String> dead = new ArrayList<String>();
        for (String id : ids) {
            if (FILE_PICKERS.contains(id) || STATE_ONLY.contains(id)) {
                continue;
            }
            boolean acted = false;
            StringBuilder why = new StringBuilder();
            for (int where = 0; where < PLACES && !acted; where++) {
                d.view.getModel().setDocument(start);
                d.view.setFitWidth(fit);
                if (!fit) {
                    d.view.setZoom(zoom);
                }
                d.view.setEditable(true);
                d.view.setOutline(null);
                // Display for review is view state a document reset leaves alone
                d.view.setMarkup(com.codename1.wordprocessing.DocumentView.MARKUP_ALL);
                place(d, where);
                prepare(d, id);
                OfficeCommand cmd = d.set.get(id);
                if (!cmd.isEnabled()) {
                    why.append(" [").append(where).append(" disabled: ").append(cmd.getDisabledReason()).append(']');
                    if (cmd.getDisabledReason() == null) {
                        dead.add(id + " is disabled with no reason");
                        acted = true;
                    }
                    continue;
                }
                if (com.codenameone.office.ui.FindBar.current() != null) {
                    com.codenameone.office.ui.FindBar.current().close();
                }
                Document before = d.view.getModel().getDocument();
                boolean wasOn = cmd.isOn();
                String fp = fingerprint(d);
                told.clear();
                try {
                    String err = d.set.run(id, null);
                    if (err != null) {
                        why.append(" [").append(where).append("] ").append(err);
                    }
                } catch (RuntimeException e) {
                    dead.add(id + " threw " + e + " at place " + where);
                    acted = true;
                    continue;
                }
                acted = !before.equals(d.view.getModel().getDocument()) || !fp.equals(fingerprint(d))
                        || !told.isEmpty() || wasOn != cmd.isOn();
            }
            if (!acted) {
                dead.add(id + " did nothing from any place" + why);
            }
        }
        org.junit.jupiter.api.Assertions.assertTrue(ids.size() > 100, "swept " + ids.size());
        System.out.println("swept " + ids.size() + " document commands");
        if (!dead.isEmpty()) {
            fail(dead.size() + " commands:\n" + String.join("\n", dead));
        }
    }
}
