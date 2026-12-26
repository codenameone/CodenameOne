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
import com.codename1.ui.DisplayTest;
import com.codename1.ui.Form;
import com.codename1.ui.accessibility.AccessibilityAction;
import com.codename1.ui.accessibility.AccessibilityManager;
import com.codename1.ui.accessibility.AccessibilityNode;
import com.codename1.ui.accessibility.AccessibilityNodeSnapshot;
import com.codename1.ui.accessibility.AccessibilityRole;
import com.codename1.ui.accessibility.AccessibilityTreeSnapshot;
import com.codename1.ui.layouts.BorderLayout;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A screen reader cannot read painted text. The view gave it one node, the size of the page,
/// with no text in it at all: a document was silent to VoiceOver and TalkBack, and nothing in
/// it could be reached to edit.
class DocumentViewAccessibilityTest extends UITestBase {
    private static DocumentView report() {
        DocumentView v = new DocumentView(DocumentEditingTest.doc(
                new Paragraph("h", RichText.of("Quarterly report")).withStyle("Heading2"),
                new Paragraph("b", RichText.of("Revenue grew in every region.")),
                new Picture("pic", DocumentInlineTest.PNG, "image/png", 60, 40, "Sales by region"),
                new Paragraph("l", RichText.of("Ship the beta")).withList("bullet", 0),
                new Paragraph("e", RichText.of(""))));
        v.setMeasurer(new PdfMeasurer());
        return v;
    }

    private static AccessibilityNode find(List<AccessibilityNode> nodes, String label) {
        for (AccessibilityNode n : nodes) {
            if (label.equals(n.getLabel())) {
                return n;
            }
        }
        return null;
    }

    @FormTest
    void eachParagraphInViewIsReadForWhatItIs() {
        DocumentView v = report();
        Form f = new Form("Report", new BorderLayout());
        f.add(BorderLayout.CENTER, v);
        f.show();
        DisplayTest.flushEdt();
        List<AccessibilityNode> nodes = children(v);

        AccessibilityNode heading = find(nodes, "Quarterly report");
        assertNotNull(heading, "the heading is read: " + labels(nodes));
        assertEquals(AccessibilityRole.HEADING, heading.getRole());
        assertEquals(2, heading.getHeadingLevel());
        AccessibilityNode body = find(nodes, "Revenue grew in every region.");
        assertNotNull(body, "the body text is read: " + labels(nodes));
        assertEquals(AccessibilityRole.STATIC_TEXT, body.getRole());
        AccessibilityNode item = find(nodes, "Ship the beta");
        assertNotNull(item, "the list item is read: " + labels(nodes));
        assertEquals(AccessibilityRole.LIST_ITEM, item.getRole());
        AccessibilityNode picture = find(nodes, "Sales by region");
        assertNotNull(picture, "the picture is read by its alternative text: " + labels(nodes));
        assertEquals(AccessibilityRole.IMAGE, picture.getRole());
        for (AccessibilityNode n : nodes) {
            assertFalse(n.getLabel() == null || n.getLabel().trim().length() == 0,
                    "an empty paragraph is not a stop that reads nothing");
        }
        // in reading order, the figure where it falls between the paragraphs, each where it is painted
        assertTrue(heading.getSortKey() < body.getSortKey(), labels(nodes));
        assertTrue(body.getSortKey() < picture.getSortKey(), "the figure is read after the text above it");
        assertTrue(picture.getSortKey() < item.getSortKey(), "and before the text below it");
        assertNotNull(heading.getBounds());
        assertTrue(heading.getBounds().getY() < body.getBounds().getY(), "the heading is above the text");
        assertTrue(body.getBounds().getHeight() > 0 && body.getBounds().getWidth() > 0);

        // and what the platform is handed has them too, not pruned as empty
        AccessibilityTreeSnapshot tree = AccessibilityManager.getInstance().getSnapshot(f);
        boolean exposed = false;
        for (AccessibilityNodeSnapshot s : tree.getNodes().values()) {
            exposed |= "Revenue grew in every region.".equals(s.getLabel())
                    && s.getRole() == AccessibilityRole.STATIC_TEXT;
        }
        assertTrue(exposed, "the platform tree reads the paragraph: " + tree.toJson());
    }

