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

import com.codename1.spreadsheet.Sheet;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.testing.junit.RunOnEdt;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.table.DataGrid;
import com.codenameone.office.commands.CommandBar;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Spreadsheets and decks get the same command bar as documents, and every tool on it acts.
@CodenameOneTest
public class SheetDeckCommandsTest {
    @Test
    public void sheetCommandsEditTheSelectedRowAndColumn() throws Exception {
        PartEditors.SheetEditor ed = (PartEditors.SheetEditor) PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        ToolStrips s = new ToolStrips(ed);
        List<com.codename1.ui.Component> built = s.build(ed::undo, ed::redo, k -> { });
        assertEquals(1, built.size());
        assertTrue(built.get(0) instanceof CommandBar, "a sheet gets the command bar, not a strip");
        CommandSet set = s.getCommands();
        Sheet sheet = ed.getWorkbook().getSheet(0);
        DataGrid grid = ed.getGrid();
        sheet.setValueAt(1, 0, "keep");
        // a new sheet opens on A1; with the selection cleared the command has no cell
        grid.setSelectedRow(-1);

        assertTrue(set.run("row.insertAbove", null) != null, "with no cell selected the command says why");

        Form f = new Form("sheet", new BorderLayout());
        f.add(BorderLayout.CENTER, ed.getComponent());
        f.show();
        Display.getInstance().callSeriallyAndWait(() -> { });
        int[] b = new int[4];
        grid.getCellBounds(1, 0, b);
        int x = grid.getAbsoluteX() + b[0] + b[2] / 2;
        int y = grid.getAbsoluteY() + b[1] + b[3] / 2;
        grid.pointerPressed(x, y);
        grid.pointerReleased(x, y);
        assertEquals(1, grid.getSelectedRow());
        assertEquals(0, grid.getSelectedColumn());

        assertNull(set.run("row.insertAbove", null));
        assertEquals("keep", sheet.getValueAt(2, 0), "a row went in above the selection");
        assertNull(set.run("column.insertLeft", null));
        assertEquals("keep", sheet.getValueAt(2, 1), "a column went in left of it");
        assertNull(set.run("view.freezeColumns", null));
        assertEquals(1, sheet.getFrozenColumns());
        assertEquals(1, grid.getFrozenColumns(), "the grid keeps the frozen column in view");
        assertTrue(set.get("view.freezeColumns").isOn());
        int shown = grid.getRowCount();
        int lead = SheetData.selectedRow(grid);
        assertNull(set.run("row.hide", null));
        assertTrue(sheet.isRowHidden(lead));
        assertEquals(shown - 1, grid.getRowCount(), "the grid leaves the hidden row out");
        assertTrue(set.get("row.unhide").isEnabled());
        assertNull(set.run("row.unhide", null));
        assertFalse(sheet.isRowHidden(lead));
        assertEquals(shown, grid.getRowCount());
        int col = grid.getSelectedColumn();
        assertNull(set.run("column.hide", null));
        assertTrue(sheet.isColumnHidden(col));
        assertNull(set.run("edit.undo", null));
        assertFalse(sheet.isColumnHidden(col), "hiding is a step to undo");
        assertFalse(set.get("column.unhide").isEnabled());
        // take back the show and the hide of the row too, so the steps below are the ones before
        assertNull(set.run("edit.undo", null));
        assertTrue(sheet.isRowHidden(lead), "undoing the show hides the row again");
        assertNull(set.run("edit.undo", null));
        assertFalse(sheet.isRowHidden(lead));
        grid.setSelectedCell(Math.min(lead, grid.getRowCount() - 1), col);
        assertNull(set.run("view.freezeRows", null));
        assertTrue(sheet.getFrozenRows() >= 1, "rows above the cell are frozen");
        assertEquals(1, sheet.getFrozenColumns(), "and the columns stay frozen");
        assertTrue(grid.getFrozenRows() >= 1 || sheet.isHeaderRow(), "the grid pins them");
        assertTrue(set.get("view.freezeRows").isOn());
        assertNull(set.run("view.unfreeze", null));
        assertEquals(0, grid.getFrozenColumns());
        assertEquals(0, grid.getFrozenRows());
        assertEquals(0, sheet.getFrozenRows());
        assertNull(set.run("edit.undo", null));
        assertEquals("keep", sheet.getValueAt(2, 0), "undo takes back the column, the last edit");
        assertNull(set.run("edit.undo", null));
        assertEquals("keep", sheet.getValueAt(1, 0), "and then the row");
    }

