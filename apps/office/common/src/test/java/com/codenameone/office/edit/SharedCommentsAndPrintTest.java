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
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.ui.CommentCommands;
import com.codenameone.office.ui.CommentStore;
import com.codenameone.office.ui.CommentsPane;
import com.codenameone.office.ui.EditorShell;
import com.codenameone.office.ui.PrintDialog;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// Comments and printing are one component in every editor: the same commands, the same
/// pane over each editor's own model, threads that survive saving, and one Print dialog.
@CodenameOneTest
public class SharedCommentsAndPrintTest {
    private static final PartKind[] KINDS = {PartKind.DOCUMENT, PartKind.SHEET, PartKind.DECK, PartKind.DRAWING};
    private static final String[] NAMES = {"docs", "sheets", "slides", "draw"};

    // something selected that can take a comment
    static void select(PartEditor ed) {
        DocumentView v = EditorTools.documentView(ed);
        {
            if (ed.getComponent().getComponentForm() == null) {
                // a view has its caret once it is laid out on a form
                Form f = new Form("Doc", new BorderLayout());
                f.add(BorderLayout.CENTER, ed.getComponent());
                f.setWidth(1000);
                f.setHeight(800);
                f.show();
                try {
                    Display.getInstance().callSeriallyAndWait(() -> { });
                } catch (Exception ignored) {
                    // the caret check below fails instead
                }
            }
        }
        if (v != null) {
            TextPosition start = v.getCaret();
            TextPosition end = v.getModel().insertText(start, "Quarterly results look strong", null);
            v.setSelection(start, end);
        } else if (EditorTools.grid(ed) != null) {
            EditorTools.grid(ed).setSelectedCell(3, 1);
        }
    }

