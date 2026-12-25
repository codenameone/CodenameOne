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
import com.codename1.ui.Command;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.TextPosition;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The right-click menu over a document: the clipboard always, the rest where it applies,
/// and a click inside the selection keeps it.
@CodenameOneTest
public class EditorContextMenuTest {
    private static List<String> labels(Command[] items) {
        List<String> out = new ArrayList<String>();
        for (Command c : items) {
            out.add(c == null ? "-" : c.getCommandName());
        }
        return out;
    }

    @Test
    public void aDocumentMenuListsTheClipboardAndTableCommandsOnlyInATable() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            String cut = d.set.get("edit.cut").getLabel();
            String rowAbove = d.set.get("table.insertRowAbove").getLabel();
            List<String> plain = labels(EditorContextMenu.docItems(d.set));
            assertEquals(cut, plain.get(0), "the clipboard comes first: " + plain);
            assertFalse(plain.contains(rowAbove), "no table commands outside a table: " + plain);
            assertFalse("-".equals(plain.get(plain.size() - 1)), "no separator last: " + plain);
            DocInserts.table(d.view, 2, 2);
            List<String> inTable = labels(EditorContextMenu.docItems(d.set));
            assertTrue(inTable.contains(rowAbove), "a table's rows in a table: " + inTable);
        });
    }

    @Test
    public void aClickInsideTheSelectionKeepsIt() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            DocCommandsTest.Doc d = new DocCommandsTest.Doc();
            Paragraph p = (Paragraph) d.view.getModel().getBlock(0);
            d.view.getModel().replaceParagraph(p.withText(RichText.of("hello world")));
            d.view.setSelection(new TextPosition(p.id, 0), new TextPosition(p.id, 5));
            assertTrue(EditorContextMenu.inSelection(d.view, new TextPosition(p.id, 2)));
            assertTrue(EditorContextMenu.inSelection(d.view, new TextPosition(p.id, 5)), "an end counts");
            assertFalse(EditorContextMenu.inSelection(d.view, new TextPosition(p.id, 8)));
        });
    }
}
