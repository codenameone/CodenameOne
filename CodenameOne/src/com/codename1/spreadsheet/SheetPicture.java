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
package com.codename1.spreadsheet;

import java.util.Arrays;

/// A picture floating over a sheet: an image held to a cell and covering a block of rows
/// and columns from it, as a chart is. A picture moves with the rows and columns before it
/// when they are inserted or removed, and is never removed with them; a picture whose cell
/// is removed lands on the first cell after the removed ones.
///
/// The picture carries its image as the bytes of a PNG, JPEG or GIF file and their MIME
/// type. It also carries a name, which XLSX and OpenDocument keep as the name of the
/// drawing object; an application can use it to say what the picture stands for.
///
/// A picture is immutable; the `with` methods answer a changed copy, which
/// [Sheet#setPictures(java.util.List)] puts on the sheet as a step to undo.
public final class SheetPicture {
    private final byte[] data;
    private final String mime;
    private final String name;
    private final int row;
    private final int column;
    private final int rows;
    private final int columns;

    /// A picture at a cell.
    ///
    /// #### Parameters
    ///
    /// - `data`: the image file's bytes
    /// - `mime`: its type, such as `image/png`; null for PNG
    /// - `row`: the row of the top left cell
    /// - `column`: the column of the top left cell
    /// - `rows`: how many rows it covers, at least one
    /// - `columns`: how many columns it covers, at least one
    ///
    /// #### Throws
    ///
    /// - `IllegalArgumentException`: for no bytes or a place outside the sheet
    public SheetPicture(byte[] data, String mime, int row, int column, int rows, int columns) {
        this(copy(data), mime, null, row, column, rows, columns);
    }

    /// A picture of a file's image, whose bytes the reader gives to every picture showing it: one
    /// image placed a thousand times is held once.
    static SheetPicture sharing(byte[] data, String mime, int row, int column, int rows, int columns) {
        return new SheetPicture(data, mime, null, row, column, rows, columns);
    }

    /// The fill and outline the XLSX source gave the picture (`a:noFill`, `a:ln`, effects), as
    /// written after its geometry; null when it had none or was not read from one. Kept by
    /// every copy, since it belongs to the picture wherever it sits.
    String xlsxShapeStyle;
    /// The address the XLSX source's `a:hlinkClick` opened, `#Sheet!A1` for a place in the
    /// workbook, null for none.
    String xlsxLink;
    /// The macro the XLSX source's `xdr:pic` named in its `macro` attribute, run by Excel when
    /// the picture is clicked; null for none. A binding kept as text and written back, never
    /// run; kept by every copy, since it belongs to the picture wherever it sits.
    String xlsxMacro;
    /// The XLSX source's `a:srcRect`, the part of the image shown, as written; null for none.
    /// Kept by every copy but one with another image, whose crop it would not be.
    String xlsxCrop;
    /// The XLSX source's image effects, the `a:` children of its `a:blip` (`a:alphaModFix`,
    /// `a:biLevel`, `a:clrChange`, `a:grayscl`, ...) as written; null for none. Kept by every
    /// copy but one with another image, whose colours a colour change would not name.
    String xlsxBlipEffects;

    /// The SVG original the XLSX source kept beside the raster image (`asvg:svgBlip`), its
    /// bytes; null for none. Kept by every copy but one with another image.
    byte[] xlsxSvg;

    /// The XLSX source's anchor when it was not a two-cell one: `oneCellAnchor` or
    /// `absoluteAnchor`; null otherwise. Written back as that anchor, with
    /// `xlsxAnchorHead` (its `xdr:pos` and `xdr:ext`), only while the picture still has
    /// the place `xlsxAnchorPlace` it was read at; a moved picture is written from the model.
    String xlsxAnchorKind;
    String xlsxAnchorHead;
    int[] xlsxAnchorPlace;

    /// Whether the source's own anchor still describes where this picture is.
    boolean keepsSourceAnchor() {
        int[] a = xlsxAnchorPlace;
        return xlsxAnchorKind != null && xlsxAnchorHead != null && a != null && a[0] == row && a[1] == column
                && a[2] == rows && a[3] == columns;
    }

    // a copy of this picture's source markup onto p
    private SheetPicture kept(SheetPicture p) {
        p.xlsxAnchorKind = xlsxAnchorKind;
        p.xlsxAnchorHead = xlsxAnchorHead;
        p.xlsxAnchorPlace = xlsxAnchorPlace;
        p.xlsxSvg = xlsxSvg;
        p.xlsxShapeStyle = xlsxShapeStyle;
        p.xlsxLink = xlsxLink;
        p.xlsxMacro = xlsxMacro;
        p.xlsxCrop = xlsxCrop;
        p.xlsxBlipEffects = xlsxBlipEffects;
        return p;
    }

