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
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.ui.EditorShell;
import com.codenameone.office.ui.FindBar;
import com.codenameone.office.ui.FindQuery;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// One find and replace bar for Docs, Sheets, Slides and Draw: the same component opened by
/// the same commands, one matcher, and a Replace All that undoes in one step.
@CodenameOneTest
public class FindBarTest {
    @Test
    public void theMatcherFoldsCaseWordsAndWildcards() {
        assertArrayEquals(new int[] {4, 7}, new FindQuery("CAT", false, false, false).next("the cat", 0));
        assertNull(new FindQuery("CAT", true, false, false).next("the cat", 0));
        assertNull(new FindQuery("cat", false, true, false).next("concatenate", 0));
        assertArrayEquals(new int[] {0, 4}, new FindQuery("c?t*", false, false, true).next("cats! x", 0));
        assertNull(new FindQuery("c?t", false, false, false).next("cat", 0), "? is literal without wildcards");
        assertEquals("a-b-a", new FindQuery("X", false, false, false).replaceAll("axbxa", "-"));
        assertEquals(2, new FindQuery("ab", false, false, false).count("abab"));
    }

    @Test
    public void everyEditorUsesTheSharedBar() throws Exception {
        com.codenameone.office.ui.OfficeScreensTest.installTheme();
        PartKind[] kinds = {PartKind.DOCUMENT, PartKind.SHEET, PartKind.DECK, PartKind.DRAWING};
        for (PartKind k : kinds) {
            for (String p : new String[] {"doc", "sheet", "deck", "draw"}) {
                Preferences.set("office." + p + ".inspector", "");
            }
            PartEditor ed = PartEditors.open(k, k.empty());
            ToolStrips s = new ToolStrips(ed);
            List<Component> bar = s.build(ed::undo, ed::redo, x -> { });
            CommandSet set = s.getCommands();
            Form form = new Form(k.name(), new BorderLayout());
            new EditorShell(form, k, k.name(), ed.getComponent(), bar, EditorShell.embedded(() -> { }));
            form.setWidth(1400);
            form.setHeight(900);
            form.show();
            Display.getInstance().callSeriallyAndWait(() -> { });
            for (String id : new String[] {"edit.find", "edit.findNext", "edit.findPrevious", "edit.replace",
                "edit.replaceAll"}) {
                assertNotNull(set.get(id), k + " has " + id);
            }
            set.run("edit.find", null);
            FindBar b = FindBar.current();
            assertNotNull(b, k + ": Find opens the shared bar");
            assertSame(FindBar.class, b.getClass(), k.name());
            assertNotNull(b.getParent(), k + ": the bar is on screen");
            b.setQuery("e", false, false, false, false);
            b.search();
            Display.getInstance().callSeriallyAndWait(() -> { });
            shot(form, "find-" + new String[] {"docs", "sheets", "slides", "draw"}[indexOf(kinds, k)]);
            b.close();
            assertNull(FindBar.current(), k + ": closing it clears it");
        }
    }

    @Test
    public void docsSlidesAndDrawHighlightEveryMatch() {
        com.codename1.wordprocessing.DocumentView dv = new com.codename1.wordprocessing.DocumentView();
        DocFind df = new DocFind(dv);
        List<Object> dm = new java.util.ArrayList<Object>();
        dm.add(new Object[] {"p1", new int[] {0, 3}});
        dm.add(new Object[] {"p2", new int[] {4, 7}});
        df.highlight(dm);
        com.codename1.wordprocessing.TextPosition[] r = dv.getFindMatches();
        assertEquals(4, r.length, "a (from, to) pair per match");
        assertEquals("p2", r[2].paragraphId);
        assertEquals(7, r[3].offset);
        df.highlight(new java.util.ArrayList<Object>());
        assertEquals(0, dv.getFindMatches().length, "closing the bar clears the wash");

        com.codename1.presentation.PresentationModel pm = new com.codename1.presentation.PresentationModel();
        com.codename1.presentation.SlideView sv = new com.codename1.presentation.SlideView(pm);
        DeckFindTarget deck = new DeckFindTarget(sv, pm);
        assertNotNull(deck.optionLabel(), "Slides offers searching the speaker notes");
        List<Object> sm = new java.util.ArrayList<Object>();
        sm.add(new Object[] {Integer.valueOf(sv.getSlideIndex()), "e1"});
        sm.add(new Object[] {Integer.valueOf(sv.getSlideIndex()), "e1"});
        sm.add(new Object[] {Integer.valueOf(sv.getSlideIndex()), null});
        sm.add(new Object[] {Integer.valueOf(sv.getSlideIndex() + 1), "e2"});
        deck.highlight(sm);
        assertArrayEquals(new String[] {"e1"}, sv.getFindMatches(),
                "the elements matched on the slide shown, once each; notes have no element");

        com.codename1.art.ArtModel am = new com.codename1.art.ArtModel();
        com.codename1.art.ArtView av = new com.codename1.art.ArtView(am);
        DrawFind draw = new DrawFind(am, av);
        com.codename1.art.TextNode t = new com.codename1.art.TextNode("cat", 12, 0);
        List<Object> am2 = new java.util.ArrayList<Object>();
        am2.add(t);
        am2.add(t);
        draw.highlight(am2);
        assertEquals(1, av.getFindMatches().length);
        assertSame(t, av.getFindMatches()[0]);
    }

    @Test
    public void theDeckFindIsGone() {
        boolean gone = false;
        try {
            Class.forName("com.codenameone.office.edit.DeckFind");
        } catch (ClassNotFoundException e) {
            gone = true;
        }
        assertTrue(gone, "Slides uses the shared bar, not its own find");
    }

    @Test
    public void decimalsAreReadFromTheFormat() {
        assertEquals(2, SheetInspector.decimals("0.00"));
        assertEquals(0, SheetInspector.decimals("General"));
        assertEquals(3, SheetInspector.decimals("#,##0.000%"));
    }

    @Test
    public void pageSizesAreNamedInEitherOrientation() {
        assertEquals(1, DocTabs.pageSizeIndex(841.89f, 595.28f));
        assertEquals(-1, DocTabs.pageSizeIndex(500, 500));
    }

    private static int indexOf(PartKind[] a, PartKind k) {
        for (int i = 0; i < a.length; i++) {
            if (a[i] == k) {
                return i;
            }
        }
        return 0;
    }

    // the editor with the bar open, for a reviewer to look at, when -Djourney.out names a folder
    private static void shot(Form form, String name) throws Exception {
        String dir = System.getProperty("journey.out");
        if (dir == null) {
            return;
        }
        int w = form.getWidth();
        int h = form.getHeight();
        com.codename1.ui.Image img = com.codename1.ui.Image.createImage(w, h, 0xffffffff);
        form.paintComponent(img.getGraphics(), true);
        java.awt.image.BufferedImage b = new java.awt.image.BufferedImage(w, h,
                java.awt.image.BufferedImage.TYPE_INT_ARGB);
        b.setRGB(0, 0, w, h, img.getRGB(), 0, w);
        javax.imageio.ImageIO.write(b, "png", new java.io.File(dir, name + ".png"));
    }
}
