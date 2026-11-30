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

import com.codename1.io.FileSystemStorage;
import com.codename1.io.Storage;
import com.codename1.io.Util;
import com.codename1.io.filechooser.FileTypeFilter;
import com.codename1.io.filechooser.OpenFileRequest;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.SheetPicture;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Image;
import com.codename1.ui.util.ImageIO;
import com.codenameone.office.commands.Ask;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.commands.OfficeCommand;
import com.codenameone.office.model.OfficeFile;
import com.codenameone.office.model.PartKind;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/// Pictures and live parts floating over a sheet: the picture command, and placing an
/// embedded part as a picture that names it. The grid draws, moves and resizes them.
final class SheetPictures {
    /// A one-pixel white PNG: the snapshot of a part that cannot be drawn yet, so the picture
    /// that names the part is never without an image.
    private static final byte[] BLANK_PNG = {
        (byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0x00, 0x00, 0x00, 0x0d, 0x49, 0x48, 0x44, 0x52,
        0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01, 0x08, 0x02, 0x00, 0x00, 0x00, (byte) 0x90, 0x77, 0x53,
        (byte) 0xde, 0x00, 0x00, 0x00, 0x0c, 0x49, 0x44, 0x41, 0x54, 0x08, (byte) 0xd7, 0x63, (byte) 0xf8,
        (byte) 0xff, (byte) 0xff, 0x3f, 0x00, 0x05, (byte) 0xfe, 0x02, (byte) 0xfe, (byte) 0xa7, 0x35,
        (byte) 0x81, (byte) 0x84, 0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4e, 0x44, (byte) 0xae, 0x42, 0x60,
        (byte) 0x82};
    /// The cells a new live part covers.
    private static final int PART_ROWS = 14;
    private static final int PART_COLUMNS = 6;
    /// The pixels a snapshot of a part is drawn at.
    private static final int SNAPSHOT_WIDTH = 480;
    private static final int SNAPSHOT_HEIGHT = 320;

    private final ChartGrid grid;

    private SheetPictures(ChartGrid grid) {
        this.grid = grid;
    }

    /// Adds the picture command.
    static void register(CommandSet set, ChartGrid grid) {
        final SheetPictures p = new SheetPictures(grid);
        set.add(new OfficeCommand("insert.image", "Insert", "Images", "Picture", FontImage.MATERIAL_IMAGE,
                a -> p.pick()).arg("a file path or storage name", p::imageArg).keywords("photo picture"));
    }

    private void pick() {
        OpenFileRequest req = new OpenFileRequest().title("Insert picture");
        req.addFilter(new FileTypeFilter("Images").extensions("png", "jpg", "jpeg", "gif"));
        Display.getInstance().showOpenDialog(req, r -> {
            if (r == null || r.isCancelled() || r.getPath() == null) {
                return;
            }
            String err = imageArg(r.getPath());
            if (err != null) {
                Ask.tell("Insert picture", err);
            }
        });
    }

    private String imageArg(String name) {
        if (name == null || name.trim().length() == 0) {
            return "Give the picture's file path or storage name";
        }
        String n = name.trim();
        byte[] data;
        try {
            if (Storage.getInstance().exists(n)) {
                InputStream in = Storage.getInstance().createInputStream(n);
                try {
                    data = Util.readInputStream(in);
                } finally {
                    in.close();
                }
            } else if (FileSystemStorage.getInstance().exists(n)) {
                data = DocInserts.read(n);
            } else {
                return "No such picture: " + n;
            }
            Image img = Image.createImage(data, 0, data.length);
            place(new SheetPicture(data, DocInserts.mime(n), 0, 0, rowsFor(img.getHeight()),
                    columnsFor(img.getWidth())));
            return null;
        } catch (IOException | RuntimeException e) {
            return "That file could not be read as a picture.";
        }
    }

    // about as many cells as the picture's pixels at their default size, within a screenful
    private static int columnsFor(int width) {
        return Math.max(1, Math.min(8, Math.round(width / 64f)));
    }

    private static int rowsFor(int height) {
        return Math.max(1, Math.min(24, Math.round(height / 20f)));
    }

    // at the selected cell, on top of the others, and selected
    private void place(SheetPicture p) {
        Sheet sheet = grid.getSheet();
        int row = Math.max(0, SheetData.selectedRow(grid));
        int column = Math.max(0, grid.getSelectedColumn());
        sheet.addPicture(p.withPlace(row, column, p.getRows(), p.getColumns()));
        grid.selectPicture(sheet.getPictures().size() - 1);
    }

    /// Places a new embedded part of the open file over the sheet, as a picture that names it
    /// with a snapshot of it.
    ///
    /// #### Returns
    ///
    /// whether it was placed
    static boolean embed(ChartGrid grid, PartKind kind) {
        String id = Embeds.newPartId(kind);
        OfficeFile.Part part = Embeds.part(id);
        SheetPicture p = new SheetPicture(snapshot(part), "image/png", 0, 0, PART_ROWS, PART_COLUMNS)
                .withName(Embeds.SHEET_PART_PREFIX + id);
        new SheetPictures(grid).place(p);
        return true;
    }

    /// A PNG of a part as it is now; what a spreadsheet program that knows nothing of live parts
    /// shows in its place.
    static byte[] snapshot(OfficeFile.Part part) {
        Image img = Embeds.render(part, SNAPSHOT_WIDTH, SNAPSHOT_HEIGHT);
        ImageIO io = ImageIO.getImageIO();
        if (img == null || io == null || !io.isFormatSupported(ImageIO.FORMAT_PNG)) {
            return BLANK_PNG.clone();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            io.save(img, out, ImageIO.FORMAT_PNG, 1);
        } catch (IOException e) {
            return BLANK_PNG.clone();
        }
        byte[] b = out.toByteArray();
        return b.length == 0 ? BLANK_PNG.clone() : b;
    }
}
