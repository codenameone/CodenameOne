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

import com.codename1.impl.xml.XmlOut;
import com.codename1.io.zip.ZipArchiveOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;

/// Writes a workbook as an OpenDocument spreadsheet.
final class OdsWriter {
    private static final String MIME = "application/vnd.oasis.opendocument.spreadsheet";
    private static final String HEAD = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n";
    private static final String NAMESPACES = " xmlns:office=\"urn:oasis:names:tc:opendocument:xmlns:office:1.0\""
            + " xmlns:style=\"urn:oasis:names:tc:opendocument:xmlns:style:1.0\""
            + " xmlns:text=\"urn:oasis:names:tc:opendocument:xmlns:text:1.0\""
            + " xmlns:table=\"urn:oasis:names:tc:opendocument:xmlns:table:1.0\""
            + " xmlns:fo=\"urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0\""
            + " xmlns:number=\"urn:oasis:names:tc:opendocument:xmlns:datastyle:1.0\""
            + " xmlns:xlink=\"http://www.w3.org/1999/xlink\""
            + " xmlns:draw=\"urn:oasis:names:tc:opendocument:xmlns:drawing:1.0\""
            + " xmlns:svg=\"urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0\""
            + " xmlns:config=\"urn:oasis:names:tc:opendocument:xmlns:config:1.0\""
            + " xmlns:of=\"urn:oasis:names:tc:opendocument:xmlns:of:1.2\""
            + " xmlns:calcext=\"urn:org:documentfoundation:names:experimental:calc:xmlns:calcext:1.0\""
            + " office:version=\"1.3\"";

    /// The width OpenDocument gives a column that a spreadsheet counts as one character wide.
    /// Excel counts a column in characters of the default font and OpenDocument measures it;
    /// this is the ratio LibreOffice converts by, so that a width survives the trip through
    /// either program.
    static final double MM_PER_CHARACTER = 2.47;

    private final Workbook book;
    /// The merged regions of the sheet being written, by their first cell.
    private final java.util.HashMap<Long, int[]> anchors = new java.util.HashMap<Long, int[]>();

    private static Long key(int row, int column) {
        return Long.valueOf(((long) row << 20) | column);
    }

    OdsWriter(Workbook book) {
        this.book = book;
    }

    void write(OutputStream out) throws IOException {
        ZipArchiveOutputStream zip = new ZipArchiveOutputStream(out);
        // The type comes first and uncompressed, so that a program can tell what the file is
        // from its first bytes without knowing zip.
        byte[] mime = MIME.getBytes("UTF-8");
        ZipEntry first = new ZipEntry("mimetype");
        first.setMethod(ZipArchiveOutputStream.STORED);
        first.setSize(mime.length);
        first.setCompressedSize(mime.length);
        CRC32 crc = new CRC32();
        crc.update(mime, 0, mime.length);
        first.setCrc(crc.getValue());
        zip.putNextEntry(first);
        zip.write(mime, 0, mime.length);
        zip.closeEntry();

        XmlOut x = part(zip, "META-INF/manifest.xml");
        x.raw(HEAD).raw("<manifest:manifest xmlns:manifest=\"urn:oasis:names:tc:opendocument:xmlns:manifest:1.0\"")
                .raw(" manifest:version=\"1.3\">")
                .raw("<manifest:file-entry manifest:full-path=\"/\" manifest:version=\"1.3\" manifest:media-type=\"")
                .raw(MIME).raw("\"/>")
                .raw("<manifest:file-entry manifest:full-path=\"content.xml\" manifest:media-type=\"text/xml\"/>")
                .raw("<manifest:file-entry manifest:full-path=\"styles.xml\" manifest:media-type=\"text/xml\"/>")
                .raw("<manifest:file-entry manifest:full-path=\"settings.xml\" manifest:media-type=\"text/xml\"/>");
        int image = 0;
        for (int s = 0; s < book.getSheetCount(); s++) {
            for (SheetPicture p : book.getSheet(s).getPictures()) {
                image++;
                x.raw("<manifest:file-entry").attr("manifest:full-path", picturePath(image, p))
                        .attr("manifest:media-type", p.getMime()).raw("/>");
            }
        }
        x.raw("</manifest:manifest>");
        end(zip, x);

        x = part(zip, "styles.xml");
        x.raw(HEAD).raw("<office:document-styles").raw(NAMESPACES).raw("/>");
        end(zip, x);

        x = part(zip, "settings.xml");
        writeSettings(x);
        end(zip, x);

        x = part(zip, "content.xml");
        writeContent(x);
        end(zip, x);
        image = 0;
        for (int s = 0; s < book.getSheetCount(); s++) {
            for (SheetPicture p : book.getSheet(s).getPictures()) {
                image++;
                zip.putNextEntry(new ZipEntry(picturePath(image, p)));
                byte[] b = p.bytes();
                zip.write(b, 0, b.length);
                zip.closeEntry();
            }
        }
        zip.finish();
    }

    // where the image of the n-th picture of the workbook, counted from one, is kept
    private static String picturePath(int n, SheetPicture p) {
        return "Pictures/image" + n + "." + XlsxWriter.IMAGE_EXTENSIONS[XlsxWriter.imageType(p.getMime())];
    }

    // the pictures held to each cell of the sheet being written, by cell, as their number in
    // the workbook; and the number of the first picture of that sheet
    private final java.util.HashMap<Long, List<Integer>> frames =
            new java.util.HashMap<Long, List<Integer>>();
    private List<SheetPicture> sheetPictures;
    private int firstPicture;
    private String framedSheet;
    private Sheet framed;
    // the pictures of the cell writeCell is writing, or null
    private List<Integer> cellFrames;

    /// A picture held to a cell: a frame inside the cell, reaching to the cell past its
    /// last one, which is how LibreOffice anchors a picture to a cell.
    private void writeFrames(XmlOut x) throws IOException {
        if (cellFrames == null) {
            return;
        }
        for (Integer n : cellFrames) {
            SheetPicture p = sheetPictures.get(n.intValue() - firstPicture);
            Sheet owner = framed;
            double w = 0;
            for (int c = p.getColumn(); c < p.getColumn() + p.getColumns(); c++) {
                double chars = owner.getColumnWidth(c);
                w += (chars > 0 ? chars : Sheet.DEFAULT_COLUMN_CHARACTERS) * Sheet.MM_PER_CHARACTER;
            }
            double h = 0;
            for (int r = p.getRow(); r < p.getRow() + p.getRows(); r++) {
                double pt = owner.getRowHeight(r);
                h += (pt > 0 ? pt : 15) * 25.4 / 72;
            }
            String end = "'" + framedSheet.replace("'", "''") + "'."
                    + XlsxWriter.cellRef(p.getRow() + p.getRows(), p.getColumn() + p.getColumns());
            x.raw("<draw:frame").attr("draw:name", p.getName() == null ? "Picture " + n : p.getName())
                    .attr("svg:width", mm(w)).attr("svg:height", mm(h)).attr("svg:x", "0mm").attr("svg:y", "0mm")
                    .attr("table:end-cell-address", end).attr("table:end-x", "0mm").attr("table:end-y", "0mm")
                    .raw("><draw:image").attr("xlink:href", picturePath(n.intValue(), p))
                    .raw(" xlink:type=\"simple\" xlink:show=\"embed\" xlink:actuate=\"onLoad\"/></draw:frame>");
        }
    }

