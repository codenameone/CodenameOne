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

import com.codename1.impl.office.ChartXml;
import com.codename1.impl.office.Rgb;
import com.codename1.impl.xml.XmlOut;
import com.codename1.io.zip.ZipArchiveOutputStream;
import com.codename1.util.StringUtil;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.zip.ZipEntry;

/// Writes a workbook as an Excel file.
///
/// The parts and the order of the elements inside them follow the schema of the format, to
/// which Excel holds a file strictly: an element out of order is a file it offers to repair.
final class XlsxWriter {
    private int[] tableBase = new int[0];
    private static final String HEAD = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n";
    private static final String MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    private static final String REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String PACKAGE_REL = "http://schemas.openxmlformats.org/package/2006/relationships";
    private static final int FIRST_CUSTOM_FORMAT = 164;

    private static final int MAX_SHEET_NAME = 31;
    private static final int MAX_FORMULA = 8192;
    private static final int MAX_TEXT = 32767;
    private final Workbook book;
    private final ArrayList<String> strings = new ArrayList<String>();
    private final HashMap<String, Integer> stringIndex = new HashMap<String, Integer>();
    // per entry of strings: the rich `si` element it is written as, or null for plain text
    private final ArrayList<String> stringRich = new ArrayList<String>();
    // the index of each rich `si` element, kept apart from plain text of the same characters
    private final HashMap<String, Integer> richIndex = new HashMap<String, Integer>();
    private int stringUses;
    // the cell formats the sheets use, each a number format and a style; the first is the
    // plain General one every cell without a style attribute has
    private final ArrayList<Integer> xfFormats = new ArrayList<Integer>();
    private final ArrayList<CellStyle> xfStyles = new ArrayList<CellStyle>();
    private final HashMap<String, Integer> xfIndex = new HashMap<String, Integer>();
    private boolean formulas;
    // the looks of the conditional formats of every sheet, the dxf records of the styles
    private ArrayList<Object> dxfs;
    private List<Object[]> keptChartSheets;

    XlsxWriter(Workbook book) {
        this.book = book;
    }

    /// Excel's limits, checked before anything is written. Excel repairs a file past one by
    /// dropping or cutting what is over it, so the caller hears of it here instead; shortening
    /// a name behind the caller's back would also leave every formula naming it pointing at
    /// nothing. `Workbook.setExcelLimitsEnforced(false)` writes the file as it is.
    private void checkLimits() throws IOException {
        for (String name : book.getDefinedNames()) {
            String text = storedName(name);
            if (text != null && text.length() + 1 > MAX_FORMULA) {
                throw new IOException("Excel takes formulas of up to " + MAX_FORMULA + " characters: the name " + name);
            }
        }
        for (int i = 0; i < book.getSheetCount(); i++) {
            Sheet sheet = book.getSheet(i);
            String name = sheet.getName();
            // a name read as written keeps Excel's `_xHHHH_` escapes, each one character to Excel
            if (XlsxReader.unescape(name).length() > MAX_SHEET_NAME) {
                throw new IOException("Excel takes sheet names of up to " + MAX_SHEET_NAME + " characters: " + name);
            }
            int rows = sheet.usedRows();
            for (int r = 0; r < rows; r++) {
                Cell[] cells = sheet.rowCells(r);
                if (cells == null) {
                    continue;
                }
                for (int c = 0; c < cells.length; c++) {
                    Cell cell = cells[c];
                    if (cell == null) {
                        continue;
                    }
                    // measured as written, prefixes included: the stricter of the two lengths
                    String formula = storedFormula(cell);
                    if (formula != null && formula.length() + 1 > MAX_FORMULA) {
                        throw new IOException("Excel takes formulas of up to " + MAX_FORMULA + " characters: "
                                + name + "!" + ref(r, c));
                    }
                    if (formula == null && cell.value instanceof String
                            && ((String) cell.value).length() > MAX_TEXT) {
                        throw new IOException("Excel takes text of up to " + MAX_TEXT + " characters in a cell: "
                                + name + "!" + ref(r, c));
                    }
                }
            }
        }
    }

    /// A formula as the file holds it, with the prefixes newer functions take; null for none.
    private static String storedFormula(Cell cell) {
        if (cell.formula != null) {
            return FormulaParser.print(cell.formula, false);
        }
        return cell.formulaText != null && !cell.odsSyntax ? cell.formulaText : null;
    }

    /// What a defined name refers to, as the file holds it.
    private String storedName(String name) {
        Node node = book.definedNameNode(name);
        if (node != null) {
            return FormulaParser.print(node, false);
        }
        return book.odsNameText.contains(FormulaParser.asciiUpper(name)) ? null : book.getDefinedName(name);
    }

    void write(OutputStream out) throws IOException {
        xf(0, CellStyle.DEFAULT);
        if (book.isExcelLimitsEnforced()) {
            checkLimits();
        }
        collectStrings();
        ZipArchiveOutputStream zip = new ZipArchiveOutputStream(out);
        int sheets = Math.max(1, book.getSheetCount());
        // the drawing of each sheet with charts, numbered from one; 0 for a sheet without
        int[] drawingOf = new int[sheets];
        int drawings = 0;
        int chartCount = 0;
        for (int i = 0; i < book.getSheetCount(); i++) {
            int n = book.getSheet(i).getCharts().size();
            if (n > 0 || !book.getSheet(i).getPictures().isEmpty()) {
                drawingOf[i] = ++drawings;
                chartCount += n;
            }
        }
        // the global number of each sheet's first table, less one: tables are numbered
        // across the workbook, and their ids must be unique in it
        tableBase = new int[sheets];
        int tableCount = 0;
        for (int i = 0; i < book.getSheetCount(); i++) {
            tableBase[i] = tableCount;
            tableCount += book.getSheet(i).getTables().size();
        }
        boolean[] imageTypes = new boolean[IMAGE_EXTENSIONS.length];
        for (int i = 0; i < book.getSheetCount(); i++) {
            for (SheetPicture p : book.getSheet(i).getPictures()) {
                imageTypes[imageType(p.getMime())] = true;
            }
        }

        XmlOut x = part(zip, "[Content_Types].xml");
        x.raw(HEAD).raw("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">")
                .raw("<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>")
                .raw("<Default Extension=\"xml\" ContentType=\"application/xml\"/>")
                .raw("<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>");
        for (int i = 1; i <= sheets; i++) {
            x.raw("<Override PartName=\"/xl/worksheets/sheet").raw(i).raw(".xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>");
        }
        boolean anyNotes = false;
        for (int i = 0; i < book.getSheetCount(); i++) {
            if (!notes(book.getSheet(i)).isEmpty()) {
                anyNotes = true;
                x.raw("<Override PartName=\"/xl/comments").raw(i + 1)
                        .raw(".xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.comments+xml\"/>");
            }
        }
        boolean anyThreads = false;
        for (int i = 0; i < book.getSheetCount(); i++) {
            if (hasThreads(book.getSheet(i))) {
                anyThreads = true;
                x.raw("<Override PartName=\"/xl/threadedComments/threadedComment").raw(i + 1)
                        .raw(".xml\" ContentType=\"application/vnd.ms-excel.threadedcomments+xml\"/>");
            }
        }
        if (anyThreads) {
            x.raw("<Override PartName=\"/xl/persons/person.xml\" ContentType=\"application/vnd.ms-excel.person+xml\"/>");
        }
        boolean svg = false;
        for (int i = 0; i < book.getSheetCount(); i++) {
            for (SheetPicture p : book.getSheet(i).getPictures()) {
                svg |= p.xlsxSvg != null;
            }
        }
        if (svg) {
            x.raw("<Default Extension=\"svg\" ContentType=\"image/svg+xml\"/>");
        }
        for (int t = 0; t < IMAGE_EXTENSIONS.length; t++) {
            if (imageTypes[t]) {
                x.raw("<Default").attr("Extension", IMAGE_EXTENSIONS[t]).attr("ContentType", IMAGE_TYPES[t]).raw("/>");
            }
        }
        if (anyNotes) {
            x.raw("<Default Extension=\"vml\" ContentType=\"application/vnd.openxmlformats-officedocument.vmlDrawing\"/>");
        }
        for (int i = 1; i <= tableCount; i++) {
            x.raw("<Override PartName=\"/xl/tables/table").raw(i).raw(".xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.table+xml\"/>");
        }
        for (int i = 1; i <= drawings; i++) {
            x.raw("<Override PartName=\"/xl/drawings/drawing").raw(i).raw(".xml\" ContentType=\"application/vnd.openxmlformats-officedocument.drawing+xml\"/>");
        }
        for (int i = 1; i <= chartCount; i++) {
            x.raw("<Override PartName=\"/xl/charts/chart").raw(i).raw(".xml\" ContentType=\"application/vnd.openxmlformats-officedocument.drawingml.chart+xml\"/>");
        }
        // a histogram's chartex part, numbered as its c:chart fallback is
        int ex = 0;
        for (int i = 0; i < book.getSheetCount(); i++) {
            if (drawingOf[i] == 0) {
                continue;
            }
            for (SheetChart sc : book.getSheet(i).getCharts()) {
                ex++;
                if (sc.getType() == SheetChart.HISTOGRAM) {
                    x.raw("<Override PartName=\"/xl/charts/chartEx").raw(ex)
                            .raw(".xml\" ContentType=\"").raw(CHARTEX_TYPE).raw("\"/>");
                }
            }
        }
        if (book.xlsxTheme != null) {
            x.raw("<Override PartName=\"/xl/theme/theme1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.theme+xml\"/>");
        }
        if (book.xlsxConnections != null) {
            x.raw("<Override PartName=\"/xl/connections.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.connections+xml\"/>");
        }
        x.raw("<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>")
                .raw("<Override PartName=\"/xl/sharedStrings.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sharedStrings+xml\"/>");
        for (Object[] kept : keptChartSheets()) {
            @SuppressWarnings("unchecked")
            java.util.Map<String, String> types = (java.util.Map<String, String>) ((Object[]) kept[0])[4];
            @SuppressWarnings("unchecked")
            java.util.Map<String, String> renamed = (java.util.Map<String, String>) kept[1];
            for (java.util.Map.Entry<String, String> e : renamed.entrySet()) {
                x.raw("<Override").attr("PartName", "/" + e.getValue()).attr("ContentType", types.get(e.getKey())).raw("/>");
            }
        }
        x.raw("</Types>");
        end(zip, x);

        x = part(zip, "_rels/.rels");
        x.raw(HEAD).raw("<Relationships xmlns=\"").raw(PACKAGE_REL).raw("\">")
                .raw("<Relationship Id=\"rId1\" Type=\"").raw(REL).raw("/officeDocument\" Target=\"xl/workbook.xml\"/>")
                .raw("</Relationships>");
        end(zip, x);

        x = part(zip, "xl/workbook.xml");
        writeWorkbook(x, sheets);
        end(zip, x);
        writePersons(zip);

        x = part(zip, "xl/_rels/workbook.xml.rels");
        x.raw(HEAD).raw("<Relationships xmlns=\"").raw(PACKAGE_REL).raw("\">");
        for (int i = 1; i <= sheets; i++) {
            x.raw("<Relationship Id=\"rId").raw(i).raw("\" Type=\"").raw(REL).raw("/worksheet\" Target=\"worksheets/sheet")
                    .raw(i).raw(".xml\"/>");
        }
        x.raw("<Relationship Id=\"rId").raw(sheets + 1).raw("\" Type=\"").raw(REL).raw("/styles\" Target=\"styles.xml\"/>")
                .raw("<Relationship Id=\"rId").raw(sheets + 2).raw("\" Type=\"").raw(REL)
                .raw("/sharedStrings\" Target=\"sharedStrings.xml\"/>");
        if (!persons().isEmpty()) {
            x.raw("<Relationship Id=\"rIdp\" Type=\"").raw(THREADED_REL)
                    .raw("/person\" Target=\"persons/person.xml\"/>");
        }
        if (book.xlsxTheme != null) {
            x.raw("<Relationship Id=\"rId").raw(sheets + 3).raw("\" Type=\"").raw(REL)
                    .raw("/theme\" Target=\"theme/theme1.xml\"/>");
        }
        if (book.xlsxConnections != null) {
            x.raw("<Relationship Id=\"rId").raw(sheets + 4).raw("\" Type=\"").raw(REL)
                    .raw("/connections\" Target=\"connections.xml\"/>");
        }
        for (Object[] kept : keptChartSheets()) {
            @SuppressWarnings("unchecked")
            java.util.Map<String, String> renamed = (java.util.Map<String, String>) kept[1];
            String main = null;
            for (String to : renamed.values()) {
                if (to.startsWith("xl/chartsheets/")) {
                    main = to;
                }
            }
            x.raw("<Relationship Id=\"").raw((String) kept[2]).raw("\" Type=\"").raw(REL)
                    .raw("/chartsheet\" Target=\"").raw(main.substring(3)).raw("\"/>");
        }
        x.raw("</Relationships>");
        end(zip, x);

        for (int i = 0; i < sheets; i++) {
            x = part(zip, "xl/worksheets/sheet" + (i + 1) + ".xml");
            Sheet sh = i < book.getSheetCount() ? book.getSheet(i) : null;
            writeSheet(x, sh, drawingOf[i] > 0);
            end(zip, x);
            if (sh != null) {
                writeAnnotations(zip, sh, i + 1, drawingOf[i]);
            }
        }

        int chart = 0;
        int image = 0;
        for (int i = 0; i < book.getSheetCount(); i++) {
            if (drawingOf[i] == 0) {
                continue;
            }
            Sheet sheet = book.getSheet(i);
            List<SheetChart> charts = sheet.getCharts();
            int d = drawingOf[i];
            x = part(zip, "xl/drawings/_rels/drawing" + d + ".xml.rels");
            x.raw(HEAD).raw("<Relationships xmlns=\"").raw(PACKAGE_REL).raw("\">");
            for (int k = 0; k < charts.size(); k++) {
                x.raw("<Relationship Id=\"rId").raw(k + 1).raw("\" Type=\"").raw(REL)
                        .raw("/chart\" Target=\"../charts/chart").raw(chart + k + 1).raw(".xml\"/>");
                if (charts.get(k).getType() == SheetChart.HISTOGRAM) {
                    x.raw("<Relationship Id=\"rIdEx").raw(k + 1).raw("\" Type=\"").raw(CHARTEX_REL)
                            .raw("\" Target=\"../charts/chartEx").raw(chart + k + 1).raw(".xml\"/>");
                }
            }
            List<SheetPicture> pictures = sheet.getPictures();
            for (int k = 0; k < pictures.size(); k++) {
                x.raw("<Relationship Id=\"rId").raw(charts.size() + k + 1).raw("\" Type=\"").raw(REL)
                        .raw("/image\" Target=\"../media/image").raw(image + k + 1).raw(".")
                        .raw(IMAGE_EXTENSIONS[imageType(pictures.get(k).getMime())]).raw("\"/>");
            }
            int links = 0;
            for (SheetPicture pic : pictures) {
                String link = pic.xlsxLink;
                if (link != null) {
                    links++;
                    x.raw("<Relationship Id=\"rId").raw(charts.size() + pictures.size() + links).raw("\" Type=\"")
                            .raw(REL).raw("/hyperlink\"").attr("Target", link)
                            .raw(link.startsWith("#") ? "/>" : " TargetMode=\"External\"/>");
                }
            }
            for (int k = 0; k < pictures.size(); k++) {
                if (pictures.get(k).xlsxSvg != null) {
                    // the vector original Office shows in place of the raster blip
                    x.raw("<Relationship Id=\"rIdSvg").raw(k + 1).raw("\" Type=\"").raw(REL)
                            .raw("/image\" Target=\"../media/image").raw(image + k + 1).raw(".svg\"/>");
                }
            }
            x.raw("</Relationships>");
            end(zip, x);
            x = part(zip, "xl/drawings/drawing" + d + ".xml");
            writeDrawing(x, charts, pictures);
            end(zip, x);
            for (SheetPicture p : pictures) {
                image++;
                zip.putNextEntry(new ZipEntry("xl/media/image" + image + "." + IMAGE_EXTENSIONS[imageType(p.getMime())]));
                byte[] b = p.bytes();
                zip.write(b, 0, b.length);
                zip.closeEntry();
                if (p.xlsxSvg != null) {
                    zip.putNextEntry(new ZipEntry("xl/media/image" + image + ".svg"));
                    zip.write(p.xlsxSvg, 0, p.xlsxSvg.length);
                    zip.closeEntry();
                }
            }
            for (SheetChart sc : charts) {
                chart++;
                x = part(zip, "xl/charts/chart" + chart + ".xml");
                if (sc.xlsxSource != null) {
                    x.raw(HEAD).raw(sc.xlsxSource);
                } else {
                    writeChart(x, dataOf(sheet, sc), sc);
                }
                end(zip, x);
                if (sc.getType() == SheetChart.HISTOGRAM) {
                    x = part(zip, "xl/charts/chartEx" + chart + ".xml");
                    writeHistogram(x, dataOf(sheet, sc), sc);
                    end(zip, x);
                }
            }
        }

        x = part(zip, "xl/styles.xml");
        writeStyles(x);
        end(zip, x);

        if (book.xlsxTheme != null) {
            x = part(zip, "xl/theme/theme1.xml");
            x.raw(HEAD).raw(book.xlsxTheme);
            end(zip, x);
        }

        if (book.xlsxConnections != null) {
            x = part(zip, "xl/connections.xml");
            x.raw(HEAD).raw(book.xlsxConnections);
            end(zip, x);
        }

        x = part(zip, "xl/sharedStrings.xml");
        x.raw(HEAD).raw("<sst xmlns=\"").raw(MAIN).raw("\"").attr("count", stringUses).attr("uniqueCount", strings.size())
                .raw(">");
        for (int i = 0; i < strings.size(); i++) {
            String s = strings.get(i);
            String rich = stringRich.get(i);
            if (rich != null && rich.length() > 0) {
                x.raw(rich);
                continue;
            }
            x.raw(needsPreserve(s) ? "<si><t xml:space=\"preserve\">" : "<si><t>").text(s, true).raw("</t></si>");
        }
        x.raw("</sst>");
        end(zip, x);
        for (Object[] kept : keptChartSheets()) {
            writeChartSheetParts(zip, kept);
        }
        zip.finish();
    }

    // each chart sheet of the source that still has its place, as {record, new part names
    // by source path, relation id}; a chart sheet whose worksheet was deleted, whose name a
    // worksheet now has, or whose chart names a sheet that is gone is dropped
    private List<Object[]> keptChartSheets() {
        if (keptChartSheets != null) {
            return keptChartSheets;
        }
        keptChartSheets = new ArrayList<Object[]>();
        if (book.xlsxChartSheets == null) {
            return keptChartSheets;
        }
        ArrayList<String> names = new ArrayList<String>();
        for (Object[] r : book.xlsxChartSheets) {
            names.add((String) r[0]);
        }
        HashMap<String, Integer> numbers = new HashMap<String, Integer>();
        int k = 0;
        for (Object[] r : book.xlsxChartSheets) {
            String name = (String) r[0];
            boolean ok = r[2] == null || indexOfSheet((Sheet) r[2]) >= 0;
            for (int i = 0; ok && i < book.getSheetCount(); i++) {
                if (book.getSheet(i).getName().equalsIgnoreCase(name)) {
                    ok = false;
                }
            }
            for (Object o : (java.util.Set<?>) r[5]) {
                String s = (String) o;
                if (ok && book.getSheet(s) == null && !names.contains(s)) {
                    ok = false;
                }
            }
            if (!ok) {
                continue;
            }
            k++;
            @SuppressWarnings("unchecked")
            java.util.Map<String, byte[]> parts = (java.util.Map<String, byte[]>) r[3];
            HashMap<String, String> renamed = new HashMap<String, String>();
            boolean first = true;
            for (String p : parts.keySet()) {
                if (p.endsWith(".rels")) {
                    continue;
                }
                if (first) {
                    renamed.put(p, "xl/chartsheets/sheet" + k + ".xml");
                    first = false;
                    continue;
                }
                // a name the writer's own parts never take: the source's stem numbered from 9001
                int slash = p.lastIndexOf('/');
                int dot = p.lastIndexOf('.');
                if (dot <= slash) {
                    dot = p.length();
                }
                int digits = dot;
                while (digits > slash + 1 && p.charAt(digits - 1) >= '0' && p.charAt(digits - 1) <= '9') {
                    digits--;
                }
                String stem = p.substring(0, digits);
                Integer n = numbers.get(stem);
                n = Integer.valueOf(n == null ? 9001 : n.intValue() + 1);
                numbers.put(stem, n);
                renamed.put(p, stem + n + p.substring(dot));
            }
            keptChartSheets.add(new Object[] {r, renamed, "rIdCs" + k});
        }
        return keptChartSheets;
    }

    private int indexOfSheet(Sheet s) {
        for (int i = 0; i < book.getSheetCount(); i++) {
            if (book.getSheet(i) == s) { //NOPMD CompareObjectsWithEquals - the same sheet, not an equal one
                return i;
            }
        }
        return -1;
    }

    // the written order of sheets: an Integer worksheet index, or a kept chart sheet
    private List<Object> sheetOrder(int sheets) {
        ArrayList<Object> order = new ArrayList<Object>();
        List<Object[]> kept = keptChartSheets();
        for (int i = 0; i < sheets; i++) {
            for (Object[] c : kept) {
                if (i < book.getSheetCount() && ((Object[]) c[0])[2] == book.getSheet(i)) { //NOPMD CompareObjectsWithEquals - the same sheet, not an equal one
                    order.add(c);
                }
            }
            order.add(Integer.valueOf(i));
        }
        for (Object[] c : kept) {
            if (((Object[]) c[0])[2] == null) {
                order.add(c);
            }
        }
        return order;
    }

    // a kept chart sheet's parts as the source wrote them, under their new names, with each
    // relation pointing at its target's new name
    private static void writeChartSheetParts(ZipArchiveOutputStream zip, Object[] kept) throws IOException {
        @SuppressWarnings("unchecked")
        java.util.Map<String, byte[]> parts = (java.util.Map<String, byte[]>) ((Object[]) kept[0])[3];
        @SuppressWarnings("unchecked")
        java.util.Map<String, String> renamed = (java.util.Map<String, String>) kept[1];
        for (java.util.Map.Entry<String, String> e : renamed.entrySet()) {
            String from = e.getKey();
            String to = e.getValue();
            byte[] b = parts.get(from);
            zip.putNextEntry(new ZipEntry(to));
            zip.write(b, 0, b.length);
            zip.closeEntry();
            int slash = from.lastIndexOf('/');
            byte[] rels = parts.get(from.substring(0, slash + 1) + "_rels/" + from.substring(slash + 1) + ".rels");
            if (rels != null) {
                int toSlash = to.lastIndexOf('/');
                byte[] out = retargeted(new String(rels, "UTF-8"), from.substring(0, slash + 1), renamed)
                        .getBytes("UTF-8");
                zip.putNextEntry(new ZipEntry(to.substring(0, toSlash + 1) + "_rels/" + to.substring(toSlash + 1) + ".rels"));
                zip.write(out, 0, out.length);
                zip.closeEntry();
            }
        }
    }

    // relations markup with each internal Target renamed to its part's new file name; the
    // carried parts keep their folders, so only the last segment changes
    static String retargeted(String rels, String dir, java.util.Map<String, String> renamed) {
        StringBuilder b = new StringBuilder(rels.length());
        int from = 0;
        for (int at = rels.indexOf(" Target=\""); at >= 0; at = rels.indexOf(" Target=\"", at + 1)) {
            int start = at + 9;
            int end = rels.indexOf('"', start);
            if (end < 0) {
                break;
            }
            // the parts are known by their names, and the markup has them escaped
            String target = XlsxReader.unescapeXml(rels.substring(start, end));
            String abs = target.startsWith("/") ? target.substring(1) : XlsxReader.normalize(dir + target);
            String to = renamed.get(abs);
            b.append(rels, from, start);
            if (to == null) {
                b.append(rels, start, end);
            } else {
                int cut = target.lastIndexOf('/');
                b.append(escaped(target.substring(0, cut + 1) + to.substring(to.lastIndexOf('/') + 1)));
            }
            from = end;
        }
        return b.append(rels.substring(from)).toString();
    }

    private static String escaped(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;");
    }

    private static XmlOut part(ZipArchiveOutputStream zip, String name) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        return new XmlOut(zip);
    }