    // The deck tests run on the EDT, as the app runs every command: from the test thread
    // they raced the EDT's own work on the same editors and models, which surfaced now and
    // then as a ConcurrentModificationException from whichever command happened to collide
    @Test
    @RunOnEdt
    public void deckLayoutsMasterAndCharts() throws Exception {
        PartEditors.DeckEditor ed = (PartEditors.DeckEditor) PartEditors.open(PartKind.DECK, PartKind.DECK.empty());
        ToolStrips s = new ToolStrips(ed);
        s.build(ed::undo, ed::redo, k -> { });
        CommandSet set = s.getCommands();
        com.codename1.presentation.PresentationModel m = ed.getModel();
        assertNull(set.run("slide.layout", "Two Content"));
        com.codename1.presentation.Slide slide = m.getPresentation().slides.get(0);
        assertEquals("Two Content", slide.layout);
        int bodies = 0;
        for (com.codename1.presentation.SlideElement e : slide.elements) {
            if (e instanceof com.codename1.presentation.ShapeElement
                    && "body".equals(((com.codename1.presentation.ShapeElement) e).placeholder)) {
                bodies++;
            }
        }
        assertEquals(2, bodies, "two content boxes");
        assertNull(set.run("slide.layout", "Title Only"));
        assertEquals(1, m.getPresentation().slides.get(0).elements.size(), "empty bodies are dropped");
        assertNull(set.run("insert.chart", "Pie"));
        assertTrue(m.getPresentation().slides.get(0).elements.get(1) instanceof com.codename1.presentation.ChartElement);
        m.addSlide(1);
        m.setSlide(0, m.getPresentation().slides.get(0).withBackground(com.codename1.presentation.Fill.solid(0x112233)));
        assertNull(set.run("slide.master", null));
        assertEquals(com.codename1.presentation.Fill.solid(0x112233), m.getPresentation().slides.get(1).background);
        assertTrue(set.run("slide.layout", "Nonsense") != null);
        java.io.OutputStream o = com.codename1.io.Storage.getInstance().createOutputStream("deck-test-clip.mp4");
        o.write(new byte[] {0, 0, 0, 24, 'f', 't', 'y', 'p', 'm', 'p', '4', '2'});
        o.close();
        assertNull(set.run("insert.video", "deck-test-clip.mp4"));
        java.util.List<com.codename1.presentation.SlideElement> els = m.getPresentation().slides.get(0).elements;
        com.codename1.presentation.SlideElement last = els.get(els.size() - 1);
        assertTrue(last instanceof com.codename1.presentation.PictureElement
                && ((com.codename1.presentation.PictureElement) last).isMedia(), "a clip with its poster");
        assertTrue(set.run("insert.video", "notes.txt") != null, "a kind no slide plays");
        com.codename1.io.Storage.getInstance().deleteStorageFile("deck-test-clip.mp4");
    }

    @Test
    @RunOnEdt
    public void deckCommandsAddAndRemoveSlides() throws Exception {
        PartEditors.DeckEditor ed = (PartEditors.DeckEditor) PartEditors.open(PartKind.DECK, PartKind.DECK.empty());
        ToolStrips s = new ToolStrips(ed);
        List<com.codename1.ui.Component> built = s.build(ed::undo, ed::redo, k -> { });
        assertTrue(built.get(0) instanceof CommandBar, "a deck gets the command bar, not a strip");
        CommandSet set = s.getCommands();
        int n = ed.getModel().getSlideCount();
        assertNull(set.run("slide.new", null));
        assertEquals(n + 1, ed.getModel().getSlideCount());
        assertNull(set.run("slide.duplicate", null));
        assertEquals(n + 2, ed.getModel().getSlideCount());
        assertNull(set.run("slide.delete", null));
        assertEquals(n + 1, ed.getModel().getSlideCount());
        int before = ed.getModel().getSlide(ed.getView().getSlideIndex()).elements.size();
        assertNull(set.run("insert.textBox", null));
        assertEquals(before + 1, ed.getModel().getSlide(ed.getView().getSlideIndex()).elements.size());
        assertTrue(set.get("insert.part.DECK") == null, "a deck does not offer itself as a live part");
        assertTrue(set.get("insert.part.SHEET") != null);
    }

