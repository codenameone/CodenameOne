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
package com.codename1.wordprocessing;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Form;
import com.codename1.ui.TextInputClient;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// Tab typed a tab character in a table, so everything typed went into the first cell, and in
/// a list item, so a list could not be nested from the keyboard; Enter on an empty bullet
/// added another bullet instead of ending the list.
class DocumentViewTabAndListKeysTest extends UITestBase {
    private static DocumentView show(Document d) {
        DocumentView v = new DocumentView(d);
        Form f = new Form("t", new BorderLayout());
        f.add(BorderLayout.CENTER, v);
        f.show();
        f.setSize(new Dimension(1000, 800));
        f.revalidate();
        v.requestFocus();
        return v;
    }

    private static Table table(int rows, int cols) {
        List<List<List<Block>>> cells = new ArrayList<List<List<Block>>>();
        for (int r = 0; r < rows; r++) {
            List<List<Block>> row = new ArrayList<List<Block>>();
            for (int c = 0; c < cols; c++) {
                List<Block> cell = new ArrayList<Block>();
                cell.add(DocumentLayoutTest.para("c" + r + c, ""));
                row.add(cell);
            }
            cells.add(row);
        }
        return new Table("t", cells, null, 0);
    }

    private static Table tableIn(DocumentView v) {
        for (Block b : v.getModel().getDocument().blocks) {
            if (b instanceof Table) {
                return (Table) b;
            }
        }
        return null;
    }

    @FormTest
    void tabMovesBetweenCellsAndAddsARowAtTheEnd() {
        DocumentView v = show(DocumentEditingTest.doc(DocumentLayoutTest.para("p", "before"), table(2, 2)));
        v.setCaret(new TextPosition("c00", 0));
        v.typeText("a");
        v.onKeyCommand(TextInputClient.KEY_TAB, 0);
        v.typeText("b");
        v.onKeyCommand(TextInputClient.KEY_TAB, 0);
        v.typeText("c");
        Table t = tableIn(v);
        assertEquals("a", t.cellText(0, 0));
        assertEquals("b", t.cellText(0, 1), "Tab went to the next cell");
        assertEquals("c", t.cellText(1, 0), "and on to the next row");
        v.onKeyCommand(TextInputClient.KEY_TAB, TextInputClient.MOD_SHIFT);
        v.typeText("B");
        assertEquals("B", tableIn(v).cellText(0, 1), "Shift+Tab went back, selecting the cell's text");
        v.setCaret(new TextPosition("c11", 0));
        v.onKeyCommand(TextInputClient.KEY_TAB, 0);
        v.typeText("new");
        t = tableIn(v);
        assertEquals(3, t.rows(), "Tab in the last cell added a row");
        assertEquals("new", t.cellText(2, 0));
    }

    @FormTest
    void tabNestsAListItemAndEnterOnAnEmptyOneEndsTheList() {
        Paragraph item = DocumentLayoutTest.para("l1", "item").withList(Paragraph.BULLET, 0);
        DocumentView v = show(DocumentEditingTest.doc(item));
        v.setCaret(new TextPosition("l1", 4));
        v.onKeyCommand(TextInputClient.KEY_TAB, 0);
        Paragraph p = v.getModel().findParagraph("l1");
        assertEquals("item", p.text.plainText(), "no tab character was typed");
        assertEquals(1, p.listLevel, "Tab nested the item");
        v.onKeyCommand(TextInputClient.KEY_TAB, TextInputClient.MOD_SHIFT);
        assertEquals(0, v.getModel().findParagraph("l1").listLevel, "Shift+Tab brought it back");
        v.typeText("\n");
        TextPosition c = v.getCaret();
        Paragraph empty = v.getModel().findParagraph(c.paragraphId);
        assertEquals(Paragraph.BULLET, empty.list, "Enter after an item makes another");
        v.typeText("\n");
        empty = v.getModel().findParagraph(v.getCaret().paragraphId);
        assertEquals(Paragraph.NO_LIST, empty.list, "Enter on the empty item ends the list");
        assertEquals(2, v.getModel().getDocument().blocks.size(), "without adding a paragraph");
    }
}