    @Test
    public void everyEditorHasTheSameCommentCommandsAndThreads() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.installTheme();
        String[] labels = null;
        for (int k = 0; k < KINDS.length; k++) {
            PartEditor ed = PartEditors.open(KINDS[k], KINDS[k].empty());
            CommentStore store = CommentStores.of(ed);
            CommandSet set = new CommandSet();
            CommentCommands.register(set, store, () -> null);
            String[] mine = new String[CommentCommands.ids().length];
            for (int i = 0; i < mine.length; i++) {
                OfficeCommand c = set.get(CommentCommands.ids()[i]);
                assertNotNull(c, NAMES[k] + " lacks " + CommentCommands.ids()[i]);
                mine[i] = c.getLabel() + "/" + c.getTab();
            }
            if (labels == null) {
                labels = mine;
            }
            assertEquals(java.util.Arrays.asList(labels), java.util.Arrays.asList(mine), NAMES[k]);

            select(ed);
            assertNotNull(store.target(), NAMES[k] + " has nothing to comment on");
            String id = store.add("Check this number");
            assertNotNull(id, NAMES[k]);
            assertTrue(store.reply(id, "Confirmed with finance"), NAMES[k]);
            assertTrue(store.setResolved(id, true), NAMES[k]);
            CommentStore.Thread t = CommentStore.find(store, id);
            assertNotNull(t, NAMES[k]);
            assertEquals(2, t.entries.size(), NAMES[k]);
            assertTrue(t.resolved, NAMES[k]);
            assertEquals("Check this number", t.first().text, NAMES[k]);

            // the thread survives saving in the editor's own format
            PartEditor back = PartEditors.open(KINDS[k], ed.save());
            List<CommentStore.Thread> again = CommentStores.of(back).threads();
            assertEquals(1, again.size(), NAMES[k] + " lost its thread on save");
            assertEquals(2, again.get(0).entries.size(), NAMES[k] + " lost the reply on save");
            assertTrue(again.get(0).resolved, NAMES[k] + " lost resolved on save");
            assertEquals("Confirmed with finance", again.get(0).entries.get(1).text, NAMES[k]);

            assertTrue(store.setResolved(id, false), NAMES[k]);
            assertFalse(CommentStore.find(store, id).resolved, NAMES[k]);
            assertTrue(store.delete(id), NAMES[k]);
            assertTrue(store.threads().isEmpty(), NAMES[k]);
        }
    }

    @Test
    public void thePaneAndPrintPreviewLookTheSameEverywhere() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.installTheme();
        for (int k = 0; k < KINDS.length; k++) {
            for (String p : new String[] {"doc", "sheet", "deck", "draw"}) {
                Preferences.set("office." + p + ".inspector", "");
            }
            PartEditor ed = PartEditors.open(KINDS[k], KINDS[k].empty());
            if (ed instanceof PartEditors.DeckEditor) {
                // a print preview of a blank slide shows nothing worth checking
                com.codename1.presentation.PresentationModel pm = ((PartEditors.DeckEditor) ed).getModel();
                pm.addElement(0, com.codename1.presentation.ShapeElement.textBox(pm.newId('e'), 60, 40, 840, 90,
                        com.codename1.presentation.TextFrame.of("t", "Quarterly review",
                                com.codename1.wordprocessing.TextStyle.DEFAULT.withSize(40), "center")));
                pm.addElement(0, com.codename1.presentation.ShapeElement.textBox(pm.newId('e'), 60, 160, 840, 300,
                        com.codename1.presentation.TextFrame.of("b", "Revenue up 12%, costs flat, two new markets",
                                com.codename1.wordprocessing.TextStyle.DEFAULT.withSize(24), "left")));
            }
            if (ed instanceof PartEditors.SheetEditor) {
                // a print preview of an empty sheet is a blank page: give it a small table
                com.codename1.spreadsheet.Sheet sh = ((PartEditors.SheetEditor) ed).getWorkbook().getSheet(0);
                String[] head = {"Region", "Q1", "Q2", "Q3", "Q4"};
                String[] regions = {"North", "South", "East", "West", "Online"};
                for (int c = 0; c < head.length; c++) {
                    sh.setCellValue(0, c, head[c]);
                }
                for (int r = 0; r < regions.length; r++) {
                    sh.setCellValue(r + 1, 0, regions[r]);
                    for (int c = 1; c < head.length; c++) {
                        sh.setCellValue(r + 1, c, Double.valueOf(1000 + r * 250 + c * 125));
                    }
                }
            }
            if (ed instanceof PartEditors.DrawingEditor) {
                // a print preview of an empty drawing is a blank page: give it a shape
                com.codename1.art.ShapeNode r = com.codename1.art.ShapeNode.rect(100, 100, 300, 180, 0);
                r.fill(new com.codename1.art.SolidPaint(0xff4472c4));
                ((PartEditors.DrawingEditor) ed).getModel().add(r);
            }
            ToolStrips strips = new ToolStrips(ed);
            List<Component> bar = strips.build(ed::undo, ed::redo, x -> { });
            final Form form = new Form(KINDS[k].name(), new BorderLayout());
            new EditorShell(form, KINDS[k], KINDS[k].name(), ed.getComponent(), bar, EditorShell.embedded(() -> { }));
            form.setWidth(1400);
            form.setHeight(900);
            form.show();
            Display.getInstance().callSeriallyAndWait(() -> { });
            CommentStore store = CommentStores.of(ed);
            select(ed);
            String id = store.add("Is this the final figure?");
            store.reply(id, "Yes, signed off on Monday");
            if (EditorTools.grid(ed) != null) {
                // a cell holds one thread: the second goes on another cell
                EditorTools.grid(ed).setSelectedCell(6, 2);
            }
            String other = store.add("Typo here");
            store.setResolved(other, true);
            final CommentsPane[] pane = new CommentsPane[1];
            Display.getInstance().callSeriallyAndWait(() -> {
                pane[0] = CommentsPane.show(form, store);
                pane[0].setFilter(CommentsPane.ALL);
                form.revalidate();
            });
            assertEquals(2, pane[0].getShownCount(), NAMES[k]);
            Display.getInstance().callSeriallyAndWait(() -> pane[0].setFilter(CommentsPane.OPEN));
            assertEquals(1, pane[0].getShownCount(), NAMES[k]);
            Display.getInstance().callSeriallyAndWait(() -> {
                pane[0].setFilter(CommentsPane.ALL);
                // a collapsed caret, so the selection's format bar does not cover the commented text
                DocumentView dv = EditorTools.documentView(ed);
                if (dv != null) {
                    dv.setCaret(dv.getCaret());
                }
                form.revalidate();
            });
            assertActionsVisible(pane[0], NAMES[k]);
            shot(form, "cmt-" + NAMES[k]);

            final PrintDialog.Settings s = new PrintDialog.Settings();
            if (ed instanceof PartEditors.SheetEditor) {
                // printed as a grid, with its headings, so the preview reads as a sheet
                s.options.put(PrintJobs.GRIDLINES, Boolean.TRUE);
                s.options.put(PrintJobs.HEADINGS, Boolean.TRUE);
            }
            final Form pf = new Form("Print", new BorderLayout());
            Display.getInstance().callSeriallyAndWait(() -> {
                pf.add(BorderLayout.CENTER, PrintDialog.content(PrintJobs.of(ed, ""), s, b -> { }, () -> { }));
                pf.setWidth(1200);
                pf.setHeight(800);
                pf.show();
                pf.revalidate();
            });
            byte[] pdf = PrintDialog.finish(PrintJobs.of(ed, "").pdf(s), s);
            assertTrue(pdf.length > 100, NAMES[k]);
            // the preview is redrawn after the first layout and laid out later: wait for both
            Display.getInstance().callSeriallyAndWait(() -> { });
            Display.getInstance().callSeriallyAndWait(pf::revalidate);
            shot(pf, "prt-" + NAMES[k]);
            previewPageFitsAndShows(pf, NAMES[k]);
        }
    }

    // the first page card of a print preview: wholly inside the preview, as tall as the
    // settings at most, and showing something of the document
    private static void previewPageFitsAndShows(Form pf, String name) {
        com.codename1.ui.Label page = null;
        java.util.ArrayList<Component> todo = new java.util.ArrayList<Component>();
        todo.add(pf.getContentPane());
        while (!todo.isEmpty() && page == null) {
            Component c = todo.remove(0);
            if (c instanceof com.codename1.ui.Label && "CommentCard".equals(c.getUIID())
                    && ((com.codename1.ui.Label) c).getIcon() != null) {
                page = (com.codename1.ui.Label) c;
            } else if (c instanceof com.codename1.ui.Container) {
                for (int i = 0; i < ((com.codename1.ui.Container) c).getComponentCount(); i++) {
                    todo.add(((com.codename1.ui.Container) c).getComponentAt(i));
                }
            }
        }
        assertNotNull(page, name + " shows a page");
        com.codename1.ui.Container preview = page.getParent().getParent();
        assertTrue(page.getAbsoluteY() + page.getHeight() <= preview.getAbsoluteY() + preview.getHeight(),
                name + ": the page card ends inside the preview");
        com.codename1.ui.Container settings = (com.codename1.ui.Container) preview.getParent().getComponentAt(1);
        assertTrue(page.getIcon().getHeight() <= settings.getPreferredH(),
                name + ": the page is no taller than the settings beside it");
        int[] rgb = page.getIcon().getRGB();
        int ink = 0;
        for (int p : rgb) {
            if ((p & 0xffffff) != 0xffffff) {
                ink++;
            }
        }
        assertTrue(ink > 50, name + ": the preview page shows the document, " + ink + " pixels of ink");
    }

    @Test
    public void pageRangesAndSheetsPerPage() throws Exception {
        assertEquals(java.util.Arrays.asList(0, 1, 2, 4), PrintDialog.pages("1-3, 5", 9));
        assertEquals(java.util.Arrays.asList(0, 1), PrintDialog.pages("", 2));
        assertEquals(java.util.Arrays.asList(8), PrintDialog.pages("9-20", 9));
        PartEditor deck = PartEditors.open(PartKind.DECK, PartKind.DECK.empty());
        PrintDialog.Settings s = new PrintDialog.Settings();
        byte[] one = PrintDialog.finish(PrintJobs.of(deck, "").pdf(s), s);
        s.copies = 3;
        byte[] three = PrintDialog.finish(PrintJobs.of(deck, "").pdf(s), s);
        assertEquals(3 * new com.codename1.pdf.ui.PdfViewer(one).getPageCount(),
                new com.codename1.pdf.ui.PdfViewer(three).getPageCount());
        s.copies = 1;
        s.options.put(PrintJobs.LAYOUT, Integer.valueOf(3));
        assertTrue(new com.codename1.pdf.ui.PdfViewer(PrintJobs.of(deck, "").pdf(s)).getPageCount() >= 1);
    }

    // an uncompressed PDF's text, to look for drawing operators in it
    private static String raw(com.codename1.pdf.PdfDocument d) throws Exception {
        d.setCompress(false);
        return new String(d.toByteArray(), "ISO-8859-1");
    }

    @Test
    public void scaledAndNUpPrintingStaysVector() throws Exception {
        PartEditor sheet = PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        com.codename1.spreadsheet.Sheet s0 = EditorTools.grid(sheet) == null ? null
                : SheetData.sheetOf(EditorTools.grid(sheet));
        assertNotNull(s0);
        for (int r = 0; r < 120; r++) {
            s0.setCellValue(r, 0, "Row " + r);
        }
        PrintDialog.Settings s = new PrintDialog.Settings();
        s.scale = 75;
        s.perSheet = 2;
        s.landscape = true;
        com.codename1.pdf.PdfDocument d = PrintDialog.compose(PrintJobs.of(sheet, "").document(s), s);
        String pdf = raw(d);
        assertTrue(pdf.contains("(Row 0) Tj") || pdf.contains("Row 0"), "the text stayed text");
        assertFalse(pdf.contains("/Subtype /Image"), "nothing was rasterized");
        assertTrue(d.getPage(0).getWidth() > d.getPage(0).getHeight(), "landscape");
        int plain = PrintJobs.of(sheet, "").document(new PrintDialog.Settings()).getPageCount();
        assertEquals((plain + 1) / 2, d.getPageCount(), "two pages to a sheet");
        // every editor with a document goes the vector way
        for (PartKind k : new PartKind[] {PartKind.DOCUMENT, PartKind.DECK}) {
            PartEditor ed = PartEditors.open(k, k.empty());
            assertNotNull(PrintJobs.of(ed, "").document(s), k.name());
            assertTrue(new com.codename1.pdf.ui.PdfViewer(PrintDialog.output(PrintJobs.of(ed, ""), s))
                    .getPageCount() >= 1, k.name());
        }
    }

    @Test
    public void sheetPrintAreaGridlinesHeadingsAndFit() throws Exception {
        com.codename1.spreadsheet.Workbook book = new com.codename1.spreadsheet.Workbook();
        com.codename1.spreadsheet.Sheet sh = book.addSheet("Data");
        for (int r = 0; r < 200; r++) {
            for (int c = 0; c < 30; c++) {
                sh.setCellValue(r, c, "v" + r + "_" + c);
            }
        }
        com.codename1.spreadsheet.SheetPdfExport.Options o = new com.codename1.spreadsheet.SheetPdfExport.Options();
        int all = com.codename1.spreadsheet.SheetPdfExport.toPdf(book, o).getPageCount();
        assertTrue(all > 4, "a wide, long sheet spans pages: " + all);
        assertEquals(1, com.codename1.spreadsheet.SheetPdfExport.toPdf(book,
                new com.codename1.spreadsheet.SheetPdfExport.Options().fitTo(1, 1)).getPageCount());
        com.codename1.pdf.PdfDocument wide = com.codename1.spreadsheet.SheetPdfExport.toPdf(book,
                new com.codename1.spreadsheet.SheetPdfExport.Options().fitTo(1, 0));
        assertTrue(wide.getPageCount() < all && wide.getPageCount() > 1, "one page wide, several tall");
        com.codename1.pdf.PdfDocument area = com.codename1.spreadsheet.SheetPdfExport.toPdf(book,
                new com.codename1.spreadsheet.SheetPdfExport.Options().printArea(2, 1, 4, 2).headings(true)
                        .gridlines(false));
        assertEquals(1, area.getPageCount());
        String pdf = raw(area);
        assertTrue(pdf.contains("v3_2"), "the area is printed");
        assertFalse(pdf.contains("v5_2") || pdf.contains("v3_3"), "nothing outside the area");
        assertTrue(pdf.contains("(B) Tj") && pdf.contains("(3) Tj"), "column and row headings");
    }

    @Test
    public void openThreadsGetAMarkerThatOpensTheThread() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.installTheme();
        PartEditor ed = PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        CommentStore store = CommentStores.of(ed);
        select(ed);
        Form f = ed.getComponent().getComponentForm();
        assertNotNull(f);
        String id = store.add("Marker here");
        int[] at = store.marker(id);
        assertNotNull(at, "a commented cell in view has a marker");
        com.codenameone.office.ui.CommentMarkers.attach(f, store);
        com.codenameone.office.ui.CommentMarkers m = com.codenameone.office.ui.CommentMarkers.of(f);
        m.layout();
        assertEquals(java.util.Arrays.asList(id), m.shownIds());
        assertEquals(id, m.hit(at[0] - 2, at[1] + 2));
        store.setResolved(id, true);
        m.layout();
        assertTrue(m.shownIds().isEmpty(), "a resolved thread draws no marker");
    }

    @Test
    public void sheetMarkerIsACornerFlagThatNeverCoversTheCellValue() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.installTheme();
        PartEditor ed = PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        CommentStore store = CommentStores.of(ed);
        select(ed);
        Form f = ed.getComponent().getComponentForm();
        String id = store.add("Corner");
        com.codenameone.office.ui.CommentMarkers.attach(f, store);
        com.codenameone.office.ui.CommentMarkers m = com.codenameone.office.ui.CommentMarkers.of(f);
        m.layout();
        int[] box = m.box(id);
        assertEquals(3, box.length, "the thread has a marker");
        com.codename1.ui.table.DataGrid grid = EditorTools.grid(ed);
        int[] at = store.marker(id);
        int[] cell = new int[4];
        // the commented cell is the selected one: find the bounds whose top right is the anchor
        int cx = -1;
        int cy = -1;
        for (int r = 0; r < 4 && cx < 0; r++) {
            for (int c = 0; c < 4; c++) {
                grid.getCellBounds(r, c, cell);
                if (grid.getAbsoluteX() + cell[0] + cell[2] == at[0] && grid.getAbsoluteY() + cell[1] == at[1]) {
                    cx = c;
                    cy = r;
                    break;
                }
            }
        }
        assertTrue(cx >= 0, "the anchor is a cell's top right corner");
        int z = box[2];
        int left = grid.getAbsoluteX() + cell[0];
        int top = grid.getAbsoluteY() + cell[1];
        int right = left + cell[2];
        int bottom = top + cell[3];
        assertTrue(box[0] >= left && box[1] >= top && box[0] + z <= right && box[1] + z <= bottom,
                "the flag is inside the cell's bounds");
        // the value is centered vertically in the cell, so its line starts below the flag
        int lineH = grid.getStyle().getFont().getHeight();
        int textTop = top + (cell[3] - lineH) / 2;
        assertTrue(box[1] + z <= textTop + 1, "the flag ends above the value's line: flag bottom "
                + (box[1] + z) + ", text top " + textTop);
    }

    // every thread's Reply / Resolve / Delete buttons that the list shows are inside its visible
    // area: at the foot of a tall thread they fell under the composer on a short window
    private static void assertActionsVisible(CommentsPane pane, String name) throws Exception {
        final Component[] reply = new Component[1];
        final Component[] composer = new Component[1];
        Display.getInstance().callSeriallyAndWait(() -> {
            reply[0] = findButton(pane, "Reply");
            composer[0] = findButton(pane, "Comment");
        });
        if (reply[0] == null || composer[0] == null) {
            final StringBuilder seen = new StringBuilder();
            Display.getInstance().callSeriallyAndWait(() -> buttonTexts(pane, seen));
            fail(name + ": Reply/Comment button not found; caps default " + com.codename1.ui.Button.isCapsTextDefault()
                    + ", buttons:" + seen);
        }
        int bottom = reply[0].getAbsoluteY() + reply[0].getHeight();
        // the list is the thread card's parent. isScrollableY() is no way to find it: it answers
        // false whenever the threads happen to fit, which depends on the display size an earlier
        // test in the same JVM left behind
        Component card = reply[0].getParent();
        while (card != null && !card.getUIID().startsWith("CommentCard")) {
            card = card.getParent();
        }
        assertNotNull(card, name);
        Component list = card.getParent();
        assertNotNull(list, name);
        assertTrue(bottom <= list.getAbsoluteY() + list.getHeight(), name + ": Reply is cut off by the list's end");
        assertTrue(bottom <= composer[0].getAbsoluteY(), name + ": Reply is under the composer");
    }

    private static void buttonTexts(Component c, StringBuilder out) {
        if (c instanceof com.codename1.ui.Label) {
            out.append(" [").append(c.getClass().getSimpleName()).append(' ').append(((com.codename1.ui.Label) c).getText())
                    .append(" uiid=").append(c.getUIID()).append(']');
        }
        if (c instanceof com.codename1.ui.Container) {
            com.codename1.ui.Container k = (com.codename1.ui.Container) c;
            for (int i = 0; i < k.getComponentCount(); i++) {
                buttonTexts(k.getComponentAt(i), out);
            }
        }
    }

    private static Component findButton(Component c, String text) {
        if (c instanceof com.codename1.ui.Button && text.equals(((com.codename1.ui.Button) c).getText())) {
            return c;
        }
        if (c instanceof com.codename1.ui.Container) {
            com.codename1.ui.Container k = (com.codename1.ui.Container) c;
            for (int i = 0; i < k.getComponentCount(); i++) {
                Component f = findButton(k.getComponentAt(i), text);
                if (f != null) {
                    return f;
                }
            }
        }
        return null;
    }

    private static void shot(Component c, String name) throws Exception {
        String dir = System.getProperty("journey.out");
        if (dir == null) {
            return;
        }
        final int[][] px = new int[1][];
        final int w = Math.max(1, c.getWidth());
        final int h = Math.max(1, c.getHeight());
        Display.getInstance().callSeriallyAndWait(() -> {
            Image img = Image.createImage(w, h, 0xff000000);
            c.paintComponent(img.getGraphics(), true);
            px[0] = img.getRGB();
        });
        java.awt.image.BufferedImage b = new java.awt.image.BufferedImage(w, h,
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        b.setRGB(0, 0, w, h, px[0], 0, w);
        javax.imageio.ImageIO.write(b, "png", new java.io.File(dir, name + ".png"));
    }
}
