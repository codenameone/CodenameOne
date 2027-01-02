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

import com.codename1.impl.xml.XmlScanner;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;

/// Reads an OpenDocument spreadsheet: a zip archive whose `content.xml` holds the sheets.
///
/// The format describes a number format as elements -- a year, a separator, a month -- and
/// not as a code; they are turned into the code Excel would write for the same thing, which
/// is what the rest of this package speaks. Formulas are in OpenFormula syntax and are
/// parsed into the same trees Excel's are.
final class OdsReader {
    private final Workbook book;
    private final long[] budget = {XmlScanner.MAX_DOCUMENT};
    private final HashMap<String, String> dataStyles = new HashMap<String, String>();
    /// The sections of a style that maps values to other styles: condition and style name,
    /// in order.
    private final java.util.HashSet<String> textStyles = new java.util.HashSet<String>();
    private final HashMap<String, ArrayList<String[]>> styleMaps = new HashMap<String, ArrayList<String[]>>();
    private final HashMap<String, String> cellStyles = new HashMap<String, String>();
    /// The look of each cell style: weight, colours, alignment and wrapping.
    private final HashMap<String, CellStyle> cellLooks = new HashMap<String, CellStyle>();
    // what each cell style says of its look, element by element, and the style it is based on;
    // put together once every part is read, as a base may be stated after what is based on it
    private final HashMap<String, List<HashMap<String, String>>> lookParts =
            new HashMap<String, List<HashMap<String, String>>>();
    private final HashMap<String, String> parentStyles = new HashMap<String, String>();
    private static final String[] LOOK_ATTRIBUTES = {"fo:font-weight", "fo:font-style", "style:text-underline-style",
        "style:text-line-through-style", "fo:color", "fo:font-family", "style:font-name", "fo:font-size", "fo:text-align",
        "fo:background-color", "style:vertical-align", "style:direction", "style:rotation-angle", "fo:wrap-option",
        "fo:border", "fo:border-top", "fo:border-bottom", "fo:border-left", "fo:border-right"};
    // the cell style whose properties are being read, null outside one
    private String currentCellStyle;
    private final HashMap<String, Double> columnStyleWidths = new HashMap<String, Double>();
    private final HashMap<String, int[]> panes = new HashMap<String, int[]>();
    private final HashMap<String, Integer> tabColors = new HashMap<String, Integer>();
    private final HashMap<String, Double> rowStyleHeights = new HashMap<String, Double>();
    private String currentRowStyle;
    // the conditional formats of every table in order, each with its sheet: a whole one, or the
    // range, condition and style name to make one of; and the range of the one being read
    private final ArrayList<Object[]> conditionals = new ArrayList<Object[]>();
    private int[] conditionalRange;
    private final ArrayList<Integer> scaleColors = new ArrayList<Integer>();
    private final ArrayList<String[]> names = new ArrayList<String[]>();
    // the sheet each of names belongs to, null for a workbook name
    private final ArrayList<Sheet> nameScopes = new ArrayList<Sheet>();
    private final StringBuilder text = new StringBuilder(); //NOPMD AvoidStringBufferField - one buffer for every token of one file

    OdsReader(Workbook book) {
        this.book = book;
    }

    void read(InputStream in) throws IOException {
        com.codename1.impl.office.ZipParts.Guard zip = new com.codename1.impl.office.ZipParts.Guard(
                in, "OpenDocument spreadsheet");
        boolean content = false;
        for (ZipEntry entry = zip.next(); entry != null; entry = zip.next()) {
            String path = entry.getName();
            if ("content.xml".equals(path)) {
                content = true;
                readContent(new XmlScanner(zip, budget));
            } else if ("styles.xml".equals(path)) {
                // number formats a document shares between its cells are here, and this part
                // may come before the cells or after them
                readContent(new XmlScanner(zip, budget));
            } else if ("settings.xml".equals(path)) {
                readSettings(new XmlScanner(zip, budget));
            } else if (path.startsWith("Pictures/")) {
                readPicture(path, zip);
            }
            zip.closeEntry();
        }
        attachPictures();
        if (!content) {
            throw new IOException("Not an OpenDocument spreadsheet: the archive has no content.xml");
        }
        if (book.getSheetCount() == 0 && spreadsheetBody) {
            // a spreadsheet body with no table in it: LibreOffice opens it as one empty sheet
            book.addSheet("Sheet1");
        }
        if (book.getSheetCount() == 0) {
            // a text document or a drawing has a content.xml too
            throw new IOException("Not an OpenDocument spreadsheet: it has no tables");
        }
        resolveFormats();
        resolveConditions();
        for (int i = 0; i < book.getSheetCount(); i++) {
            Sheet sheet = book.getSheet(i);
            int[] pane = panes.get(sheet.getName());
            if (pane != null) {
                sheet.setFrozenPanes(pane[0], pane[1]);
            }
            Integer tab = tabColors.get(sheet.getName());
            if (tab != null) {
                sheet.setTabColor(tab.intValue());
            }
        }
        for (int i = 0; i < names.size(); i++) {
            String[] d = names.get(i);
            Sheet scope = nameScopes.get(i);
            if (scope != null) {
                // a table:named-expressions inside a table: that sheet's own name, gone with
                // a table that is not a sheet of this book (an external link's cached copy)
                if (book.getSheet(scope.getName()) == scope) { //NOPMD CompareObjectsWithEquals - a sheet is an identity
                    localName(scope, d);
                }
                continue;
            }
            try {
                Node node = FormulaParser.parse(d[1], true);
                // OpenDocument keeps a name's relative references relative to its base cell;
                // here, as in Excel, they are relative to A1
                Node base = d[2] == null ? null : baseCell(d[2]);
                if (base != null) {
                    node = FormulaParser.fromCell(node, -base.r1, -base.c1);
                }
                book.defineName(d[0], FormulaParser.display(node), node);
            } catch (FormulaSyntaxException e) {
                book.defineName(d[0], d[1], null);
                book.odsNameText.add(FormulaParser.asciiUpper(d[0]));
                if (d[2] != null) {
                    book.odsNameBase.put(FormulaParser.asciiUpper(d[0]), d[2]);
                }
            }
        }
    }

    // ------------------------------------------------------------------ settings