    @FormTest
    void activatingAParagraphPutsTheCaretThere() {
        DocumentView v = report();
        Form f = new Form("Report", new BorderLayout());
        f.add(BorderLayout.CENTER, v);
        f.show();
        DisplayTest.flushEdt();
        // showing the form focuses the view, which puts the caret at the start
        assertFalse(v.getCaret() != null && "l".equals(v.getCaret().paragraphId));
        AccessibilityNode item = find(children(v),
                "Ship the beta");
        assertNotNull(item);
        AccessibilityAction activate = null;
        for (AccessibilityAction a : item.getActions()) {
            if (AccessibilityAction.ACTIVATE.equals(a.getId())) {
                activate = a;
            }
        }
        assertNotNull(activate, "a paragraph can be activated");
        assertTrue(activate.perform(v, null));
        assertNotNull(v.getCaret());
        assertEquals("l", v.getCaret().paragraphId);
        assertEquals(0, v.getCaret().offset);
    }

    @FormTest
    void anEditIsReadAsItIsNow() {
        DocumentView v = report();
        Form f = new Form("Report", new BorderLayout());
        f.add(BorderLayout.CENTER, v);
        f.show();
        DisplayTest.flushEdt();
        AccessibilityManager mgr = AccessibilityManager.getInstance();
        assertTrue(reads(mgr.getSnapshot(f), "Revenue grew in every region."));
        v.getModel().insertText(new TextPosition("b", 0), "Net ", null);
        DisplayTest.flushEdt();
        AccessibilityTreeSnapshot after = mgr.getSnapshot(f);
        assertTrue(reads(after, "Net Revenue grew in every region."), "the edit is read: " + after.toJson());
        assertFalse(reads(after, "Revenue grew in every region."), "not the text before it");
    }

    private static boolean reads(AccessibilityTreeSnapshot tree, String label) {
        for (AccessibilityNodeSnapshot s : tree.getNodes().values()) {
            if (label.equals(s.getLabel())) {
                return true;
            }
        }
        return false;
    }

    @FormTest
    void scrollingBringsTheNextParagraphsIntoTheTree() {
        List<Block> blocks = new ArrayList<Block>();
        for (int i = 0; i < 200; i++) {
            blocks.add(new Paragraph("p" + i, RichText.of("Paragraph number " + i)));
        }
        DocumentView v = new DocumentView(new Document(blocks, null, null, 1000));
        v.setMeasurer(new PdfMeasurer());
        Form f = new Form("Long", new BorderLayout());
        f.add(BorderLayout.CENTER, v);
        f.show();
        DisplayTest.flushEdt();
        List<AccessibilityNode> first = children(v);
        assertNotNull(find(first, "Paragraph number 0"), labels(first));
        assertNull(find(first, "Paragraph number 199"), "only what is in view: " + first.size() + " nodes");
        AccessibilityAction forward = null;
        for (AccessibilityAction a : v.getSemantics().getActions()) {
            if (AccessibilityAction.SCROLL_FORWARD.equals(a.getId())) {
                forward = a;
            }
        }
        assertNotNull(forward, "the document scrolls for a screen reader");
        assertTrue(forward.perform(v, null));
        DisplayTest.flushEdt();
        List<AccessibilityNode> next = children(v);
        assertNull(find(next, "Paragraph number 0"), "the first paragraph scrolled away: " + labels(next));
        assertFalse(next.isEmpty());
    }

    // A table was read as loose paragraphs: its cells ran together, with nothing to say a cell
    // ended or which column a value was in. It is a grid of rows of cells now.
    @FormTest
    void aTableIsReadAsRowsOfCells() {
        Table t = Table.ofText("t", new String[][] {{"Region", "Sales"}, {"North", "12"}});
        DocumentView v = new DocumentView(DocumentEditingTest.doc(
                new Paragraph("a", RichText.of("Before the table.")), t));
        v.setMeasurer(new PdfMeasurer());
        Form f = new Form("Report", new BorderLayout());
        f.add(BorderLayout.CENTER, v);
        f.show();
        DisplayTest.flushEdt();
        List<AccessibilityNode> nodes = children(v);
        assertNotNull(find(nodes, "Before the table."), labels(nodes));
        AccessibilityNode grid = null;
        for (AccessibilityNode n : nodes) {
            if (n.getRole() == AccessibilityRole.GRID) {
                grid = n;
            }
        }
        assertNotNull(grid, "the table is a grid: " + labels(nodes));
        assertNull(find(nodes, "North"), "and its text is not loose beside it");
        assertEquals(2, grid.getCollectionInfo().getRowCount());
        assertEquals(2, grid.getCollectionInfo().getColumnCount());
        assertEquals(2, grid.getChildren().size(), "two rows");
        AccessibilityNode second = grid.getChildren().get(1);
        assertEquals(AccessibilityRole.ROW, second.getRole());
        assertEquals(2, second.getChildren().size(), "of two cells");
        AccessibilityNode sales = second.getChildren().get(1);
        assertEquals(AccessibilityRole.CELL, sales.getRole());
        assertEquals(1, sales.getCollectionItemInfo().getRowIndex());
        assertEquals(1, sales.getCollectionItemInfo().getColumnIndex());
        assertEquals("12", sales.getChildren().get(0).getLabel(), "the cell holds its text");
        assertNotNull(sales.getBounds(), "and is where its text is drawn");
        assertTrue(grid.getBounds().getHeight() >= sales.getBounds().getHeight());
        // the snapshot a port reads has the same shape
        AccessibilityTreeSnapshot tree = com.codename1.ui.accessibility.AccessibilityInspector.snapshot(f);
        int grids = 0;
        int cellsFound = 0;
        for (AccessibilityNodeSnapshot n : tree.getNodes().values()) {
            grids += n.getRole() == AccessibilityRole.GRID ? 1 : 0;
            cellsFound += n.getRole() == AccessibilityRole.CELL ? 1 : 0;
        }
        assertEquals(1, grids);
        assertEquals(4, cellsFound);
    }