    private static void end(ZipArchiveOutputStream zip, XmlOut x) throws IOException {
        x.flush();
        zip.closeEntry();
    }

    private static boolean needsPreserve(String s) {
        int n = s.length();
        if (n == 0) {
            return false;
        }
        char first = s.charAt(0);
        char last = s.charAt(n - 1);
        return first <= ' ' || last <= ' ' || s.indexOf('\n') >= 0;
    }

    private void collectStrings() {
        for (int s = 0; s < book.getSheetCount(); s++) {
            Sheet sheet = book.getSheet(s);
            int rows = sheet.usedRows();
            for (int r = 0; r < rows; r++) {
                Cell[] cells = sheet.rowCells(r);
                if (cells == null) {
                    continue;
                }
                for (Cell cell : cells) {
                    if (cell == null) {
                        continue;
                    }
                    // the same test as writeCell's: an OpenDocument formula that could not be
                    // read is written as its value, and a text value needs its shared string
                    if (storedFormula(cell) != null) {
                        formulas = true;
                    } else if (cell.value instanceof String) {
                        stringUses++;
                        String text = (String) cell.value;
                        String rich = richOf(cell);
                        if (rich != null) {
                            if (!richIndex.containsKey(rich)) {
                                richIndex.put(rich, Integer.valueOf(strings.size()));
                                strings.add(text);
                                stringRich.add(rich);
                            }
                        } else if (!stringIndex.containsKey(text)) {
                            stringIndex.put(text, Integer.valueOf(strings.size()));
                            strings.add(text);
                            stringRich.add(null);
                        }
                    }
                }
            }
        }
    }

    /// The rich shared string `cell` was read with, while its value is still that text.
    private static String richOf(Cell cell) {
        return cell.rich != null && cell.rich.length() > 0 && cell.value instanceof String
                && cell.value.equals(cell.richText) ? cell.rich : null;
    }

    // for each sheet the source had, its place in the written order, or -1 for one that was taken
    // out or renamed; chart sheets count, as they do for a localSheetId
    private int[] builtinPlaces() {
        String[] read = book.xlsxBuiltinSheets;
        int[] places = new int[read == null ? 0 : read.length];
        List<Object> order = sheetOrder(book.getSheetCount());
        for (int i = 0; i < places.length; i++) {
            places[i] = -1;
            for (int k = 0; k < order.size(); k++) {
                Object o = order.get(k);
                String now;
                String then;
                if (o instanceof Integer) {
                    Sheet s = book.getSheet(((Integer) o).intValue());
                    now = s.getName();
                    // null for a sheet added since, whatever it is called
                    then = s.xlsxReadName;
                } else {
                    now = (String) ((Object[]) ((Object[]) o)[0])[0];
                    then = now;
                }
                if (read[i].equals(then) && read[i].equals(now)) {
                    places[i] = k;
                }
            }
        }
        return places;
    }

    // whether a built-in name's text still says what it did: it names sheets, each of which has
    // to be there under that name
    private boolean builtinHolds(String text, int[] places) {
        for (int i = 0; text != null && i < places.length; i++) {
            String name = book.xlsxBuiltinSheets[i];
            if (places[i] < 0 && (names(text, name + "!", true) || names(text, "'" + StringUtil.replaceAll(name, "'", "''") + "'!", false))) {
                return false;
            }
        }
        return true;
    }

    // whether a text has the name of a sheet, and not the end of a longer one: "Data!" is in "MyData!"
    private static boolean names(String text, String sheet, boolean bare) {
        for (int at = text.indexOf(sheet); at >= 0; at = text.indexOf(sheet, at + 1)) {
            char before = at == 0 ? ',' : text.charAt(at - 1);
            if (bare ? !(Character.isDigit(before) || before == '_' || before == '.' || before == '\''
                    || before >= 'a' && before <= 'z' || before >= 'A' && before <= 'Z' || before > 127) : before != '\'') {
                return true;
            }
        }
        return false;
    }

    // the protection element of a look that is unlocked or hides its formula; it follows
    // the alignment, as the schema orders them
    private static void protection(XmlOut x, CellStyle s) throws IOException {
        x.raw("<protection");
        if (!s.isLocked()) {
            x.raw(" locked=\"0\"");
        }
        if (s.isFormulaHidden()) {
            x.raw(" hidden=\"1\"");
        }
        x.raw("/>");
    }