    private static String mm(double v) {
        return XlsxWriter.num(Math.round(v * 100) / 100.0) + "mm";
    }

    private static XmlOut part(ZipArchiveOutputStream zip, String name) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        return new XmlOut(zip);
    }

    private static void end(ZipArchiveOutputStream zip, XmlOut x) throws IOException {
        x.flush();
        zip.closeEntry();
    }

    private static void item(XmlOut x, String name, String type, int value) throws IOException {
        x.raw("<config:config-item").attr("config:name", name).attr("config:type", type).raw(">").raw(value)
                .raw("</config:config-item>");
    }

    private void writeSettings(XmlOut x) throws IOException {
        x.raw(HEAD).raw("<office:document-settings").raw(NAMESPACES).raw("><office:settings>")
                .raw("<config:config-item-set config:name=\"ooo:view-settings\">")
                .raw("<config:config-item-map-indexed config:name=\"Views\"><config:config-item-map-entry>")
                .raw("<config:config-item config:name=\"ViewId\" config:type=\"string\">view1</config:config-item>")
                .raw("<config:config-item-map-named config:name=\"Tables\">");
        for (int i = 0; i < book.getSheetCount(); i++) {
            Sheet sheet = book.getSheet(i);
            int rows = sheet.getFrozenRows();
            int columns = sheet.getFrozenColumns();
            int tab = sheet.getTabColor();
            if (rows == 0 && columns == 0 && tab < 0) {
                continue;
            }
            x.raw("<config:config-item-map-entry").attr("config:name", sheet.getName()).raw(">");
            if (tab >= 0) {
                item(x, "TabColor", "int", tab);
            }
            if (rows == 0 && columns == 0) {
                x.raw("</config:config-item-map-entry>");
                continue;
            }
            item(x, "HorizontalSplitMode", "short", columns > 0 ? 2 : 0);
            item(x, "VerticalSplitMode", "short", rows > 0 ? 2 : 0);
            item(x, "HorizontalSplitPosition", "int", columns);
            item(x, "VerticalSplitPosition", "int", rows);
            item(x, "ActiveSplitRange", "short", 2);
            item(x, "PositionLeft", "int", 0);
            item(x, "PositionRight", "int", columns);
            item(x, "PositionTop", "int", 0);
            item(x, "PositionBottom", "int", rows);
            x.raw("</config:config-item-map-entry>");
        }
        x.raw("</config:config-item-map-named></config:config-item-map-entry></config:config-item-map-indexed>")
                .raw("</config:config-item-set></office:settings></office:document-settings>");
    }

    private void writeContent(XmlOut x) throws IOException {
        x.raw(HEAD).raw("<office:document-content").raw(NAMESPACES).raw("><office:automatic-styles>");
        if (anyShown()) {
            x.raw("<style:style style:name=\"taHidden\" style:family=\"table\">")
                    .raw("<style:table-properties table:display=\"false\"/></style:style>");
        }
        // column widths
        for (int s = 0; s < book.getSheetCount(); s++) {
            Sheet sheet = book.getSheet(s);
            int widths = Math.max(sheet.usedColumns(), sheet.widthExtent());
            for (int c = 0; c < widths; c++) {
                double w = sheet.getColumnWidth(c);
                // one style per run of equal widths: a sheet whose every column was given a
                // width would otherwise carry 16384 styles of it
                if (w > 0 && (c == 0 || sheet.getColumnWidth(c - 1) != w)) {
                    x.raw("<style:style").attr("style:name", "co" + s + "_" + c).raw(" style:family=\"table-column\">")
                            .raw("<style:table-column-properties")
                            .attr("style:column-width", millimetres(w * MM_PER_CHARACTER)).raw("/></style:style>");
                }
            }
            // row heights, one style for each that differs
            HashSet<String> heights = new HashSet<String>();
            int tall = sheet.rowHeightExtent();
            for (int r = 0; r < tall; r++) {
                double h = sheet.getRowHeight(r);
                if (h > 0 && heights.add(rowStyleName(s, h))) {
                    x.raw("<style:style").attr("style:name", rowStyleName(s, h)).raw(" style:family=\"table-row\">")
                            .raw("<style:table-row-properties")
                            .attr("style:row-height", millimetres(h * 25.4 / 72))
                            .raw(" style:use-optimal-row-height=\"false\"/></style:style>");
                }
            }
        }
        int formats = book.formatCount();
        boolean[] hasDataStyle = new boolean[formats];
        for (int i = 1; i < formats; i++) {
            hasDataStyle[i] = book.format(i).writeOds(x, "N" + i);
        }
        // one cell style for each number format and style the cells use, the header row's bold
        HashSet<String> seen = new HashSet<String>();
        ArrayList<int[]> used = new ArrayList<int[]>();
        for (int s = 0; s < book.getSheetCount(); s++) {
            Sheet sheet = book.getSheet(s);
            boolean header = sheet.isHeaderRow();
            for (int[] span : sheet.columnStyleSpans()) {
                collect(span[2], span[3], seen, used);
            }
            int styled = sheet.rowStyleExtent();
            for (int r = 0; r < styled; r++) {
                int[] own = sheet.rowStyle(r);
                if (own != null) {
                    collect(own[0], own[1], seen, used);
                }
            }
            for (int r = 0; r < sheet.usedRows(); r++) {
                Cell[] cells = sheet.rowCells(r);
                for (int c = 0; cells != null && c < cells.length; c++) {
                    boolean bold = header && r == 0;
                    if (cells[c] != null && seen.add(cellStyleName(cells[c], bold))) {
                        used.add(new int[] {cells[c].format, cells[c].style, bold ? 1 : 0});
                    }
                }
            }
        }
        for (int[] u : used) {
            String name = cellStyleName(u[0], u[1], u[2] == 1);
            if (name == null) {
                continue;
            }
            CellStyle look = book.style(u[1]);
            if (u[2] == 1) {
                look = look.withBold(true);
            }
            x.raw("<style:style").attr("style:name", name)
                    .raw(" style:family=\"table-cell\" style:parent-style-name=\"Default\"");
            if (u[0] < formats && hasDataStyle[u[0]]) {
                x.attr("style:data-style-name", "N" + u[0]);
            }
            x.raw(">");
            writeLook(x, look);
            x.raw("</style:style>");
        }
        // the looks conditional formats apply, one style per rule
        for (int s = 0; s < book.getSheetCount(); s++) {
            List<ConditionalFormat> rules = book.getSheet(s).getConditionalFormats();
            for (int i = 0; i < rules.size(); i++) {
                if (rules.get(i).getType() != ConditionalFormat.COLOR_SCALE) {
                    x.raw("<style:style").attr("style:name", "cf" + s + "_" + i)
                            .raw(" style:family=\"table-cell\" style:parent-style-name=\"Default\">");
                    writeLook(x, rules.get(i).getFormat());
                    x.raw("</style:style>");
                }
            }
        }
        x.raw("</office:automatic-styles><office:body><office:spreadsheet>");
        // The formulas are written with the meaning they have here, which is Excel's: a
        // criterion is a wildcard pattern for the whole cell. An OpenDocument file that does not
        // say so is read with regular expressions, and COUNTIF(range,"*et") counts nothing.
        // Text compares without case here as in Excel, and OpenDocument's default is with it.
        x.raw("<table:calculation-settings table:case-sensitive=\"false\" table:use-wildcards=\"true\"")
                .raw(" table:use-regular-expressions=\"false\"")
                .raw(" table:search-criteria-must-apply-to-whole-cell=\"true\"");
        if (book.isDate1904()) {
            x.raw("><table:null-date table:date-value=\"1904-01-01\"/></table:calculation-settings>");
        } else {
            x.raw("/>");
        }
        writeValidations(x);
        int pictures = 0;
        for (int s = 0; s < book.getSheetCount(); s++) {
            firstPicture = pictures + 1;
            writeSheet(x, book.getSheet(s), s);
            pictures += book.getSheet(s).getPictures().size();
        }
        if (book.getSheetCount() == 0) {
            // a spreadsheet has at least one table, as the XLSX writer's placeholder sheet
            x.raw("<table:table table:name=\"Sheet1\"><table:table-column/><table:table-row><table:table-cell/>"
                    + "</table:table-row></table:table>");
        }
        String[] names = book.getDefinedNames();
        if (names.length > 0) {
            x.raw("<table:named-expressions>");
            for (String nameItem : names) {
                String key = FormulaParser.asciiUpper(nameItem);
                writeName(x, nameItem, book.definedNameNode(nameItem), book.getDefinedName(nameItem),
                        book.odsNameText.contains(key), book.odsNameBase.get(key),
                        book.odsNamedExpressions.contains(key),
                        book.getSheetCount() > 0 ? book.getSheet(0).getName() : null);
            }
            x.raw("</table:named-expressions>");
        }
        x.raw("</office:spreadsheet></office:body></office:document-content>");
    }

    // one name of a table:named-expressions; unread is OpenDocument text nothing could read,
    // written back as it was read, since it is still a formula LibreOffice reads
    private static void writeName(XmlOut x, String nameItem, Node node, String text, boolean unread, String readBase,
            boolean asExpression, String baseSheet) throws IOException {
        if (node == null) {
            if (text != null && unread) {
                x.raw("<table:named-expression").attr("table:name", nameItem).attr("table:expression", text);
                if (readBase != null) {
                    x.attr("table:base-cell-address", readBase);
                }
                x.raw("/>");
            }
            return;
        }
        // a reference to the row above is stored wrapped, as the last row; LibreOffice
        // does not wrap, so the base cell is moved far enough that nothing has to
        int[] reach = FormulaParser.reach(node);
        Node expression = reach[0] == 0 && reach[1] == 0 ? node : FormulaParser.fromCell(node, reach[0], reach[1]);
        String printed = FormulaParser.print(expression, true);
        // a name for plain cells is a named range, as LibreOffice writes it; anything
        // else is an expression
        if (expression.kind == Node.REF && !asExpression
                && printed.length() > 2 && printed.charAt(0) == '['
                && printed.charAt(printed.length() - 1) == ']') {
            x.raw("<table:named-range").attr("table:name", nameItem)
                    .attr("table:cell-range-address", printed.substring(1, printed.length() - 1));
        } else {
            x.raw("<table:named-expression").attr("table:name", nameItem)
                    .attr("table:expression", printed);
        }
        if (baseSheet != null) {
            StringBuilder base = new StringBuilder("$");
            FormulaParser.appendSheetName(base, baseSheet);
            base.append(".$");
            FormulaParser.appendColumn(base, reach[1]);
            x.attr("table:base-cell-address", base.append('$').append(reach[0] + 1).toString());
        }
        x.raw("/>");
    }

    // the names only this sheet's formulas use, inside its table as LibreOffice writes them
    private static void writeLocalNames(XmlOut x, Sheet sheet) throws IOException {
        if (sheet.localNames.isEmpty()) {
            return;
        }
        x.raw("<table:named-expressions>");
        for (String nameItem : sheet.localNames) {
            String key = FormulaParser.asciiUpper(nameItem);
            writeName(x, nameItem, sheet.localNodes.get(key), sheet.localFormulas.get(key), true,
                    sheet.odsNameBase.get(key), sheet.odsNamedExpressions.contains(key), sheet.getName());
        }
        x.raw("</table:named-expressions>");
    }

    private static String millimetres(double mm) {
        return FormulaParser.numberText(Math.floor(mm * 100 + 0.5) / 100) + "mm";
    }

    private void writeSheet(XmlOut x, Sheet sheet, int index) throws IOException {
        x.raw("<table:table").attr("table:name", sheet.getName());
        if (sheet.fileState != null && anyShown()) {
            x.raw(" table:style-name=\"taHidden\"");
        }
        if (sheet.isProtected()) {
            x.raw(" table:protected=\"true\"");
        }
        x.raw(">");
        int columns = Math.max(1, Math.max(Math.max(sheet.usedColumns(), sheet.widthExtent()), sheet.hiddenColumnExtent()));
        for (int[] span : sheet.columnStyleSpans()) {
            columns = Math.max(columns, span[1] + 1);
        }
        int styleStart = 0;
        for (int c = 0; c < columns;) {
            double w = sheet.getColumnWidth(c);
            boolean hidden = sheet.isColumnHidden(c);
            if (c == 0 || sheet.getColumnWidth(c - 1) != w) {
                styleStart = c;
            }
            int[] style = sheet.columnStyle(c);
            int end = c + 1;
            while (end < columns && sheet.getColumnWidth(end) == w && sheet.isColumnHidden(end) == hidden
                    && sameStyle(style, sheet.columnStyle(end))) {
                end++;
            }
            x.raw("<table:table-column");
            if (end - c > 1) {
                x.attr("table:number-columns-repeated", end - c);
            }
            if (w > 0) {
                x.attr("table:style-name", "co" + index + "_" + styleStart);
            }
            if (hidden) {
                x.raw(" table:visibility=\"collapse\"");
            }
            if (style != null) {
                x.attr("table:default-cell-style-name", lineStyleName(style));
            }
            x.raw("/>");
            c = end;
        }
        int rows = Math.max(Math.max(sheet.usedRows(), sheet.outlineExtent()),
                Math.max(sheet.rowHeightExtent(), sheet.rowStyleExtent()));
        anchors.clear();
        int[] lastAnchor = new int[0];
        for (int i = 0; i < sheet.getMergedRegionCount(); i++) {
            int[] region = sheet.getMergedRegion(i);
            anchors.put(key(region[0], region[1]), region);
            rows = Math.max(rows, region[0] + 1);
            if (region[0] >= lastAnchor.length) {
                int[] grown = new int[region[0] + 1];
                for (int k = lastAnchor.length; k < grown.length; k++) {
                    grown[k] = -1;
                }
                System.arraycopy(lastAnchor, 0, grown, 0, lastAnchor.length);
                lastAnchor = grown;
            }
            lastAnchor[region[0]] = Math.max(lastAnchor[region[0]], region[1]);
        }
        frames.clear();
        sheetPictures = sheet.getPictures();
        framedSheet = sheet.getName();
        framed = sheet;
        for (int k = 0; k < sheetPictures.size(); k++) {
            SheetPicture p = sheetPictures.get(k);
            Long at = key(p.getRow(), p.getColumn());
            List<Integer> list = frames.get(at);
            if (list == null) {
                list = new ArrayList<Integer>();
                frames.put(at, list);
            }
            list.add(Integer.valueOf(firstPicture + k));
            rows = Math.max(rows, p.getRow() + 1);
            if (p.getRow() >= lastAnchor.length) {
                int[] grown = new int[p.getRow() + 1];
                for (int i = lastAnchor.length; i < grown.length; i++) {
                    grown[i] = -1;
                }
                System.arraycopy(lastAnchor, 0, grown, 0, lastAnchor.length);
                lastAnchor = grown;
            }
            lastAnchor[p.getRow()] = Math.max(lastAnchor[p.getRow()], p.getColumn());
        }
        boolean header = sheet.isHeaderRow();
        int depth = 0;
        int emptyRows = 0;
        for (int r = 0; r < rows; r++) { //NOPMD AvoidReassigningLoopVariables - a run of like rows is one step
            int level = sheet.getRowOutlineLevel(r);
            Cell[] cells = sheet.rowCells(r);
            // a merged region starts at a cell even when the cell is empty
            int content = contentEnd(sheet, r, r < lastAnchor.length ? lastAnchor[r] : -1);
            int rule = lastValidated(sheet, r);
            int last = Math.max(content, rule);
            boolean hidden = sheet.isRowHidden(r);
            double height = sheet.getRowHeight(r);
            int[] style = sheet.rowStyle(r);
            boolean tall = height > 0 || style != null;
            if (last < 0 && level == depth && !hidden && !tall) {
                emptyRows++;
                continue;
            }
            emptyRows = flushEmptyRows(x, emptyRows);
            for (; depth < level; depth++) {
                x.raw("<table:table-row-group>");
            }
            for (; depth > level; depth--) {
                x.raw("</table:table-row-group>");
            }
            if (last < 0 && !hidden && !tall) {
                emptyRows++;
                continue;
            }
            if (hidden || tall) {
                int like = r + 1;
                // rows of one height with nothing in them are written once
                while (last < 0 && like < rows && like - r < Node.MAX_ROW && sheet.getRowHeight(like) == height
                        && sameStyle(style, sheet.rowStyle(like)) && sheet.isRowHidden(like) == hidden
                        && sheet.getRowOutlineLevel(like) == level && lastValidated(sheet, like) < 0
                        && contentEnd(sheet, like, like < lastAnchor.length ? lastAnchor[like] : -1) < 0) {
                    like++;
                }
                x.raw("<table:table-row");
                if (like - r > 1) {
                    x.attr("table:number-rows-repeated", like - r);
                }
                if (height > 0) {
                    x.attr("table:style-name", rowStyleName(index, height));
                }
                if (style != null) {
                    x.attr("table:default-cell-style-name", lineStyleName(style));
                }
                x.raw(hidden ? " table:visibility=\"collapse\">" : ">");
                if (last < 0) {
                    x.raw("<table:table-cell/></table:table-row>");
                    r = like - 1;
                    continue;
                }
            } else {
                x.raw("<table:table-row>");
            }
            int emptyCells = 0;
            for (int c = 0; c <= last; c++) {
                if (c > content && rule >= c) {
                    emptyCells = writeRuleCells(x, sheet, index, r, c, last, emptyCells);
                    break;
                }
                Cell cell = cells != null && c < cells.length ? cells[c] : null;
                int[] region = anchors.isEmpty() ? null : anchors.get(key(r, c));
                cellFrames = frames.isEmpty() ? null : frames.get(key(r, c));
                cellValidation = validationName(sheet, index, r, c);
                boolean empty = cell == null || cell.value == null && cell.formulaText == null && cell.style == 0 && cell.format == 0
                        && cell.comment == null && cell.link == null && !sheet.standsOut(cell, r);
                if (empty && region == null && cellFrames == null && cellValidation == null) {
                    emptyCells++;
                    continue;
                }
                emptyCells = flushEmptyCells(x, emptyCells);
                writeCell(x, empty ? null : cell, header && r == 0, region);
                cellFrames = null;
            }
            x.raw("</table:table-row>");
        }
        flushEmptyRows(x, emptyRows);
        for (; depth > 0; depth--) {
            x.raw("</table:table-row-group>");
        }
        writeRowsPastData(x, sheet, index, rows);
        if (rows == 0 && sheet.hiddenRowExtent() == 0 && sheet.getDataValidations().isEmpty()) {
            x.raw("<table:table-row><table:table-cell/></table:table-row>");
        }
        writeLocalNames(x, sheet);
        writeConditionalFormats(x, sheet, index);
        x.raw("</table:table>");
    }

    // the last of a row's cells that holds something, or `anchor` when that is further
    private static int contentEnd(Sheet sheet, int row, int anchor) {
        Cell[] cells = sheet.rowCells(row);
        if (cells != null) {
            for (int c = cells.length - 1; c > anchor; c--) {
                if (cells[c] != null && (cells[c].value != null || cells[c].formulaText != null || cells[c].style != 0 || cells[c].format != 0
                        || cells[c].comment != null || cells[c].link != null
                        || sheet.standsOut(cells[c], row))) {
                    return c;
                }
            }
        }
        return anchor;
    }

    // LibreOffice's own extension, which it reads and writes for conditional formats
    private static void writeConditionalFormats(XmlOut x, Sheet sheet, int index) throws IOException {
        List<ConditionalFormat> rules = sheet.getConditionalFormats();
        if (rules.isEmpty()) {
            return;
        }
        String quoted = "'" + sheet.getName().replace("'", "''") + "'.";
        x.raw("<calcext:conditional-formats>");
        for (int i = 0; i < rules.size(); i++) {
            ConditionalFormat f = rules.get(i);
            String first = quoted + XlsxWriter.cellRef(f.getFirstRow(), f.getFirstColumn());
            x.raw("<calcext:conditional-format").attr("calcext:target-range-address",
                    first + ":" + quoted + XlsxWriter.cellRef(f.getLastRow(), f.getLastColumn())).raw(">");
            if (f.getType() == ConditionalFormat.COLOR_SCALE) {
                x.raw("<calcext:color-scale><calcext:color-scale-entry calcext:value=\"0\" calcext:type=\"minimum\"")
                        .attr("calcext:color", hex(f.getLowColor()))
                        .raw("/><calcext:color-scale-entry calcext:value=\"0\" calcext:type=\"maximum\"")
                        .attr("calcext:color", hex(f.getHighColor())).raw("/></calcext:color-scale>");
            } else {
                x.raw("<calcext:condition").attr("calcext:apply-style-name", "cf" + index + "_" + i)
                        .attr("calcext:value", conditionValue(f)).attr("calcext:base-cell-address", first).raw("/>");
            }
            x.raw("</calcext:conditional-format>");
        }
        x.raw("</calcext:conditional-formats>");
    }

    private static String conditionValue(ConditionalFormat f) {
        switch (f.getType()) {
            case ConditionalFormat.GREATER:
                return ">" + XlsxWriter.num(f.getValue());
            case ConditionalFormat.LESS:
                return "<" + XlsxWriter.num(f.getValue());
            case ConditionalFormat.BETWEEN:
                return "between(" + XlsxWriter.num(f.getValue()) + "," + XlsxWriter.num(f.getUpperValue()) + ")";
            case ConditionalFormat.CONTAINS:
                return "contains-text(\"" + f.getText().replace("\"", "\"\"") + "\")";
            case ConditionalFormat.TOP:
                return "top-elements(" + (int) f.getValue() + ")";
            case ConditionalFormat.BOTTOM:
                return "bottom-elements(" + (int) f.getValue() + ")";
            default:
                return "=" + XlsxWriter.num(f.getValue());
        }
    }

    // the validation the cell being written names, null for none
    private String cellValidation;

    private void validationAttr(XmlOut x) throws IOException {
        if (cellValidation != null) {
            x.attr("table:content-validation-name", cellValidation);
            cellValidation = null;
        }
    }

    private static String validationName(Sheet sheet, int index, int r, int c) {
        List<DataValidation> list = sheet.getDataValidations();
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).covers(r, c)) {
                return "val" + index + "_" + i;
            }
        }
        return null;
    }

    // a file whose sheets are all hidden opens with them all shown
    private boolean anyShown() {
        for (int i = 0; i < book.getSheetCount(); i++) {
            if (book.getSheet(i).fileState == null) {
                return true;
            }
        }
        return false;
    }

    private static int lastValidated(Sheet sheet, int r) {
        int last = -1;
        for (DataValidation d : sheet.getDataValidations()) {
            if (r >= d.getFirstRow() && r <= d.getLastRow()) {
                last = Math.max(last, Math.min(d.getLastColumn(), Node.MAX_COL));
            }
        }
        return last;
    }

    // the first column past `c` at which the rule of a cell in row `r` may be another
    private static int ruleChange(Sheet sheet, int r, int c) {
        int next = Node.MAX_COL + 1;
        for (DataValidation d : sheet.getDataValidations()) {
            if (r >= d.getFirstRow() && r <= d.getLastRow()) {
                if (d.getFirstColumn() > c) {
                    next = Math.min(next, d.getFirstColumn());
                } else if (d.getLastColumn() >= c) {
                    next = Math.min(next, d.getLastColumn() + 1);
                }
            }
        }
        return next;
    }

    // the cells from `c` to `last` that hold nothing but a rule, each run of them once
    private int writeRuleCells(XmlOut x, Sheet sheet, int index, int r, int c, int last, int emptyCells)
            throws IOException {
        int empty = emptyCells;
        for (int at = c; at <= last;) {
            int end = Math.min(ruleChange(sheet, r, at), last + 1);
            String name = validationName(sheet, index, r, at);
            if (name == null) {
                empty += end - at;
            } else {
                empty = flushEmptyCells(x, empty);
                x.raw("<table:table-cell");
                if (end - at > 1) {
                    x.attr("table:number-columns-repeated", end - at);
                }
                x.attr("table:content-validation-name", name).raw("/>");
            }
            at = end;
        }
        return empty;
    }

    // the rows from `from` on, which hold nothing but rules and may be hidden, each run of like
    // rows once: a rule over a whole column is a million rows long
    private void writeRowsPastData(XmlOut x, Sheet sheet, int index, int from) throws IOException {
        int end = sheet.hiddenRowExtent();
        for (DataValidation d : sheet.getDataValidations()) {
            end = Math.max(end, Math.min(d.getLastRow(), Node.MAX_ROW) + 1);
        }
        List<int[]> hidden = sheet.hiddenRuns(true);
        int run = 0;
        for (int r = from; r < end;) {
            int next = end;
            for (DataValidation d : sheet.getDataValidations()) {
                next = nearer(next, r, d.getFirstRow());
                next = nearer(next, r, d.getLastRow() + 1);
            }
            while (run < hidden.size() && hidden.get(run)[1] < r) {
                run++;
            }
            if (run < hidden.size()) {
                next = nearer(next, r, hidden.get(run)[0]);
                next = nearer(next, r, hidden.get(run)[1] + 1);
            }
            x.raw("<table:table-row");
            if (next - r > 1) {
                x.attr("table:number-rows-repeated", next - r);
            }
            x.raw(sheet.isRowHidden(r) ? " table:visibility=\"collapse\">" : ">");
            int last = lastValidated(sheet, r);
            if (last < 0) {
                x.raw("<table:table-cell/>");
            } else {
                writeRuleCells(x, sheet, index, r, 0, last, 0);
            }
            x.raw("</table:table-row>");
            r = next;
        }
    }

    private static int nearer(int next, int r, int edge) {
        return edge > r && edge < next ? edge : next;
    }

    private void writeValidations(XmlOut x) throws IOException {
        boolean any = false;
        for (int s = 0; s < book.getSheetCount(); s++) {
            List<DataValidation> list = book.getSheet(s).getDataValidations();
            for (int i = 0; i < list.size(); i++) {
                if (!any) {
                    x.raw("<table:content-validations>");
                    any = true;
                }
                DataValidation d = list.get(i);
                x.raw("<table:content-validation").attr("table:name", "val" + s + "_" + i)
                        .attr("table:condition", condition(d)).attr("table:allow-empty-cell", "true")
                        .attr("table:base-cell-address", "'" + book.getSheet(s).getName().replace("'", "''") + "'."
                                + XlsxWriter.cellRef(d.getFirstRow(), d.getFirstColumn()))
                        .raw("><table:error-message table:display=\"true\" table:message-type=\"stop\">");
                if (d.getMessage() != null) {
                    x.raw("<text:p>").text(d.getMessage(), false).raw("</text:p>");
                }
                x.raw("</table:error-message></table:content-validation>");
            }
        }
        if (any) {
            x.raw("</table:content-validations>");
        }
    }

    static String condition(DataValidation d) {
        // (the bounds are parted by a comma: with the semicolon a formula has, LibreOffice
        // drops the rule)
        String lo = DataValidation.fmt(d.getMinimum());
        String hi = DataValidation.fmt(d.getMaximum());
        switch (d.getType()) {
            case DataValidation.WHOLE:
                return "of:cell-content-is-whole-number() and cell-content-is-between(" + lo + "," + hi + ")";
            case DataValidation.DECIMAL:
                return "of:cell-content-is-decimal-number() and cell-content-is-between(" + lo + "," + hi + ")";
            case DataValidation.TEXT_LENGTH:
                return "of:cell-content-text-length-is-between(" + lo + "," + hi + ")";
            default:
                break;
        }
        List<String> items = d.writtenChoices();
        if (items == null) {
            String src = d.getSource();
            Node n = d.sourceNode();
            return "of:cell-content-is-in-list(" + (n == null ? src : FormulaParser.print(n, true)) + ")";
        }
        StringBuilder b = new StringBuilder("of:cell-content-is-in-list(");
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                b.append(';');
            }
            b.append('"').append(items.get(i).replace("\"", "\"\"")).append('"');
        }
        return b.append(')').toString();
    }

    // the rule a condition written by `condition` (or by an office suite in the same forms)
    // states, over a placeholder range; null for a condition this model has no rule for
    static DataValidation parseValidation(String cond) {
        String c = cond.startsWith("of:") ? cond.substring(3) : cond;
        String list = "cell-content-is-in-list(";
        if (c.startsWith(list) && c.endsWith(")")) {
            String body = c.substring(list.length(), c.length() - 1).trim();
            if (!body.startsWith("\"")) {
                try {
                    return DataValidation.list(0, 0, 0, 0,
                            "=" + FormulaParser.print(FormulaParser.parse(body, true), false));
                } catch (FormulaSyntaxException e) {
                    return null;
                }
            }
            ArrayList<String> items = new ArrayList<String>();
            StringBuilder item = new StringBuilder();
            boolean quoted = false;
            for (int i = 0; i < body.length(); i++) {
                char ch = body.charAt(i);
                if (ch == '"') {
                    if (quoted && i + 1 < body.length() && body.charAt(i + 1) == '"') {
                        item.append('"');
                        i++;
                    } else {
                        quoted = !quoted;
                    }
                } else if (ch == ';' && !quoted) {
                    items.add(item.toString());
                    item.setLength(0);
                } else if (quoted) {
                    item.append(ch);
                }
            }
            items.add(item.toString());
            return DataValidation.ofChoices(items);
        }
        int type = c.startsWith("cell-content-is-whole-number()") ? DataValidation.WHOLE
                : c.startsWith("cell-content-is-decimal-number()") ? DataValidation.DECIMAL
                : c.startsWith("cell-content-text-length-is-between(") ? DataValidation.TEXT_LENGTH : -1;
        int open = c.lastIndexOf("between(");
        if (type < 0 || open < 0 || !c.endsWith(")")) {
            return null;
        }
        String args = c.substring(open + 8, c.length() - 1);
        int semi = args.indexOf(';') >= 0 ? args.indexOf(';') : args.indexOf(',');
        if (semi < 0) {
            return null;
        }
        try {
            return DataValidation.between(type, 0, 0, 0, 0, Double.parseDouble(args.substring(0, semi).trim()),
                    Double.parseDouble(args.substring(semi + 1).trim()));
        } catch (NumberFormatException bad) {
            return null;
        }
    }

    private static int flushEmptyRows(XmlOut x, int count) throws IOException {
        if (count > 0) {
            x.raw("<table:table-row");
            if (count > 1) {
                x.attr("table:number-rows-repeated", count);
            }
            x.raw("><table:table-cell/></table:table-row>");
        }
        return 0;
    }

    private static int flushEmptyCells(XmlOut x, int count) throws IOException {
        if (count > 0) {
            x.raw("<table:table-cell");
            if (count > 1) {
                x.attr("table:number-columns-repeated", count);
            }
            x.raw("/>");
        }
        return 0;
    }

    /// The part of a second, as a point and up to nine digits with the trailing zeros dropped.
    private static void nanoDigits(StringBuilder sb, long nanos) {
        if (nanos <= 0) {
            return;
        }
        String digits = String.valueOf(1000000000L + nanos).substring(1);
        int end = digits.length();
        while (digits.charAt(end - 1) == '0') {
            end--;
        }
        sb.append('.').append(digits.substring(0, end));
    }

    private static void two(StringBuilder sb, long v) {
        if (v < 10) {
            sb.append('0');
        }
        sb.append(v);
    }

    private static String rowStyleName(int sheet, double height) {
        return "ro" + sheet + "_" + Math.round(height * 100);
    }

    // the style a row or a run of columns gives its cells
    private static void collect(int format, int style, HashSet<String> seen, ArrayList<int[]> used) {
        String name = cellStyleName(format, style, false);
        if (name != null && seen.add(name)) {
            used.add(new int[] {format, style, 0});
        }
    }

    private static String lineStyleName(int[] style) {
        String name = cellStyleName(style[0], style[1], false);
        return name == null ? "Default" : name;
    }

    private static boolean sameStyle(int[] a, int[] b) {
        return a == null || b == null ? a == b : a[0] == b[0] && a[1] == b[1]; //NOPMD CompareObjectsWithEquals - whether both are null
    }

    private static String cellStyleName(Cell cell, boolean bold) {
        String name = cellStyleName(cell.format, cell.style, bold);
        return name == null ? "" : name;
    }

    /// The name of the automatic style of a number format and a style, null for the plain one.
    private static String cellStyleName(int format, int style, boolean bold) {
        if (format == 0 && style == 0 && !bold) {
            return null;
        }
        return (bold ? "ch" : "ce") + format + (style == 0 ? "" : "_" + style);
    }

    /// The properties of a style, in the order the schema wants them.
    private static void writeLook(XmlOut x, CellStyle s) throws IOException {
        boolean cellProps = s.getFillColor() != CellStyle.NO_COLOR || s.getVerticalAlignment() != CellStyle.VALIGN_BOTTOM
                || s.isWrap() || s.getAlignment() != CellStyle.ALIGN_GENERAL || s.getBorders() != 0
                || s.getRotation() != 0;
        if (cellProps) {
            x.raw("<style:table-cell-properties");
            if (s.getFillColor() != CellStyle.NO_COLOR) {
                x.attr("fo:background-color", hex(s.getFillColor()));
            }
            if (s.getVerticalAlignment() == CellStyle.VALIGN_TOP) {
                x.raw(" style:vertical-align=\"top\"");
            } else if (s.getVerticalAlignment() == CellStyle.VALIGN_MIDDLE) {
                x.raw(" style:vertical-align=\"middle\"");
            }
            if (s.isWrap()) {
                x.raw(" fo:wrap-option=\"wrap\"");
            }
            if (s.getRotation() == CellStyle.ROTATION_STACKED) {
                x.raw(" style:direction=\"ttb\"");
            } else if (s.getRotation() != 0) {
                x.attr("style:rotation-angle", s.getRotation() < 0 ? 360 + s.getRotation() : s.getRotation());
            }
            int b = s.getBorders();
            if (b == CellStyle.BORDER_ALL) {
                x.attr("fo:border", THIN);
            } else if (b != 0) {
                x.attr("fo:border-top", (b & CellStyle.BORDER_TOP) != 0 ? THIN : "none")
                        .attr("fo:border-bottom", (b & CellStyle.BORDER_BOTTOM) != 0 ? THIN : "none")
                        .attr("fo:border-left", (b & CellStyle.BORDER_LEFT) != 0 ? THIN : "none")
                        .attr("fo:border-right", (b & CellStyle.BORDER_RIGHT) != 0 ? THIN : "none");
            }
            if (s.getAlignment() != CellStyle.ALIGN_GENERAL) {
                // without it LibreOffice aligns by the value and ignores the paragraph's
                x.raw(" style:text-align-source=\"fix\"");
            }
            x.raw("/>");
        }
        if (s.getAlignment() != CellStyle.ALIGN_GENERAL) {
            String a = s.getAlignment() == CellStyle.ALIGN_LEFT ? "start"
                    : s.getAlignment() == CellStyle.ALIGN_CENTER ? "center" : "end";
            x.raw("<style:paragraph-properties").attr("fo:text-align", a).raw("/>");
        }
        if (s.isBold() || s.isItalic() || s.isUnderline() || s.isStrikethrough() || s.getTextColor() != CellStyle.NO_COLOR
                || s.getFontName() != null || s.getFontSize() > 0) {
            x.raw("<style:text-properties");
            if (s.getFontName() != null) {
                x.attr("fo:font-family", s.getFontName());
            }
            if (s.getFontSize() > 0) {
                x.attr("fo:font-size", s.getFontSize() + "pt");
            }
            if (s.isBold()) {
                x.raw(" fo:font-weight=\"bold\"");
            }
            if (s.isItalic()) {
                x.raw(" fo:font-style=\"italic\"");
            }
            if (s.isUnderline()) {
                x.raw(" style:text-underline-style=\"solid\" style:text-underline-width=\"auto\""
                        + " style:text-underline-color=\"font-color\"");
            }
            if (s.isStrikethrough()) {
                x.raw(" style:text-line-through-style=\"solid\"");
            }
            if (s.getTextColor() != CellStyle.NO_COLOR) {
                x.attr("fo:color", hex(s.getTextColor()));
            }
            x.raw("/>");
        }
    }

    private static final String HEX = "0123456789abcdef";

    // the line LibreOffice writes for a thin cell border
    private static final String THIN = "0.74pt solid #000000";

    /// A colour as OpenDocument writes it, such as `#ff0000`.
    static String hex(int rgb) {
        StringBuilder sb = new StringBuilder(7).append('#');
        for (int shift = 20; shift >= 0; shift -= 4) {
            sb.append(HEX.charAt((rgb >> shift) & 0xf));
        }
        return sb.toString();
    }

    private void writeCell(XmlOut x, Cell cell, boolean bold, int[] region) throws IOException {
        if (cell == null) {
            x.raw("<table:table-cell");
            validationAttr(x);
            spans(x, region);
            closeCell(x);
            return;
        }
        Object v = cell.value;
        if (v instanceof Double) {
            double d = ((Double) v).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                v = CellError.NUM;
            }
        }
        x.raw("<table:table-cell");
        validationAttr(x);
        String styleName = cellStyleName(cell.format, cell.style, bold);
        if (styleName != null) {
            x.attr("table:style-name", styleName);
        } else if (cell.sheet != null && cell.sheet.standsOut(cell, cell.row)) {
            // a plain cell of a styled row or column says so, or it would take their style
            x.raw(" table:style-name=\"Default\"");
        }
        spans(x, region);
        if (cell.formula != null) {
            x.attr("table:formula", "of:=" + FormulaParser.print(cell.formula, true));
            if (cell.arrayFormula || book.spreads(cell)) {
                // a one-cell matrix: LibreOffice then calculates the formula over arrays, as
                // this evaluator did, instead of meeting each range at the formula's row
                int cols = cell.arrayFormula ? cell.arrayCols : 1;
                int rows = cell.arrayFormula ? cell.arrayRows : 1;
                x.raw(" table:number-matrix-columns-spanned=\"" + cols + "\" table:number-matrix-rows-spanned=\""
                        + rows + "\"");
            }
        } else if (cell.formulaText != null && cell.odsSyntax) {
            x.attr("table:formula", "of:=" + cell.formulaText);
        }
        String shown = null;
        CellFormat format = book.format(cell.format);
        if (v instanceof Double) {
            double d = ((Double) v).doubleValue();
            // past Excel's last day a date has no four-digit year, and the number is kept instead
            // a serial before day 1, and day 60 -- Excel's 29 February 1900 -- are no dates
            // of the 1900 calendar an OpenDocument file can name, so outside a time-only
            // format it stays a number under its date style
            if (format.isDate() && d >= 0 && d <= DateFunctions.LAST_DAY && (d >= 1 || format.isTimeOnly())
                    && (book.isDate1904() || Math.floor(d) != 60 || format.isTimeOnly())) {
                StringBuilder sb = new StringBuilder();
                // nanoseconds, so a time reads back as the number it was, not whole seconds
                long nanos = (long) Math.floor((d - Math.floor(d)) * 86400.0E9 + 0.5);
                double day = Math.floor(d);
                if (nanos >= 86400000000000L) {
                    nanos = 0;
                    day += 1;
                }
                long seconds = nanos / 1000000000L;
                if (format.isTimeOnly()) {
                    // whole seconds and the part of one apart: nanoseconds of a long duration
                    // pass what a long holds
                    long total = (long) (Math.floor(d) * 86400) + nanos / 1000000000L;
                    if (day > Math.floor(d)) {
                        total = (long) (day * 86400);
                    }
                    long totalNanos = nanos;
                    sb.append("PT");
                    two(sb, total / 3600);
                    sb.append('H');
                    two(sb, total / 60 % 60);
                    sb.append('M');
                    two(sb, total % 60);
                    nanoDigits(sb, totalNanos % 1000000000L);
                    sb.append('S');
                    x.raw(" office:value-type=\"time\"").attr("office:time-value", sb.toString());
                } else {
                    int[] f = DateUtil.fields(day, book.isDate1904());
                    // day 60 of the 1900 system is a day no calendar has
                    if (f[1] == 2 && f[2] == 29 && !DateUtil.isLeapYear(f[0])) {
                        f[2] = 28;
                    }
                    sb.append(f[0]).append('-');
                    two(sb, f[1]);
                    sb.append('-');
                    two(sb, f[2]);
                    if (nanos != 0) {
                        sb.append('T');
                        two(sb, seconds / 3600);
                        sb.append(':');
                        two(sb, seconds / 60 % 60);
                        sb.append(':');
                        two(sb, seconds % 60);
                        nanoDigits(sb, nanos % 1000000000L);
                    }
                    x.raw(" office:value-type=\"date\"").attr("office:date-value", sb.toString());
                }
            } else {
                x.raw(format.isGeneral() || format.code().indexOf('%') < 0 ? " office:value-type=\"float\""
                        : " office:value-type=\"percentage\"").attr("office:value", FormulaParser.numberText(d));
            }
            shown = format.format(v, book.isDate1904());
        } else if (v instanceof Boolean) {
            boolean b = ((Boolean) v).booleanValue();
            x.raw(" office:value-type=\"boolean\"").attr("office:boolean-value", b ? "true" : "false");
            shown = b ? "TRUE" : "FALSE";
        } else if (v instanceof CellError) {
            x.raw(" office:value-type=\"string\" office:string-value=\"\" calcext:value-type=\"error\"");
            shown = v == CellError.CIRCULAR ? "Err:522" : v.toString(); //NOPMD CompareObjectsWithEquals - an error value is a constant
        } else if (v instanceof String) {
            x.raw(" office:value-type=\"string\"");
            shown = (String) v;
        }
        boolean empty = shown == null || shown.length() == 0;
        if (empty && cell.comment == null && cell.link == null) {
            closeCell(x);
            return;
        }
        x.raw(">");
        writeFrames(x);
        if (cell.comment != null) {
            x.raw("<office:annotation><text:p>");
            paragraphs(x, cell.comment);
            x.raw("</text:p></office:annotation>");
        }
        x.raw("<text:p>");
        if (cell.link != null) {
            x.raw("<text:a").attr("xlink:href", cell.link).raw(" xlink:type=\"simple\">");
        }
        if (!empty) {
            // a link runs inside one paragraph, so its text keeps to one line
            paragraphs(x, cell.link != null ? shown.replace('\n', ' ') : shown);
        }
        if (cell.link != null) {
            x.raw("</text:a>");
        }
        x.raw("</text:p></table:table-cell>");
    }

    // the end of a cell with no text: empty, or holding the pictures anchored to it
    private void closeCell(XmlOut x) throws IOException {
        if (cellFrames == null) {
            x.raw("/>");
            return;
        }
        x.raw(">");
        writeFrames(x);
        x.raw("</table:table-cell>");
    }

    private static void spans(XmlOut x, int[] region) throws IOException {
        if (region != null) {
            x.attr("table:number-columns-spanned", region[3] - region[1] + 1)
                    .attr("table:number-rows-spanned", region[2] - region[0] + 1);
        }
    }

    /// Text inside a paragraph: XML collapses runs of spaces and has no place for a tab or a
    /// line break, so the format has elements for them.
    private static void paragraphs(XmlOut x, String s) throws IOException {
        int n = s.length();
        int start = 0;
        for (int i = 0; i < n; i++) {
            char c = s.charAt(i);
            boolean space = c == ' ' && (i == 0 || i == n - 1 || s.charAt(i - 1) == ' ' || s.charAt(i - 1) == '\n');
            if (c != '\n' && c != '\t' && c != '\r' && !space) {
                continue;
            }
            if (i > start) {
                x.text(s.substring(start, i), false);
            }
            start = i + 1;
            if (c == '\n') {
                x.raw("</text:p><text:p>");
            } else if (c == '\t') {
                x.raw("<text:tab/>");
            } else if (space) {
                x.raw("<text:s/>");
            }
        }
        if (start < n) {
            x.text(s.substring(start), false);
        }
    }
}