    /// The frozen panes are not in the document but in the settings of the view of it.
    private void readSettings(XmlScanner x) throws IOException {
        String table = null;
        int depth = 0;
        int tableDepth = -1;
        int[] pane = null;
        int[] modes = null;
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.START) {
                depth++;
                String name = x.attr("config:name");
                if ("config-item-map-entry".equals(x.name) && name != null && tableDepth < 0) {
                    table = name;
                    tableDepth = depth;
                    pane = new int[2];
                    modes = new int[2];
                } else if ("config-item".equals(x.name) && table != null && name != null) {
                    String value = x.elementText().trim();
                    depth--;
                    int v;
                    try {
                        v = Integer.parseInt(value);
                    } catch (NumberFormatException err) {
                        continue;
                    }
                    if ("TabColor".equals(name)) {
                        // LibreOffice writes -1 for "no color of its own"
                        if (v >= 0) {
                            tabColors.put(table, Integer.valueOf(v & 0xffffff));
                        }
                        continue;
                    }
                    if ("HorizontalSplitMode".equals(name)) {
                        modes[1] = v;
                    } else if ("VerticalSplitMode".equals(name)) {
                        modes[0] = v;
                    } else if ("HorizontalSplitPosition".equals(name)) {
                        pane[1] = v;
                    } else if ("VerticalSplitPosition".equals(name)) {
                        pane[0] = v;
                    }
                    if (pane[0] < 0 || pane[0] > Node.MAX_ROW || pane[1] < 0 || pane[1] > Node.MAX_COL) {
                        throw new IllegalArgumentException("a split outside the sheet: " + value);
                    }
                }
            } else if (e == XmlScanner.END) {
                if (table != null && depth == tableDepth) {
                    // mode 2 is a frozen split; 1 is a split that scrolls, at a pixel position
                    if (modes[0] != 2) {
                        pane[0] = 0;
                    }
                    if (modes[1] != 2) {
                        pane[1] = 0;
                    }
                    if (pane[0] > 0 || pane[1] > 0) {
                        panes.put(table, pane);
                    }
                    table = null;
                    tableDepth = -1;
                }
                depth--;
            }
        }
    }

    // ------------------------------------------------------------------ pictures

    /// The most image bytes read from one document; images past it are left out.
    private static final long MAX_PICTURES = 64L * 1024 * 1024;
    private long pictureBudget = MAX_PICTURES;
    // the images of the package by path; they can come before or after the content
    private final HashMap<String, byte[]> pictureData = new HashMap<String, byte[]>();
    // each frame read: its sheet, {row, column, end row, end column}, the image's path, name
    private final ArrayList<Object[]> framesRead = new ArrayList<Object[]>();

    private void readPicture(String path, InputStream in) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n = in.read(buf); n > 0; n = in.read(buf)) {
            if (out.size() + n > pictureBudget) {
                return;
            }
            out.write(buf, 0, n);
        }
        pictureBudget -= out.size();
        pictureData.put(path, out.toByteArray());
    }

    /// A frame inside a cell: a picture held to the cell. Its end cell is the cell past
    /// the picture's last one; a frame that is not an image is left out.
    private void readFrame(XmlScanner x) throws IOException {
        String name = x.attr("draw:name");
        int[] place = {row, col, -1, -1};
        String end = x.attr("table:end-cell-address");
        if (end != null) {
            cellAddress(end.substring(end.lastIndexOf('.') + 1), place);
        }
        String href = null;
        int depth = 1;
        while (depth > 0) {
            int e = x.next();
            if (e == XmlScanner.EOF) {
                break;
            }
            if (e == XmlScanner.START) {
                depth++;
                if ("image".equals(x.name) && href == null) {
                    href = x.attr("xlink:href");
                }
            } else if (e == XmlScanner.END) {
                depth--;
            }
        }
        if (href != null && sheet != null) {
            framesRead.add(new Object[] {sheet, place, href.startsWith("./") ? href.substring(2) : href, name});
        }
    }

    // a cell address such as $D$10 into place[2] (row) and place[3] (column)
    private static void cellAddress(String a, int[] place) {
        int c = 0;
        int r = 0;
        int i = 0;
        int n = a.length();
        while (i < n && a.charAt(i) == '$') {
            i++;
        }
        int letters = i;
        while (i < n && (a.charAt(i) >= 'A' && a.charAt(i) <= 'Z' || a.charAt(i) >= 'a' && a.charAt(i) <= 'z')) {
            char ch = a.charAt(i);
            c = c * 26 + (ch >= 'a' ? ch - 'a' : ch - 'A') + 1;
            i++;
        }
        if (i == letters || c > Node.MAX_COL + 2) {
            return;
        }
        while (i < n && a.charAt(i) == '$') {
            i++;
        }
        int digits = i;
        while (i < n && a.charAt(i) >= '0' && a.charAt(i) <= '9' && r <= Node.MAX_ROW + 1) {
            r = r * 10 + a.charAt(i) - '0';
            i++;
        }
        if (i == digits || i != n || r < 1) {
            return;
        }
        place[2] = r - 1;
        place[3] = c - 1;
    }

    private void attachPictures() {
        HashMap<Sheet, ArrayList<SheetPicture>> bySheet = new HashMap<Sheet, ArrayList<SheetPicture>>();
        for (Object[] f : framesRead) {
            byte[] data = pictureData.get((String) f[2]);
            if (data == null || data.length == 0) {
                continue;
            }
            int[] p = (int[]) f[1];
            int rows = p[2] > p[0] ? p[2] - p[0] : 1;
            int columns = p[3] > p[1] ? p[3] - p[1] : 1;
            Sheet owner = (Sheet) f[0];
            ArrayList<SheetPicture> list = bySheet.get(owner);
            if (list == null) {
                list = new ArrayList<SheetPicture>();
                bySheet.put(owner, list);
            }
            list.add(SheetPicture.sharing(data, XlsxWriter.imageMime((String) f[2]), Math.min(p[0], Node.MAX_ROW),
                    Math.min(p[1], Node.MAX_COL), rows, columns).withName((String) f[3]));
        }
        for (int i = 0; i < book.getSheetCount(); i++) {
            ArrayList<SheetPicture> list = bySheet.get(book.getSheet(i));
            if (list != null) {
                book.getSheet(i).loadPictures(list);
            }
        }
    }

    // ------------------------------------------------------------------ content

    private Sheet sheet;
    private String sheetName;
    private int row;
    private int col;
    // content validations by name, and the cells of the table being read that name one
    private final LinkedHashMap<String, DataValidation> validationRules = new LinkedHashMap<String, DataValidation>();
    private final HashMap<String, List<int[]>> validationBoxes = new HashMap<String, List<int[]>>();
    // the boxes of each rule that reach the row above the one being read, which may go on
    private final HashMap<String, List<int[]>> openBoxes = new HashMap<String, List<int[]>>();
    // the run of cells in this row naming one rule: its name, first and last column
    private String runRule;
    private int runFirst;
    private int runLast;
    private final HashMap<String, String> validationBases = new HashMap<String, String>();
    private int rowRepeat;
    private int groupDepth;
    private boolean rowHasContent;
    /// Whether content.xml has an `office:spreadsheet` body, tables or not.
    private boolean spreadsheetBody;
    /// Whether the table being read is an external link's cached copy (`table:table-source`).
    private boolean linkedTable;
    private String currentColumnStyle;
    /// For each run of columns: first column, last column, default cell style.
    private final ArrayList<Object[]> columnDefaults = new ArrayList<Object[]>();
    private int declaredColumn;
    // the table styles that hide their sheet, and the one being read
    private final HashMap<String, Boolean> hiddenTables = new HashMap<String, Boolean>();
    private String currentTableStyle;

    private void readContent(XmlScanner x) throws IOException {
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            String tag = x.name;
            if (e == XmlScanner.END) {
                if ("table-row".equals(tag) && sheet != null) {
                    endRuleRun();
                    endRow();
                } else if ("table-row-group".equals(tag)) {
                    groupDepth--;
                } else if ("color-scale".equals(tag) && conditionalRange != null) {
                    int[] r = conditionalRange;
                    if (scaleColors.size() == 2) {
                        conditionals.add(new Object[] {sheet, ConditionalFormat.colorScale(r[0], r[1], r[2], r[3],
                                scaleColors.get(0).intValue(), scaleColors.get(1).intValue())});
                    }
                } else if ("conditional-format".equals(tag)) {
                    conditionalRange = null;
                } else if ("table".equals(tag) && sheet != null) {
                    loadValidations();
                    // the cached copy of an external link's sheet is the other file's, not a
                    // sheet of this one; a save carries it with the link
                    if (!linkedTable) {
                        book.attach(sheet, sheetName);
                    }
                    linkedTable = false;
                    sheet = null;
                }
                continue;
            }
            if (e != XmlScanner.START) {
                continue;
            }
            if ("table-cell".equals(tag) || "covered-table-cell".equals(tag)) {
                if (sheet != null) {
                    readCell(x, "covered-table-cell".equals(tag));
                }
            } else if ("table-row".equals(tag)) {
                rowRepeat = x.count("table:number-rows-repeated", 1, 1, Integer.MAX_VALUE);
                String shown = x.attr("table:visibility");
                if (sheet != null && ("collapse".equals(shown) || "filter".equals(shown))) {
                    sheet.loadHidden(true, row, (int) Math.min((long) row + rowRepeat - 1, Node.MAX_ROW));
                }
                Double height = rowStyleHeights.get(x.attr("table:style-name"));
                if (sheet != null && height != null) {
                    int tall = decorated(row, rowRepeat);
                    for (int r = row; r < row + tall && r <= Node.MAX_ROW; r++) {
                        sheet.setRowHeight(r, height.doubleValue());
                    }
                }
                rowDefault = x.attr("table:default-cell-style-name");
                if (sheet != null && rowDefault != null && row <= Node.MAX_ROW) {
                    lineStyles.add(new Object[] {sheet, new int[] {row, rowRepeat}, Integer.valueOf(pendingFormat(rowDefault, 0, null))});
                }
                col = 0;
                rowHasContent = false;
            } else if ("table-source".equals(tag)) {
                linkedTable = sheet != null;
            } else if ("spreadsheet".equals(tag)) {
                spreadsheetBody = true;
            } else if ("table".equals(tag)) {
                sheet = book.detachedSheet();
                sheetName = x.attr("table:name");
                if (hiddenTables.containsKey(x.attr("table:style-name"))) {
                    sheet.fileState = "hidden";
                }
                if ("true".equals(x.attr("table:protected"))) {
                    sheet.setProtected(true);
                }
                if (sheetName == null) {
                    sheetName = "Sheet" + (book.getSheetCount() + 1);
                }
                row = 0;
                groupDepth = 0;
                declaredColumn = 0;
                columnDefaults.clear();
            } else if ("table-column".equals(tag)) {
                if (sheet != null) {
                    // a column declared zero times (odfdom's own test files have one) declares
                    // nothing; LibreOffice opens such a file
                    int n = x.count("table:number-columns-repeated", 1, 0, Integer.MAX_VALUE);
                    Double width = columnStyleWidths.get(x.attr("table:style-name"));
                    if (width != null) {
                        for (int c = declaredColumn; c < declaredColumn + n && c <= Node.MAX_COL; c++) {
                            sheet.setColumnWidth(c, width.doubleValue());
                        }
                    }
                    String shown = x.attr("table:visibility");
                    if ("collapse".equals(shown) || "filter".equals(shown)) {
                        sheet.loadHidden(false, declaredColumn, (int) Math.min((long) declaredColumn + n - 1, Node.MAX_COL));
                    }
                    String cellStyle = x.attr("table:default-cell-style-name");
                    if (cellStyle != null) {
                        Integer first = Integer.valueOf(declaredColumn);
                        Integer last = Integer.valueOf(declaredColumn + n - 1);
                        columnDefaults.add(new Object[] {first, last, cellStyle});
                        if (n > 0 && declaredColumn <= Node.MAX_COL) {
                            int end = (int) Math.min((long) declaredColumn + n - 1, Node.MAX_COL);
                            Integer look = Integer.valueOf(pendingFormat(cellStyle, 0, null));
                            lineStyles.add(new Object[] {sheet, new int[] {declaredColumn, end, -1}, look});
                        }
                    }
                    declaredColumn += n;
                }
            } else if ("table-row-group".equals(tag)) {
                groupDepth++;
            } else if ("conditional-format".equals(tag) && sheet != null) {
                conditionalRange = odsRange(x.attr("calcext:target-range-address"));
                scaleColors.clear();
            } else if ("color-scale-entry".equals(tag) && conditionalRange != null) {
                String c = x.attr("calcext:color");
                scaleColors.add(Integer.valueOf(c == null ? 0 : Math.max(0, color(c))));
            } else if ("condition".equals(tag) && conditionalRange != null) {
                String look = x.attr("calcext:apply-style-name");
                conditionals.add(new Object[] {sheet, null, conditionalRange, x.attr("calcext:value"), look});
            } else if ("style".equals(tag)) {
                String family = x.attr("style:family");
                String name = x.attr("style:name");
                currentColumnStyle = null;
                currentCellStyle = null;
                currentRowStyle = "table-row".equals(family) ? name : null;
                currentTableStyle = "table".equals(family) ? name : null;
                if ("table-cell".equals(family) && name != null) {
                    currentCellStyle = name;
                    String data = x.attr("style:data-style-name");
                    if (data != null) {
                        cellStyles.put(name, data);
                    }
                    String parent = x.attr("style:parent-style-name");
                    if (parent != null) {
                        parentStyles.put(name, parent);
                    }
                    lookParts.put(name, new ArrayList<HashMap<String, String>>());
                } else if ("table-column".equals(family)) {
                    currentColumnStyle = name;
                }
            } else if (currentCellStyle != null && ("table-cell-properties".equals(tag)
                    || "paragraph-properties".equals(tag) || "text-properties".equals(tag))) {
                HashMap<String, String> said = new HashMap<String, String>();
                for (String a : LOOK_ATTRIBUTES) {
                    String v = x.attr(a);
                    if (v != null) {
                        said.put(a, v);
                    }
                }
                said.put("", tag);
                lookParts.get(currentCellStyle).add(said);
            } else if ("table-properties".equals(tag) && currentTableStyle != null) {
                if ("false".equals(x.attr("table:display"))) {
                    hiddenTables.put(currentTableStyle, Boolean.TRUE);
                }
            } else if ("table-row-properties".equals(tag) && currentRowStyle != null) {
                // millimetres to points; a height a file cannot hold is the default
                double pt = length(x.attr("style:row-height")) * 72 / 25.4;
                if (pt > 0 && pt <= 409 && !"true".equals(x.attr("style:use-optimal-row-height"))) {
                    rowStyleHeights.put(currentRowStyle, Double.valueOf(Math.floor(pt * 100 + 0.5) / 100));
                }
            } else if ("table-column-properties".equals(tag)) {
                double mm = length(x.attr("style:column-width"));
                if (currentColumnStyle != null && mm > 0) {
                    columnStyleWidths.put(currentColumnStyle, Double.valueOf(mm / OdsWriter.MM_PER_CHARACTER));
                }
            } else if ("number-style".equals(tag) || "currency-style".equals(tag) || "percentage-style".equals(tag)
                    || "date-style".equals(tag) || "time-style".equals(tag) || "text-style".equals(tag)
                    || "boolean-style".equals(tag)) {
                currentCellStyle = null;
                String name = x.attr("style:name");
                boolean elapsed = "false".equals(x.attr("number:truncate-on-overflow"));
                ArrayList<String[]> maps = new ArrayList<String[]>();
                String code = readDataStyle(x, tag, elapsed, maps);
                if (name != null && "text-style".equals(tag)) {
                    textStyles.add(name);
                }
                // an empty style is kept too: a section of a format that shows nothing
                if (name != null) {
                    dataStyles.put(name, code);
                    if (!maps.isEmpty()) {
                        styleMaps.put(name, maps);
                    }
                }
            } else if ("null-date".equals(tag)) {
                // table:case-sensitive is not read: comparisons are Excel's, without case,
                // which is also what LibreOffice writes unless a user changed it.
                String date = x.attr("table:date-value");
                book.setDate1904(date != null && date.startsWith("1904"));
            } else if ("named-range".equals(tag)) {
                String name = x.attr("table:name");
                String address = x.attr("table:cell-range-address");
                if (name != null && address != null) {
                    names.add(new String[] {name, "[" + address + "]", x.attr("table:base-cell-address")});
                    nameScopes.add(sheet);
                }
            } else if ("named-expression".equals(tag)) {
                String name = x.attr("table:name");
                String expression = x.attr("table:expression");
                if (name != null && expression != null) {
                    names.add(new String[] {name, stripFormulaPrefix(expression), x.attr("table:base-cell-address")});
                    nameScopes.add(sheet);
                    if (sheet == null) {
                        book.odsNamedExpressions.add(FormulaParser.asciiUpper(name));
                    } else {
                        sheet.odsNamedExpressions.add(FormulaParser.asciiUpper(name));
                    }
                }
            } else if ("content-validation".equals(tag)) {
                readValidation(x);
            } else if ("shapes".equals(tag) || "forms".equals(tag)
                    || "tracked-changes".equals(tag) || "database-ranges".equals(tag)
                    || "data-pilot-tables".equals(tag) || "annotation".equals(tag)
                    // a DDE link's cached table is not a sheet; a save carries it
                    || "dde-links".equals(tag)) {
                x.skipElement();
            }
        }
    }

    private void localName(Sheet scope, String[] d) {
        String key = FormulaParser.asciiUpper(d[0]);
        try {
            Node node = FormulaParser.parse(d[1], true);
            Node base = d[2] == null ? null : baseCell(d[2]);
            if (base != null) {
                node = FormulaParser.fromCell(node, -base.r1, -base.c1);
            }
            if (FormulaParser.hasSheetlessRef(node)) {
                FormulaParser.qualify(node, scope.getName());
            }
            book.defineLocalName(scope, d[0], FormulaParser.display(node), node);
        } catch (FormulaSyntaxException e) {
            // written back as it was read
            book.defineLocalName(scope, d[0], d[1], null);
            scope.odsNameText.add(key);
            if (d[2] != null) {
                scope.odsNameBase.put(key, d[2]);
            }
        }
    }

    private static Node baseCell(String address) {
        try {
            Node n = FormulaParser.parse("[" + address + "]", true);
            return n.kind == Node.REF ? n : null;
        } catch (FormulaSyntaxException e) {
            return null;
        }
    }

    private static String stripFormulaPrefix(String formula) {
        String f = formula;
        if (f.startsWith("of:")) {
            f = f.substring(3);
        }
        return f.startsWith("=") ? f.substring(1) : f;
    }

    /// A length such as `2.258cm` in millimetres, 0 when it cannot be read.
    private static double length(String s) {
        if (s == null || s.length() < 3) {
            return 0;
        }
        int n = s.length();
        int unit = n;
        while (unit > 0 && FormulaParser.isLetter(s.charAt(unit - 1))) {
            unit--;
        }
        double v;
        try {
            v = Double.parseDouble(s.substring(0, unit));
        } catch (NumberFormatException e) {
            return 0;
        }
        String u = s.substring(unit);
        if ("cm".equals(u)) {
            return v * 10;
        }
        if ("mm".equals(u)) {
            return v;
        }
        if ("in".equals(u)) {
            return v * 25.4;
        }
        if ("pt".equals(u)) {
            return v * 25.4 / 72;
        }
        return 0;
    }

    private void endRow() {
        if (rowHasContent && rowRepeat > 1) {
            Cell[] cells = sheet.rowCells(row);
            if ((long) row + rowRepeat - 1 > Node.MAX_ROW) {
                throw new IllegalArgumentException("a row with values repeated past the last row of a sheet");
            }
            int copies = rowRepeat - 1;
            for (int i = 1; i <= copies && cells != null; i++) {
                for (int c = 0; c < cells.length; c++) {
                    Cell from = cells[c];
                    if (from == null) {
                        continue;
                    }
                    if (from.formula != null) {
                        // the value beside the formula is the first row's; it is the next row's only
                        // until that row is calculated, which a formula with no value is at once
                        sheet.loadFormula(row + i, c, FormulaParser.shift(from.formula, i, 0), from.value,
                                from.value != null, false);
                    } else if (from.value != null) {
                        sheet.storeRaw(row + i, c, from.value);
                    }
                    if (from.comment != null) {
                        sheet.setCellComment(row + i, c, from.comment);
                    }
                    if (from.link != null) {
                        sheet.setCellLink(row + i, c, from.link);
                    }
                    if (from.format != 0) {
                        sheet.storeFormat(row + i, c, from.format);
                    }
                }
            }
        }
        if (groupDepth > 0) {
            // a group of empty rows is still a group; what a repeat asks for is counted
            int grouped = Math.min(rowRepeat, 4096);
            book.allocated(grouped);
            for (int i = 0; i < grouped; i++) {
                sheet.setRowOutlineLevel(row + i, groupDepth);
            }
        }
        row = (int) Math.min((long) row + rowRepeat, (long) Node.MAX_ROW + 1);
    }

    /// What a cell said about its format, which cannot be resolved until every part that may
    /// define a style has been read: the name of its style and the format its type implies.
    private final ArrayList<String[]> pendingFormats = new ArrayList<String[]>();
    private final HashMap<String, Integer> pendingIndex = new HashMap<String, Integer>();
    // how many more rows and empty cells are given a look of their own. A few bytes ask for a
    // million of them, and a file is opened without the rest rather than refused
    private long decoration = 524288;

    private int decorated(int first, int count) {
        // a run to the last row is the rest of the sheet, of which a part is enough
        int n = (long) first + count > Node.MAX_ROW || count > decoration ? Math.min(count, 1024) : count;
        decoration = Math.max(0, decoration - n);
        return n;
    }

    // the style the row being read gives its cells, null for none
    private String rowDefault;
    // the styles of rows, {first, how many}, and of columns, {first, last, -1}, with their sheet
    // and pending format; and the empty cells with a style, {row, rows, column, columns}
    private final ArrayList<Object[]> lineStyles = new ArrayList<Object[]>();
    private final ArrayList<Object[]> styledEmpties = new ArrayList<Object[]>();

    /// A number standing for a style and a fallback until `resolveFormats`; 0 for neither.
    private int pendingFormat(String style, int column, String fallback) {
        String name = style == null ? rowDefault : style;
        if (name == null) {
            for (Object[] d : columnDefaults) {
                if (column >= ((Integer) d[0]).intValue() && column <= ((Integer) d[1]).intValue()) {
                    name = (String) d[2];
                    break;
                }
            }
        }
        if (name == null && fallback == null) {
            return 0;
        }
        String key = name + "\n" + fallback;
        Integer index = pendingIndex.get(key);
        if (index == null) {
            pendingFormats.add(new String[] {name, fallback});
            index = Integer.valueOf(pendingFormats.size());
            pendingIndex.put(key, index);
        }
        return index.intValue();
    }

    /// The format code of a data style, with the sections its maps name before its own: a
    /// map to a style for `value()>=0` is the first section of a code of two.
    private String sectioned(String name) {
        String own = dataStyles.get(name);
        ArrayList<String[]> maps = styleMaps.get(name);
        if (own == null || maps == null) {
            return own;
        }
        ArrayList<String> conditions = new ArrayList<String>();
        ArrayList<String> codes = new ArrayList<String>();
        // a text style sends numbers to three number styles, the sections before its own
        int most = textStyles.contains(name) ? 3 : 2;
        for (int i = 0; i < maps.size() && codes.size() < most; i++) {
            String[] m = maps.get(i);
            String code = dataStyles.get(m[1]);
            String condition = m[0];
            if (code == null || condition == null || !condition.startsWith("value()")) {
                continue;
            }
            conditions.add(condition.substring(7).trim());
            codes.add(code);
        }
        if (codes.isEmpty()) {
            return own;
        }
        StringBuilder sb = new StringBuilder();
        boolean implicit = codes.size() == 1 ? ">=0".equals(conditions.get(0))
                : ">0".equals(conditions.get(0)) && "<0".equals(conditions.get(1))
                        && (codes.size() == 2 || "=0".equals(conditions.get(2)));
        for (int i = 0; i < codes.size(); i++) {
            // a third section is what is left, which Excel's code spells with no condition
            if (!implicit && i < 2) {
                String c = conditions.get(i);
                sb.append('[').append(c.startsWith("!=") ? "<>" + c.substring(2) : c).append(']');
            }
            sb.append(codes.get(i)).append(';');
        }
        return sb.append(own).toString();
    }

    /// An `#rrggbb` colour; `transparent` and anything else unreadable is none.
    private static int color(String v) {
        if (v == null || v.length() != 7 || v.charAt(0) != '#') {
            return CellStyle.NO_COLOR;
        }
        try {
            return Integer.parseInt(v.substring(1), 16);
        } catch (NumberFormatException e) {
            return CellStyle.NO_COLOR;
        }
    }

    private static String unquote(String v) {
        String t = v.trim();
        int comma = t.indexOf(',');
        if (comma > 0) {
            t = t.substring(0, comma).trim();
        }
        if (t.length() >= 2 && (t.charAt(0) == '\'' || t.charAt(0) == '"') && t.charAt(t.length() - 1) == t.charAt(0)) {
            t = t.substring(1, t.length() - 1);
        }
        return t;
    }

    // a range address such as 'Sheet 1'.A1:'Sheet 1'.B3, without its sheet
    private static int[] odsRange(String address) {
        if (address == null) {
            return null;
        }
        int colon = address.lastIndexOf(':');
        String a = colon < 0 ? address : address.substring(0, colon);
        String b = colon < 0 ? address : address.substring(colon + 1);
        a = a.substring(a.lastIndexOf('.') + 1).replace("$", "");
        b = b.substring(b.lastIndexOf('.') + 1).replace("$", "");
        int[] r = XlsxReader.range(a + ":" + b);
        return r == null || r[0] > r[2] || r[1] > r[3] ? null : r;
    }

    // a condition this model can hold, or null for one it cannot
    private ConditionalFormat condition(String value, String styleName) {
        if (value == null) {
            return null;
        }
        CellStyle look = styleName == null ? CellStyle.DEFAULT : look(styleName);
        String v = value.trim();
        try {
            if (v.startsWith("between(") && v.endsWith(")")) {
                String inner = v.substring(8, v.length() - 1);
                int comma = inner.indexOf(',');
                if (comma < 0) {
                    return null;
                }
                return ConditionalFormat.compare(ConditionalFormat.BETWEEN, 0, 0, 0, 0,
                        Double.parseDouble(inner.substring(0, comma).trim()),
                        Double.parseDouble(inner.substring(comma + 1).trim()), look);
            }
            if (v.startsWith("contains-text(") && v.endsWith(")")) {
                String t = v.substring(14, v.length() - 1).trim();
                if (t.length() < 2 || t.charAt(0) != '"' || t.charAt(t.length() - 1) != '"') {
                    return null;
                }
                return ConditionalFormat.contains(0, 0, 0, 0, t.substring(1, t.length() - 1).replace("\"\"", "\""), look);
            }
            if (v.startsWith("top-elements(") && v.endsWith(")")) {
                return ConditionalFormat.compare(ConditionalFormat.TOP, 0, 0, 0, 0,
                        Integer.parseInt(v.substring(13, v.length() - 1).trim()), 0, look);
            }
            if (v.startsWith("bottom-elements(") && v.endsWith(")")) {
                return ConditionalFormat.compare(ConditionalFormat.BOTTOM, 0, 0, 0, 0,
                        Integer.parseInt(v.substring(16, v.length() - 1).trim()), 0, look);
            }
            if (v.startsWith(">=") || v.startsWith("<=") || v.startsWith("!=")) {
                return null;
            }
            int type;
            if (v.startsWith(">")) {
                type = ConditionalFormat.GREATER;
            } else if (v.startsWith("<")) {
                type = ConditionalFormat.LESS;
            } else if (v.startsWith("=")) {
                type = ConditionalFormat.EQUAL;
            } else {
                return null;
            }
            // only a constant: a condition over a formula is dropped rather than evaluated wrongly
            return ConditionalFormat.compare(type, 0, 0, 0, 0, Double.parseDouble(v.substring(1).trim()), 0, look);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /// An ODF rotation angle, 0 to 360 counter-clockwise with an optional `deg` unit, as -90 to 90.
    private static int odsAngle(String v) {
        String n = v.trim();
        if (n.endsWith("deg")) {
            n = n.substring(0, n.length() - 3).trim();
        }
        double d;
        try {
            d = Double.parseDouble(n);
        } catch (NumberFormatException e) {
            return 0;
        }
        int a = ((int) Math.floor(d + 0.5) % 360 + 360) % 360;
        if (a > 180) {
            a -= 360;
        }
        // text upside down reads as the same line turned the other way
        if (a > 90) {
            a -= 180;
        } else if (a < -90) {
            a += 180;
        }
        return a;
    }

    private static boolean lined(String v) {
        return v != null && !"none".equals(v);
    }

    /// The properties of a cell style's element `tag` over what was read of it before.
    private static CellStyle readLook(HashMap<String, String> x, CellStyle s) {
        String tag = x.get("");
        if ("text-properties".equals(tag)) {
            String weight = x.get("fo:font-weight");
            if (weight != null) {
                s = s.withBold("bold".equals(weight) || "600".equals(weight) || "700".equals(weight)
                        || "800".equals(weight) || "900".equals(weight));
            }
            String italic = x.get("fo:font-style");
            if (italic != null) {
                s = s.withItalic("italic".equals(italic) || "oblique".equals(italic));
            }
            String under = x.get("style:text-underline-style");
            if (under != null) {
                s = s.withUnderline(lined(under));
            }
            String strike = x.get("style:text-line-through-style");
            if (strike != null) {
                s = s.withStrikethrough(lined(strike));
            }
            String c = x.get("fo:color");
            if (c != null) {
                s = s.withTextColor(color(c));
            }
            String family = x.get("fo:font-family");
            if (family == null) {
                family = x.get("style:font-name");
            }
            if (family != null) {
                s = s.withFontName(unquote(family));
            }
            String size = x.get("fo:font-size");
            if (size != null && size.endsWith("pt")) {
                try {
                    s = s.withFontSize((int) (Double.parseDouble(size.substring(0, size.length() - 2)) + 0.5));
                } catch (NumberFormatException e) {
                    // a size that is not a number leaves the default
                }
            }
        } else if ("paragraph-properties".equals(tag)) {
            String a = x.get("fo:text-align");
            if ("start".equals(a) || "left".equals(a)) {
                s = s.withAlignment(CellStyle.ALIGN_LEFT);
            } else if ("center".equals(a)) {
                s = s.withAlignment(CellStyle.ALIGN_CENTER);
            } else if ("end".equals(a) || "right".equals(a)) {
                s = s.withAlignment(CellStyle.ALIGN_RIGHT);
            }
        } else {
            String bg = x.get("fo:background-color");
            if (bg != null) {
                s = s.withFillColor(color(bg));
            }
            String v = x.get("style:vertical-align");
            if ("top".equals(v)) {
                s = s.withVerticalAlignment(CellStyle.VALIGN_TOP);
            } else if ("middle".equals(v)) {
                s = s.withVerticalAlignment(CellStyle.VALIGN_MIDDLE);
            } else if ("bottom".equals(v)) {
                s = s.withVerticalAlignment(CellStyle.VALIGN_BOTTOM);
            }
            if ("ttb".equals(x.get("style:direction"))) {
                s = s.withRotation(CellStyle.ROTATION_STACKED);
            }
            String angle = x.get("style:rotation-angle");
            if (angle != null) {
                s = s.withRotation(odsAngle(angle));
            }
            String wrap = x.get("fo:wrap-option");
            if (wrap != null) {
                s = s.withWrap("wrap".equals(wrap));
            }
            int sides = s.getBorders();
            sides = bordered(sides, CellStyle.BORDER_ALL, x.get("fo:border"));
            sides = bordered(sides, CellStyle.BORDER_TOP, x.get("fo:border-top"));
            sides = bordered(sides, CellStyle.BORDER_BOTTOM, x.get("fo:border-bottom"));
            sides = bordered(sides, CellStyle.BORDER_LEFT, x.get("fo:border-left"));
            sides = bordered(sides, CellStyle.BORDER_RIGHT, x.get("fo:border-right"));
            if (sides != s.getBorders()) {
                s = s.withBorders(sides);
            }
        }
        return s;
    }

    // the borders with one said to be there or not, or left as they are when nothing is said
    private static int bordered(int sides, int side, String said) {
        return said == null ? sides : lined(said) ? sides | side : sides & ~side;
    }

    // the style and those it is based on, itself first. The one every style goes back to is left
    // out: it is the document's plain cell, which here is the cell with no style at all
    private List<String> ancestry(String name) {
        ArrayList<String> out = new ArrayList<String>();
        for (String s = name; s != null && out.size() < 32 && !out.contains(s); s = parentStyles.get(s)) {
            if ("Default".equals(s) && !out.isEmpty()) {
                break;
            }
            out.add(s);
        }
        return out;
    }

    private CellStyle look(String name) {
        CellStyle s = cellLooks.get(name);
        if (s != null) {
            return s;
        }
        s = CellStyle.DEFAULT;
        List<String> line = ancestry(name);
        for (int i = line.size() - 1; i >= 0; i--) {
            List<HashMap<String, String>> parts = lookParts.get(line.get(i));
            for (int k = 0; parts != null && k < parts.size(); k++) {
                s = readLook(parts.get(k), s);
            }
        }
        cellLooks.put(name, s);
        return s;
    }

    private void resolveConditions() {
        HashMap<Sheet, ArrayList<ConditionalFormat>> bySheet = new HashMap<Sheet, ArrayList<ConditionalFormat>>();
        for (Object[] c : conditionals) {
            ConditionalFormat f = (ConditionalFormat) c[1];
            if (f == null) {
                int[] r = (int[]) c[2];
                f = condition((String) c[3], (String) c[4]);
                f = f == null ? null : f.withRange(r[0], r[1], r[2], r[3]);
            }
            if (f == null) {
                continue;
            }
            ArrayList<ConditionalFormat> list = bySheet.get((Sheet) c[0]);
            if (list == null) {
                list = new ArrayList<ConditionalFormat>();
                bySheet.put((Sheet) c[0], list);
            }
            list.add(f);
        }
        for (Map.Entry<Sheet, ArrayList<ConditionalFormat>> e : bySheet.entrySet()) {
            e.getKey().loadConditionalFormats(e.getValue());
        }
    }

    // the styles of rows, columns and empty cells, once the styles they name are known
    private void resolveLines(int[] ids, int[] looks) {
        for (Object[] l : lineStyles) {
            Sheet on = (Sheet) l[0];
            int[] at = (int[]) l[1];
            int p = ((Integer) l[2]).intValue();
            boolean plain = ids[p] == 0 && looks[p] == 0;
            if (at.length == 3) {
                if (!plain) {
                    on.storeColumnStyle(at[0], at[1], ids[p], looks[p]);
                }
            } else if (!plain || !on.columnStyleSpans().isEmpty()) {
                int n = decorated(at[0], at[1]);
                for (int r = at[0]; r < at[0] + n && r <= Node.MAX_ROW; r++) {
                    on.storeRowStyle(r, ids[p], looks[p]);
                }
            }
        }
        for (Object[] e : styledEmpties) {
            Sheet on = (Sheet) e[0];
            int[] b = (int[]) e[1];
            int p = ((Integer) e[2]).intValue();
            // the places a repeated cell makes, in rows that end before it. One written by itself
            // costs the file as much as it costs here, and is always kept.
            Cell[] there = on.rowCells(b[0]);
            long room = b[1] == 1 && b[3] == 1 ? 0
                    : (long) b[1] * Math.max(0, b[2] + b[3] - (there == null ? 0 : there.length));
            if (ids[p] == 0 && looks[p] == 0 && on.columnStyleSpans().isEmpty() && on.rowStyleExtent() == 0
                    || room > decoration) {
                continue;
            }
            decoration -= room;
            for (int r = b[0]; r < b[0] + b[1]; r++) {
                for (int c = b[2]; c < b[2] + b[3]; c++) {
                    int[] inherited = on.inheritedStyle(r, c);
                    if (inherited == null ? ids[p] == 0 && looks[p] == 0
                            : inherited[0] == ids[p] && inherited[1] == looks[p]) {
                        continue;
                    }
                    on.storeFormat(r, c, ids[p]);
                    on.cell(r, c).style = looks[p];
                }
            }
        }
    }

    private void resolveFormats() {
        int[] ids = new int[pendingFormats.size() + 1];
        int[] looks = new int[ids.length];
        for (int i = 1; i < ids.length; i++) {
            String[] pending = pendingFormats.get(i - 1);
            looks[i] = pending[0] == null ? 0 : book.styleId(look(pending[0]));
            String data = null;
            if (pending[0] != null) {
                for (String s : ancestry(pending[0])) {
                    data = data == null ? cellStyles.get(s) : data;
                }
            }
            String code = data == null ? null : sectioned(data);
            int id = code == null ? 0 : book.formatId(code);
            String fallback = pending[1];
            if (fallback != null) {
                // The type of a cell says it is a date or a percentage even when its style says
                // nothing, or names a style this reader could not turn into a format.
                CellFormat f = book.format(id);
                boolean wantsDate = fallback.charAt(0) != '0';
                if (wantsDate ? !f.isDate() : f.isGeneral()) {
                    id = book.formatId(fallback);
                }
            }
            ids[i] = id;
        }
        for (int s = 0; s < book.getSheetCount(); s++) {
            Sheet sheet = book.getSheet(s);
            for (int r = sheet.usedRows() - 1; r >= 0; r--) {
                Cell[] cells = sheet.rowCells(r);
                for (int c = 0; cells != null && c < cells.length; c++) {
                    if (cells[c] != null && cells[c].format > 0 && cells[c].format < ids.length) {
                        cells[c].style = looks[cells[c].format];
                        cells[c].format = ids[cells[c].format];
                    }
                }
            }
        }
        resolveLines(ids, looks);
    }

    /// The column after a run of cells. Empty cells repeated past the last column are what
    /// LibreOffice writes to the end of a row; the count stops there and never wraps.
    private static int advance(int col, int repeat) {
        return (int) Math.min((long) col + repeat, (long) Node.MAX_COL + 1);
    }

    // one rule per validation name, over the box of the cells naming it
    private void loadValidations() {
        if (validationBoxes.isEmpty()) {
            return;
        }
        ArrayList<DataValidation> out = new ArrayList<DataValidation>();
        // in the order the file states the rules, of which a later one wins
        for (Map.Entry<String, DataValidation> en : validationRules.entrySet()) {
            DataValidation rule = en.getValue();
            List<int[]> boxes = validationBoxes.get(en.getKey());
            if (boxes == null) {
                continue;
            }
            int[] base = rule.sourceMoves() ? ruleBase(validationBases.get(en.getKey())) : null;
            for (int[] b : boxes) {
                DataValidation d = rule.moved(b[0], b[1], b[2], b[3]);
                if (base != null) {
                    // its relative references are written for the base cell
                    book.allocated(1 + d.getSource().length() / 16);
                    d = d.withSource(d.sourceMoved(b[0] - base[0], b[1] - base[1]));
                }
                out.add(d);
            }
        }
        validationBoxes.clear();
        openBoxes.clear();
        sheet.loadDataValidations(out);
    }

    // the row and column of `Sheet1.A1` or `$'My sheet'.$A$1`, null for anything else
    private static int[] ruleBase(String address) {
        if (address == null) {
            return null; //NOPMD ReturnEmptyCollectionRatherThanNull - no cell is not an empty one
        }
        String a = address.substring(address.lastIndexOf('.') + 1).replace("$", "");
        int letters = 0;
        while (letters < a.length() && FormulaParser.isLetter(a.charAt(letters))) {
            letters++;
        }
        if (letters == 0 || letters > 3) {
            return null; //NOPMD ReturnEmptyCollectionRatherThanNull - as above
        }
        try {
            return new int[] {Integer.parseInt(a.substring(letters)) - 1, FormulaParser.column(a, 0, letters)};
        } catch (NumberFormatException e) {
            return null; //NOPMD ReturnEmptyCollectionRatherThanNull - as above
        }
    }

    // a run of cells ended: it lengthens the box that has its columns in the row above, or
    // starts one
    private void endRuleRun() {
        if (runRule == null) {
            return;
        }
        int end = (int) Math.min((long) row + rowRepeat - 1, Node.MAX_ROW);
        List<int[]> open = openBoxes.get(runRule);
        int[] box = null;
        if (open == null) {
            open = new ArrayList<int[]>();
            openBoxes.put(runRule, open);
        }
        for (int i = open.size() - 1; i >= 0; i--) {
            int[] b = open.get(i);
            if (b[2] < row - 1) {
                open.remove(i);
            } else if (b[2] == row - 1 && b[1] == runFirst && b[3] == runLast) {
                box = b;
            }
        }
        if (box != null) {
            box[2] = end;
        } else if (row <= end) {
            book.allocated(1);
            box = new int[] {row, runFirst, end, runLast};
            open.add(box);
            List<int[]> all = validationBoxes.get(runRule);
            if (all == null) {
                all = new ArrayList<int[]>();
                validationBoxes.put(runRule, all);
            }
            all.add(box);
        }
        runRule = null;
    }

    // a content validation whose condition is one this model has; others are dropped
    private void readValidation(XmlScanner x) throws IOException {
        String name = x.attr("table:name");
        String cond = x.attr("table:condition");
        String base = x.attr("table:base-cell-address");
        String message = null;
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.END && "content-validation".equals(x.name)) {
                break;
            }
            if (e == XmlScanner.START && "p".equals(x.name) && message == null) {
                message = x.elementText();
            }
        }
        DataValidation d = name == null || cond == null ? null : OdsWriter.parseValidation(cond);
        if (d != null) {
            validationRules.put(name, d.withMessage(message));
            validationBases.put(name, base);
        }
    }

    private void readCell(XmlScanner x, boolean covered) throws IOException {
        int repeat = x.count("table:number-columns-repeated", 1, 1, Integer.MAX_VALUE);
        String type = x.attr("office:value-type");
        String number = x.attr("office:value");
        String date = x.attr("office:date-value");
        String time = x.attr("office:time-value");
        String bool = x.attr("office:boolean-value");
        String string = x.attr("office:string-value");
        String formula = x.attr("table:formula");
        String style = x.attr("table:style-name");
        String validation = x.attr("table:content-validation-name");
        if (validation != null && (col > Node.MAX_COL || !validationRules.containsKey(validation))) {
            validation = null;
        }
        if (validation == null || !validation.equals(runRule)) {
            endRuleRun();
        }
        if (validation != null) {
            if (runRule == null) {
                runRule = validation;
                runFirst = col;
            }
            runLast = (int) Math.min((long) col + repeat - 1, Node.MAX_COL);
        }
        boolean error = "error".equals(x.attr("calcext:value-type"));
        int spanColumns = x.count("table:number-columns-spanned", 1, 1, Node.MAX_COL + 1);
        int spanRows = x.count("table:number-rows-spanned", 1, 1, Node.MAX_ROW + 1);
        boolean array = x.attr("table:number-matrix-columns-spanned") != null;
        int matrixColumns = x.count("table:number-matrix-columns-spanned", 1, 1, Node.MAX_COL + 1);
        int matrixRows = x.count("table:number-matrix-rows-spanned", 1, 1, Node.MAX_ROW + 1);
        String end = covered ? "covered-table-cell" : "table-cell";

        text.setLength(0);
        int paragraphs = 0;
        boolean inParagraph = false;
        String note = null;
        String href = null;
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.END) {
                if (end.equals(x.name)) {
                    break;
                }
                if ("p".equals(x.name)) {
                    inParagraph = false;
                }
            } else if (e == XmlScanner.TEXT) {
                if (inParagraph) {
                    text.append(x.text);
                }
            } else if ("annotation".equals(x.name)) {
                note = annotation(x);
            } else if ("frame".equals(x.name) && !inParagraph) {
                readFrame(x);
            } else if ("p".equals(x.name)) {
                if (paragraphs > 0) {
                    text.append('\n');
                }
                paragraphs++;
                inParagraph = true;
            } else if (inParagraph) {
                if ("s".equals(x.name)) {
                    int n = x.count("text:c", 1, 0, XmlScanner.MAX_TEXT - text.length());
                    if (n > 0) {
                        // Spaces the file asks for take memory it never sent: two bytes each,
                        // and a cell is counted as about seventy.
                        book.allocated(n / 36);
                    }
                    for (int i = 0; i < n && text.length() < XmlScanner.MAX_TEXT; i++) {
                        text.append(' ');
                    }
                } else if ("a".equals(x.name) && href == null) {
                    href = x.attr("xlink:href");
                } else if ("tab".equals(x.name)) {
                    text.append('\t');
                } else if ("line-break".equals(x.name)) {
                    text.append('\n');
                }
            }
        }
        if (covered) {
            col = advance(col, repeat);
            return;
        }

        Object value = null;
        String fallbackFormat = null;
        if (error) {
            CellError err = CellError.valueOf(text.toString().trim());
            value = err == null ? CellError.VALUE : err;
        } else if ("float".equals(type) || "currency".equals(type) || "percentage".equals(type)) {
            value = parseDouble(number);
            // LibreOffice has no logical cells: a truth value is the number 1 or 0 shown as a
            // word. What it shows is the only thing that tells it from a number.
            if (value instanceof Double && style == null) {
                double d = ((Double) value).doubleValue();
                String shown = text.toString();
                if (d == 1 && "TRUE".equals(shown)) {
                    value = Boolean.TRUE;
                } else if (d == 0 && "FALSE".equals(shown)) {
                    value = Boolean.FALSE;
                }
            }
            if ("percentage".equals(type)) {
                fallbackFormat = "0.00%";
            }
        } else if ("date".equals(type)) {
            Double d = date == null ? null : Values.parseDateTime(date);
            if (d != null) {
                double serial = d.doubleValue();
                if (book.isDate1904()) {
                    serial -= 1462;
                }
                value = Double.valueOf(serial);
                fallbackFormat = date.indexOf('T') > 0 ? "yyyy-mm-dd hh:mm:ss" : "yyyy-mm-dd";
            } else {
                // a date before 1900 has no day number here; what the cell shows is kept
                value = text.toString();
            }
        } else if ("time".equals(type)) {
            value = duration(time);
            fallbackFormat = "[h]:mm:ss";
        } else if ("boolean".equals(type)) {
            if ("true".equals(bool) || "1".equals(bool)) {
                value = Boolean.TRUE;
            } else if ("false".equals(bool) || "0".equals(bool)) {
                value = Boolean.FALSE;
            } else {
                // xsd:boolean is these four spellings; anything else is a damaged file
                throw new IllegalArgumentException("Not a boolean: " + bool);
            }
        } else if ("string".equals(type)) {
            value = string != null ? string : text.toString();
        }

        Node node = null;
        String formulaText = null;
        if (formula != null && formula.length() > 0) {
            formulaText = stripFormulaPrefix(formula);
        }
        if (spanColumns > 1 || spanRows > 1) {
            if ((long) row + spanRows - 1 > Node.MAX_ROW || (long) col + spanColumns - 1 > Node.MAX_COL) {
                throw new IllegalArgumentException("a merge runs past the edge of the sheet");
            }
            // a merge over another is repaired on opening by Excel; it is dropped here too
            sheet.loadMergedRegion(row, col, row + spanRows - 1, col + spanColumns - 1);
        }
        if (array && ((long) row + matrixRows - 1 > Node.MAX_ROW || (long) col + matrixColumns - 1 > Node.MAX_COL)) {
            throw new IllegalArgumentException("an array formula runs past the edge of the sheet");
        }
        if ((note != null || href != null) && col <= Node.MAX_COL) {
            // cells alike and side by side are written once; a run to the sheet's edge is not
            // that many notes
            int noted = (long) col + repeat > Node.MAX_COL ? 1 : repeat;
            for (int i = 0; i < noted; i++) {
                if (note != null) {
                    sheet.setCellComment(row, col + i, note);
                }
                if (href != null) {
                    sheet.setCellLink(row, col + i, href);
                }
                if (value == null && formulaText == null) {
                    sheet.storeFormat(row, col + i, pendingFormat(style, col + i, null));
                }
            }
            rowHasContent = true;
        }
        if (value == null && formulaText == null) {
            boolean rest = repeat > 1 && (long) col + repeat > Node.MAX_COL
                    || rowRepeat > 1 && (long) row + rowRepeat > Node.MAX_ROW;
            if (style != null && !rest && col <= Node.MAX_COL && row <= Node.MAX_ROW) {
                // an empty cell with a fill or a font of its own; a run of them to the edge of the
                // sheet is the rest of it, and is not kept
                Integer look = Integer.valueOf(pendingFormat(style, col, null));
                styledEmpties.add(new Object[] {sheet, new int[] {row, rowRepeat, col, repeat}, look});
            }
            col = advance(col, repeat);
            return;
        }
        int format = pendingFormat(style, col, value instanceof Double ? fallbackFormat : null);
        rowHasContent = true;
        if (col > Node.MAX_COL) {
            throw new IllegalArgumentException("a cell with a value stands past the last column of a sheet");
        }
        if ((long) col + repeat - 1 > Node.MAX_COL) {
            throw new IllegalArgumentException("a cell with a value repeated past the last column of a sheet");
        }
        int count = repeat;
        for (int i = 0; i < count; i++) {
            int c = col + i;
            if (formulaText != null) {
                if (i == 0) {
                    sheet.loadFormula(row, c, formulaText, true, value, value != null, array);
                    if (array) {
                        book.arraySpan(sheet, row, c, matrixRows, matrixColumns);
                    }
                    node = sheet.cell(row, c).formula;
                } else if (node != null) {
                    sheet.loadFormula(row, c, FormulaParser.shift(node, 0, i), value, value != null, false);
                } else {
                    sheet.loadFormula(row, c, formulaText, true, value, value != null, false);
                }
            } else {
                sheet.storeRaw(row, c, value);
            }
            if (format != 0) {
                sheet.storeFormat(row, c, format);
            }
        }
        col = advance(col, repeat);
    }

    // the text of a comment, its paragraphs on lines of their own; its author and date are left
    private String annotation(XmlScanner x) throws IOException {
        StringBuilder sb = new StringBuilder();
        boolean in = false;
        int depth = 1;
        // a while loop: a for loop's step read one event past the comment's end, the start
        // of the cell's own paragraph, and the cell lost its text
        while (depth > 0) {
            int e = x.next();
            if (e == XmlScanner.EOF) {
                break;
            }
            if (e == XmlScanner.START) {
                depth++;
                if ("p".equals(x.name)) {
                    if (sb.length() > 0) {
                        sb.append('\n');
                    }
                    in = true;
                } else if (in && "tab".equals(x.name)) {
                    sb.append('\t');
                } else if (in && "line-break".equals(x.name)) {
                    sb.append('\n');
                } else if (in && "s".equals(x.name)) {
                    int n = x.count("text:c", 1, 0, XmlScanner.MAX_TEXT - sb.length());
                    // counted as the spaces of a cell's text are
                    book.allocated(n / 36);
                    for (int i = 0; i < n; i++) {
                        sb.append(' ');
                    }
                }
            } else if (e == XmlScanner.END) {
                depth--;
                if ("p".equals(x.name)) {
                    in = false;
                }
            } else if (e == XmlScanner.TEXT && in) {
                sb.append(x.text);
            }
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    private static Object parseDouble(String s) {
        if (s == null || !Values.isDecimal(s.trim())) {
            return null;
        }
        try {
            return Double.valueOf(Double.parseDouble(s.trim()));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /// A duration such as `PT13H45M10.5S` as a fraction of a day.
    static Object duration(String s) {
        if (s == null || !s.startsWith("PT")) {
            return null;
        }
        double seconds = 0;
        int start = 2;
        for (int i = 2; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == 'H' || c == 'M' || c == 'S') {
                double v;
                try {
                    v = Double.parseDouble(s.substring(start, i));
                } catch (NumberFormatException e) {
                    return null;
                }
                seconds += c == 'H' ? v * 3600 : c == 'M' ? v * 60 : v;
                start = i + 1;
            }
        }
        return Double.valueOf(seconds / 86400);
    }

    // ------------------------------------------------------------------ number formats

    private static void repeat(StringBuilder sb, char c, int count) {
        // a style is a few placeholders; a count from the file past the longest format code
        // is not written out
        int n = Math.min(count, CellFormat.MAX_CODE);
        for (int i = 0; i < n; i++) {
            sb.append(c);
        }
    }

    /// Writes text of a format so that a format code shows it as it is.
    private static void literal(StringBuilder sb, String s, String plain) {
        boolean quoted = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean bare = plain.indexOf(c) >= 0;
            if (bare == quoted) {
                sb.append('"');
                quoted = !quoted;
            }
            // a quote cannot be written inside quotes; the nearest thing is two apostrophes
            sb.append(c == '"' ? "''" : String.valueOf(c));
        }
        if (quoted) {
            sb.append('"');
        }
    }

    /// The format code that says what a data style says.
    private static String readDataStyle(XmlScanner x, String styleTag, boolean elapsed, ArrayList<String[]> maps)
            throws IOException {
        StringBuilder sb = new StringBuilder();
        boolean date = "date-style".equals(styleTag) || "time-style".equals(styleTag);
        boolean percent = "percentage-style".equals(styleTag);
        boolean elapsedPending = elapsed;
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.END && styleTag.equals(x.name)) {
                break;
            }
            if (e != XmlScanner.START) {
                continue;
            }
            String tag = x.name;
            boolean longStyle = "long".equals(x.attr("number:style"));
            if ("map".equals(tag)) {
                maps.add(new String[] {x.attr("style:condition"), x.attr("style:apply-style-name")});
            } else if ("text".equals(tag)) {
                String s = x.elementText();
                literal(sb, s, date ? " -/:.," : percent ? " $-+()%" : " $-+()");
            } else if ("currency-symbol".equals(tag)) {
                literal(sb, x.elementText(), "$");
            } else if ("number".equals(tag) && x.attr("number:decimal-places") == null
                    && !x.boolAttr("number:grouping")
                    && x.attr("number:display-factor") == null && x.attr("number:min-decimal-places") == null) {
                // a number with nothing said about its decimals is General: LibreOffice writes
                // General so (min-integer-digits="1" and no decimal-places), as CellFormat does,
                // and writes decimal-places for every fixed format, 0 included
                sb.append("General");
            } else if ("number".equals(tag)) {
                int decimals = x.count("number:decimal-places", 0, 0, 1024);
                int minDecimals = Math.min(decimals, x.count("number:min-decimal-places", decimals, 0, 1024));
                int minInteger = x.count("number:min-integer-digits", 1, 0, 1024);
                boolean grouping = x.boolAttr("number:grouping");
                double factor = x.doubleAttr("number:display-factor", 1);
                StringBuilder whole = new StringBuilder();
                if (grouping) {
                    whole.append(minInteger == 0 ? "#,###" : "#,##");
                    repeat(whole, '0', Math.max(1, minInteger));
                } else if (minInteger == 0) {
                    whole.append('#');
                } else {
                    repeat(whole, '0', minInteger);
                }
                // text inside the digits, 000-00-0000, placed by the count of digits after it
                for (int n = x.next(); n != XmlScanner.EOF; n = x.next()) {
                    if (n == XmlScanner.END && "number".equals(x.name)) {
                        break;
                    }
                    if (n == XmlScanner.START && "embedded-text".equals(x.name)) {
                        int position = x.intAttr("number:position", 0);
                        StringBuilder text = new StringBuilder();
                        literal(text, x.elementText(), " -/()");
                        int at = whole.length();
                        for (int digits = 0; at > 0 && digits < position; at--) {
                            char ch = whole.charAt(at - 1);
                            digits += ch == '0' || ch == '#' ? 1 : 0;
                        }
                        whole.insert(at, text);
                    }
                }
                sb.append(whole);
                if (decimals > 0) {
                    sb.append('.');
                    repeat(sb, '0', minDecimals);
                    repeat(sb, '#', decimals - minDecimals);
                }
                // shown in thousands or in millions: a comma after the digits for each three
                // places the number is divided by
                for (int k = 0; k < 5 && factor >= 1000; k++) {
                    sb.append(',');
                    factor /= 1000;
                }
            } else if ("scientific-number".equals(tag)) {
                int decimals = x.count("number:decimal-places", 0, 0, 1024);
                int minInteger = Math.max(1, x.count("number:min-integer-digits", 1, 0, 1024));
                // an interval of 3 is engineering notation, ##0.0E+0: one place for each step
                repeat(sb, '#', Math.max(0, x.intAttr("number:exponent-interval", 1) - minInteger));
                repeat(sb, '0', minInteger);
                if (decimals > 0) {
                    sb.append('.');
                    repeat(sb, '0', decimals);
                }
                sb.append("E+");
                repeat(sb, '0', Math.max(1, x.intAttr("number:min-exponent-digits", 2)));
            } else if ("fraction".equals(tag)) {
                // the attribute is there, even at zero, when a whole number is written before
                // the fraction; a format that is a fraction alone leaves it out
                if (x.attr("number:min-integer-digits") != null) {
                    sb.append("# ");
                }
                repeat(sb, '?', Math.max(1, x.intAttr("number:min-numerator-digits", 1)));
                sb.append('/');
                String fixed = x.attr("number:denominator-value");
                if (fixed != null) {
                    sb.append(fixed);
                } else {
                    repeat(sb, '?', Math.max(1, x.intAttr("number:min-denominator-digits", 1)));
                }
            } else if ("year".equals(tag)) {
                sb.append(longStyle ? "yyyy" : "yy");
            } else if ("month".equals(tag)) {
                if (x.boolAttr("number:textual")) {
                    sb.append(longStyle ? "mmmm" : "mmm");
                } else {
                    sb.append(longStyle ? "mm" : "m");
                }
            } else if ("day".equals(tag)) {
                sb.append(longStyle ? "dd" : "d");
            } else if ("day-of-week".equals(tag)) {
                sb.append(longStyle ? "dddd" : "ddd");
            } else if ("hours".equals(tag)) {
                if (elapsedPending) {
                    sb.append(longStyle ? "[hh]" : "[h]");
                    elapsedPending = false;
                } else {
                    sb.append(longStyle ? "hh" : "h");
                }
            } else if ("minutes".equals(tag)) {
                // truncate-on-overflow="false" belongs to the first unit, whichever it is
                sb.append(elapsedPending ? (longStyle ? "[mm]" : "[m]") : (longStyle ? "mm" : "m"));
                elapsedPending = false;
            } else if ("seconds".equals(tag)) {
                sb.append(elapsedPending ? (longStyle ? "[ss]" : "[s]") : (longStyle ? "ss" : "s"));
                elapsedPending = false;
                int decimals = x.count("number:decimal-places", 0, 0, 1024);
                if (decimals > 0) {
                    sb.append('.');
                    repeat(sb, '0', decimals);
                }
            } else if ("am-pm".equals(tag)) {
                sb.append("AM/PM");
            } else if ("text-content".equals(tag)) {
                sb.append('@');
            }
        }
        return sb.toString();
    }
}