    private void writeWorkbook(XmlOut x, int sheets) throws IOException {
        x.raw(HEAD).raw("<workbook xmlns=\"").raw(MAIN).raw("\" xmlns:r=\"").raw(REL).raw("\">");
        x.raw(book.isDate1904() ? "<workbookPr date1904=\"1\"/>" : "<workbookPr/>");
        // the tab a workbook opens on has to be one that is shown; with none, all are
        int shown = -1;
        int tab = 0;
        for (Object o : sheetOrder(sheets)) {
            Object state = null;
            if (!(o instanceof Integer)) {
                state = ((Object[]) ((Object[]) o)[0])[1];
            } else if (((Integer) o).intValue() < book.getSheetCount()) {
                state = book.getSheet(((Integer) o).intValue()).fileState;
            }
            if (shown < 0 && (state == null || "visible".equals(state))) {
                shown = tab;
            }
            tab++;
        }
        x.raw("<bookViews><workbookView");
        if (shown > 0) {
            x.attr("activeTab", shown);
        }
        x.raw("/></bookViews><sheets>");
        int sheetId = 0;
        for (Object o : sheetOrder(sheets)) {
            sheetId++;
            if (o instanceof Integer) {
                int i = ((Integer) o).intValue();
                String name = i < book.getSheetCount() ? book.getSheet(i).getName() : "Sheet1";
                x.raw("<sheet").attr("name", name).attr("sheetId", sheetId);
                if (shown >= 0 && i < book.getSheetCount() && book.getSheet(i).fileState != null) {
                    x.attr("state", book.getSheet(i).fileState);
                }
                x.raw(" r:id=\"rId").raw(i + 1).raw("\"/>");
            } else {
                Object[] kept = (Object[]) o;
                Object[] r = (Object[]) kept[0];
                x.raw("<sheet").attr("name", (String) r[0]).attr("sheetId", sheetId);
                if (r[1] != null) {
                    x.attr("state", (String) r[1]);
                }
                x.raw(" r:id=\"").raw((String) kept[2]).raw("\"/>");
            }
        }
        x.raw("</sheets>");
        boolean namesOpen = false;
        for (String nameItem : book.getDefinedNames()) {
            String text = storedName(nameItem);
            if (text == null || isTableName(nameItem)) {
                continue;
            }
            if (!namesOpen) {
                // the schema wants at least one name inside, so the element opens on the first
                x.raw("<definedNames>");
                namesOpen = true;
            }
            x.raw("<definedName").attr("name", nameItem).raw(">").text(text, false).raw("</definedName>");
        }
        // a sheet's own names say which sheet by its position among all of them, chart
        // sheets too, worked out here so a sheet moved, added or removed keeps its names
        int position = -1;
        for (Object o : sheetOrder(sheets)) {
            position++;
            if (!(o instanceof Integer) || ((Integer) o).intValue() >= book.getSheetCount()) {
                continue;
            }
            Sheet sheet = book.getSheet(((Integer) o).intValue());
            for (String nameItem : sheet.localNames) {
                String key = FormulaParser.asciiUpper(nameItem);
                Node node = sheet.localNodes.get(key);
                // OpenDocument text nothing could read is not Excel's syntax
                String text = node != null ? FormulaParser.print(node, false)
                        : sheet.odsNameText.contains(key) ? null : sheet.localFormulas.get(key);
                if (text == null) {
                    continue;
                }
                if (!namesOpen) {
                    x.raw("<definedNames>");
                    namesOpen = true;
                }
                x.raw("<definedName").attr("name", nameItem).attr("localSheetId", position).raw(">")
                        .text(text, false).raw("</definedName>");
            }
        }
        if (book.xlsxBuiltinNames != null) {
            int[] places = builtinPlaces();
            for (String[] d : book.xlsxBuiltinNames) {
                int owner = d[2] == null ? 0 : parseId(d[2].trim());
                if (d[2] != null && (owner >= places.length || places[owner] < 0) || !builtinHolds(d[1], places)) {
                    continue;
                }
                if (!namesOpen) {
                    x.raw("<definedNames>");
                    namesOpen = true;
                }
                x.raw("<definedName").attr("name", d[0]);
                if (d[2] != null) {
                    x.attr("localSheetId", places[owner]);
                }
                if (d[3] != null) {
                    x.attr("hidden", d[3]);
                }
                x.raw(">").text(d[1] == null ? "" : d[1], false).raw("</definedName>");
            }
        }
        if (namesOpen) {
            x.raw("</definedNames>");
        }
        if (formulas) {
            // the values written beside the formulas are this implementation's; a program
            // that calculates is asked to calculate
            x.raw("<calcPr calcId=\"0\" fullCalcOnLoad=\"1\"/>");
        }
        x.raw("</workbook>");
    }

    /// The cell format of a number format and a style, added when it is new.
    private int xf(int format, CellStyle style) {
        String key = format + ":" + style.sourceKey();
        Integer id = xfIndex.get(key);
        if (id == null) {
            id = Integer.valueOf(xfFormats.size());
            xfFormats.add(Integer.valueOf(format));
            xfStyles.add(style);
            xfIndex.put(key, id);
        }
        return id.intValue();
    }

    private static final String HEX = "0123456789ABCDEF";

