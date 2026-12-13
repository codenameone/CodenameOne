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
            b.close();
            assertNull(FindBar.current(), k + ": closing it clears it");
        }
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
}
