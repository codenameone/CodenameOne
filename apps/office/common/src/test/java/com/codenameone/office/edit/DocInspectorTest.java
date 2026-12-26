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

import com.codename1.io.Preferences;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.TextField;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.NoteNumbering;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.TextPosition;
import com.codename1.wordprocessing.TextStyle;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.ui.Appearance;
import com.codenameone.office.ui.EditorShell;
import com.codenameone.office.ui.InspectorPane;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The document's Pages-style inspector: it reads the caret's text and paragraph and the
/// page, and writes through the document's commands as steps of undo.
@CodenameOneTest
public class DocInspectorTest {
    private PartEditors.DocEditor ed;
    private CommandSet set;
    private ToolStrips strips;
    private Form form;

    private void open() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.installTheme();
        Preferences.set("office.doc.inspector", "");
        ed = (PartEditors.DocEditor) PartEditors.open(PartKind.DOCUMENT, PartKind.DOCUMENT.empty());
        ToolStrips s = new ToolStrips(ed);
        strips = s;
        List<Component> bar = s.build(ed::undo, ed::redo, k -> { });
        set = s.getCommands();
        form = new Form("doc", new BorderLayout());
        new EditorShell(form, PartKind.DOCUMENT, "Doc", ed.getComponent(), bar, EditorShell.embedded(() -> { }));
        form.setWidth(1400);
        form.setHeight(900);
        form.show();
        settle();
        DocumentModel m = model();
        Paragraph p = firstParagraph();
        m.insertText(new TextPosition(p.id, 0), "Quarterly report", TextStyle.DEFAULT.withSize(12));
        settle();
        set.run("select.all", null);
        settle();
    }

    private DocumentModel model() {
        return ed.getView().getModel();
    }

    private Paragraph firstParagraph() {
        for (Block b : model().getDocument().blocks) {
            if (b instanceof Paragraph) {
                return (Paragraph) b;
            }
        }
        return null;
    }

    private static void settle() {
        Display.getInstance().callSeriallyAndWait(() -> { });
    }

    private Component named(String name) {
        return find(form, name);
    }

    private static Component find(Container c, String name) {
        for (Component k : c) {
            if (name.equals(k.getName()) && k.isVisible()) {
                return k;
            }
            if (k instanceof Container) {
                Component f = find((Container) k, name);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }

    private void type(String name, String value) {
        Display.getInstance().callSeriallyAndWait(() -> {
            TextField f = (TextField) named(name);
            f.setText(value);
            f.fireDoneEvent();
        });
        settle();
    }

    @Test
    public void formatTogglesWithTheSharedShortcutAndDocksAnInspectorPane() throws Exception {
        open();
        assertEquals("view.format", set.boundTo(InspectorPane.TOGGLE_FORMAT),
                "Ctrl+Alt+I toggles Format, as in every editor");
        assertTrue(named("doc.inspector") == null, "closed until asked for");
        set.run("view.format", null);
        settle();
        assertTrue(named("doc.inspector") instanceof InspectorPane, "the inspector is the shared pane");
        assertNotNull(named("inspector.tab:Style"));
        assertNotNull(named("inspector.tab:Text"));
        assertNotNull(named("inspector.tab:Layout"));
        assertTrue(set.get("view.format").isOn());
        set.run("view.format", null);
        settle();
        assertTrue(named("doc.inspector") == null, "the same command closes it");
    }

    @Test
    public void theSelectionsSizeShowsAndTheSizeFieldWritesItAsOneUndoStep() throws Exception {
        open();
        set.run("view.format", null);
        settle();
        TextField size = (TextField) named("text.size");
        assertEquals("12", size.getText(), "the field reads the selected text's size");
        type("text.size", "20");
        assertEquals(20f, firstParagraph().text.runStyle(0).size, 0.01f, "the field writes the model");
        assertTrue(model().canUndo());
        ed.undo();
        settle();
        assertEquals(12f, firstParagraph().text.runStyle(0).size, 0.01f, "one undo step restores it");
        assertEquals("12", ((TextField) named("text.size")).getText(), "and the field reads it back");
    }

    @Test
    public void alignmentAndSpacingWriteTheParagraph() throws Exception {
        open();
        DocInspector in = (DocInspector) openTab("Text");
        assertEquals("Text", in.getTab());
        Display.getInstance().callSeriallyAndWait(() -> ((com.codename1.ui.Button) named("text.align:1")).pressed());
        Display.getInstance().callSeriallyAndWait(() -> ((com.codename1.ui.Button) named("text.align:1")).released());
        settle();
        assertEquals(Paragraph.CENTER, firstParagraph().align, "the centre toggle runs para.alignCenter");
        type("text.after", "18");
        assertEquals(18f, firstParagraph().after, 0.01f, "space after writes the paragraph");
        ed.undo();
        settle();
        assertEquals(Paragraph.CENTER, firstParagraph().align, "undo takes back the spacing alone");
    }

    @Test
    public void theDocumentPaneListsSubDocumentsWithTheirOwnActions() throws Exception {
        open();
        java.util.List<com.codename1.wordprocessing.Block> b = new java.util.ArrayList<com.codename1.wordprocessing.Block>();
        b.add(new Paragraph("ch", com.codename1.wordprocessing.RichText.of("Chapter text")));
        com.codename1.wordprocessing.Document chapter = new com.codename1.wordprocessing.Document(b,
                com.codename1.wordprocessing.PageSpec.A4, "Chapter", 10);
        model().setDocument(com.codename1.wordprocessing.SubDocuments.insert(model().getDocument(), 0,
                "parts/ch1.odt", chapter));
        set.run("view.document", null);
        settle();
        assertNotNull(named("document.subDocument.update.0"), "a row per sub-document");
        assertNotNull(named("document.subDocument.open.0"));
        com.codename1.ui.Button unlink = (com.codename1.ui.Button) named("document.subDocument.unlink.0");
        assertNotNull(unlink);
        unlink.pressed();
        unlink.released();
        settle();
        assertEquals(0, com.codename1.wordprocessing.SubDocuments.list(model().getDocument()).size(),
                "the row's unlink ends that link");
        assertTrue(model().getDocument().plainText().indexOf("Chapter text") >= 0, "and keeps its content");
    }

    @Test
    public void theDocumentPaneEditsMarginsAndNoteNumbering() throws Exception {
        open();
        set.run("view.document", null);
        settle();
        float was = model().getDocument().page.left;
        type("document.margins", "36");
        assertEquals(36f, model().getDocument().page.left, 0.01f, "the margin field writes every side");
        assertEquals("36", ((TextField) named("document.margins")).getText());
        ed.undo();
        settle();
        assertEquals(was, model().getDocument().page.left, 0.01f, "one undo step restores the margins");
        openTab("Notes");
        type("notes.footStart", "5");
        NoteNumbering n = model().getDocument().page.footnoteNumbering();
        assertNotNull(n);
        assertEquals(5, n.start, "the start field writes the footnote numbering");
        assertFalse(model().getDocument().page.endnoteNumbering() != null
                && model().getDocument().page.endnoteNumbering().start == 5, "endnotes untouched");
    }

    @Test
    public void screenshotsInBothModes() throws Exception {
        open();
        set.run("view.format", null);
        settle();
        for (final boolean dark : new boolean[] {false, true}) {
            Display.getInstance().callSeriallyAndWait(() -> {
                Appearance.setMode(dark ? Appearance.DARK : Appearance.LIGHT);
                form.revalidate();
            });
            settle();
            shot("insp-docs-" + (dark ? "dark" : "light"));
        }
        Display.getInstance().callSeriallyAndWait(() -> Appearance.setMode(Appearance.LIGHT));
    }

    /// An inserted chart, selected, shows the shared chart section on Format > Style.
    @Test
    public void theStyleTabShowsTheSelectedChart() throws Exception {
        open();
        assertNull(set.run("insert.chart", "Column"));
        settle();
        Display.getInstance().callSeriallyAndWait(() -> ed.getView().selectObjects());
        settle();
        openTab(DocInspector.STYLE);
        assertNotNull(named("chart.type"), "the chart section shows");
        selectedChartLooksLikeAnObject();
        for (final boolean dark : new boolean[] {false, true}) {
            Display.getInstance().callSeriallyAndWait(() -> {
                Appearance.setMode(dark ? Appearance.DARK : Appearance.LIGHT);
                form.revalidate();
            });
            settle();
            shot("insp-chart-docs-" + (dark ? "dark" : "light"));
        }
        Display.getInstance().callSeriallyAndWait(() -> Appearance.setMode(Appearance.LIGHT));
    }

    // a selected chart is framed like a Slides object: wholly in view, its own white
    // background untinted by the character of text selected with it, and no text bar over it
    private void selectedChartLooksLikeAnObject() {
        com.codename1.wordprocessing.DocumentView v = ed.getView();
        com.codename1.wordprocessing.DocumentLayout l = v.getLayout();
        int[] box = null;
        for (int p = 0; p < l.getPageCount() && box == null; p++) {
            for (com.codename1.wordprocessing.LayoutItem it : l.getPage(p).getItems()) {
                if (it.kind == com.codename1.wordprocessing.LayoutItem.PICTURE) {
                    box = v.itemBounds(p, it);
                    break;
                }
            }
        }
        assertNotNull(box, "the chart is laid out");
        assertTrue(box[1] >= 0 && box[1] + box[3] <= v.getHeight(),
                "the whole chart is in view: " + box[1] + "+" + box[3] + " in " + v.getHeight());
        assertFalse(strips.getQuickBars().isSelectionBarShowing(), "the text bar is for text, not objects");
        int fw = form.getWidth();
        Image img = Image.createImage(fw, form.getHeight(), 0xff000000);
        form.paintComponent(img.getGraphics(), true);
        int[] px = img.getRGB();
        int white = 0;
        int all = 0;
        int ax = v.getAbsoluteX();
        int ay = v.getAbsoluteY();
        for (int y = Math.max(0, box[1] + 4); y < Math.min(v.getHeight(), box[1] + box[3] - 4); y += 2) {
            for (int x = Math.max(0, box[0] + 4); x < Math.min(v.getWidth(), box[0] + box[2] - 4); x += 2) {
                all++;
                if ((px[(ay + y) * fw + ax + x] & 0xffffff) == 0xffffff) {
                    white++;
                }
            }
        }
        assertTrue(white * 2 > all, "the chart is not tinted by a text selection: " + white + "/" + all);
    }

    private InspectorPane openTab(String tab) {
        if (named("doc.inspector") == null) {
            set.run("view.format", null);
            settle();
        }
        Display.getInstance().callSeriallyAndWait(() -> {
            com.codename1.ui.Button b = (com.codename1.ui.Button) named("inspector.tab:" + tab);
            b.pressed();
            b.released();
        });
        settle();
        return (InspectorPane) named("doc.inspector");
    }

    private void shot(String name) throws Exception {
        String dir = System.getProperty("insp.out", System.getProperty("journey.out"));
        if (dir == null) {
            return;
        }
        int w = form.getWidth();
        int h = form.getHeight();
        Image img = Image.createImage(w, h, 0xffffffff);
        form.paintComponent(img.getGraphics(), true);
        int[] px = img.getRGB();
        java.awt.image.BufferedImage b = new java.awt.image.BufferedImage(w, h,
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        b.setRGB(0, 0, w, h, px, 0, w);
        javax.imageio.ImageIO.write(b, "png", new java.io.File(dir, name + ".png"));
    }

    // "Different odd and even pages" was cut off at the inspector's width, and the Edit header
    // and Edit footer buttons did not line up with the rows around them.
    @Test
    public void theHeaderAndFooterSectionFitsTheInspector() throws Exception {
        open();
        set.run("view.document", null);
        settle();
        // asserted here, on the test's thread: a failure thrown on the EDT is only logged
        final int[] g = new int[7];
        Display.getInstance().callSeriallyAndWait(() -> {
            Component odd = named("document.oddEven");
            Component caption = null;
            for (Component k : odd.getParent()) {
                if (k != odd) {
                    caption = k;
                }
            }
            g[0] = caption.getWidth();
            g[1] = caption.getHeight();
            g[2] = caption.getPreferredW();
            g[3] = caption.getPreferredH();
            g[4] = caption instanceof com.codename1.ui.Label ? 1 : 0;
            g[5] = named("document.firstPage").getAbsoluteX();
            g[6] = named("document.header").getAbsoluteX() * 10000 + named("document.footer").getAbsoluteX();
        });
        assertTrue(g[1] >= g[3] && (g[4] == 0 || g[0] >= g[2]),
                "the caption is shown whole, not " + g[0] + "x" + g[1] + " of " + g[2] + "x" + g[3]);
        assertEquals(g[5], g[6] / 10000, "Edit header starts where the rows' controls start");
        assertEquals(g[5], g[6] % 10000, "and so does Edit footer");
    }
}