    /// An opaque ARGB colour as XLSX writes it, such as `FFFF0000`.
    // the unprefixed attributes a sheet was read with, as name/value pairs
    private static void sourceAttributes(XmlOut x, String[] pairs) throws IOException {
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            if (pairs[i].indexOf(':') < 0) {
                x.attr(pairs[i], pairs[i + 1]);
            }
        }
    }

    static String argb(int rgb) {
        StringBuilder sb = new StringBuilder(8).append("FF");
        for (int shift = 20; shift >= 0; shift -= 4) {
            sb.append(HEX.charAt((rgb >> shift) & 0xf));
        }
        return sb.toString();
    }

    /// A solid fill of the theme colour `s` refers to.
    private static String themeFill(CellStyle s) {
        String tint = s.getFillThemeTint();
        return "<fill><patternFill patternType=\"solid\"><fgColor theme=\"" + s.getFillThemeColor() + "\""
                + (tint == null || !isNumber(tint) ? "" : " tint=\"" + tint + "\"")
                + "/><bgColor indexed=\"64\"/></patternFill></fill>";
    }

    // a tint is a number; anything else would need escaping and means nothing to Excel
    private static boolean isNumber(String v) {
        try {
            Double.parseDouble(v);
            return true;
        } catch (NumberFormatException bad) {
            return false;
        }
    }

    private static String fontKey(CellStyle s) {
        return (s.isBold() ? "b" : "") + (s.isItalic() ? "i" : "") + (s.isUnderline() ? "u" : "")
                + (s.isStrikethrough() ? "s" : "") + s.getTextColor() + "|" + s.getTextThemeColor() + "/"
                + s.getTextThemeTint() + "|" + s.getFontSize() + "|" + s.getFontName();
    }

    private static String side(String name, int sides, int bit) {
        return (sides & bit) == 0 ? "<" + name + "/>"
                : "<" + name + " style=\"thin\"><color indexed=\"64\"/></" + name + ">";
    }

    // the source's conditionalFormatting elements when the sheet's rules are still the ones
    // read from them, otherwise only those none of whose rules the model holds
    private static List<Object[]> sourceConditionals(Sheet sheet) {
        return fromSource(sheet) ? sheet.xlsxCfSource : sheet.xlsxRawConditionals;
    }

    private static boolean fromSource(Sheet sheet) {
        return sheet.xlsxCfSource != null && sheet.xlsxCfModel != null
                && sheet.xlsxCfModel.equals(sheet.getConditionalFormats());
    }

    // each entry a CellStyle, or a String the dxf element as the source wrote it
    private ArrayList<Object> dxfs() {
        if (dxfs == null) {
            dxfs = new ArrayList<Object>();
            for (int i = 0; i < book.getSheetCount(); i++) {
                Sheet sheet = book.getSheet(i);
                if (!fromSource(sheet)) {
                    for (ConditionalFormat f : sheet.getConditionalFormats()) {
                        if (f.getType() != ConditionalFormat.COLOR_SCALE && !dxfs.contains(f.getFormat())) {
                            dxfs.add(f.getFormat());
                        }
                    }
                }
                List<Object[]> raws = sourceConditionals(sheet);
                if (raws != null) {
                    for (Object[] r : raws) {
                        for (Object look : (Object[]) r[1]) {
                            if (!dxfs.contains(look)) {
                                dxfs.add(look);
                            }
                        }
                    }
                }
            }
            // only beside differential formats of this writer's own. Every source record goes first at its source index, so the
            // dxfId of a carried part (a table's headerRowDxfId, a pivot table's format, a
            // slicer style, an x14 rule) still names the record it named in the source
            boolean styled = book.xlsxTableStyles != null && ((Object[]) book.xlsxTableStyles[1]).length > 0;
            if (book.xlsxSourceDxfs != null && (styled || !dxfs.isEmpty())) {
                ArrayList<Object> own = dxfs;
                dxfs = new ArrayList<Object>();
                for (Object look : book.xlsxSourceDxfs) {
                    dxfs.add(look);
                }
                for (Object look : own) {
                    if (!dxfs.contains(look)) {
                        dxfs.add(look);
                    }
                }
            }
            if (book.xlsxTableStyles != null) {
                for (Object look : (Object[]) book.xlsxTableStyles[1]) {
                    if (!dxfs.contains(look)) {
                        dxfs.add(look);
                    }
                }
            }
        }
        return dxfs;
    }

    // a differential format: only what a conditional format lays over a cell's own look
    private static void writeDxf(XmlOut x, CellStyle s) throws IOException {
        x.raw("<dxf>");
        if (s.isBold() || s.isItalic() || s.isStrikethrough() || s.isUnderline() || s.getTextColor() != CellStyle.NO_COLOR) {
            x.raw("<font>");
            if (s.isBold()) {
                x.raw("<b/>");
            }
            if (s.isItalic()) {
                x.raw("<i/>");
            }
            if (s.isStrikethrough()) {
                x.raw("<strike/>");
            }
            if (s.isUnderline()) {
                x.raw("<u/>");
            }
            if (s.getTextColor() != CellStyle.NO_COLOR) {
                x.raw("<color").attr("rgb", argb(s.getTextColor())).raw("/>");
            }
            x.raw("</font>");
        }
        if (s.getFillColor() != CellStyle.NO_COLOR) {
            // a dxf's solid fill takes its colour from bgColor, unlike a cell format's
            x.raw("<fill><patternFill patternType=\"solid\"><bgColor").attr("rgb", argb(s.getFillColor()))
                    .raw("/></patternFill></fill>");
        }
        x.raw("</dxf>");
    }

    private static final String[] VALIDATION_TYPES = {"list", "whole", "decimal", "textLength"};

    private static void writeValidations(XmlOut x, Sheet sheet) throws IOException {
        List<DataValidation> list = new ArrayList<DataValidation>();
        for (DataValidation d : sheet.getDataValidations()) {
            // A choice with a comma cannot be said in this format, whose list is one text cut at
            // its commas: cut so, the rule would refuse that very choice, so it is left out.
            List<String> items = d.isRangeSource() ? d.writtenChoices() : null;
            if (items == null) {
                list.add(d);
                continue;
            }
            StringBuilder b = new StringBuilder("\"");
            boolean said = true;
            for (String item : items) {
                // Spaces around a choice are dropped by whoever reads the list, Excel too, and
                // refuse nothing. A choice of nothing else would be gone.
                said &= item.indexOf(',') < 0 && (item.length() == 0 || item.trim().length() > 0);
                if (item.length() > 0) {
                    b.append(b.length() == 1 ? "" : ",").append(item);
                }
            }
            if (said && b.length() > 1) {
                list.add(d.withSource(b.append('"').toString()));
            }
        }
        if (sheet.xlsxDvSource != null && sheet.xlsxDvModel != null && sheet.xlsxDvModel.equals(sheet.getDataValidations())) {
            x.raw(sheet.xlsxDvSource);
            return;
        }
        if (list.isEmpty()) {
            return;
        }
        x.raw("<dataValidations").attr("count", String.valueOf(list.size())).raw(">");
        for (DataValidation d : list) {
            x.raw("<dataValidation").attr("type", VALIDATION_TYPES[d.getType()]);
            if (d.getType() != DataValidation.LIST) {
                x.attr("operator", "between");
            }
            x.attr("allowBlank", "1").attr("showErrorMessage", "1");
            if (d.getMessage() != null) {
                x.attr("error", d.getMessage());
            }
            x.attr("sqref", ref(d.getFirstRow(), d.getFirstColumn()) + ":" + ref(d.getLastRow(), d.getLastColumn()))
                    .raw("><formula1>");
            if (d.getType() == DataValidation.LIST) {
                String src = d.getSource();
                boolean quoted = src.length() > 1 && src.startsWith("\"") && src.endsWith("\"");
                x.text(src.startsWith("=") ? src.substring(1) : d.isRangeSource() ? src
                        : "\"" + (quoted ? src.substring(1, src.length() - 1) : src).replace("\"", "\"\"") + "\"", true);
                x.raw("</formula1>");
            } else {
                x.text(DataValidation.fmt(d.getMinimum()), true).raw("</formula1><formula2>")
                        .text(DataValidation.fmt(d.getMaximum()), true).raw("</formula2>");
            }
            x.raw("</dataValidation>");
        }
        x.raw("</dataValidations>");
    }

    private void writeConditionalFormats(XmlOut x, Sheet sheet) throws IOException {
        List<ConditionalFormat> list = fromSource(sheet) ? new ArrayList<ConditionalFormat>()
                : sheet.getConditionalFormats();
        int priority = 1;
        for (ConditionalFormat f : list) {
            String range = ref(f.getFirstRow(), f.getFirstColumn()) + ":" + ref(f.getLastRow(), f.getLastColumn());
            x.raw("<conditionalFormatting").attr("sqref", range).raw("><cfRule");
            int type = f.getType();
            if (type == ConditionalFormat.COLOR_SCALE) {
                x.raw(" type=\"colorScale\"").attr("priority", priority++).raw("><colorScale>")
                        .raw("<cfvo type=\"min\"/><cfvo type=\"max\"/><color").attr("rgb", argb(f.getLowColor()))
                        .raw("/><color").attr("rgb", argb(f.getHighColor())).raw("/></colorScale></cfRule>");
            } else {
                int dxf = dxfs().indexOf(f.getFormat());
                if (type == ConditionalFormat.CONTAINS) {
                    x.raw(" type=\"containsText\"").attr("dxfId", dxf).attr("priority", priority++)
                            .raw(" operator=\"containsText\"").attr("text", f.getText()).raw("><formula>")
                            .text("NOT(ISERROR(SEARCH(\"" + quoteFormula(f.getText()) + "\","
                                    + ref(f.getFirstRow(), f.getFirstColumn()) + ")))", false)
                            .raw("</formula></cfRule>");
                } else if (type == ConditionalFormat.TOP || type == ConditionalFormat.BOTTOM) {
                    x.raw(" type=\"top10\"").attr("dxfId", dxf).attr("priority", priority++)
                            .attr("rank", (int) f.getValue());
                    if (type == ConditionalFormat.BOTTOM) {
                        x.raw(" bottom=\"1\"");
                    }
                    x.raw("/>");
                } else {
                    String op = type == ConditionalFormat.GREATER ? "greaterThan"
                            : type == ConditionalFormat.LESS ? "lessThan"
                            : type == ConditionalFormat.BETWEEN ? "between" : "equal";
                    x.raw(" type=\"cellIs\"").attr("dxfId", dxf).attr("priority", priority++).attr("operator", op)
                            .raw("><formula>").text(num(f.getValue()), false).raw("</formula>");
                    if (type == ConditionalFormat.BETWEEN) {
                        x.raw("<formula>").text(num(f.getUpperValue()), false).raw("</formula>");
                    }
                    x.raw("</cfRule>");
                }
            }
            x.raw("</conditionalFormatting>");
        }
        List<Object[]> raws = sourceConditionals(sheet);
        if (raws == null) {
            return;
        }
        for (Object[] r : raws) {
            // the source's element as written, its dxfId attributes renumbered into this file's
            renumberedDxfs(x, (String) r[0], (Object[]) r[1]);
        }
    }

    // `raw` with each dxfId attribute in turn pointing at the next of `looks` in this file
    private void renumberedDxfs(XmlOut x, String raw, Object[] looks) throws IOException {
        int from = 0;
        int k = 0;
        for (int at = raw.indexOf(" dxfId=\""); at >= 0 && k < looks.length; at = raw.indexOf(" dxfId=\"", at + 1)) {
            int end = raw.indexOf('"', at + 8);
            x.raw(raw.substring(from, at + 8)).raw(dxfs().indexOf(looks[k++]));
            from = end;
        }
        x.raw(raw.substring(from));
    }

    private static String quoteFormula(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') {
                b.append('"');
            }
            b.append(c);
        }
        return b.toString();
    }

    // a number as a formula writes it, whole numbers without a fraction
    static String num(double d) {
        if (d == Math.floor(d) && Math.abs(d) < 1e15) {
            return Long.toString((long) d);
        }
        return Double.toString(d);
    }

    private static void writeFont(XmlOut x, CellStyle s) throws IOException {
        x.raw("<font>");
        if (s.isBold()) {
            x.raw("<b/>");
        }
        if (s.isItalic()) {
            x.raw("<i/>");
        }
        if (s.isStrikethrough()) {
            x.raw("<strike/>");
        }
        if (s.isUnderline()) {
            x.raw("<u/>");
        }
        x.raw("<sz").attr("val", s.getFontSize() > 0 ? s.getFontSize() : 11).raw("/>");
        if (s.getTextThemeColor() >= 0) {
            x.raw("<color").attr("theme", s.getTextThemeColor());
            if (s.getTextThemeTint() != null) {
                x.attr("tint", s.getTextThemeTint());
            }
            x.raw("/>");
        } else if (s.getTextColor() != CellStyle.NO_COLOR) {
            x.raw("<color").attr("rgb", argb(s.getTextColor())).raw("/>");
        }
        if (s.getFontName() == null) {
            x.raw("<name val=\"Calibri\"/><family val=\"2\"/></font>");
        } else {
            x.raw("<name").attr("val", s.getFontName()).raw("/></font>");
        }
    }

    /// Cell styles: one per number format and style the cells use, the header row's in bold.
    private void writeStyles(XmlOut x) throws IOException {
        int count = book.formatCount();
        int[] ids = new int[count];
        int custom = 0;
        for (int i = 0; i < count; i++) {
            int builtin = CellFormat.builtinId(book.format(i).code());
            ids[i] = builtin >= 0 ? builtin : FIRST_CUSTOM_FORMAT + custom++;
        }
        x.raw(HEAD).raw("<styleSheet xmlns=\"").raw(MAIN).raw("\"");
        if (book.xlsxCellStyles != null && book.xlsxCellStyles.indexOf(" xr:uid=") >= 0) {
            x.raw(" xmlns:xr=\"http://schemas.microsoft.com/office/spreadsheetml/2014/revision\"");
        }
        x.raw(">");
        // the source's custom ids declared with a built-in code, at ids the table left free
        List<String[]> declared = book.xlsxBuiltinCodedFormats;
        int extra = declared == null ? 0 : declared.size();
        int[] extraIds = new int[extra];
        int next = FIRST_CUSTOM_FORMAT + custom;
        for (int i = 0; i < extra; i++) {
            int id = parseId(declared.get(i)[0]);
            boolean taken = id < next || id == Integer.MAX_VALUE;
            for (int j = 0; j < i && !taken; j++) {
                taken = extraIds[j] == id;
            }
            if (taken) {
                id = next;
                for (int j = 0; j < i; j++) {
                    if (extraIds[j] >= id) {
                        id = extraIds[j] + 1;
                    }
                }
            }
            extraIds[i] = id;
        }
        if (custom + extra > 0 || declared != null) {
            x.raw("<numFmts").attr("count", custom + extra).raw(">");
            for (int i = 0; i < count; i++) {
                if (ids[i] >= FIRST_CUSTOM_FORMAT) {
                    x.raw("<numFmt").attr("numFmtId", ids[i]).attr("formatCode", book.format(i).code()).raw("/>");
                }
            }
            for (int i = 0; i < extra; i++) {
                x.raw("<numFmt").attr("numFmtId", extraIds[i]).attr("formatCode", declared.get(i)[1]).raw("/>");
            }
            x.raw("</numFmts>");
        }
        int n = xfFormats.size();
        // fonts and fills shared by the cell formats: font 0 is the plain one, and fills 0
        // and 1 are the two every file has
        ArrayList<CellStyle> fonts = new ArrayList<CellStyle>();
        HashMap<String, Integer> fontIds = new HashMap<String, Integer>();
        ArrayList<Object> fills = new ArrayList<Object>();
        int[] fontOf = new int[n];
        int[] fillOf = new int[n];
        // border 0 is none; one entry for each set of sides the cells use
        ArrayList<Object> borders = new ArrayList<Object>();
        borders.add(Integer.valueOf(0));
        int[] borderOf = new int[n];
        fonts.add(CellStyle.DEFAULT);
        fontIds.put(fontKey(CellStyle.DEFAULT), Integer.valueOf(0));
        for (int i = 0; i < n; i++) {
            CellStyle s = xfStyles.get(i);
            String[] raw = s.xlsxSource;
            String k = raw != null && raw[0] != null ? raw[0] : fontKey(s);
            Integer f = fontIds.get(k);
            if (f == null) {
                f = Integer.valueOf(fonts.size());
                fonts.add(s);
                fontIds.put(k, f);
            }
            fontOf[i] = f.intValue();
            Object sides = raw != null && raw[2] != null ? (Object) raw[2] : Integer.valueOf(s.getBorders());
            int b = borders.indexOf(sides);
            if (b < 0) {
                b = borders.size();
                borders.add(sides);
            }
            borderOf[i] = b;
            if (raw != null && raw[1] != null || s.getFillColor() != CellStyle.NO_COLOR || s.getFillThemeColor() >= 0) {
                Object color = raw != null && raw[1] != null ? (Object) raw[1]
                        : s.getFillThemeColor() >= 0 ? (Object) themeFill(s) : Integer.valueOf(s.getFillColor());
                int at = fills.indexOf(color);
                if (at < 0) {
                    at = fills.size();
                    fills.add(color);
                }
                fillOf[i] = at + 2;
            }
        }
        // the source's named cell styles, their fonts, fills and borders in the tables above
        List<String[]> named = book.xlsxNamedStyles;
        int[][] namedIds = named == null ? null : new int[named.size()][];
        for (int i = 0; namedIds != null && i < namedIds.length; i++) {
            String[] raw = named.get(i);
            int font = 0;
            if (raw[0] != null) {
                Integer f = fontIds.get(raw[0]);
                if (f == null) {
                    f = Integer.valueOf(fonts.size());
                    fonts.add(CellStyle.DEFAULT.sourced(new String[] {raw[0], null, null, null}));
                    fontIds.put(raw[0], f);
                }
                font = f.intValue();
            }
            int fill = "1".equals(raw[6]) ? 1 : 0;
            if (raw[1] != null) {
                int at = fills.indexOf(raw[1]);
                if (at < 0) {
                    at = fills.size();
                    fills.add(raw[1]);
                }
                fill = at + 2;
            }
            int border = 0;
            if (raw[2] != null) {
                border = borders.indexOf(raw[2]);
                if (border < 0) {
                    border = borders.size();
                    borders.add(raw[2]);
                }
            }
            int fmt = 0;
            if (raw[3] != null) {
                int builtin = CellFormat.builtinId(raw[3]);
                // the reader added every code it declares to the book's table
                int k = builtin >= 0 ? -1 : book.formatId(raw[3]);
                fmt = builtin >= 0 ? builtin : k < ids.length ? ids[k] : 0;
            }
            namedIds[i] = new int[] {fmt, font, fill, border};
        }
        // the source's fonts nothing above uses, after the ones in use
        List<String> srcFonts = book.xlsxFonts;
        for (int i = 1; srcFonts != null && i < srcFonts.size(); i++) {
            String raw = srcFonts.get(i);
            if (raw != null && !raw.equals(book.xlsxDefaultFont) && fontIds.get(raw) == null) {
                fontIds.put(raw, Integer.valueOf(fonts.size()));
                fonts.add(CellStyle.DEFAULT.sourced(new String[] {raw, null, null, null}));
            }
        }
        x.raw("<fonts").attr("count", fonts.size()).raw(">");
        for (int i = 0; i < fonts.size(); i++) {
            CellStyle s = fonts.get(i);
            String raw = i == 0 ? book.xlsxDefaultFont : s.xlsxSource == null ? null : s.xlsxSource[0];
            if (raw != null) {
                x.raw(raw);
            } else {
                writeFont(x, s);
            }
        }
        x.raw("</fonts><fills").attr("count", fills.size() + 2).raw("><fill><patternFill patternType=\"none\"/></fill>")
                .raw("<fill><patternFill patternType=\"gray125\"/></fill>");
        for (Object fill : fills) {
            if (fill instanceof String) {
                x.raw((String) fill);
                continue;
            }
            int color = ((Integer) fill).intValue();
            x.raw("<fill><patternFill patternType=\"solid\"><fgColor").attr("rgb", argb(color))
                    .raw("/><bgColor indexed=\"64\"/></patternFill></fill>");
        }
        x.raw("</fills><borders").attr("count", borders.size()).raw(">");
        for (int bi = 0; bi < borders.size(); bi++) {
            Object sides = borders.get(bi);
            if (bi == 0 && book.xlsxNoBorder != null) {
                // slot 0 is "no border" in the model, which the source's own first border is
                sides = book.xlsxNoBorder;
            }
            if (sides instanceof String) {
                x.raw((String) sides);
                continue;
            }
            int b = ((Integer) sides).intValue();
            x.raw("<border>").raw(side("left", b, CellStyle.BORDER_LEFT)).raw(side("right", b, CellStyle.BORDER_RIGHT))
                    .raw(side("top", b, CellStyle.BORDER_TOP)).raw(side("bottom", b, CellStyle.BORDER_BOTTOM))
                    .raw("<diagonal/></border>");
        }
        x.raw("</borders>");
        if (namedIds == null) {
            x.raw("<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>");
        } else {
            x.raw("<cellStyleXfs").attr("count", namedIds.length).raw(">");
            for (int i = 0; i < namedIds.length; i++) {
                String[] raw = named.get(i);
                String tag = withAttr(raw[4], "numFmtId", namedIds[i][0]);
                tag = withAttr(tag, "fontId", namedIds[i][1]);
                tag = withAttr(tag, "fillId", namedIds[i][2]);
                tag = withAttr(withAttr(tag, "borderId", namedIds[i][3]), "xfId", -1);
                x.raw(tag).raw(raw[5].length() == 0 ? "/>" : ">" + raw[5] + "</xf>");
            }
            x.raw("</cellStyleXfs>");
        }
        x.raw("<cellXfs").attr("count", n).raw(">");
        for (int i = 0; i < n; i++) {
            int numFmt = ids[xfFormats.get(i).intValue()];
            CellStyle s = xfStyles.get(i);
            StringBuilder open = new StringBuilder("<xf numFmtId=\"").append(numFmt).append("\" fontId=\"")
                    .append(fontOf[i]).append("\" fillId=\"").append(fillOf[i]).append("\" borderId=\"")
                    .append(borderOf[i]).append("\" xfId=\"").append(namedXf(s, namedIds)).append('"');
            if (borderOf[i] != 0) {
                open.append(" applyBorder=\"1\"");
            }
            if (numFmt != 0) {
                open.append(" applyNumberFormat=\"1\"");
            }
            if (fontOf[i] != 0) {
                open.append(" applyFont=\"1\"");
            }
            if (fillOf[i] != 0) {
                open.append(" applyFill=\"1\"");
            }
            String body = s.xlsxSource == null ? null : s.xlsxSource[3];
            if (body != null) {
                // the source's own alignment and protection, for a look nobody edited
                if (body.indexOf("<alignment") >= 0) {
                    open.append(" applyAlignment=\"1\"");
                }
                if (body.indexOf("<protection") >= 0) {
                    open.append(" applyProtection=\"1\"");
                }
                String[] src = s.xlsxSource;
                if (src.length > 7 && src[5] != null) {
                    // the source's mc:AlternateContent around it (a Hancom extension): the
                    // Choice is this format plus what it added, the Fallback this format
                    x.raw(src[5]).raw(open.toString()).raw(src[6]).raw(">").raw(body).raw(src[7])
                            .raw("</xf></mc:Choice><mc:Fallback>").raw(open.toString()).raw(">").raw(body)
                            .raw("</xf></mc:Fallback></mc:AlternateContent>");
                    continue;
                }
                x.raw(open.toString()).raw(">").raw(body).raw("</xf>");
                continue;
            }
            x.raw(open.toString());
            boolean aligned = s.getAlignment() != CellStyle.ALIGN_GENERAL
                    || s.getVerticalAlignment() != CellStyle.VALIGN_BOTTOM || s.isWrap() || s.getRotation() != 0;
            // an unlocked cell or a hidden formula: what a protected sheet enforces
            boolean guarded = !s.isLocked() || s.isFormulaHidden();
            if (guarded) {
                x.raw(" applyProtection=\"1\"");
            }
            if (!aligned) {
                if (guarded) {
                    x.raw(">");
                    protection(x, s);
                    x.raw("</xf>");
                } else {
                    x.raw("/>");
                }
                continue;
            }
            x.raw(" applyAlignment=\"1\"><alignment");
            switch (s.getAlignment()) {
                case CellStyle.ALIGN_LEFT:
                    x.raw(" horizontal=\"left\"");
                    break;
                case CellStyle.ALIGN_CENTER:
                    x.raw(" horizontal=\"center\"");
                    break;
                case CellStyle.ALIGN_RIGHT:
                    x.raw(" horizontal=\"right\"");
                    break;
                default:
                    break;
            }
            if (s.getVerticalAlignment() == CellStyle.VALIGN_TOP) {
                x.raw(" vertical=\"top\"");
            } else if (s.getVerticalAlignment() == CellStyle.VALIGN_MIDDLE) {
                x.raw(" vertical=\"center\"");
            }
            if (s.isWrap()) {
                x.raw(" wrapText=\"1\"");
            }
            int r = s.getRotation();
            if (r != 0) {
                // 1 to 90 turns counter-clockwise, 91 to 180 clockwise by the excess over 90
                x.attr("textRotation", r == CellStyle.ROTATION_STACKED || r > 0 ? r : 90 - r);
            }
            x.raw("/>");
            if (guarded) {
                protection(x, s);
            }
            x.raw("</xf>");
        }
        x.raw("</cellXfs>").raw(namedIds == null
                ? "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles>"
                : book.xlsxCellStyles);
        ArrayList<Object> looks = dxfs();
        if (!looks.isEmpty()) {
            x.raw("<dxfs").attr("count", looks.size()).raw(">");
            for (Object d : looks) {
                String kept = d instanceof String ? (String) d
                        : book.xlsxDxfs == null ? null : book.xlsxDxfs.get(d);
                if (kept != null) {
                    x.raw(kept);
                } else if (d instanceof CellStyle) {
                    writeDxf(x, (CellStyle) d);
                } else {
                    // a source record read as no look: still holds its index
                    x.raw("<dxf/>");
                }
            }
            x.raw("</dxfs>");
        }
        if (book.xlsxTableStyles != null) {
            // the source's custom table styles, their dxfIds renumbered into this file's
            renumberedDxfs(x, (String) book.xlsxTableStyles[0], (Object[]) book.xlsxTableStyles[1]);
        }
        x.raw("</styleSheet>");
    }

    /// A non-negative decimal id, or `Integer.MAX_VALUE` when it is not one.
    private static int parseId(String s) {
        int id = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9' || id > 100000000) {
                return Integer.MAX_VALUE;
            }
            id = id * 10 + (c - '0');
        }
        return s.length() == 0 ? Integer.MAX_VALUE : id;
    }

    /// The named style a cell format was based on in the source, or 0 for the plain one.
    private static int namedXf(CellStyle s, int[][] namedIds) {
        String[] raw = s.xlsxSource;
        if (namedIds == null || raw == null || raw.length < 5 || raw[4] == null) {
            return 0;
        }
        int id = 0;
        for (int i = 0; i < raw[4].length(); i++) {
            char c = raw[4].charAt(i);
            if (c < '0' || c > '9' || id > namedIds.length) {
                return 0;
            }
            id = id * 10 + (c - '0');
        }
        return id < namedIds.length ? id : 0;
    }

    /// An open tag (without its closing bracket) with attribute `name` set to `value`, or
    /// removed for a negative value.
    static String withAttr(String tag, String name, int value) {
        String key = " " + name + "=\"";
        int at = tag.indexOf(key);
        String rest = tag;
        if (at >= 0) {
            int end = tag.indexOf('"', at + key.length());
            rest = tag.substring(0, at) + (end < 0 ? "" : tag.substring(end + 1));
        }
        return value < 0 ? rest : rest + key + value + "\"";
    }

    // the cells with a comment or a link, in order
    static List<Cell> notes(Sheet sheet) {
        List<Cell> out = new ArrayList<Cell>();
        for (int r = 0; r < sheet.usedRows(); r++) {
            Cell[] cells = sheet.rowCells(r);
            if (cells == null) {
                continue;
            }
            for (Cell c : cells) {
                if (c != null && (c.comment != null || c.link != null || c.linkAttributes != null)) {
                    out.add(c);
                }
            }
        }
        return out;
    }

    // a sheet's relationships, its comments and the VML shapes Excel shows them with
    // an Excel table part: the names of its columns are its header's text, which Excel
    // requires, made unique the way Excel makes them
    private static void writeTable(XmlOut x, Sheet sheet, TableDefinition t, int id) throws IOException {
        String ref = ref(t.getFirstRow(), t.getFirstColumn()) + ":" + ref(t.getLastRow(), t.getLastColumn());
        x.raw(HEAD).raw("<table xmlns=\"").raw(MAIN).raw("\"").attr("id", String.valueOf(id))
                .attr("name", t.getName()).attr("displayName", t.getName()).attr("ref", ref);
        if (!t.hasHeaderRow()) {
            x.attr("headerRowCount", "0");
        }
        if (t.totalsRows > 0) {
            x.attr("totalsRowCount", t.totalsRows).raw(">");
        } else {
            x.raw(" totalsRowShown=\"0\">");
        }
        int cols = t.getLastColumn() - t.getFirstColumn() + 1;
        if (t.hasHeaderRow() && t.hasAutoFilter()) {
            x.raw("<autoFilter").attr("ref", ref(t.getFirstRow(), t.getFirstColumn()) + ":"
                    + ref(t.getLastRow() - t.totalsRows, t.getLastColumn()));
            boolean open = false;
            for (int c = 0; c < cols; c++) {
                String filter = t.column(c).filter;
                int at = filter == null ? -1 : filter.indexOf("colId=\"");
                if (at >= 0) {
                    x.raw(open ? "" : ">");
                    open = true;
                    x.raw(filter.substring(0, at + 7)).raw(c).raw(filter.substring(filter.indexOf('"', at + 7)));
                }
            }
            x.raw(open ? "</autoFilter>" : "/>");
        }
        x.raw("<tableColumns").attr("count", String.valueOf(cols)).raw(">");
        ArrayList<String> used = new ArrayList<String>();
        for (int c = 0; c < cols; c++) {
            String name = t.columnName(sheet, c);
            String unique = name;
            for (int k = 2; containsIgnoreCase(used, unique); k++) {
                unique = name + k;
            }
            used.add(unique);
            x.raw("<tableColumn").attr("id", String.valueOf(c + 1)).attr("name", unique);
            TableDefinition.Column kept = t.column(c);
            boolean total = t.totalsRows > 0;
            if (total && kept.totalLabel != null) {
                x.attr("totalsRowLabel", kept.totalLabel);
            }
            if (total && kept.totalFunction != null) {
                x.attr("totalsRowFunction", kept.totalFunction);
            }
            if (kept.formula == null && (!total || kept.totalFormula == null)) {
                x.raw("/>");
                continue;
            }
            x.raw(">");
            if (kept.formula != null) {
                x.raw("<calculatedColumnFormula>").text(kept.formula, true).raw("</calculatedColumnFormula>");
            }
            if (total && kept.totalFormula != null) {
                x.raw("<totalsRowFormula>").text(kept.totalFormula, true).raw("</totalsRowFormula>");
            }
            x.raw("</tableColumn>");
        }
        x.raw("</tableColumns>");
        if (t.getStyleName() != null) {
            x.raw("<tableStyleInfo").attr("name", t.getStyleName())
                    .raw(" showFirstColumn=\"0\" showLastColumn=\"0\"")
                    .attr("showRowStripes", t.hasRowStripes() ? "1" : "0").raw(" showColumnStripes=\"0\"/>");
        }
        x.raw("</table>");
    }

    private static boolean containsIgnoreCase(List<String> list, String s) {
        for (String item : list) {
            if (item.equalsIgnoreCase(s)) {
                return true;
            }
        }
        return false;
    }

    // whether a workbook name is a table's: a table and a defined name share one namespace
    // in Excel, which repairs a file holding both, so the table's own name is not written
    private boolean isTableName(String n) {
        for (int i = 0; i < book.getSheetCount(); i++) {
            if (book.getSheet(i).getTable(n) != null) {
                return true;
            }
        }
        return false;
    }

    private void writeAnnotations(ZipArchiveOutputStream zip, Sheet sheet, int n, int drawing) throws IOException {
        List<Cell> notes = notes(sheet);
        List<TableDefinition> tables = sheet.getTables();
        if (drawing == 0 && notes.isEmpty() && tables.isEmpty()) {
            return;
        }
        boolean comments = false;
        XmlOut x = part(zip, "xl/worksheets/_rels/sheet" + n + ".xml.rels");
        x.raw(HEAD).raw("<Relationships xmlns=\"").raw(PACKAGE_REL).raw("\">");
        if (drawing > 0) {
            x.raw("<Relationship Id=\"rId1\" Type=\"").raw(REL).raw("/drawing\" Target=\"../drawings/drawing")
                    .raw(drawing).raw(".xml\"/>");
        }
        for (Cell c : notes) {
            comments |= c.comment != null;
            if (c.link != null && !c.link.startsWith("#")) {
                x.raw("<Relationship").attr("Id", "rIdh" + c.row + "_" + c.col).raw(" Type=\"").raw(REL)
                        .raw("/hyperlink\"").attr("Target", c.link).raw(" TargetMode=\"External\"/>");
            }
        }
        for (int t = 1; t <= tables.size(); t++) {
            x.raw("<Relationship Id=\"rIdt").raw(t).raw("\" Type=\"").raw(REL).raw("/table\" Target=\"../tables/table")
                    .raw(tableBase[n - 1] + t).raw(".xml\"/>");
        }
        if (comments) {
            x.raw("<Relationship Id=\"rIdc\" Type=\"").raw(REL).raw("/comments\" Target=\"../comments").raw(n)
                    .raw(".xml\"/><Relationship Id=\"rIdv\" Type=\"").raw(REL)
                    .raw("/vmlDrawing\" Target=\"../drawings/vmlDrawing").raw(n).raw(".vml\"/>");
        }
        if (hasThreads(sheet)) {
            x.raw("<Relationship Id=\"rIdtc\" Type=\"").raw(THREADED_REL).raw("/threadedComment\" Target=\"../threadedComments/threadedComment")
                    .raw(n).raw(".xml\"/>");
        }
        x.raw("</Relationships>");
        end(zip, x);
        if (hasThreads(sheet)) {
            writeThreads(zip, sheet, n);
        }
        for (int t = 0; t < tables.size(); t++) {
            int id = tableBase[n - 1] + t + 1;
            x = part(zip, "xl/tables/table" + id + ".xml");
            writeTable(x, sheet, tables.get(t), id);
            end(zip, x);
        }
        if (!comments) {
            return;
        }
        x = part(zip, "xl/comments" + n + ".xml");
        // the source's author and formatted text of a comment whose text was not changed
        ArrayList<String> authors = new ArrayList<String>();
        authors.add("");
        for (Cell c : notes) {
            if (c.liveThread() != null) {
                authors.add("tc=" + c.liveThread()[0].id);
            }
            if (c.comment != null && c.comment.equals(c.commentRichText) && c.commentAuthor != null
                    && !authors.contains(c.commentAuthor)) {
                authors.add(c.commentAuthor);
            }
        }
        x.raw(HEAD).raw("<comments xmlns=\"").raw(MAIN).raw("\"><authors>");
        for (String a : authors) {
            x.raw("<author>").text(a, false).raw("</author>");
        }
        x.raw("</authors><commentList>");
        for (Cell c : notes) {
            if (c.comment != null) {
                boolean kept = c.comment.equals(c.commentRichText);
                ThreadedComment[] live = c.liveThread();
                int author = live != null ? authors.indexOf("tc=" + live[0].id)
                        : kept && c.commentAuthor != null ? authors.indexOf(c.commentAuthor) : 0;
                x.raw("<comment").attr("ref", ref(c.row, c.col)).raw(" authorId=\"").raw(author).raw("\">");
                if (live != null) {
                    x.raw("<text><t xml:space=\"preserve\">").text(threadFallback(live), true).raw("</t></text>");
                } else if (kept && c.commentRich != null) {
                    x.raw(c.commentRich);
                } else {
                    x.raw("<text><t xml:space=\"preserve\">").text(c.comment, true).raw("</t></text>");
                }
                if (kept && c.commentTail != null) {
                    x.raw(c.commentTail);
                }
                x.raw("</comment>");
            }
        }
        x.raw("</commentList></comments>");
        end(zip, x);
        // Excel shows a comment only through a VML note anchored beside its cell
        x = part(zip, "xl/drawings/vmlDrawing" + n + ".vml");
        x.raw("<xml xmlns:v=\"urn:schemas-microsoft-com:vml\" xmlns:o=\"urn:schemas-microsoft-com:office:office\"")
                .raw(" xmlns:x=\"urn:schemas-microsoft-com:office:excel\">")
                .raw("<v:shapetype id=\"_x0000_t202\" coordsize=\"21600,21600\" o:spt=\"202\" path=\"m,l,21600r21600,l21600,xe\">")
                .raw("<v:stroke joinstyle=\"miter\"/><v:path gradientshapeok=\"t\" o:connecttype=\"rect\"/></v:shapetype>");
        int id = 1025;
        for (Cell c : notes) {
            if (c.comment == null) {
                continue;
            }
            x.raw("<v:shape id=\"_x0000_s").raw(id++).raw("\" type=\"#_x0000_t202\"")
                    .raw(" style=\"position:absolute;width:108pt;height:59pt;z-index:1;visibility:hidden\"")
                    .raw(" fillcolor=\"#ffffe1\" o:insetmode=\"auto\"><v:fill color2=\"#ffffe1\"/>")
                    .raw("<v:shadow on=\"t\" color=\"black\" obscured=\"t\"/><v:path o:connecttype=\"none\"/>")
                    .raw("<x:ClientData ObjectType=\"Note\"><x:MoveWithCells/><x:SizeWithCells/>")
                    .raw("<x:Anchor>").raw(c.col + 1).raw(", 15, ").raw(c.row).raw(", 10, ").raw(c.col + 3).raw(", 15, ")
                    .raw(c.row + 4).raw(", 4</x:Anchor><x:AutoFill>False</x:AutoFill>")
                    .raw("<x:Row>").raw(c.row).raw("</x:Row><x:Column>").raw(c.col).raw("</x:Column></x:ClientData></v:shape>");
        }
        x.raw("</xml>");
        end(zip, x);
    }

    private static final String THREADED_REL = "http://schemas.microsoft.com/office/2017/10/relationships";

    private static boolean hasThreads(Sheet sheet) {
        if (sheet == null) {
            return false;
        }
        for (Cell c : notes(sheet)) {
            if (c.liveThread() != null) {
                return true;
            }
        }
        return false;
    }

    // the text Excel shows in the legacy note of a threaded comment, for a version that knows no threads
    private static String threadFallback(ThreadedComment[] t) {
        StringBuilder sb = new StringBuilder("[Threaded comment]\n\nYour version of Excel allows you to read this threaded comment; "
                + "however, any edits to it will get removed if the file is opened in a newer version of Excel. "
                + "Learn more: https://go.microsoft.com/fwlink/?linkid=870924\n\nComment:\n    ");
        sb.append(t[0].text);
        for (int i = 1; i < t.length; i++) {
            sb.append("\nReply:\n    ").append(t[i].text);
        }
        return sb.toString();
    }

    // every distinct author of every thread of the workbook, in order of appearance
    private ArrayList<String> persons() {
        ArrayList<String> out = new ArrayList<String>();
        for (int i = 0; i < book.getSheetCount(); i++) {
            for (Cell c : notes(book.getSheet(i))) {
                ThreadedComment[] t = c.liveThread();
                for (int k = 0; t != null && k < t.length; k++) {
                    if (!out.contains(t[k].author)) {
                        out.add(t[k].author);
                    }
                }
            }
        }
        return out;
    }

    private static String personId(int index) {
        String n = String.valueOf(index + 1);
        StringBuilder sb = new StringBuilder("{00000000-0000-0000-0000-");
        for (int i = n.length(); i < 12; i++) {
            sb.append('0');
        }
        return sb.append(n).append('}').toString();
    }

    private void writeThreads(ZipArchiveOutputStream zip, Sheet sheet, int n) throws IOException {
        ArrayList<String> people = persons();
        XmlOut x = part(zip, "xl/threadedComments/threadedComment" + n + ".xml");
        x.raw(HEAD).raw("<ThreadedComments xmlns=\"http://schemas.microsoft.com/office/spreadsheetml/2018/threadedcomments\">");
        for (Cell c : notes(sheet)) {
            ThreadedComment[] t = c.liveThread();
            for (int i = 0; t != null && i < t.length; i++) {
                x.raw("<threadedComment").attr("ref", ref(c.row, c.col)).attr("dT", t[i].date)
                        .attr("personId", personId(people.indexOf(t[i].author))).attr("id", t[i].id);
                if (t[i].parentId != null) {
                    x.attr("parentId", t[i].parentId);
                }
                if (i == 0 && t[i].resolved) {
                    x.attr("done", "1");
                }
                x.raw("><text>").text(t[i].text, true).raw("</text></threadedComment>");
            }
        }
        x.raw("</ThreadedComments>");
        end(zip, x);
    }

    private void writePersons(ZipArchiveOutputStream zip) throws IOException {
        ArrayList<String> people = persons();
        if (people.isEmpty()) {
            return;
        }
        XmlOut x = part(zip, "xl/persons/person.xml");
        x.raw(HEAD).raw("<personList xmlns=\"http://schemas.microsoft.com/office/spreadsheetml/2018/threadedcomments\">");
        for (int i = 0; i < people.size(); i++) {
            x.raw("<person").attr("displayName", people.get(i)).attr("id", personId(i))
                    .attr("userId", people.get(i)).attr("providerId", "None").raw("/>");
        }
        x.raw("</personList>");
        end(zip, x);
    }

    // a cell's A1 address, for the other writers of this package
    static String cellRef(int row, int col) {
        return ref(row, col);
    }

    private static String ref(int row, int col) {
        StringBuilder sb = new StringBuilder(8);
        FormulaParser.appendColumn(sb, col);
        sb.append(row + 1);
        return sb.toString();
    }

    private void writeSheet(XmlOut x, Sheet sheet, boolean drawing) throws IOException {
        x.raw(HEAD).raw("<worksheet xmlns=\"").raw(MAIN).raw("\"");
        List<Cell> notes = sheet == null ? new ArrayList<Cell>() : notes(sheet);
        if (drawing || !notes.isEmpty() || sheet != null && !sheet.getTables().isEmpty()) {
            x.raw(" xmlns:r=\"").raw(REL).raw("\"");
        }
        x.raw(">");
        if (sheet == null) {
            x.raw("<sheetData/></worksheet>");
            return;
        }
        int rows = Math.max(Math.max(Math.max(sheet.usedRows(), sheet.outlineExtent()), sheet.hiddenRowExtent()),
                sheet.rowHeightExtent());
        rows = Math.max(rows, sheet.rowStyleExtent());
        // "every row from here on" hidden is said once, and then each row above it is named
        int hiddenFrom = -1;
        List<int[]> hiddenRows = sheet.hiddenRuns(true);
        if (sheet.hiddenRowExtent() == Node.MAX_ROW + 1) {
            hiddenFrom = Math.max(hiddenRows.get(hiddenRows.size() - 1)[0], Math.max(Math.max(sheet.usedRows(),
                    sheet.outlineExtent()), Math.max(sheet.rowHeightExtent(), sheet.rowStyleExtent())));
            if (hiddenFrom > (Node.MAX_ROW + 1) / 2) {
                // fewer rows are hidden than would have to be named as shown
                hiddenFrom = -1;
            } else {
                rows = hiddenFrom;
            }
        }
        int columns = Math.max(Math.max(sheet.usedColumns(), sheet.widthExtent()), sheet.hiddenColumnExtent());
        boolean outline = false;
        for (int r = 0; r < rows && !outline; r++) {
            outline = sheet.getRowOutlineLevel(r) > 0;
        }
        int tab = sheet.getTabColor();
        String[] tabSource = tab >= 0 ? null : sheet.tabColorAttributes;
        String[] outlineSource = sheet.outlinePrAttributes;
        String[] fitSource = sheet.pageSetUpPrAttributes;
        String[] prSource = sheet.sheetPrAttributes;
        if (outline || tab >= 0 || tabSource != null || outlineSource != null || fitSource != null
                || prSource != null) {
            // the schema puts the tab color before the outline settings, and those before
            // the page setup ones
            x.raw("<sheetPr");
            if (prSource != null) {
                sourceAttributes(x, prSource);
            }
            x.raw(">");
            if (tab >= 0) {
                x.raw("<tabColor").attr("rgb", argb(tab)).raw("/>");
            } else if (tabSource != null) {
                x.raw("<tabColor");
                sourceAttributes(x, tabSource);
                x.raw("/>");
            }
            if (outlineSource != null) {
                x.raw("<outlinePr");
                sourceAttributes(x, outlineSource);
                x.raw("/>");
            } else if (outline) {
                // a tree's children are under their parent, so a group is summed up above it
                x.raw("<outlinePr summaryBelow=\"0\"/>");
            }
            if (fitSource != null) {
                x.raw("<pageSetUpPr");
                sourceAttributes(x, fitSource);
                x.raw("/>");
            }
            x.raw("</sheetPr>");
        }
        if (rows > 0 && columns > 0) {
            x.raw("<dimension").attr("ref", "A1:" + ref(rows - 1, columns - 1)).raw("/>");
        }
        x.raw("<sheetViews><sheetView");
        if (!sheet.isGridLinesShown()) {
            x.raw(" showGridLines=\"0\"");
        }
        if (sheet.isFormulasShown()) {
            x.raw(" showFormulas=\"1\"");
        }
        x.raw(" workbookViewId=\"0\">");
        int fr = sheet.getFrozenRows();
        int fc = sheet.getFrozenColumns();
        if (fr > 0 || fc > 0) {
            x.raw("<pane");
            if (fc > 0) {
                x.attr("xSplit", fc);
            }
            if (fr > 0) {
                x.attr("ySplit", fr);
            }
            x.attr("topLeftCell", ref(fr, fc))
                    .attr("activePane", fr > 0 && fc > 0 ? "bottomRight" : fr > 0 ? "bottomLeft" : "topRight")
                    .raw(" state=\"frozen\"/>");
        } else if (sheet.splitPaneAttributes != null) {
            // a split (not frozen) window the model has no field for, while nothing is frozen
            x.raw("<pane");
            sourceAttributes(x, sheet.splitPaneAttributes);
            x.raw("/>");
        }
        x.raw("</sheetView></sheetViews><sheetFormatPr defaultRowHeight=\"15\"")
                .raw(hiddenFrom >= 0 ? " zeroHeight=\"1\"/>" : "/>");
        boolean cols = false;
        for (int c = 0; c < columns; c++) {
            double w = sheet.getColumnWidth(c);
            boolean hidden = sheet.isColumnHidden(c);
            int[] colStyle = sheet.columnStyle(c);
            if (w > 0 || hidden || colStyle != null) {
                if (!cols) {
                    x.raw("<cols>");
                    cols = true;
                }
                // the schema wants a width; a hidden column of the default width says it is not its own
                x.raw("<col").attr("min", c + 1).attr("max", c + 1)
                        .attr("width", w > 0 ? FormulaParser.numberText(w) : "8.43")
                        .raw(w > 0 ? " customWidth=\"1\"" : " customWidth=\"0\"");
                if (colStyle != null) {
                    x.attr("style", xf(colStyle[0], book.style(colStyle[1])));
                }
                if (hidden) {
                    x.raw(" hidden=\"1\"");
                }
                x.raw("/>");
            }
        }
        // a column style that runs on past the columns written above ("every column from
        // here on") is one span, as Excel writes it
        for (int[] span : sheet.columnStyleSpans()) {
            if (span[1] < columns) {
                continue;
            }
            if (!cols) {
                x.raw("<cols>");
                cols = true;
            }
            x.raw("<col").attr("min", Math.max(span[0], columns) + 1).attr("max", span[1] + 1)
                    .raw(" width=\"8.43\" customWidth=\"0\"")
                    .attr("style", xf(span[2], book.style(span[3]))).raw("/>");
        }
        if (cols) {
            x.raw("</cols>");
        }
        x.raw("<sheetData>");
        boolean header = sheet.isHeaderRow();
        for (int r = 0; r < rows; r++) {
            Cell[] cells = sheet.rowCells(r);
            int level = sheet.getRowOutlineLevel(r);
            boolean any = false;
            if (cells != null) {
                for (int c = 0; c < cells.length && !any; c++) {
                    any = cells[c] != null && (cells[c].value != null || cells[c].formulaText != null
                            || cells[c].format != 0 || cells[c].style != 0 || sheet.standsOut(cells[c], r));
                }
            }
            boolean hidden = sheet.isRowHidden(r);
            double height = sheet.getRowHeight(r);
            int[] rowStyle = sheet.rowStyle(r);
            if (!any && level == 0 && !hidden && height <= 0 && rowStyle == null && hiddenFrom < 0) {
                continue;
            }
            x.raw("<row").attr("r", r + 1);
            if (rowStyle != null) {
                x.attr("s", xf(rowStyle[0], book.style(rowStyle[1]))).raw(" customFormat=\"1\"");
            }
            if (height > 0) {
                x.attr("ht", FormulaParser.numberText(height)).raw(" customHeight=\"1\"");
            }
            if (hidden) {
                x.raw(" hidden=\"1\"");
            }
            if (level > 0) {
                x.attr("outlineLevel", level);
            }
            x.raw(">");
            if (any && cells != null) {
                for (int c = 0; c < cells.length; c++) {
                    if (cells[c] != null) {
                        writeCell(x, cells[c], r, c, header && r == 0);
                    }
                }
            }
            x.raw("</row>");
        }
        x.raw("</sheetData>");
        String[] kept = sheet.protectionAttributes;
        if (kept != null) {
            // as read: a protected sheet keeps its password hash and locks
            x.raw("<sheetProtection");
            for (int i = 0; i + 1 < kept.length; i += 2) {
                x.attr(kept[i], kept[i + 1]);
            }
            x.raw("/>");
        } else if (sheet.isProtected()) {
            // no password: protection that keeps a cell from a slip, not a lock
            x.raw("<sheetProtection sheet=\"1\" objects=\"1\" scenarios=\"1\"/>");
        }
        int merges = sheet.getMergedRegionCount();
        if (merges > 0) {
            x.raw("<mergeCells").attr("count", merges).raw(">");
            for (int i = 0; i < merges; i++) {
                int[] m = sheet.getMergedRegion(i);
                x.raw("<mergeCell").attr("ref", ref(m[0], m[1]) + ":" + ref(m[2], m[3])).raw("/>");
            }
            x.raw("</mergeCells>");
        }
        writeConditionalFormats(x, sheet);
        writeValidations(x, sheet);
        boolean links = false;
        boolean comments = false;
        for (Cell c : notes) {
            comments |= c.comment != null;
            if (c.link != null || c.linkAttributes != null) {
                if (!links) {
                    x.raw("<hyperlinks>");
                    links = true;
                }
                x.raw("<hyperlink").attr("ref", ref(c.row, c.col));
                // a link with no target shows only its tooltip and text
                if (c.link != null && c.link.startsWith("#")) {
                    x.attr("location", c.link.substring(1));
                } else if (c.link != null) {
                    x.attr("r:id", "rIdh" + c.row + "_" + c.col);
                }
                String[] shown = c.linkAttributes;
                for (int i = 0; shown != null && i + 1 < shown.length; i += 2) {
                    x.attr(shown[i], shown[i + 1]);
                }
                x.raw("/>");
            }
        }
        if (links) {
            x.raw("</hyperlinks>");
        }
        if (drawing) {
            // after everything else this writer puts in a worksheet, as the schema orders it
            x.raw("<drawing r:id=\"rId1\"/>");
        }
        if (comments) {
            x.raw("<legacyDrawing r:id=\"rIdv\"/>");
        }
        List<TableDefinition> tables = sheet.getTables();
        if (!tables.isEmpty()) {
            x.raw("<tableParts").attr("count", String.valueOf(tables.size())).raw(">");
            for (int t = 1; t <= tables.size(); t++) {
                x.raw("<tablePart r:id=\"rIdt").raw(t).raw("\"/>");
            }
            x.raw("</tableParts>");
        }
        writeSparklines(x, sheet);
        x.raw("</worksheet>");
    }

    /// The x14 extension that carries sparklines, as Excel 2010 and later write it.
    static final String SPARKLINES_EXT = "{05C60535-1F16-4fd2-B633-F4F36F0B64E0}";

    // the sheet's sparklines as x14:sparklineGroups, a group per run of sparklines that look
    // alike, in the worksheet's own extension list, its last child
    private static void writeSparklines(XmlOut x, Sheet sheet) throws IOException {
        List<SheetSparkline> list = sheet.getSparklines();
        if (list.isEmpty()) {
            return;
        }
        x.raw("<extLst><ext uri=\"").raw(SPARKLINES_EXT)
                .raw("\" xmlns:x14=\"http://schemas.microsoft.com/office/spreadsheetml/2009/9/main\">")
                .raw("<x14:sparklineGroups xmlns:xm=\"http://schemas.microsoft.com/office/excel/2006/main\">");
        int i = 0;
        while (i < list.size()) {
            SheetSparkline first = list.get(i);
            int end = i + 1;
            while (end < list.size() && looksAlike(first, list.get(end))) {
                end++;
            }
            x.raw("<x14:sparklineGroup");
            if (first.getType() != SheetSparkline.LINE) {
                x.raw(first.getType() == SheetSparkline.COLUMN ? " type=\"column\"" : " type=\"stacked\"");
            }
            if (first.isMarkers()) {
                x.raw(" markers=\"1\"");
            }
            x.raw(" displayEmptyCellsAs=\"gap\">");
            String rgb = Rgb.hexUpper(first.getColor());
            x.raw("<x14:colorSeries rgb=\"FF").raw(rgb).raw("\"/><x14:colorNegative rgb=\"FFD00000\"/>")
                    .raw("<x14:colorAxis rgb=\"FF000000\"/><x14:colorMarkers rgb=\"FF").raw(rgb)
                    .raw("\"/><x14:colorFirst rgb=\"FF").raw(rgb).raw("\"/><x14:colorLast rgb=\"FF").raw(rgb)
                    .raw("\"/><x14:colorHigh rgb=\"FF").raw(rgb).raw("\"/><x14:colorLow rgb=\"FF").raw(rgb)
                    .raw("\"/><x14:sparklines>");
            for (int k = i; k < end; k++) {
                SheetSparkline p = list.get(k);
                String data = p.getDataSheet() == null ? sheet.getName() : p.getDataSheet();
                StringBuilder at = new StringBuilder();
                FormulaParser.appendColumn(at, p.getColumn());
                at.append(p.getRow() + 1);
                x.raw("<x14:sparkline><xm:f>")
                        .text(relative(chartRef(data, p.getFirstRow(), p.getFirstColumn(), p.getLastRow(),
                                p.getLastColumn())), false)
                        .raw("</xm:f><xm:sqref>").raw(at.toString()).raw("</xm:sqref></x14:sparkline>");
            }
            x.raw("</x14:sparklines></x14:sparklineGroup>");
            i = end;
        }
        x.raw("</x14:sparklineGroups></ext></extLst>");
    }

    private static boolean looksAlike(SheetSparkline a, SheetSparkline b) {
        return a.getType() == b.getType() && a.getColor() == b.getColor() && a.isMarkers() == b.isMarkers();
    }

    // a reference without its dollar signs, as a sparkline's formula is written
    private static String relative(String ref) {
        StringBuilder b = new StringBuilder(ref.length());
        int bang = ref.lastIndexOf('!');
        for (int i = 0; i < ref.length(); i++) {
            char c = ref.charAt(i);
            if (c != '$' || i < bang) {
                b.append(c);
            }
        }
        return b.toString();
    }

    private void writeCell(XmlOut x, Cell cell, int row, int col, boolean header) throws IOException {
        Object v = cell.value;
        String formula = storedFormula(cell);
        // the header row of a sheet is written in bold: a style like any other
        CellStyle look = book.style(cell.style);
        int style = xf(cell.format, header ? look.withBold(true) : look);
        if (v == null && formula == null && style == 0 && !cell.sheet.standsOut(cell, row)) {
            return;
        }
        if (v instanceof Double) {
            double d = ((Double) v).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                v = CellError.NUM;
            }
        }
        x.raw("<c").attr("r", ref(row, col));
        // said of an empty plain cell too: LibreOffice reads one without it as its column's look
        if (style != 0 || v == null && formula == null) {
            x.attr("s", style);
        }
        if (v instanceof String) {
            x.raw(formula != null ? " t=\"str\"" : " t=\"s\"");
        } else if (v instanceof Boolean) {
            x.raw(" t=\"b\"");
        } else if (v instanceof CellError) {
            x.raw(" t=\"e\"");
        }
        x.raw(">");
        if (formula != null) {
            if (cell.arrayFormula || book.spreads(cell)) {
                // an array formula filling several cells names all of them
                String span = (cell.arrayFormula || cell.dynamic) && cell.arrayRows * cell.arrayCols > 1
                        ? ref(row, col) + ":" + ref(row + cell.arrayRows - 1, col + cell.arrayCols - 1) : ref(row, col);
                x.raw("<f t=\"array\"").attr("ref", span).raw(">");
            } else {
                x.raw("<f>");
            }
            x.text(formula, false).raw("</f>");
        }
        if (v instanceof String) {
            if (formula != null) {
                x.raw("<v>").text((String) v, true).raw("</v>");
            } else {
                String rich = richOf(cell);
                x.raw("<v>").raw((rich != null ? richIndex.get(rich) : stringIndex.get(v)).intValue()).raw("</v>");
            }
        } else if (v instanceof Boolean) {
            x.raw(((Boolean) v).booleanValue() ? "<v>1</v>" : "<v>0</v>");
        } else if (v instanceof CellError) {
            // the circular reference marker is not an error a file can hold
            x.raw("<v>").text(v == CellError.CIRCULAR ? "#REF!" : v.toString(), false).raw("</v>"); //NOPMD CompareObjectsWithEquals - an error value is a constant
        } else if (v instanceof Double) {
            x.raw("<v>").raw(FormulaParser.numberText(((Double) v).doubleValue())).raw("</v>");
        }
        x.raw("</c>");
    }

    private static final String DRAWING_NS = "http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing";
    private static final String A_NS = "http://schemas.openxmlformats.org/drawingml/2006/main";
    private static final String C_NS = "http://schemas.openxmlformats.org/drawingml/2006/chart";

    /// The extensions of the image types a picture can have, beside their MIME types.
    static final String[] IMAGE_EXTENSIONS = {"png", "jpeg", "gif", "bmp", "tiff", "emf", "wmf"};
    static final String[] IMAGE_TYPES = {"image/png", "image/jpeg", "image/gif", "image/bmp", "image/tiff",
        "image/x-emf", "image/x-wmf"};

    /// The index of a picture's type in the image types; PNG for one it does not know.
    static int imageType(String mime) {
        if ("image/jpg".equalsIgnoreCase(mime)) {
            return 1;
        }
        for (int i = 1; i < IMAGE_TYPES.length; i++) {
            if (IMAGE_TYPES[i].equalsIgnoreCase(mime)) {
                return i;
            }
        }
        return 0;
    }

    /// The type of an image file by its name's extension; PNG for one it does not know.
    static String imageMime(String path) {
        int dot = path.lastIndexOf('.');
        String ext = dot < 0 ? "" : path.substring(dot + 1);
        if ("jpg".equalsIgnoreCase(ext) || "jpeg".equalsIgnoreCase(ext)) {
            return IMAGE_TYPES[1];
        }
        if ("tif".equalsIgnoreCase(ext)) {
            return IMAGE_TYPES[4];
        }
        for (int i = 2; i < IMAGE_EXTENSIONS.length; i++) {
            if (IMAGE_EXTENSIONS[i].equalsIgnoreCase(ext)) {
                return IMAGE_TYPES[i];
            }
        }
        return IMAGE_TYPES[0];
    }

    /// The drawing of a sheet: each chart and picture anchored to the cells it covers. The
    /// charts' relations come first, then the pictures'.
    private static void writeDrawing(XmlOut x, List<SheetChart> charts, List<SheetPicture> pictures)
            throws IOException {
        x.raw(HEAD).raw("<xdr:wsDr xmlns:xdr=\"").raw(DRAWING_NS).raw("\" xmlns:a=\"").raw(A_NS).raw("\">");
        for (int k = 0; k < charts.size(); k++) {
            SheetChart c = charts.get(k);
            String kind = c.keepsSourceAnchor() ? c.xlsxAnchorKind : null;
            if ("absoluteAnchor".equals(kind)) {
                x.raw("<xdr:absoluteAnchor>").raw(c.xlsxAnchorHead);
            } else if ("oneCellAnchor".equals(kind)) {
                x.raw("<xdr:oneCellAnchor>");
                anchor(x, "from", c.getColumn(), c.getRow());
                x.raw(c.xlsxAnchorHead);
            } else {
                kind = "twoCellAnchor";
                x.raw("<xdr:twoCellAnchor>");
                anchor(x, "from", c.getColumn(), c.getRow());
                anchor(x, "to", c.getColumn() + c.getColumns(), c.getRow() + c.getRows());
            }
            boolean histogram = c.getType() == SheetChart.HISTOGRAM;
            if (histogram) {
                // Office draws the chartex histogram; anything older takes the c:chart columns
                x.raw("<mc:AlternateContent xmlns:mc=\"").raw(MC_NS).raw("\"><mc:Choice xmlns:cx1=\"")
                        .raw(CX1_NS).raw("\" Requires=\"cx1\"><xdr:graphicFrame macro=\"\"><xdr:nvGraphicFramePr><xdr:cNvPr")
                        .attr("id", k + 2).attr("name", "Chart " + (k + 1))
                        .raw("/><xdr:cNvGraphicFramePr/></xdr:nvGraphicFramePr>")
                        .raw("<xdr:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/></xdr:xfrm>")
                        .raw("<a:graphic><a:graphicData uri=\"").raw(CX_NS).raw("\"><cx:chart xmlns:cx=\"").raw(CX_NS)
                        .raw("\" xmlns:r=\"").raw(REL).raw("\" r:id=\"rIdEx").raw(k + 1)
                        .raw("\"/></a:graphicData></a:graphic></xdr:graphicFrame></mc:Choice><mc:Fallback>");
            }
            x.raw("<xdr:graphicFrame macro=\"\"><xdr:nvGraphicFramePr><xdr:cNvPr").attr("id", k + 2)
                    .attr("name", "Chart " + (k + 1)).raw("/><xdr:cNvGraphicFramePr><a:graphicFrameLocks/></xdr:cNvGraphicFramePr></xdr:nvGraphicFramePr>")
                    .raw("<xdr:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/></xdr:xfrm>")
                    .raw("<a:graphic><a:graphicData uri=\"").raw(C_NS).raw("\"><c:chart xmlns:c=\"").raw(C_NS)
                    .raw("\" xmlns:r=\"").raw(REL).raw("\" r:id=\"rId").raw(k + 1).raw("\"/></a:graphicData></a:graphic>")
                    .raw("</xdr:graphicFrame>");
            if (histogram) {
                x.raw("</mc:Fallback></mc:AlternateContent>");
            }
            x.raw("<xdr:clientData/></xdr:").raw(kind).raw(">");
        }
        int links = 0;
        for (int k = 0; k < pictures.size(); k++) {
            SheetPicture p = pictures.get(k);
            int rel = charts.size() + k + 1;
            String name = p.getName() == null ? "Picture " + (k + 1) : p.getName();
            String kind = p.keepsSourceAnchor() ? p.xlsxAnchorKind : null;
            if ("absoluteAnchor".equals(kind)) {
                x.raw("<xdr:absoluteAnchor>").raw(p.xlsxAnchorHead);
            } else if ("oneCellAnchor".equals(kind)) {
                x.raw("<xdr:oneCellAnchor>");
                anchor(x, "from", p.getColumn(), p.getRow());
                x.raw(p.xlsxAnchorHead);
            } else {
                kind = "twoCellAnchor";
                x.raw("<xdr:twoCellAnchor editAs=\"oneCell\">");
                anchor(x, "from", p.getColumn(), p.getRow());
                anchor(x, "to", p.getColumn() + p.getColumns(), p.getRow() + p.getRows());
            }
            x.raw("<xdr:pic");
            if (p.xlsxMacro != null) {
                // the macro binding the source picture carried, as read
                x.attr("macro", p.xlsxMacro);
            }
            x.raw("><xdr:nvPicPr><xdr:cNvPr").attr("id", charts.size() + k + 2).attr("name", name);
            if (p.xlsxLink != null) {
                // the address the source picture opened when clicked, after the images' relations
                links++;
                x.raw("><a:hlinkClick xmlns:r=\"").raw(REL).raw("\" r:id=\"rId")
                        .raw(charts.size() + pictures.size() + links).raw("\"/></xdr:cNvPr");
            } else {
                x.raw("/");
            }
            x.raw("><xdr:cNvPicPr><a:picLocks noChangeAspect=\"1\"/></xdr:cNvPicPr></xdr:nvPicPr>")
                    .raw("<xdr:blipFill><a:blip xmlns:r=\"").raw(REL).raw("\" r:embed=\"rId").raw(rel)
                    .raw(blipContent(p, k + 1))
                    .raw(p.xlsxCrop == null ? "" : p.xlsxCrop)
                    .raw("<a:stretch><a:fillRect/></a:stretch></xdr:blipFill>")
                    .raw("<xdr:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/></a:xfrm>")
                    .raw("<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom>")
                    .raw(p.xlsxShapeStyle == null ? "" : p.xlsxShapeStyle).raw("</xdr:spPr></xdr:pic>")
                    .raw("<xdr:clientData/></xdr:").raw(kind).raw(">");
        }
        x.raw("</xdr:wsDr>");
    }

    // the rest of a picture's a:blip after its r:embed: its effects, then the SVG original
    private static String blipContent(SheetPicture p, int n) {
        String svg = p.xlsxSvg == null ? "" : "<a:extLst><a:ext uri=\"{96DAC541-7B7A-43D3-8B79-37D633B846F1}\">"
                + "<asvg:svgBlip xmlns:asvg=\"http://schemas.microsoft.com/office/drawing/2016/SVG/main\""
                + " r:embed=\"rIdSvg" + n + "\"/></a:ext></a:extLst>";
        String in = (p.xlsxBlipEffects == null ? "" : p.xlsxBlipEffects) + svg;
        return in.length() == 0 ? "\"/>" : "\">" + in + "</a:blip>";
    }

    private static void anchor(XmlOut x, String name, int col, int row) throws IOException {
        x.raw("<xdr:").raw(name).raw("><xdr:col>").raw(col).raw("</xdr:col><xdr:colOff>0</xdr:colOff><xdr:row>")
                .raw(row).raw("</xdr:row><xdr:rowOff>0</xdr:rowOff></xdr:").raw(name).raw(">");
    }

    /// `'Sheet name'!$A$2:$A$5`, a block of a sheet as a chart refers to it.
    private static String chartRef(String sheet, int r1, int c1, int r2, int c2) {
        StringBuilder sb = new StringBuilder(sheet.length() + 16).append('\'');
        for (int i = 0; i < sheet.length(); i++) {
            char ch = sheet.charAt(i);
            if (ch == '\'') {
                sb.append('\'');
            }
            sb.append(ch);
        }
        sb.append("'!");
        absolute(sb, r1, c1);
        if (r1 != r2 || c1 != c2) {
            sb.append(':');
            absolute(sb, r2, c2);
        }
        return sb.toString();
    }

    private static void absolute(StringBuilder sb, int row, int col) {
        sb.append('$');
        FormulaParser.appendColumn(sb, col);
        sb.append('$').append(row + 1);
    }

    private static void formulaRef(XmlOut x, String kind, String ref) throws IOException {
        x.raw("<c:").raw(kind).raw("><c:f>").text(ref, false).raw("</c:f></c:").raw(kind).raw(">");
    }

    /// The extension a histogram is marked with. Excel's own histograms are a chart part of
    /// another format (chartex); this file writes a column chart of the values without gaps
    /// and marks it, so Excel shows the values and this reader gets the histogram back.
    static final String CX_NS = "http://schemas.microsoft.com/office/drawing/2014/chartex";
    private static final String CX1_NS = "http://schemas.microsoft.com/office/drawing/2015/9/8/chartex";
    private static final String MC_NS = "http://schemas.openxmlformats.org/markup-compatibility/2006";
    private static final String CHARTEX_REL = "http://schemas.microsoft.com/office/2014/relationships/chartEx";
    private static final String CHARTEX_TYPE = "application/vnd.ms-office.chartex+xml";

    // the sheet a chart's data is on; the chart's own when that sheet is gone
    private Sheet dataOf(Sheet sheet, SheetChart chart) {
        Sheet other = chart.getDataSheet() == null ? null : book.getSheet(chart.getDataSheet());
        return other == null ? sheet : other;
    }

    /// A histogram as Office writes one: a `cx:chartSpace` whose one series lays out as
    /// columns over `cx:binning`, taking the block's first data column.
    private static void writeHistogram(XmlOut x, Sheet sheet, SheetChart chart) throws IOException {
        int r1 = chart.getFirstRow();
        int r2 = chart.getLastRow();
        int col = chart.getFirstColumn();
        int d1 = r2 > r1 && sheet.getCellValue(r1, col) instanceof String ? r1 + 1 : r1;
        StringBuilder name = new StringBuilder("'");
        String n = sheet.getName();
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            name.append(c);
            if (c == '\'') {
                name.append('\'');
            }
        }
        name.append("'!").append(ref(d1, col)).append(':').append(ref(r2, col));
        x.raw(HEAD).raw("<cx:chartSpace xmlns:a=\"").raw(A_NS).raw("\" xmlns:r=\"").raw(REL)
                .raw("\" xmlns:cx=\"").raw(CX_NS).raw("\"><cx:chartData><cx:data id=\"0\"><cx:numDim type=\"val\"><cx:f>")
                .text(name.toString(), false).raw("</cx:f></cx:numDim></cx:data></cx:chartData><cx:chart>");
        if (chart.getTitle() != null) {
            x.raw("<cx:title pos=\"t\" align=\"ctr\" overlay=\"0\"><cx:tx><cx:rich><a:bodyPr/><a:p><a:r><a:t>")
                    .text(chart.getTitle(), false).raw("</a:t></a:r></a:p></cx:rich></cx:tx></cx:title>");
        }
        x.raw("<cx:plotArea><cx:plotAreaRegion><cx:series layoutId=\"clusteredColumn\" uniqueId=\"{00000000-0001-0000-0000-000000000000}\">");
        if (d1 > r1) {
            // the header names the series, and keeps its row in the chart's block
            String head = name.substring(0, name.toString().lastIndexOf('!') + 1) + ref(r1, col);
            x.raw("<cx:tx><cx:txData><cx:f>").text(head, false).raw("</cx:f><cx:v>")
                    .text(String.valueOf(sheet.getCellValue(r1, col)), false).raw("</cx:v></cx:txData></cx:tx>");
        }
        x.raw("<cx:dataId val=\"0\"/><cx:layoutPr><cx:binning intervalClosed=\"r\"/></cx:layoutPr></cx:series>")
                .raw("</cx:plotAreaRegion><cx:axis id=\"0\"><cx:catScaling gapWidth=\"0\"/><cx:tickLabels/></cx:axis>")
                .raw("<cx:axis id=\"1\"><cx:valScaling/><cx:majorGridlines/><cx:tickLabels/></cx:axis></cx:plotArea>");
        if (chart.isLegend()) {
            x.raw("<cx:legend pos=\"t\" align=\"ctr\" overlay=\"0\"/>");
        }
        x.raw("</cx:chart></cx:chartSpace>");
    }

    /// The older mark of a histogram, an extension of the c:chart fallback; still written
    /// and read so a file saved before the chartex part keeps its histogram.
    static final String HISTOGRAM_EXT = "{5F1C2D7A-3B8E-4C61-9A0D-2C4E6A8B0D1F}";

    /// A chart part. The first column of the data is the categories (the x values of a
    /// scatter or bubble chart) and every column after it a series (for a bubble chart each
    /// pair of columns, the y values and the sizes); a block of one column is a single series
    /// without categories. When the top row is text it names the series. A combo chart is two
    /// plots, columns and then a line on a second value axis.
    private static void writeChart(XmlOut x, Sheet sheet, SheetChart chart) throws IOException {
        int type = chart.getType();
        String name = sheet.getName();
        int r1 = chart.getFirstRow();
        int r2 = chart.getLastRow();
        int c1 = chart.getFirstColumn();
        int c2 = chart.getLastColumn();
        boolean categories = c2 > c1 && type != SheetChart.HISTOGRAM;
        int firstSeries = categories ? c1 + 1 : c1;
        boolean header = r2 > r1 && sheet.getCellValue(r1, firstSeries) instanceof String;
        int d1 = header ? r1 + 1 : r1;
        boolean textCategories = categories && sheet.getCellValue(d1, c1) instanceof String;
        x.raw(HEAD).raw("<c:chartSpace xmlns:c=\"").raw(C_NS).raw("\" xmlns:a=\"").raw(A_NS).raw("\" xmlns:r=\"")
                .raw(REL).raw("\"><c:roundedCorners val=\"0\"/><c:chart>");
        String title = chart.getTitle();
        if (title != null) {
            x.raw("<c:title><c:tx><c:rich><a:bodyPr/><a:p><a:r><a:t>").text(title, false)
                    .raw("</a:t></a:r></a:p></c:rich></c:tx><c:overlay val=\"0\"/></c:title>")
                    .raw("<c:autoTitleDeleted val=\"0\"/>");
        } else {
            // without this a chart of one series is titled with the series' name
            x.raw("<c:autoTitleDeleted val=\"1\"/>");
        }
        x.raw("<c:plotArea><c:layout/>");
        int last = type == SheetChart.HISTOGRAM ? firstSeries : c2;
        int step = type == SheetChart.BUBBLE ? 2 : 1;
        if (type == SheetChart.COMBO && last > firstSeries) {
            plot(x, chart, SheetChart.COLUMN, name, firstSeries, last - 1, 1, 0, header, categories, textCategories,
                    r1, d1, r2, c1, 1);
            boolean second = chart.isSecondaryAxis();
            plot(x, chart, SheetChart.LINE, name, last, last, 1, last - firstSeries, header, categories,
                    textCategories, r1, d1, r2, c1, second ? 3 : 1);
            axis(x, "catAx", 1, 2, "b");
            axis(x, "valAx", 2, 1, "l");
            if (second) {
                x.raw("<c:catAx><c:axId val=\"3\"/><c:scaling><c:orientation val=\"minMax\"/></c:scaling>")
                        .raw("<c:delete val=\"1\"/><c:axPos val=\"b\"/><c:crossAx val=\"4\"/></c:catAx>")
                        .raw("<c:valAx><c:axId val=\"4\"/><c:scaling><c:orientation val=\"minMax\"/></c:scaling>")
                        .raw("<c:delete val=\"0\"/><c:axPos val=\"r\"/><c:crossAx val=\"3\"/>")
                        .raw("<c:crosses val=\"max\"/></c:valAx>");
            }
        } else {
            int kind = type == SheetChart.COMBO || type == SheetChart.HISTOGRAM ? SheetChart.COLUMN : type;
            plot(x, chart, kind, name, firstSeries, last, step, 0, header, categories, textCategories, r1, d1, r2,
                    c1, 1);
            switch (kind) {
                case SheetChart.PIE:
                    break;
                case SheetChart.SCATTER:
                case SheetChart.BUBBLE:
                    axis(x, "valAx", 1, 2, "b");
                    axis(x, "valAx", 2, 1, "l");
                    break;
                case SheetChart.BAR:
                    axis(x, "catAx", 1, 2, "l");
                    axis(x, "valAx", 2, 1, "b");
                    break;
                default:
                    axis(x, "catAx", 1, 2, "b");
                    axis(x, "valAx", 2, 1, "l");
                    break;
            }
        }
        x.raw("</c:plotArea>");
        if (chart.isLegend()) {
            x.raw("<c:legend><c:legendPos val=\"r\"/><c:overlay val=\"0\"/></c:legend>");
        }
        x.raw("<c:plotVisOnly val=\"1\"/></c:chart>");
        if (type == SheetChart.HISTOGRAM) {
            x.raw("<c:extLst><c:ext uri=\"").raw(HISTOGRAM_EXT).raw("\"/></c:extLst>");
        }
        x.raw("</c:chartSpace>");
    }

    /// One plot of a chart: its series from column `from` to `to`, `step` columns apart,
    /// numbered from `firstIndex`, on the axes `axis` and `axis + 1`. The elements go in the
    /// order the schema gives them; Excel repairs a file that strays from it.
    private static void plot(XmlOut x, SheetChart chart, int kind, String name, int from, int to, int step,
            int firstIndex, boolean header, boolean categories, boolean textCategories, int r1, int d1, int r2, int c1,
            int axis) throws IOException {
        int grouping = chart.getGrouping();
        boolean bars = kind == SheetChart.BAR || kind == SheetChart.COLUMN;
        String group = grouping == SheetChart.STACKED ? "stacked" : grouping == SheetChart.PERCENT_STACKED
                ? "percentStacked" : bars ? "clustered" : "standard";
        switch (kind) {
            case SheetChart.BAR:
            case SheetChart.COLUMN:
                x.raw("<c:barChart><c:barDir val=\"").raw(kind == SheetChart.BAR ? "bar" : "col").raw("\"/>")
                        .raw("<c:grouping val=\"").raw(group).raw("\"/><c:varyColors val=\"0\"/>");
                break;
            case SheetChart.LINE:
                x.raw("<c:lineChart><c:grouping val=\"").raw(group).raw("\"/><c:varyColors val=\"0\"/>");
                break;
            case SheetChart.AREA:
                x.raw("<c:areaChart><c:grouping val=\"").raw(group).raw("\"/><c:varyColors val=\"0\"/>");
                break;
            case SheetChart.RADAR:
                x.raw("<c:radarChart><c:radarStyle val=\"marker\"/><c:varyColors val=\"0\"/>");
                break;
            case SheetChart.PIE:
                x.raw("<c:pieChart><c:varyColors val=\"1\"/>");
                break;
            case SheetChart.BUBBLE:
                x.raw("<c:bubbleChart><c:varyColors val=\"0\"/>");
                break;
            default:
                x.raw("<c:scatterChart><c:scatterStyle val=\"lineMarker\"/><c:varyColors val=\"0\"/>");
                break;
        }
        boolean xy = kind == SheetChart.SCATTER || kind == SheetChart.BUBBLE;
        // the plots a trendline may be drawn on
        boolean trends = chart.getTrendline() != SheetChart.TREND_NONE && kind != SheetChart.PIE
                && kind != SheetChart.RADAR && (grouping == SheetChart.STANDARD || xy);
        int idx = firstIndex;
        for (int col = from; col <= to; col += step) {
            x.raw("<c:ser><c:idx val=\"").raw(idx).raw("\"/><c:order val=\"").raw(idx).raw("\"/>");
            idx++;
            if (header) {
                x.raw("<c:tx>");
                formulaRef(x, "strRef", chartRef(name, r1, col, r1, col));
                x.raw("</c:tx>");
            }
            if (bars || kind == SheetChart.BUBBLE) {
                x.raw("<c:invertIfNegative val=\"0\"/>");
            } else if (kind == SheetChart.LINE || kind == SheetChart.RADAR) {
                x.raw("<c:marker><c:symbol val=\"none\"/></c:marker>");
            }
            if (chart.isDataLabels()) {
                x.raw(ChartXml.dataLabels());
            }
            if (trends) {
                // SheetChart's TREND_* constants are ChartSpec's
                x.raw(ChartXml.trendline(
                        ChartXml.trendType(chart.getTrendline()),
                        chart.getTrendPeriod()));
            }
            if (categories) {
                x.raw(xy ? "<c:xVal>" : "<c:cat>");
                formulaRef(x, textCategories ? "strRef" : "numRef", chartRef(name, d1, c1, r2, c1));
                x.raw(xy ? "</c:xVal>" : "</c:cat>");
            }
            x.raw(xy ? "<c:yVal>" : "<c:val>");
            formulaRef(x, "numRef", chartRef(name, d1, col, r2, col));
            x.raw(xy ? "</c:yVal>" : "</c:val>");
            if (kind == SheetChart.LINE || kind == SheetChart.SCATTER) {
                x.raw("<c:smooth val=\"0\"/>");
            }
            if (kind == SheetChart.BUBBLE) {
                // a series without a column of sizes sizes its circles by its values
                int size = col + 1 <= chart.getLastColumn() ? col + 1 : col;
                x.raw("<c:bubbleSize>");
                formulaRef(x, "numRef", chartRef(name, d1, size, r2, size));
                x.raw("</c:bubbleSize><c:bubble3D val=\"0\"/>");
            }
            x.raw("</c:ser>");
        }
        String axes = "<c:axId val=\"" + axis + "\"/><c:axId val=\"" + (axis + 1) + "\"/>";
        switch (kind) {
            case SheetChart.BAR:
            case SheetChart.COLUMN:
                x.raw("<c:gapWidth val=\"").raw(chart.getType() == SheetChart.HISTOGRAM ? 0 : 150).raw("\"/>");
                if (grouping != SheetChart.STANDARD) {
                    x.raw("<c:overlap val=\"100\"/>");
                }
                x.raw(axes).raw("</c:barChart>");
                break;
            case SheetChart.LINE:
                x.raw("<c:marker val=\"1\"/>").raw(axes).raw("</c:lineChart>");
                break;
            case SheetChart.AREA:
                x.raw(axes).raw("</c:areaChart>");
                break;
            case SheetChart.RADAR:
                x.raw(axes).raw("</c:radarChart>");
                break;
            case SheetChart.PIE:
                x.raw("<c:firstSliceAng val=\"0\"/></c:pieChart>");
                break;
            case SheetChart.BUBBLE:
                x.raw("<c:bubbleScale val=\"100\"/><c:showNegBubbles val=\"0\"/>").raw(axes)
                        .raw("</c:bubbleChart>");
                break;
            default:
                x.raw(axes).raw("</c:scatterChart>");
                break;
        }
    }

    private static void axis(XmlOut x, String kind, int id, int cross, String pos) throws IOException {
        x.raw("<c:").raw(kind).raw("><c:axId val=\"").raw(id).raw("\"/><c:scaling><c:orientation val=\"minMax\"/>")
                .raw("</c:scaling><c:delete val=\"0\"/><c:axPos val=\"").raw(pos).raw("\"/><c:crossAx val=\"")
                .raw(cross).raw("\"/></c:").raw(kind).raw(">");
    }
}
