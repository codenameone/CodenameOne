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

import com.codename1.art.ArtModel;
import com.codename1.art.ShapeNode;
import com.codename1.spreadsheet.Sheet;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Undoing back to the point a file was saved at must show it saved again, and redoing away
/// must show it edited: the host compares [PartEditor#getEditState] with the value it kept
/// when it saved, in each of the four editors.
@CodenameOneTest
public class SavedStateTest {
    @Test
    public void savingInARunOfTypingLeavesTheRestEdited() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            PartEditors.DocEditor ed = (PartEditors.DocEditor) PartEditors.open(PartKind.DOCUMENT, PartKind.DOCUMENT.empty());
            DocumentModel m = ed.getModel();
            String id = null;
            for (Block b : m.getDocument().blocks) {
                if (b instanceof Paragraph) {
                    id = ((Paragraph) b).id;
                    break;
                }
            }
            TextPosition at = new TextPosition(id, 0);
            at = m.insertText(at, "a", null);
            int saved = ed.getEditState();
            // a run of typing is one undo step: saving in the middle of it and typing on
            // still leaves the file edited
            at = m.insertText(at, "b", null);
            assertNotEquals(saved, ed.getEditState());
            m.insertText(at, " c", null);
            assertTrue(ed.undo());
            assertNotEquals(saved, ed.getEditState(), "the undo went to before the save");
            assertTrue(ed.redo());
            assertNotEquals(saved, ed.getEditState());
        });
    }

    @Test
    public void documentUndoRedoAroundASave() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            PartEditors.DocEditor ed = (PartEditors.DocEditor) PartEditors.open(PartKind.DOCUMENT, PartKind.DOCUMENT.empty());
            DocumentModel m = ed.getModel();
            int saved = ed.getEditState();
            m.insertBlock(0, new Paragraph("saved1", RichText.of("Hello")));
            cycle(ed, saved);
        });
    }

    @Test
    public void sheetUndoReturnsToTheSavedState() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            PartEditors.SheetEditor ed = (PartEditors.SheetEditor) PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
            Sheet s = ed.getWorkbook().getSheet(0);
            s.setCellValue(0, 0, "one");
            int saved = ed.getEditState();
            s.setCellValue(1, 0, "two");
            cycle(ed, saved);
            // three steps away: two more edits after the redo
            s.setCellValue(2, 0, "three");
            s.setCellValue(3, 0, "four");
            assertTrue(ed.undo());
            assertTrue(ed.undo());
            assertNotEquals(saved, ed.getEditState());
            assertTrue(ed.undo());
            assertEquals(saved, ed.getEditState());
        });
    }

    @Test
    public void sheetFormulasAndLayoutMoveTheState() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            PartEditors.SheetEditor ed = (PartEditors.SheetEditor) PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
            Sheet s = ed.getWorkbook().getSheet(0);
            s.setCellValue(0, 0, Double.valueOf(1));
            s.setCellFormula(0, 1, "A1*2");
            int saved = ed.getEditState();
            // the dependent formula recalculates; undo still lands on the saved state
            s.setCellValue(0, 0, Double.valueOf(5));
            cycle(ed, saved);
            assertTrue(ed.undo());
            assertEquals(saved, ed.getEditState());
            // changes no undo step records still leave the saved state, or the file would
            // look saved with a change in it
            s.setColumnWidth(0, 30);
            assertNotEquals(saved, ed.getEditState(), "a column width");
            int w = ed.getEditState();
            s.setColumnHidden(2, true);
            assertNotEquals(w, ed.getEditState(), "a hidden column");
            int h = ed.getEditState();
            ed.getWorkbook().addSheet("Second");
            assertNotEquals(h, ed.getEditState(), "a new sheet");
        });
    }

    @Test
    public void deckUndoReturnsToTheSavedState() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            PartEditors.DeckEditor ed = (PartEditors.DeckEditor) PartEditors.open(PartKind.DECK, PartKind.DECK.empty());
            int saved = ed.getEditState();
            ed.getModel().addSlide(0);
            cycle(ed, saved);
        });
    }

    @Test
    public void drawingUndoReturnsToTheSavedState() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            PartEditors.DrawingEditor ed = (PartEditors.DrawingEditor) PartEditors.open(PartKind.DRAWING, PartKind.DRAWING.empty());
            ArtModel m = ed.getModel();
            m.add(ShapeNode.rect(10, 10, 80, 50, 6));
            int saved = ed.getEditState();
            m.add(ShapeNode.rect(20, 20, 30, 30, 0));
            cycle(ed, saved);
        });
    }

    // edited after the save, saved again after undo, edited again after redo
    private static void cycle(PartEditor ed, int saved) {
        int edited = ed.getEditState();
        assertNotEquals(saved, edited, "an edit leaves the saved state");
        assertTrue(ed.undo());
        assertEquals(saved, ed.getEditState(), "undo returns to the saved state");
        assertTrue(ed.redo());
        assertEquals(edited, ed.getEditState(), "redo returns to the edited state");
    }
}