    @Test
    @RunOnEdt
    public void deckCommandsArrangeStyleAndCopyShapes() throws Exception {
        PartEditors.DeckEditor ed = (PartEditors.DeckEditor) PartEditors.open(PartKind.DECK, PartKind.DECK.empty());
        ToolStrips s = new ToolStrips(ed);
        s.build(ed::undo, ed::redo, k -> { });
        CommandSet set = s.getCommands();
        com.codename1.presentation.PresentationModel m = ed.getModel();
        com.codename1.presentation.SlideView v = ed.getView();
        assertNull(set.run("slide.new", null));
        int at = v.getSlideIndex();
        String first = m.getSlide(0).id;
        assertNull(set.run("slide.moveUp", null));
        assertEquals(at - 1, v.getSlideIndex(), "the view follows the moved slide");
        assertEquals(first, m.getSlide(at).id);
        assertNull(set.run("slide.moveDown", null));
        assertNull(set.run("slide.hide", null));
        assertTrue(m.getSlide(v.getSlideIndex()).hidden);
        assertTrue(set.get("slide.hide").isOn());
        assertNull(set.run("slide.transition", "fade"));
        assertEquals("fade", m.getSlide(v.getSlideIndex()).transition.type);
        assertNull(set.run("slide.notes", "Say hello\nthen leave"));
        assertEquals(2, m.getSlide(v.getSlideIndex()).notes.size());
        assertNull(set.run("slide.background", "Blue"));
        assertTrue(m.getSlide(v.getSlideIndex()).background.isVisible());

        assertFalse(set.get("shape.fill").isEnabled(), "nothing is selected yet");
        assertNull(set.run("insert.rect", null));
        String id = v.getSelection();
        assertNull(set.run("shape.fill", "#ff0000"));
        com.codename1.presentation.ShapeElement e =
                (com.codename1.presentation.ShapeElement) m.getSlide(v.getSlideIndex()).find(id);
        assertEquals(com.codename1.presentation.Fill.solid(0xff0000), e.fill);
        assertNull(set.run("shape.opacity", "50"));
        assertNull(set.run("shape.rotate", null));
        assertNull(set.run("shape.flip", null));
        assertNull(set.run("arrange.align", "left"));
        e = (com.codename1.presentation.ShapeElement) m.getSlide(v.getSlideIndex()).find(id);
        assertEquals(90f, e.rotation, 0.01f);
        assertTrue(e.flipH);
        assertEquals(0f, e.x, 0.01f);
        com.codename1.presentation.SlideElement plain = m.getSlide(v.getSlideIndex()).find(id);
        assertNull(set.run("format.alignCenter", null));
        assertNull(set.run("edit.undo", null));
        assertEquals(plain, m.getSlide(v.getSlideIndex()).find(id), "formatting a shape's text is one undo step");
        assertNull(set.run("format.bold", null));
        assertNull(set.run("format.alignCenter", null));
        assertNull(set.run("format.size", "30"));
        e = (com.codename1.presentation.ShapeElement) m.getSlide(v.getSlideIndex()).find(id);
        assertTrue(e.text != null && !e.text.blocks.isEmpty(), "the shape now carries text");
        com.codename1.wordprocessing.Paragraph para = (com.codename1.wordprocessing.Paragraph) e.text.blocks.get(0);
        assertEquals(com.codename1.wordprocessing.Paragraph.CENTER, para.align);
        assertEquals(id, v.getSelection(), "the shape stays selected");
        float wide = m.getPresentation().width;
        float x0 = m.getSlide(v.getSlideIndex()).find(id).x;
        assertNull(set.run("slide.size", "standard"));
        assertEquals(720f, m.getPresentation().width, 0.01f);
        assertEquals(x0 * 720f / wide, m.getSlide(v.getSlideIndex()).find(id).x, 0.01f, "shapes keep their place");
        assertNull(set.run("edit.undo", null));
        assertEquals(wide, m.getPresentation().width, 0.01f);
        boolean notes = set.get("view.notes").isOn();
        assertNull(set.run("view.notes", null));
        assertEquals(!notes, set.get("view.notes").isOn());
        assertFalse(set.get("animate.remove").isEnabled());
        assertNull(set.run("animate.add", "fade"));
        assertNull(set.run("animate.add", "zoom"));
        assertEquals(1, m.getSlide(v.getSlideIndex()).builds.size(), "a second choice replaces the first");
        assertEquals("zoom", m.getSlide(v.getSlideIndex()).builds.get(0).effect);
        assertNull(set.run("animate.remove", null));
        assertTrue(m.getSlide(v.getSlideIndex()).builds.isEmpty());
        int count = m.getSlide(v.getSlideIndex()).elements.size();
        assertNull(set.run("edit.duplicate", null));
        assertEquals(count + 1, m.getSlide(v.getSlideIndex()).elements.size());
        assertNull(set.run("arrange.backward", null));
        assertEquals(count - 1, m.getSlide(v.getSlideIndex()).indexOf(v.getSelection()));
        assertNull(set.run("edit.cut", null));
        assertEquals(count, m.getSlide(v.getSlideIndex()).elements.size());
        assertNull(set.run("edit.paste", null));
        assertEquals(count + 1, m.getSlide(v.getSlideIndex()).elements.size());
        assertNull(set.run("edit.delete", null));
        assertEquals(count, m.getSlide(v.getSlideIndex()).elements.size());
        assertNull(set.run("insert.arrow", null));
        com.codename1.presentation.ShapeElement arrow = (com.codename1.presentation.ShapeElement)
                m.getSlide(v.getSlideIndex()).find(v.getSelection());
        assertTrue(arrow.isLine());
        assertEquals(com.codename1.presentation.LineStyle.ARROW_TRIANGLE, arrow.line.tail);
        assertNull(set.run("edit.undo", null));
        assertNull(m.getSlide(v.getSlideIndex()).find(arrow.id), "undo takes the arrow back");
    }

