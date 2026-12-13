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
package com.codenameone.office;

import com.codename1.art.ArtView;
import com.codename1.art.ShapeNode;
import com.codename1.io.Preferences;
import com.codename1.spreadsheet.Sheet;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.table.DataGrid;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import com.codenameone.office.ui.AppMenus;
import com.codenameone.office.ui.OfficeScreensTest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Edit, then Undo back to where the file was saved: the window no longer shows it edited, and
/// Redo shows it edited again -- through the Edit menu in a document and a sheet, and through
/// Cmd+Z on a drawing's canvas.
@CodenameOneTest
public class UndoToSavedJourneyTest {
    private static OfficeApp app;

    @BeforeAll
    public static void start() throws Exception {
        OfficeScreensTest.installTheme();
        // no autosave in the middle of the journey: the saved point is where the file opened
        Preferences.set("office.autosave", false);
        UserInput.onEdt(() -> {
            app = new OfficeApp();
            app.init(null);
            app.start();
        });
        UserInput.settle();
    }

    @AfterAll
    public static void restore() throws Exception {
        Preferences.delete("office.autosave");
        UserInput.onEdt(() -> com.codename1.ui.Toolbar.setGlobalToolbar(false));
        OfficeScreensTest.restoreMode();
    }

    private static Form open(final PartKind k) throws Exception {
        UserInput.onEdt(() -> app.open(null, new OfficeFile(k, "Undo " + k.getLabel())));
        UserInput.settle();
        return Display.getInstance().getCurrent();
    }

    private static boolean modified(final Form f) throws Exception {
        final boolean[] m = new boolean[1];
        UserInput.onEdt(() -> m[0] = f.isDocumentModified());
        return m[0];
    }

    private static void menu(final Form f, final String path) throws Exception {
        UserInput.onEdt(() -> assertTrue(AppMenus.of(f).invoke(path), path));
        UserInput.settle();
    }

    @Test
    public void aDocumentUndoneToItsSavedStateIsNotEdited() throws Exception {
        Form f = open(PartKind.DOCUMENT);
        final DocumentView view = UserInput.byType(DocumentView.class);
        UserInput.onEdt(() -> {
            String id = null;
            for (Block b : view.getModel().getDocument().blocks) {
                if (b instanceof Paragraph) {
                    id = ((Paragraph) b).id;
                    break;
                }
            }
            view.getModel().insertText(new TextPosition(id, 0), "Hello", null);
        });
        UserInput.settle();
        assertTrue(modified(f), "typing marks the document edited");
        menu(f, "Edit/Undo");
        assertFalse(modified(f), "undo back to the saved state is not edited");
        menu(f, "Edit/Redo");
        assertTrue(modified(f), "redo is edited again");
    }

    @Test
    public void aSheetUndoneToItsSavedStateIsNotEdited() throws Exception {
        Form f = open(PartKind.SHEET);
        final DataGrid grid = UserInput.byType(DataGrid.class);
        UserInput.onEdt(() -> ((Sheet) grid.getTableModel()).setCellValue(0, 0, "Total"));
        UserInput.settle();
        assertTrue(modified(f), "a value marks the sheet edited");
        menu(f, "Edit/Undo");
        assertFalse(modified(f), "undo back to the saved state is not edited");
        menu(f, "Edit/Redo");
        assertTrue(modified(f), "redo is edited again");
    }

    @Test
    public void aDrawingUndoneWithCommandZIsNotEdited() throws Exception {
        Form f = open(PartKind.DRAWING);
        final ArtView view = UserInput.byType(ArtView.class);
        UserInput.onEdt(() -> view.getModel().add(ShapeNode.rect(10, 10, 80, 50, 6)));
        UserInput.settle();
        assertTrue(modified(f), "a shape marks the drawing edited");
        UserInput.onEdt(() -> view.handleShortcut('z', true, false));
        UserInput.settle();
        assertFalse(modified(f), "Cmd+Z back to the saved state is not edited");
        UserInput.onEdt(() -> view.handleShortcut('z', true, true));
        UserInput.settle();
        assertTrue(modified(f), "Shift+Cmd+Z is edited again");
    }
}
