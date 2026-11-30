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

import com.codename1.io.Storage;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.SheetPicture;
import com.codename1.spreadsheet.Workbook;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.util.ImageIO;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Pictures and live parts over a sheet: the picture command with a storage name, the live
/// part commands through the shell's insert handler, moving, resizing and deleting with
/// undo, and the trip through a saved file.
@CodenameOneTest
public class SheetPicturesTest {
    private static final String STORED = "sheet-pictures-test.png";

    @Test
    public void picturesAndLivePartsFloatAndSurviveSaving() throws Throwable {
        DocCommandsTest.onEdt(this::run);
    }

    private void run() throws Exception {
        OfficeFile file = new OfficeFile(PartKind.SHEET, "Pictures");
        Embeds.bind(file);
        try {
            PartEditors.SheetEditor ed = (PartEditors.SheetEditor) PartEditors.open(PartKind.SHEET,
                    file.getRoot().getData());
            ToolStrips s = new ToolStrips(ed);
            // what OfficeApp.insert does with the part a command asks for
            s.build(ed::undo, ed::redo, k -> assertTrue(ed.embed(k), k + " embeds"));
            CommandSet set = s.getCommands();
            Sheet sheet = ed.getWorkbook().getSheet(0);
            ChartGrid grid = (ChartGrid) ed.getGrid();
            Form f = new Form("sheet", new BorderLayout());
            f.add(BorderLayout.CENTER, ed.getComponent());
            f.show();
            f.revalidate();
            grid.selectCells(2, 1, 2, 1);

            Image red = Image.createImage(128, 60, 0xffff0000);
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            ImageIO.getImageIO().save(red, png, ImageIO.FORMAT_PNG, 1);
            OutputStream out = Storage.getInstance().createOutputStream(STORED);
            out.write(png.toByteArray());
            out.close();

            assertNull(set.run("insert.image", STORED));
            List<SheetPicture> pics = sheet.getPictures();
            assertEquals(1, pics.size());
            assertEquals(0, grid.getSelectedPicture(), "the new picture is selected");
            assertNull(Embeds.partOf(pics.get(0).getName()), "a plain picture names no part");
            SheetPicture placed = pics.get(0);
            assertEquals("image/png", placed.getMime());
            assertTrue(placed.getColumns() >= 1 && placed.getRows() >= 1);
            assertTrue(set.run("insert.image", "no-such-picture.png") != null, "a missing file is said");

            // drag by whole cells, grow from the corner, undo each
            grid.moveSelectedPicture(false, 3, 2);
            assertEquals(placed.getRow() + 3, sheet.getPictures().get(0).getRow());
            assertEquals(placed.getColumn() + 2, sheet.getPictures().get(0).getColumn());
            grid.moveSelectedPicture(true, 2, 1);
            assertEquals(placed.getRows() + 2, sheet.getPictures().get(0).getRows());
            ed.undo();
            ed.undo();
            assertEquals(placed, sheet.getPictures().get(0));
            // painting draws it, and a tap on it selects it
            grid.selectPicture(-1);
            Image shot = Image.createImage(grid.getWidth(), grid.getHeight());
            grid.paintComponent(shot.getGraphics(), true);
            int[] b = new int[4];
            assertTrue(grid.getPictureBounds(placed, b));
            assertEquals(0, grid.pictureAt(b[0] + b[2] / 2, b[1] + b[3] / 2));
            grid.selectPicture(0);
            grid.keyPressed(127);
            assertTrue(sheet.getPictures().isEmpty(), "Delete removes the selected picture");
            ed.undo();
            assertEquals(1, sheet.getPictures().size());

            for (PartKind k : new PartKind[] {PartKind.DOCUMENT, PartKind.DECK, PartKind.DRAWING}) {
                set.run("insert.part." + k.name(), null);
            }
            assertEquals(4, file.getParts().size(), "three parts were added to the file");
            assertEquals(4, sheet.getPictures().size());
            for (int i = 1; i < 4; i++) {
                String id = Embeds.partOf(sheet.getPictures().get(i).getName());
                assertNotNull(file.getPart(id), "picture " + i + " names a part of the file");
            }
            Image live = Image.createImage(grid.getWidth(), grid.getHeight());
            grid.paintComponent(live.getGraphics(), true);

            // the saved sheet keeps the pictures and the parts they name
            file.setPartData(file.getRoot().getId(), ed.save());
            OfficeFile back = OfficeFile.read(file.toBytes());
            Workbook w = Workbook.read(new ByteArrayInputStream(back.getRoot().getData()), Workbook.Format.XLSX);
            List<SheetPicture> again = w.getSheet(0).getPictures();
            assertEquals(4, again.size());
            // a picture with no name comes back with the name the writer gave it
            assertEquals(sheet.getPictures().get(0), again.get(0).withName(null));
            for (int i = 1; i < 4; i++) {
                String id = Embeds.partOf(again.get(i).getName());
                assertNotNull(back.getPart(id), "the reopened file has the part picture " + i + " names");
                assertEquals(file.getPart(id).getKind(), back.getPart(id).getKind());
                assertTrue(again.get(i).getData().length > 0, "a snapshot travels with the part");
            }
            PartEditors.SheetEditor reopened = (PartEditors.SheetEditor) PartEditors.open(PartKind.SHEET,
                    back.getRoot().getData());
            assertEquals(4, reopened.getWorkbook().getSheet(0).getPictures().size());
        } finally {
            Embeds.bind(null);
            Storage.getInstance().deleteStorageFile(STORED);
        }
    }
}