    // two tables with one id -- an importer may repeat one or leave it empty -- are two tables
    @FormTest
    void twoTablesWithOneIdAreTwoTables() {
        DocumentView v = new DocumentView(DocumentEditingTest.doc(
                oneCell("same", new Paragraph("pa", RichText.of("a"))),
                new Paragraph("m", RichText.of("Between")),
                oneCell("same", new Paragraph("pb", RichText.of("b")))));
        v.setMeasurer(new PdfMeasurer());
        Form f = new Form("Report", new BorderLayout());
        f.add(BorderLayout.CENTER, v);
        f.show();
        DisplayTest.flushEdt();
        List<AccessibilityNode> nodes = children(v);
        assertEquals("[GRID Table][STATIC_TEXT Between][GRID Table]", labels(nodes));
        assertEquals(1, nodes.get(2).getChildren().size(), "the second table has its own row");
    }

    private static Table oneCell(String id, Block content) {
        List<Block> cell = new ArrayList<Block>();
        cell.add(content);
        List<List<Block>> row = new ArrayList<List<Block>>();
        row.add(cell);
        List<List<List<Block>>> rows = new ArrayList<List<List<Block>>>();
        rows.add(row);
        return new Table(id, rows, null, 0);
    }

    // a table inside a cell is read inside that cell, not beside the table holding it
    @FormTest
    void aNestedTableIsReadInsideItsCell() {
        Table inner = Table.ofText("in", new String[][] {{"x", "y"}});
        List<Block> cell = new ArrayList<Block>();
        cell.add(new Paragraph("o", RichText.of("Outer")));
        cell.add(inner);
        List<List<Block>> row = new ArrayList<List<Block>>();
        row.add(cell);
        List<List<List<Block>>> rows = new ArrayList<List<List<Block>>>();
        rows.add(row);
        DocumentView v = new DocumentView(DocumentEditingTest.doc(new Table("out", rows, null, 0)));
        v.setMeasurer(new PdfMeasurer());
        Form f = new Form("Report", new BorderLayout());
        f.add(BorderLayout.CENTER, v);
        f.show();
        DisplayTest.flushEdt();
        List<AccessibilityNode> nodes = children(v);
        assertEquals(1, nodes.size(), "one table at the top: " + labels(nodes));
        AccessibilityNode outerCell = nodes.get(0).getChildren().get(0).getChildren().get(0);
        assertEquals(2, outerCell.getChildren().size(), "the cell holds its paragraph and the inner table");
        assertEquals("Outer", outerCell.getChildren().get(0).getLabel());
        AccessibilityNode innerGrid = outerCell.getChildren().get(1);
        assertEquals(AccessibilityRole.GRID, innerGrid.getRole());
        assertEquals("y", innerGrid.getChildren().get(0).getChildren().get(1).getChildren().get(0).getLabel());
    }

    private static List<AccessibilityNode> children(DocumentView v) {
        assertNotNull(v.getSemantics().getChildProvider(), "the view describes what it paints");
        return v.getSemantics().getChildProvider().getAccessibilityChildren(v);
    }

    private static String labels(List<AccessibilityNode> nodes) {
        StringBuilder b = new StringBuilder();
        for (AccessibilityNode n : nodes) {
            b.append('[').append(n.getRole()).append(' ').append(n.getLabel()).append(']');
        }
        return b.toString();
    }
}