    private SheetPicture(byte[] data, String mime, String name, int row, int column, int rows, int columns) {
        if (data == null || data.length == 0) {
            throw new IllegalArgumentException("A picture needs the bytes of an image");
        }
        if (row < 0 || column < 0 || rows < 1 || columns < 1) {
            throw new IllegalArgumentException("Not a place on the sheet: " + row + "," + column + " " + rows + "x"
                    + columns);
        }
        this.data = data;
        this.mime = mime == null || mime.length() == 0 ? "image/png" : mime;
        this.name = name == null || name.length() == 0 ? null : name;
        this.row = Math.min(row, Node.MAX_ROW);
        this.column = Math.min(column, Node.MAX_COL);
        this.rows = rows;
        this.columns = columns;
    }

    private static byte[] copy(byte[] b) {
        if (b == null) {
            return null;
        }
        byte[] out = new byte[b.length];
        System.arraycopy(b, 0, out, 0, b.length);
        return out;
    }

    /// The image file's bytes.
    ///
    /// #### Returns
    ///
    /// a copy of them
    public byte[] getData() {
        return copy(data);
    }

    // the bytes themselves, for the writers, which do not change them
    byte[] bytes() {
        return data;
    }

    /// The MIME type of the image.
    ///
    /// #### Returns
    ///
    /// the type, `image/png` when none was given
    public String getMime() {
        return mime;
    }

    /// The name of the picture.
    ///
    /// #### Returns
    ///
    /// the name, or null for none
    public String getName() {
        return name;
    }

    /// The row of the top left cell.
    ///
    /// #### Returns
    ///
    /// the row
    public int getRow() {
        return row;
    }

    /// The column of the top left cell.
    ///
    /// #### Returns
    ///
    /// the column
    public int getColumn() {
        return column;
    }

    /// How many rows the picture covers.
    ///
    /// #### Returns
    ///
    /// the rows
    public int getRows() {
        return rows;
    }

    /// How many columns the picture covers.
    ///
    /// #### Returns
    ///
    /// the columns
    public int getColumns() {
        return columns;
    }

    /// A copy with another name.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name, or null for none
    ///
    /// #### Returns
    ///
    /// the copy
    public SheetPicture withName(String name) {
        return kept(new SheetPicture(data, mime, name, row, column, rows, columns));
    }

    /// A copy with another image.
    ///
    /// #### Parameters
    ///
    /// - `data`: the image file's bytes
    /// - `mime`: its type; null for PNG
    ///
    /// #### Returns
    ///
    /// the copy
    public SheetPicture withImage(byte[] data, String mime) {
        SheetPicture p = kept(new SheetPicture(copy(data), mime, name, row, column, rows, columns));
        p.xlsxCrop = null;
        p.xlsxBlipEffects = null;
        p.xlsxSvg = null;
        return p;
    }

    /// A copy at another place.
    ///
    /// #### Parameters
    ///
    /// - `row`: the row of the top left cell
    /// - `column`: the column of the top left cell
    /// - `rows`: how many rows it covers
    /// - `columns`: how many columns it covers
    ///
    /// #### Returns
    ///
    /// the copy
    public SheetPicture withPlace(int row, int column, int rows, int columns) {
        return kept(new SheetPicture(data, mime, name, row, column, rows, columns));
    }

    // rows or columns inserted (delta > 0) or removed at `at`
    SheetPicture shifted(boolean byRows, int at, int delta) {
        int anchor = byRows ? row : column;
        int place = anchor < at ? anchor : (delta < 0 && anchor < at - delta ? at : anchor + delta);
        if (place == anchor) {
            return this;
        }
        // the constructor holds the place to the sheet
        return byRows ? withPlace(place, column, rows, columns) : withPlace(row, place, rows, columns);
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof SheetPicture)) {
            return false;
        }
        SheetPicture p = (SheetPicture) o;
        return row == p.row && column == p.column && rows == p.rows && columns == p.columns && mime.equals(p.mime)
                && (name == null ? p.name == null : name.equals(p.name)) && Arrays.equals(data, p.data)
                // what the file said of how the image is drawn is part of the picture
                && same(xlsxCrop, p.xlsxCrop) && same(xlsxBlipEffects, p.xlsxBlipEffects)
                && same(xlsxShapeStyle, p.xlsxShapeStyle) && same(xlsxLink, p.xlsxLink)
                && same(xlsxMacro, p.xlsxMacro) && Arrays.equals(xlsxSvg, p.xlsxSvg);
    }

    private static boolean same(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    @Override
    public int hashCode() {
        int h = row;
        h = h * 31 + column;
        h = h * 31 + rows;
        h = h * 31 + columns;
        h = h * 31 + (name == null ? 0 : name.hashCode());
        return h * 31 + Arrays.hashCode(data);
    }

    @Override
    public String toString() {
        return "SheetPicture[" + mime + ", " + data.length + " bytes, at=" + row + "," + column + ", size=" + rows
                + "x" + columns + ", name=" + name + "]";
    }
}