    /// A change listener that registers another while the set tells its listeners -- a
    /// bar or an inspector built in answer to a command -- once threw
    /// ConcurrentModificationException out of the command that had just run.
    @Test
    public void aListenerAddedWhileListenersRunIsNoError() {
        final CommandSet set = new CommandSet();
        final int[] runs = new int[2];
        set.addChangeListener(() -> {
            runs[0]++;
            if (runs[0] == 1) {
                set.addChangeListener(() -> runs[1]++);
            }
        });
        set.fireChanged();
        set.fireChanged();
        assertEquals(2, runs[0], "the first listener heard both");
        assertEquals(1, runs[1], "the one it added heard the second");
    }

    /// Keynote's toolbar: each tool's name under its icon by default, so a tour that says
    /// "Click Format" names something on screen; Icon Only in Customize Toolbar takes them off.
    @Test
    @RunOnEdt
    public void deckToolsShowTheirNamesUnlessIconOnly() throws Exception {
        com.codename1.io.Preferences.delete(CommandBar.PREF_ICON_ONLY);
        try {
            PartEditors.DeckEditor ed = (PartEditors.DeckEditor) PartEditors.open(PartKind.DECK, PartKind.DECK.empty());
            ToolStrips s = new ToolStrips(ed);
            CommandBar bar = (CommandBar) s.build(ed::undo, ed::redo, k -> { }).get(0);
            assertTrue(CommandBar.showsLabels(), "a desktop bar shows names by default");
            assertEquals("Format", ((com.codename1.ui.Button) bar.toolFor("view.format")).getText());
            assertEquals("Play", ((com.codename1.ui.Button) bar.toolFor("slide.present")).getText());
            assertEquals("Add Slide", ((com.codename1.ui.Button) bar.toolFor("slide.new")).getText());
            com.codename1.io.Preferences.set(CommandBar.PREF_ICON_ONLY, true);
            s.getCommands().fireChanged();
            assertEquals("", ((com.codename1.ui.Button) bar.toolFor("view.format")).getText(), "Icon Only");
        } finally {
            com.codename1.io.Preferences.delete(CommandBar.PREF_ICON_ONLY);
        }
    }
}
