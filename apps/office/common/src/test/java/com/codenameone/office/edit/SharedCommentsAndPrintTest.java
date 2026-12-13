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

/// Comments and printing are one component in every editor: the same commands, the same
/// pane over each editor's own model, threads that survive saving, and one Print dialog.
@CodenameOneTest
public class SharedCommentsAndPrintTest {
    private static final PartKind[] KINDS = {PartKind.DOCUMENT, PartKind.SHEET, PartKind.DECK, PartKind.DRAWING};
    private static final String[] NAMES = {"docs", "sheets", "slides", "draw"};

    // something selected that can take a comment
    private static void select(PartEditor ed) {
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
            String[] mine = new String[CommentCommands.IDS.length];
            for (int i = 0; i < mine.length; i++) {
                OfficeCommand c = set.get(CommentCommands.IDS[i]);
                assertNotNull(c, NAMES[k] + " lacks " + CommentCommands.IDS[i]);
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
                form.revalidate();
            });
            shot(form, "cmt-" + NAMES[k]);

            final PrintDialog.Settings s = new PrintDialog.Settings();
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
            shot(pf, "prt-" + NAMES[k]);
        }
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
