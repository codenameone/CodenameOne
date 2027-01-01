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
import com.codename1.impl.xml.XmlOut;
import com.codename1.impl.xml.XmlScanner;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// Reads an Excel workbook: a zip archive of XML parts.
///
/// The archive is read front to back, once, and nothing is kept of a part but what it says.
/// That decides the shape of this class: Excel writes the sheets before the table of strings
/// their cells point into and before the styles that say which numbers are dates, so a cell
/// is stored with the indices it was written with and given its text and its format when the
/// archive has ended. A part is recognised by its root element and not by its path, which
/// the format leaves to the program that wrote the file.
final class XlsxReader {
    private final Workbook book;
    private final long[] budget = {XmlScanner.MAX_DOCUMENT};
    private final ArrayList<String> strings = new ArrayList<String>();
    // per shared string: its whole `si` element when it carries runs or phonetics, else null
    private final ArrayList<String> richStrings = new ArrayList<String>();
    /// The number format id of every cell style, in the order cells refer to them.
    private final ArrayList<Integer> styleFormats = new ArrayList<Integer>();
    /// The style of every cell format, in the same order.
    private final ArrayList<CellStyle> styleLooks = new ArrayList<CellStyle>();
    private final ArrayList<CellStyle> fonts = new ArrayList<CellStyle>();
    // each sheet's row and column styles as the cell format indices the file wrote, resolved
    // with its cells once the styles part is known: {row, xf} and {first, last, xf}
    private final HashMap<Sheet, ArrayList<int[]>> pendingRowStyles = new HashMap<Sheet, ArrayList<int[]>>();
    private final HashMap<Sheet, ArrayList<int[]>> pendingColumnStyles = new HashMap<Sheet, ArrayList<int[]>>();
    // the differential formats conditional formats lay over a cell
    private final ArrayList<CellStyle> dxfs = new ArrayList<CellStyle>();
    // each dxf element as written, parallel to dxfs; null where it cannot stand alone
    private final ArrayList<String> dxfRaws = new ArrayList<String>();
    /// The style sheet's tableStyles element as written, until the dxfs are known.
    private String tableStylesRaw;
    // each sheet's rules with the dxf each names, resolved once the styles part is read,
    // which may come after the sheets in the archive
    private final ArrayList<Object[]> pendingConditionals = new ArrayList<Object[]>();
    // {sheet, raw conditionalFormatting, Boolean any rule modelled} kept whole until the dxf
    // records are known
    private final ArrayList<Object[]> pendingRawConditionals = new ArrayList<Object[]>();
    // each an Integer rgb colour, or a String[] {theme index, tint} theme colour
    private final ArrayList<Object> fills = new ArrayList<Object>();
    // the workbook theme's colours in theme index order, null until its part is read
    private int[] themeColors;
    // every theme part read, by path in reading order; the workbook's relation picks one
    private final java.util.LinkedHashMap<String, String> themes = new java.util.LinkedHashMap<String, String>();
    private final ArrayList<Integer> borders = new ArrayList<Integer>();
    private final HashMap<Integer, String> formatCodes = new HashMap<Integer, String>();
    private final HashMap<String, Sheet> parts = new HashMap<String, Sheet>();
    private final HashMap<String, HashMap<String, String>> relations = new HashMap<String, HashMap<String, String>>();
    private final ArrayList<String> sheetNames = new ArrayList<String>();
    private final ArrayList<String> sheetRelations = new ArrayList<String>();
    private final ArrayList<String> sheetStates = new ArrayList<String>();
    private final ArrayList<String[]> definedNames = new ArrayList<String[]>();
    private final ArrayList<String[]> localNames = new ArrayList<String[]>();
    private String workbookPath;
    private final java.util.HashSet<Cell> isoDates = new java.util.HashSet<Cell>();
    /// The relation of each worksheet part's drawing, by the part's path.
    private final HashMap<String, String> sheetDrawings = new HashMap<String, String>();
    private final HashMap<String, ArrayList<int[]>> drawingAnchors = new HashMap<String, ArrayList<int[]>>();
    private final HashMap<String, ArrayList<String>> drawingCharts = new HashMap<String, ArrayList<String>>();
    // per chart of a drawing, {anchor kind, xdr:pos and xdr:ext} of a one-cell or absolute
    // anchor, null for a two-cell one
    private final HashMap<String, ArrayList<String[]>> drawingChartAnchors =
            new HashMap<String, ArrayList<String[]>>();
    private final HashMap<String, ChartPart> chartParts = new HashMap<String, ChartPart>();
    // the pictures of each drawing: their anchors, and {relation, name}
    private final HashMap<String, ArrayList<int[]>> pictureAnchors = new HashMap<String, ArrayList<int[]>>();
    private final HashMap<String, ArrayList<String[]>> drawingPictures = new HashMap<String, ArrayList<String[]>>();
    // the images of the package, by path; they can come before or after the drawings
    private final HashMap<String, byte[]> media = new HashMap<String, byte[]>();
    private long mediaBudget = MAX_MEDIA;
    /// The most image bytes read from one workbook; images past it are left out.
    private static final long MAX_MEDIA = 64L * 1024 * 1024;
    // links a sheet's cells have: {row, column} and the relation id, or "#" and a place
    private final HashMap<String, ArrayList<Object[]>> sheetLinks = new HashMap<String, ArrayList<Object[]>>();
    private ArrayList<Object[]> links;
    // external targets, by relations part and id
    private final HashMap<String, HashMap<String, String>> externals = new HashMap<String, HashMap<String, String>>();
    // the comments of each comments part: {row, column} and the text
    // the threaded comments of each part: {row, column}, then an entry {id, parentId, personId, date, text, done}
    private final HashMap<String, ArrayList<Object[]>> threadParts = new HashMap<String, ArrayList<Object[]>>();
    private final HashMap<String, String> personNames = new HashMap<String, String>();
    private final HashMap<String, ArrayList<Object[]>> commentParts = new HashMap<String, ArrayList<Object[]>>();
    // the Excel tables read, by part path
    private final HashMap<String, TableDefinition> tableParts = new HashMap<String, TableDefinition>();
    /// The drawing relation of the worksheet being read.
    private String drawingId;

    XlsxReader(Workbook book) {
        this.book = book;
    }

    void read(InputStream in) throws IOException {
        // read whole through ZipParts, which falls back on the central directory for a
        // package a sequential reader misreads, takes Windows separators and matches part
        // names whatever their case, under the same size and entry budgets
        Map<String, byte[]> entries = com.codename1.impl.office.ZipParts.read(in, "Excel workbook");
        boolean any = false;
        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            String path = entry.getKey();
            InputStream zip = new java.io.ByteArrayInputStream(entry.getValue());
            any = true;
            if (path.startsWith("xl/media/")) {
                readMedia(path, zip);
            } else if (path.endsWith(".rels")) {
                readRelations(path, new XmlScanner(zip, budget));
            } else if ("xl/styles.xml".equals(path)) {
                byte[] data = readStyleBytes(zip);
                if (data != null) {
                    // a palette of its own renumbers the indexed colours, and it is read only
                    // after the fills that name them
                    String text = new String(data, "UTF-8");
                    customPalette = text.indexOf("<indexedColors") >= 0;
                    // an mc:AlternateContent is ONE font or cell format: its Choice and its
                    // Fallback read as two would put every later id out of step
                    boolean alternates = text.indexOf("<mc:AlternateContent") >= 0;
                    String plain = alternates ? withoutAlternates(text) : text;
                    if (alternates) {
                        data = plain.getBytes("UTF-8");
                    }
                    readPart(path, new XmlScanner(new java.io.ByteArrayInputStream(data), budget));
                    sourceStyles(plain, alternates ? xfChoices(withoutMainPrefix(text, "styleSheet")) : null);
                }
            } else if (path.endsWith(".xml") && path.indexOf('/') >= 0) {
                readPart(path, new XmlScanner(zip, budget));
            }
        }
        if (!any || workbookPath == null) {
            throw new IOException("Not an Excel workbook: the archive has no workbook part");
        }
        finish();
        if (book.getSheetCount() > 0) {
            keepChartSheets(entries);
        }
        if (book.getSheetCount() == 0 && chartSheetsOnly()) {
            // a workbook of chart sheets alone opens in Excel; its charts are not held here,
            // so it opens as the first sheet's name over an empty grid
            book.addSheet(sheetNames.get(0));
        }
        if (book.getSheetCount() == 0) {
            // every sheet the workbook lists is missing or is not a worksheet
            throw new IOException("Not an Excel workbook: none of its sheets could be found");
        }
    }

    /// Keeps each chart sheet as its parts: the chart sheet, and everything its relations
    /// reach (drawing, chart, chart style and colours, pictures), with their content types,
    /// the worksheet it stood before and the sheets its chart's formulas name. The model has
    /// no chart sheets; a save writes these back as they were while that holds.
    private void keepChartSheets(Map<String, byte[]> entries) throws IOException {
        int slash = workbookPath.lastIndexOf('/');
        String dir = slash < 0 ? "" : workbookPath.substring(0, slash + 1);
        HashMap<String, String> rels = relations.get(dir + "_rels/" + workbookPath.substring(slash + 1) + ".rels");
        if (rels == null) {
            return;
        }
        byte[] typesBytes = entries.get("[Content_Types].xml");
        String types = typesBytes == null ? "" : new String(typesBytes, "UTF-8");
        for (int i = 0; i < sheetNames.size(); i++) {
            String target = rels.get(sheetRelations.get(i));
            if (target == null || target.indexOf("chartsheets/") < 0) {
                continue;
            }
            String path = target.startsWith("/") ? target.substring(1) : normalize(dir + target);
            if (entries.get(path) == null) {
                continue;
            }
            java.util.LinkedHashMap<String, byte[]> parts = new java.util.LinkedHashMap<String, byte[]>();
            HashMap<String, String> partTypes = new HashMap<String, String>();
            if (!reachable(entries, path, parts, partTypes, types)) {
                // a part without a content type cannot be written back as it was
                continue;
            }
            java.util.HashSet<String> named = new java.util.HashSet<String>();
            for (Map.Entry<String, byte[]> p : parts.entrySet()) {
                if (p.getKey().indexOf("/charts/chart") >= 0 && !p.getKey().endsWith(".rels")) {
                    formulaSheets(new String(p.getValue(), "UTF-8"), named);
                }
            }
            Sheet next = null;
            for (int j = i + 1; j < sheetNames.size() && next == null; j++) {
                next = book.getSheet(sheetNames.get(j));
            }
            if (book.xlsxChartSheets == null) {
                book.xlsxChartSheets = new ArrayList<Object[]>();
            }
            book.xlsxChartSheets.add(new Object[] {sheetNames.get(i), sheetStates.get(i), next, parts, partTypes,
                    named});
        }
    }

    // `first` and the parts its relations reach, however many relations away, into `parts` with
    // their content types; false when one has none in the package
    private static boolean reachable(Map<String, byte[]> entries, String first, Map<String, byte[]> parts,
            Map<String, String> partTypes, String types) throws IOException {
        // a list and not a call for each: a file may chain its parts as deep as it has parts
        ArrayList<String> left = new ArrayList<String>();
        left.add(first);
        while (!left.isEmpty()) {
            String path = left.remove(left.size() - 1);
            if (parts.containsKey(path)) {
                continue;
            }
            String type = contentType(types, path);
            if (type == null) {
                return false;
            }
            parts.put(path, entries.get(path));
            partTypes.put(path, type);
            int slash = path.lastIndexOf('/');
            String relsPath = path.substring(0, slash + 1) + "_rels/" + path.substring(slash + 1) + ".rels";
            byte[] rels = entries.get(relsPath);
            if (rels == null) {
                continue;
            }
            parts.put(relsPath, rels);
            XmlScanner x = new XmlScanner(new java.io.ByteArrayInputStream(rels));
            for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
                if (e != XmlScanner.START || !"Relationship".equals(x.name) || "External".equals(x.attr("TargetMode"))) {
                    continue;
                }
                String target = x.attr("Target");
                if (target == null) {
                    continue;
                }
                String to = target.startsWith("/") ? target.substring(1) : normalize(path.substring(0, slash + 1) + target);
                if (entries.get(to) == null) {
                    // a relation to a part the package lacks
                    return false;
                }
                left.add(to);
            }
        }
        return true;
    }

    // the content type the package gives `path`: its Override, else its extension's Default
    static String contentType(String types, String path) {
        String type = attrAfter(types, "PartName=\"/" + path + "\"", "ContentType=\"");
        if (type == null) {
            int dot = path.lastIndexOf('.');
            if (dot >= 0) {
                String ext = path.substring(dot + 1);
                type = attrAfter(types, "Extension=\"" + ext + "\"", "ContentType=\"");
                if (type == null) {
                    // extensions match whatever their case
                    for (int at = types.indexOf("Extension=\""); at >= 0 && type == null;
                            at = types.indexOf("Extension=\"", at + 1)) {
                        int end = types.indexOf('"', at + 11);
                        if (end > 0 && types.substring(at + 11, end).equalsIgnoreCase(ext)) {
                            type = attrAfter(types.substring(at), "Extension=\"", "ContentType=\"");
                        }
                    }
                }
            }
        }
        return type;
    }

    // the value of `attr` in the element where `key` first appears in `xml`, or null
    private static String attrAfter(String xml, String key, String attr) {
        int at = xml.indexOf(key);
        if (at < 0) {
            return null;
        }
        int start = xml.lastIndexOf('<', at);
        int end = xml.indexOf('>', at);
        if (start < 0 || end < 0) {
            return null;
        }
        String el = xml.substring(start, end);
        int v = el.indexOf(" " + attr);
        if (v < 0) {
            return null;
        }
        int from = v + 1 + attr.length();
        int close = el.indexOf('"', from);
        return close < 0 ? null : el.substring(from, close);
    }

    // the sheet names the c:f formulas of a chart refer to, into `out`
    static void formulaSheets(String chart, java.util.Set<String> out) {
        for (int at = chart.indexOf("<c:f>"); at >= 0; at = chart.indexOf("<c:f>", at + 1)) {
            int end = chart.indexOf("</c:f>", at);
            if (end < 0) {
                return;
            }
            String f = unescapeXml(chart.substring(at + 5, end));
            for (int bang = f.indexOf('!'); bang > 0; bang = f.indexOf('!', bang + 1)) {
                int s = bang - 1;
                String name;
                if (f.charAt(s) == '\'') {
                    StringBuilder b = new StringBuilder();
                    int k = s - 1;
                    while (k >= 0) {
                        char c = f.charAt(k);
                        if (c == '\'') {
                            if (k > 0 && f.charAt(k - 1) == '\'') {
                                b.append('\'');
                                k -= 2;
                                continue;
                            }
                            break;
                        }
                        b.append(c);
                        k--;
                    }
                    name = b.reverse().toString();
                } else {
                    int k = s;
                    while (k >= 0 && "(,= +-*/&:".indexOf(f.charAt(k)) < 0) {
                        k--;
                    }
                    name = f.substring(k + 1, bang);
                }
                if (name.length() > 0 && name.charAt(0) != '[') {
                    out.add(name);
                }
            }
        }
    }

    static String unescapeXml(String s) {
        if (s.indexOf('&') < 0) {
            return s;
        }
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '&' && s.startsWith("&apos;", i)) {
                b.append('\'');
                i += 5;
            } else if (c == '&' && s.startsWith("&amp;", i)) {
                b.append('&');
                i += 4;
            } else if (c == '&' && s.startsWith("&quot;", i)) {
                b.append('"');
                i += 5;
            } else if (c == '&' && s.startsWith("&lt;", i)) {
                b.append('<');
                i += 3;
            } else if (c == '&' && s.startsWith("&gt;", i)) {
                b.append('>');
                i += 3;
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    /// Whether the workbook lists sheets and every one of them is a chart sheet.
    private boolean chartSheetsOnly() {
        if (sheetNames.isEmpty()) {
            return false;
        }
        int slash = workbookPath.lastIndexOf('/');
        HashMap<String, String> rels = relations.get(workbookPath.substring(0, slash + 1) + "_rels/"
                + workbookPath.substring(slash + 1) + ".rels");
        if (rels == null) {
            return false;
        }
        for (int i = 0; i < sheetNames.size(); i++) {
            String target = rels.get(sheetRelations.get(i));
            if (target == null || target.indexOf("chartsheets/") < 0) {
                return false;
            }
        }
        return true;
    }

    private void readMedia(String path, InputStream in) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n = in.read(buf); n > 0; n = in.read(buf)) {
            if (out.size() + n > mediaBudget) {
                // past what a workbook may hold in images: this one is left out
                return;
            }
            out.write(buf, 0, n);
        }
        mediaBudget -= out.size();
        media.put(path, out.toByteArray());
    }

    /// The style sheet's bytes, or null past what a document may hold.
    private byte[] readStyleBytes(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n = in.read(buf); n > 0; n = in.read(buf)) {
            if (out.size() + n > budget[0]) {
                return null;
            }
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    /// Attaches the style sheet's own markup to each cell look read from it, so what the
    /// model does not hold is written back unchanged while the look is not edited.
    private void sourceStyles(String xml, List<String[]> choices) {
        xml = withoutMainPrefix(xml, "styleSheet");
        if (xml.indexOf("<styleSheet") < 0) {
            // a prefixed style sheet cannot be copied into the writer's
            return;
        }
        List<String> fontRaw = children(xml, "fonts", "font");
        List<String> fillRaw = children(xml, "fills", "fill");
        List<String> borderRaw = children(xml, "borders", "border");
        List<String> xfRaw = children(xml, "cellXfs", "xf");
        if (!borderRaw.isEmpty() && !borders.isEmpty() && borders.get(0).intValue() == 0) {
            book.xlsxNoBorder = borderRaw.get(0);
        }
        if (!fontRaw.isEmpty()) {
            book.xlsxDefaultFont = fontRaw.get(0);
        }
        book.xlsxFonts = fontRaw;
        // every custom number format the file declares, used by a cell or not
        for (Map.Entry<Integer, String> e : formatCodes.entrySet()) {
            String code = e.getValue();
            if (CellFormat.builtinId(code) < 0) {
                book.formatId(code);
            } else if (e.getKey().intValue() >= 164) {
                // a custom id declared with a built-in code ("General" under 164): the
                // format table cannot hold it apart from the built-in, so it is kept as
                // declared for the writer to repeat
                if (book.xlsxBuiltinCodedFormats == null) {
                    book.xlsxBuiltinCodedFormats = new ArrayList<String[]>();
                }
                book.xlsxBuiltinCodedFormats.add(new String[] {e.getKey().toString(), code});
            }
        }
        boolean named = sourceNamedStyles(xml, fontRaw, fillRaw, borderRaw);
        int n = Math.min(xfRaw.size(), styleLooks.size());
        for (int i = 0; i < n; i++) {
            String xf = xfRaw.get(i);
            if (xf == null) {
                continue;
            }
            int gt = xf.indexOf('>');
            String open = xf.substring(0, gt + 1);
            String body = xf.endsWith("/>") && gt == xf.length() - 1 ? "" : xf.substring(gt + 1, xf.length() - 5);
            int font = rawInt(open, "fontId");
            int fill = rawInt(open, "fillId");
            int border = rawInt(open, "borderId");
            String[] src = {
                font >= 0 && font < fontRaw.size() ? fontRaw.get(font) : null,
                fill >= 2 && fill < fillRaw.size() ? fillRaw.get(fill) : null,
                border >= 1 && border < borderRaw.size() ? borderRaw.get(border) : null,
                body.length() == 0 ? null : body,
                named ? String.valueOf(Math.max(0, rawInt(open, "xfId"))) : null,
                null, null, null
            };
            String[] choice = choices == null || i >= choices.size() ? null : choices.get(i);
            if (choice != null && body.length() > 0) {
                src[5] = choice[0];
                src[6] = choice[1];
                src[7] = choice[2];
            }
            styleLooks.set(i, styleLooks.get(i).sourced(src));
        }
    }

    /// The style sheet with each `mc:AlternateContent` replaced by its Fallback's content
    /// (the first Choice's when it has none): the reader understands none of the Choices a
    /// style sheet carries, and either way the block stays one entry. The same string when
    /// there is none.
    static String withoutAlternates(String xml) {
        String open = "<mc:AlternateContent";
        String close = "</mc:AlternateContent>";
        int at = xml.indexOf(open);
        if (at < 0) {
            return xml;
        }
        StringBuilder b = new StringBuilder(xml.length());
        int from = 0;
        while (at >= 0) {
            int end = xml.indexOf(close, at);
            if (end < 0) {
                break;
            }
            b.append(xml, from, at);
            String block = xml.substring(at, end);
            String inner = alternateBody(block, "<mc:Fallback", "</mc:Fallback>");
            if (inner == null) {
                inner = alternateBody(block, "<mc:Choice", "</mc:Choice>");
            }
            if (inner != null) {
                b.append(inner);
            }
            from = end + close.length();
            at = xml.indexOf(open, from);
        }
        return b.append(xml, from, xml.length()).toString();
    }

    /// The content of the first `open` element of an alternate block, "" for an empty one,
    /// null when it has none.
    private static String alternateBody(String block, String open, String close) {
        int s = block.indexOf(open);
        int gt = s < 0 ? -1 : block.indexOf('>', s);
        if (gt < 0) {
            return null;
        }
        if (block.charAt(gt - 1) == '/') {
            return "";
        }
        int e = block.indexOf(close, gt);
        return e < 0 ? null : block.substring(gt + 1, e);
    }

    /// For each entry of `cellXfs`, in order: null for a plain `xf`, or for one in an
    /// `mc:AlternateContent` whose Choice only adds to its Fallback `{the AlternateContent
    /// and Choice start tags, the attributes the Choice adds, the children it adds}`, so a
    /// save can put the Choice back around the format it writes. Null too where the Choice
    /// does more than add, or names a prefix the two start tags do not declare.
    static List<String[]> xfChoices(String xml) {
        ArrayList<String[]> out = new ArrayList<String[]>();
        int[] p = com.codename1.impl.office.RawXml.span(xml, "cellXfs", 0);
        if (p == null) {
            return out;
        }
        int i = xml.indexOf('>', p[0]) + 1;
        String acClose = "</mc:AlternateContent>";
        while (i > 0 && i < p[1]) {
            int lt = xml.indexOf('<', i);
            if (lt < 0 || lt >= p[1] || xml.startsWith("</", lt)) {
                return out;
            }
            if (xml.startsWith("<mc:AlternateContent", lt)) {
                int end = xml.indexOf(acClose, lt);
                if (end < 0) {
                    return out;
                }
                out.add(xfChoice(xml.substring(lt, end)));
                i = end + acClose.length();
            } else if (xml.startsWith("<xf", lt)) {
                int[] c = com.codename1.impl.office.RawXml.span(xml, "xf", lt);
                if (c == null) {
                    return out;
                }
                out.add(null);
                i = c[1];
            } else {
                int gt = xml.indexOf('>', lt);
                i = gt < 0 ? -1 : gt + 1;
            }
        }
        return out;
    }

    private static String[] xfChoice(String block) {
        int acGt = block.indexOf('>');
        int ch = block.indexOf("<mc:Choice");
        int chGt = ch < 0 ? -1 : block.indexOf('>', ch);
        int fb = block.indexOf("<mc:Fallback");
        if (acGt < 0 || chGt < 0 || fb < 0 || block.charAt(chGt - 1) == '/') {
            return null;
        }
        int[] cx = com.codename1.impl.office.RawXml.span(block, "xf", chGt);
        int[] fx = com.codename1.impl.office.RawXml.span(block, "xf", fb);
        if (cx == null || fx == null || cx[1] > fb) {
            return null;
        }
        String c = block.substring(cx[0], cx[1]);
        String f = block.substring(fx[0], fx[1]);
        int cgt = c.indexOf('>');
        int fgt = f.indexOf('>');
        boolean cEmpty = c.charAt(cgt - 1) == '/';
        boolean fEmpty = f.charAt(fgt - 1) == '/';
        String cOpen = c.substring(3, cEmpty ? cgt - 1 : cgt);
        String fOpen = f.substring(3, fEmpty ? fgt - 1 : fgt);
        String cBody = cEmpty ? "" : c.substring(cgt + 1, c.length() - 5);
        String fBody = fEmpty ? "" : f.substring(fgt + 1, f.length() - 5);
        // what the Choice's start tag has beyond the Fallback's must all be prefixed
        String rest = cOpen;
        for (String a : attributes(fOpen)) {
            int k = rest.indexOf(a);
            if (k < 0) {
                return null;
            }
            rest = rest.substring(0, k) + rest.substring(k + a.length());
        }
        StringBuilder extra = new StringBuilder();
        for (String a : attributes(rest)) {
            int eq = a.indexOf('=');
            if (a.substring(0, eq).indexOf(':') < 0) {
                return null;
            }
            extra.append(a);
        }
        if (!cBody.startsWith(fBody)) {
            return null;
        }
        String children = cBody.substring(fBody.length());
        String decls = block.substring(0, acGt + 1) + block.substring(ch, chGt + 1);
        if (!declared(extra.toString() + children, decls)) {
            return null;
        }
        return new String[] {decls, extra.toString(), children};
    }

    /// Each ` name="value"` of a start tag's attribute text, as written.
    private static List<String> attributes(String open) {
        ArrayList<String> out = new ArrayList<String>();
        int i = 0;
        while (i < open.length()) {
            int eq = open.indexOf('=', i);
            if (eq < 0 || eq + 1 >= open.length()) {
                break;
            }
            char quote = open.charAt(eq + 1);
            int e = open.indexOf(quote, eq + 2);
            if (e < 0) {
                break;
            }
            int s = i;
            while (s < eq && open.charAt(s) <= ' ') {
                s++;
            }
            out.add(" " + open.substring(s, e + 1));
            i = e + 1;
        }
        return out;
    }

    /// Whether every prefix `markup` uses on an element or attribute name is declared in
    /// `decls`.
    private static boolean declared(String markup, String decls) {
        char quote = 0;
        for (int i = 0; i < markup.length(); i++) {
            char c = markup.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == ':') {
                int s = i;
                while (s > 0 && markup.charAt(s - 1) > ' ' && markup.charAt(s - 1) != '<'
                        && markup.charAt(s - 1) != '/') {
                    s--;
                }
                String prefix = markup.substring(s, i);
                if (!"xmlns".equals(prefix) && decls.indexOf(" xmlns:" + prefix + "=") < 0) {
                    return false;
                }
            }
        }
        return true;
    }

    /// A part whose root puts the SpreadsheetML namespace under the prefix `x` (as the Open
    /// XML SDK writes) with that prefix taken off every element, as the writer declares it
    /// the default namespace; any other part as it is.
    static String withoutMainPrefix(String xml, String root) {
        int at = xml.indexOf("<x:" + root);
        int gt = at < 0 ? -1 : xml.indexOf('>', at);
        if (gt < 0) {
            return xml;
        }
        String open = xml.substring(at, gt);
        if (open.indexOf(" xmlns:x=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"") < 0
                || open.indexOf(" xmlns=") >= 0) {
            return xml;
        }
        return withoutXPrefix(xml, at);
    }

    /// The markup with the prefix `x` taken off every element tag from `at` on.
    static String withoutXPrefix(String xml, int at) {
        StringBuilder b = new StringBuilder(xml.length());
        int from = 0;
        for (int i = xml.indexOf("x:", at); i >= 0; i = xml.indexOf("x:", i + 2)) {
            if (i == 0) {
                continue;
            }
            char before = xml.charAt(i - 1);
            if (before == '<' || (before == '/' && xml.charAt(i - 2) == '<')) {
                b.append(xml, from, i);
                from = i + 2;
            }
        }
        return b.append(xml, from, xml.length()).toString();
    }

    /// Keeps the file's named cell styles: each entry of `cellStyleXfs` with the markup its
    /// font, fill, border and number format ids stand for, and `cellStyles` as written, so a
    /// save writes them back with ids of its own. Answers whether they were kept.
    private boolean sourceNamedStyles(String xml, List<String> fontRaw, List<String> fillRaw,
            List<String> borderRaw) {
        List<String> raw = children(xml, "cellStyleXfs", "xf");
        int[] names = com.codename1.impl.office.RawXml.span(xml, "cellStyles", 0);
        if (raw.isEmpty() || names == null) {
            return false;
        }
        String block = xml.substring(names[0], names[1]);
        // xr:uid revision ids are the one prefix the writer declares for this block
        if (prefixed(block.replace(" xr:uid=", " uid="))) {
            return false;
        }
        ArrayList<String[]> out = new ArrayList<String[]>();
        for (String xf : raw) {
            if (xf == null) {
                return false;
            }
            int gt = xf.indexOf('>');
            boolean empty = xf.endsWith("/>") && gt == xf.length() - 1;
            String open = xf.substring(0, empty ? gt - 1 : gt);
            String body = empty ? "" : xf.substring(gt + 1, xf.length() - 5);
            int font = rawInt(open, "fontId");
            int fill = rawInt(open, "fillId");
            int border = rawInt(open, "borderId");
            int fmt = rawInt(open, "numFmtId");
            String code = formatCodes.get(Integer.valueOf(fmt));
            if (code == null) {
                code = CellFormat.builtin(fmt);
            }
            out.add(new String[] {
                    font >= 0 && font < fontRaw.size() ? fontRaw.get(font) : null,
                    fill >= 2 && fill < fillRaw.size() ? fillRaw.get(fill) : null,
                    border >= 1 && border < borderRaw.size() ? borderRaw.get(border) : null,
                    code,
                    open,
                    body,
                    fill == 1 ? "1" : "0"
            });
        }
        book.xlsxNamedStyles = out;
        book.xlsxCellStyles = block;
        return true;
    }

    /// The children named `child` of the first `parent` element, each as written, or null
    /// for one that names a namespace the writer would not declare.
    private static List<String> children(String xml, String parent, String child) {
        ArrayList<String> out = new ArrayList<String>();
        int[] p = com.codename1.impl.office.RawXml.span(xml, parent, 0);
        if (p == null) {
            return out;
        }
        int from = p[0] + 1;
        while (true) {
            int[] c = com.codename1.impl.office.RawXml.span(xml, child, from);
            if (c == null || c[0] >= p[1]) {
                return out;
            }
            String raw = xml.substring(c[0], c[1]);
            out.add(prefixed(raw) ? null : raw);
            from = c[1];
        }
    }

    /// Whether markup uses a namespace prefix outside its attribute values.
    private static boolean prefixed(String raw) {
        char quote = 0;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == ':') {
                return true;
            }
        }
        return false;
    }

    private static int rawInt(String tag, String attr) {
        int i = tag.indexOf(' ' + attr + "=\"");
        if (i < 0) {
            return 0;
        }
        int s = i + attr.length() + 3;
        int e = tag.indexOf('"', s);
        try {
            return e < 0 ? -1 : Integer.parseInt(tag.substring(s, e));
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    private void readPart(String path, XmlScanner x) throws IOException {
        int e = x.next();
        while (e == XmlScanner.TEXT) {
            e = x.next();
        }
        if (e != XmlScanner.START) {
            return;
        }
        if ("worksheet".equals(x.name)) {
            Sheet sheet = book.detachedSheet();
            parts.put(path, sheet);
            drawingId = null;
            links = new ArrayList<Object[]>();
            readSheet(sheet, x);
            sheetLinks.put(path, links);
            if (drawingId != null) {
                sheetDrawings.put(path, drawingId);
            }
        } else if ("comments".equals(x.name)) {
            commentParts.put(path, readComments(x));
        } else if ("ThreadedComments".equals(x.name)) {
            threadParts.put(path, readThreads(x));
        } else if ("personList".equals(x.name)) {
            for (int e2 = x.next(); e2 != XmlScanner.EOF; e2 = x.next()) {
                if (e2 == XmlScanner.START && "person".equals(x.name)) {
                    String pid = x.attr("id");
                    String dn = x.attr("displayName");
                    if (pid != null) {
                        personNames.put(pid, dn == null ? "" : dn);
                    }
                }
            }
        } else if ("table".equals(x.name)) {
            TableDefinition t = readTable(x);
            if (t != null) {
                tableParts.put(path, t);
            }
        } else if ("theme".equals(x.name)) {
            // kept whole: the cells' theme colour references mean nothing without it. A
            // package may hold several (a chart's own, a stray copy); which one is the
            // workbook's is settled by its relations once everything is read
            themes.put(path, x.rawElement());
        } else if ("connections".equals(x.name) && book.xlsxConnections == null) {
            // kept whole: the model has no data connections, the file's queries name them
            book.xlsxConnections = x.rawElement();
        } else if ("wsDr".equals(x.name)) {
            try {
                readDrawing(path, x);
            } catch (IOException err) {
                // a broken drawing loses its charts and nothing else
                drawingAnchors.remove(path);
            }
        } else if ("chartSpace".equals(x.name)) {
            try {
                ChartPart chart = readChart(x);
                if (chart != null) {
                    chartParts.put(path, chart);
                }
            } catch (IOException err) {
                // a broken chart is left out
                chartParts.remove(path);
            }
        } else if ("sst".equals(x.name)) {
            readStrings(x);
        } else if ("styleSheet".equals(x.name)) {
            readStyles(x);
        } else if ("workbook".equals(x.name)) {
            workbookPath = path;
            readWorkbook(x);
        }
    }

    private void readRelations(String path, XmlScanner x) throws IOException {
        HashMap<String, String> map = new HashMap<String, String>();
        HashMap<String, String> outside = new HashMap<String, String>();
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.START && "Relationship".equals(x.name)) {
                String id = x.attr("Id");
                String target = x.attr("Target");
                if (id != null && target != null) {
                    ("External".equals(x.attr("TargetMode")) ? outside : map).put(id, target);
                }
            }
        }
        relations.put(path, map);
        externals.put(path, outside);
    }

    private void readWorkbook(XmlScanner x) throws IOException {
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e != XmlScanner.START) {
                continue;
            }
            if ("workbookPr".equals(x.name)) {
                book.setDate1904(x.boolAttr("date1904"));
            } else if ("sheet".equals(x.name)) {
                String name = x.attr("name");
                String id = x.attr("r:id");
                if (id == null) {
                    id = x.attr("id");
                }
                sheetNames.add(name == null ? "Sheet" + (sheetNames.size() + 1) : name);
                sheetRelations.add(id);
                sheetStates.add(x.attr("state"));
            } else if ("definedName".equals(x.name)) {
                String name = x.attr("name");
                // there is one table of names here: a name only one sheet defines becomes a
                // workbook name, and one defined more than once (by two sheets, or by a sheet
                // and the workbook) is written into its own sheet's formulas as what it refers
                // to, so no formula silently takes another sheet's meaning
                String sheetId = x.attr("localSheetId");
                String hidden = x.attr("hidden");
                boolean local = sheetId != null;
                String text = x.elementText();
                if (name != null && name.startsWith("_xlnm.")) {
                    // a print area or a filter range: not a formula name, kept for the save
                    if (book.xlsxBuiltinNames == null) {
                        book.xlsxBuiltinNames = new ArrayList<String[]>();
                    }
                    book.xlsxBuiltinNames.add(new String[] {name, text, sheetId, hidden});
                } else if (name != null) {
                    if (local) {
                        localNames.add(new String[] {name, text, sheetId});
                    } else {
                        definedNames.add(new String[] {name, text});
                    }
                }
            } else if ("externalReferences".equals(x.name) || "extLst".equals(x.name)) {
                x.skipElement();
            }
        }
    }

    private void readStrings(XmlScanner x) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.START && "si".equals(x.name)) {
                String raw = x.rawElement();
                String text = richText(raw, sb, "si");
                richStrings.add(keepsRuns(raw, "<si") ? raw : null);
                // a table of strings takes memory as cells do: a few bytes of a compressed
                // file can list millions of them
                book.allocated(1 + text.length() / 16);
                strings.add(text);
            }
        }
    }

    /// The text of a string item: its `t` elements joined, without the phonetic guides East
    /// Asian text carries beside it.
    /// The text of an element held as markup, as [#readRichText] reads it.
    private static String richText(String raw, StringBuilder sb, String end) throws IOException {
        XmlScanner s = new XmlScanner(new java.io.ByteArrayInputStream(raw.getBytes("UTF-8")));
        if (s.next() != XmlScanner.START) {
            return "";
        }
        return readRichText(s, sb, end);
    }

    /// Whether markup read back holds formatting runs or phonetic guides worth keeping, and
    /// names no prefix, so it can be written again under the main namespace alone.
    private static boolean keepsRuns(String raw, String open) {
        if (!raw.startsWith(open + ">") && !raw.startsWith(open + " ")) {
            return false;
        }
        int n = raw.length();
        for (int i = raw.indexOf('<', 1); i >= 0 && i + 1 < n; i = raw.indexOf('<', i + 1)) {
            int k = raw.charAt(i + 1) == '/' ? i + 2 : i + 1;
            while (k < n && raw.charAt(k) != '>' && raw.charAt(k) != ' ' && raw.charAt(k) != '/') {
                if (raw.charAt(k) == ':') {
                    return false;
                }
                k++;
            }
        }
        return raw.indexOf("<r>") >= 0 || raw.indexOf("<rPh") >= 0 || raw.indexOf("<phoneticPr") >= 0;
    }

    private static String readRichText(XmlScanner x, StringBuilder sb, String end) throws IOException {
        sb.setLength(0);
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.END && end.equals(x.name)) {
                break;
            }
            if (e == XmlScanner.START) {
                if ("rPh".equals(x.name) || "phoneticPr".equals(x.name)) {
                    x.skipElement();
                } else if ("t".equals(x.name)) {
                    sb.append(x.elementText());
                }
            }
        }
        return unescape(sb.toString());
    }

    /// Excel writes a character XML cannot hold as `_xHHHH_`.
    static String unescape(String s) {
        if (s.indexOf("\r\n") >= 0) {
            // a line end written raw is one line feed to an XML parser (Excel among them);
            // a carriage return the text really holds is written _x000D_
            StringBuilder lf = new StringBuilder(s.length());
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c != '\r' || i + 1 >= s.length() || s.charAt(i + 1) != '\n') {
                    lf.append(c);
                }
            }
            s = lf.toString();
        }
        int at = s.indexOf("_x");
        if (at < 0) {
            return s;
        }
        StringBuilder sb = new StringBuilder(s.length());
        int n = s.length();
        for (int i = 0; i < n; i++) {
            if (s.charAt(i) == '_' && XmlOut.isEscape(s, i)) {
                sb.append((char) Integer.parseInt(s.substring(i + 2, i + 6), 16));
                i += 6;
            } else {
                sb.append(s.charAt(i));
            }
        }
        return sb.toString();
    }

    private void readStyles(XmlScanner x) throws IOException {
        // the scanner stands on the styleSheet element
        StringBuilder styleNs = new StringBuilder();
        for (int i = 0; i < x.attrCount(); i++) {
            String an = x.attrName(i);
            if (an.startsWith("xmlns:")) {
                styleNs.append(' ').append(an).append("=\"").append(quoteSafe(x.attrValue(i))).append('"');
            }
        }
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e != XmlScanner.START) {
                continue;
            }
            if ("numFmts".equals(x.name) && book.xlsxBuiltinCodedFormats == null) {
                // declared, even empty: the writer repeats the element
                book.xlsxBuiltinCodedFormats = new ArrayList<String[]>();
            } else if ("numFmt".equals(x.name)) {
                String code = x.attr("formatCode");
                int id = x.intAttr("numFmtId", -1);
                if (code != null && id >= 0) {
                    formatCodes.put(Integer.valueOf(id), code);
                }
            } else if ("dxfs".equals(x.name)) {
                readDxfs(x);
            } else if ("tableStyles".equals(x.name)) {
                // custom table styles (an xr9:uid among them) carry the root's namespaces
                tableStylesRaw = withNamespaces(x.rawElement(), styleNs);
            } else if ("cellStyleXfs".equals(x.name) || "cellStyles".equals(x.name)
                    || "extLst".equals(x.name)) {
                // these have xf and numFmt elements of their own that are not cell styles
                x.skipElement();
            } else if ("font".equals(x.name)) {
                CellStyle f = readFont(x);
                if (fonts.isEmpty()) {
                    // the first font is the workbook's default: a cell in it has no font of
                    // its own, which keeps every plain cell of an Excel file a plain cell
                    defaultFontName = f.getFontName();
                    defaultFontSize = f.getFontSize();
                }
                if (f.getFontName() != null && f.getFontName().equals(defaultFontName)) {
                    f = f.withFontName(null);
                }
                if (f.getFontSize() == defaultFontSize) {
                    f = f.withFontSize(0);
                }
                fonts.add(f);
            } else if ("border".equals(x.name)) {
                borders.add(Integer.valueOf(readBorder(x)));
            } else if ("fill".equals(x.name)) {
                fills.add(readFill(x));
            } else if ("cellXfs".equals(x.name)) {
                for (e = x.next(); e != XmlScanner.EOF; e = x.next()) {
                    if (e == XmlScanner.END && "cellXfs".equals(x.name)) {
                        break;
                    }
                    if (e == XmlScanner.START && "xf".equals(x.name)) {
                        styleFormats.add(Integer.valueOf(x.intAttr("numFmtId", 0)));
                        styleLooks.add(readXf(x));
                    }
                }
            }
        }
    }

    private void readDxfs(XmlScanner x) throws IOException {
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.END && "dxfs".equals(x.name)) {
                return;
            }
            if (e == XmlScanner.START && "dxf".equals(x.name)) {
                // kept as written, so a save puts back what this model cannot hold (theme
                // colours, patterns, borders, number formats) while the look stays the same
                String raw = x.rawElement();
                CellStyle s = dxf(new XmlScanner(new java.io.ByteArrayInputStream(raw.getBytes("UTF-8"))));
                dxfs.add(s);
                // a prefixed child would need a namespace this element does not declare
                dxfRaws.add(raw.indexOf(':') < 0 ? raw : null);
            }
        }
    }

    // the custom table styles, kept with the looks their dxfId attributes name so the writer
    // renumbers them into its own differential formats; dropped whole when one names no dxf
    private void resolveTableStyles() {
        String raw = tableStylesRaw;
        tableStylesRaw = null;
        if (raw == null || raw.indexOf("<tableStyle ") < 0) {
            return;
        }
        ArrayList<Object> ids = new ArrayList<Object>();
        for (int at = raw.indexOf(" dxfId=\""); at >= 0; at = raw.indexOf(" dxfId=\"", at + 1)) {
            int d = 0;
            int i = at + 8;
            while (i < raw.length() && raw.charAt(i) >= '0' && raw.charAt(i) <= '9' && d < 100000) {
                d = d * 10 + raw.charAt(i) - '0';
                i++;
            }
            if (i == at + 8 || i >= raw.length() || raw.charAt(i) != '"' || d >= dxfs.size()) {
                return;
            }
            ids.add(dxfRaws.get(d) != null ? (Object) dxfRaws.get(d) : dxfs.get(d));
        }
        book.xlsxTableStyles = new Object[] {raw, ids.toArray()};
    }

    // one dxf element, read alone
    private CellStyle dxf(XmlScanner x) throws IOException {
        CellStyle s = null;
        boolean inFill = false;
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.END) {
                if ("dxf".equals(x.name) && s != null) {
                    return s;
                } else if ("fill".equals(x.name)) {
                    inFill = false;
                }
                continue;
            }
            if (e != XmlScanner.START) {
                continue;
            }
            String n = x.name;
            if ("dxf".equals(n)) {
                s = CellStyle.DEFAULT;
            } else if (s == null) {
                continue;
            } else if ("fill".equals(n)) {
                inFill = true;
            } else if ("b".equals(n)) {
                s = s.withBold(on(x));
            } else if ("i".equals(n)) {
                s = s.withItalic(on(x));
            } else if ("u".equals(n)) {
                s = s.withUnderline(on(x));
            } else if ("strike".equals(n)) {
                s = s.withStrikethrough(on(x));
            } else if ("color".equals(n) && !inFill) {
                int theme = x.intAttr("theme", -1);
                s = theme >= 0 ? s.withTextTheme(theme, x.attr("tint"), CellStyle.NO_COLOR) : s.withTextColor(rgb(x));
            } else if (inFill && ("bgColor".equals(n)
                    || "fgColor".equals(n) && s.getFillColor() == CellStyle.NO_COLOR && s.getFillThemeColor() < 0)) {
                int theme = x.intAttr("theme", -1);
                int c = rgb(x);
                if (theme >= 0) {
                    s = s.withFillTheme(theme, x.attr("tint"), CellStyle.NO_COLOR);
                } else if (c != CellStyle.NO_COLOR) {
                    s = s.withFillColor(c);
                }
            }
        }
        return s == null ? CellStyle.DEFAULT : s;
    }

    // a conditionalFormatting element: each rule it has that this model can hold, over each
    // rectangle of its sqref; others are dropped
    private void readConditional(XmlScanner x, List<ConditionalFormat> out, List<Integer> looks) throws IOException {
        ArrayList<int[]> ranges = new ArrayList<int[]>();
        String sqref = x.attr("sqref");
        if (sqref != null) {
            int start = 0;
            for (int i = 0; i <= sqref.length(); i++) {
                if (i == sqref.length() || sqref.charAt(i) == ' ') {
                    if (i > start) {
                        int[] r = range(sqref.substring(start, i));
                        if (r != null && r[0] <= r[2] && r[1] <= r[3]) {
                            ranges.add(r);
                        }
                    }
                    start = i + 1;
                }
            }
        }
        String type = null;
        String op = null;
        String text = null;
        int dxf = -1;
        int rank = 0;
        boolean bottom = false;
        ArrayList<String> formulas = new ArrayList<String>();
        ArrayList<Integer> colors = new ArrayList<Integer>();
        int cfvos = 0;
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.END) {
                if ("conditionalFormatting".equals(x.name)) {
                    return;
                }
                if ("cfRule".equals(x.name) && type != null) {
                    ConditionalFormat f = rule(type, op, text, rank, bottom, formulas, colors, cfvos);
                    if (f != null) {
                        // a file may give thousands of rules thousands of ranges each
                        book.allocated(ranges.size());
                        for (int[] r : ranges) {
                            out.add(f.withRange(r[0], r[1], r[2], r[3]));
                            looks.add(Integer.valueOf(dxf));
                        }
                    }
                    type = null;
                }
                continue;
            }
            if (e != XmlScanner.START) {
                continue;
            }
            if ("cfRule".equals(x.name)) {
                type = x.attr("type");
                op = x.attr("operator");
                text = x.attr("text");
                dxf = x.intAttr("dxfId", -1);
                rank = x.intAttr("rank", 10);
                bottom = x.boolAttr("bottom") && !x.boolAttr("percent");
                formulas.clear();
                colors.clear();
                cfvos = 0;
                if (x.boolAttr("percent")) {
                    // a top percent has no count of its own here
                    type = "unsupported";
                }
            } else if ("formula".equals(x.name)) {
                formulas.add(x.elementText());
            } else if ("cfvo".equals(x.name)) {
                cfvos++;
            } else if ("color".equals(x.name)) {
                colors.add(Integer.valueOf(rgb(x)));
            } else if ("extLst".equals(x.name)) {
                x.skipElement();
            }
        }
    }

    // a conditionalFormatting element read whole: its rules into the model, or, when it has
    // none the model holds, kept as written for the save
    private void readConditionalBlock(Sheet sheet, XmlScanner x, List<ConditionalFormat> out, List<Integer> looks,
            CharSequence rootNs) throws IOException {
        String raw = x.rawElement();
        int before = out.size();
        XmlScanner y = new XmlScanner(new java.io.ByteArrayInputStream(raw.getBytes("UTF-8")), budget);
        for (int e = y.next(); e != XmlScanner.EOF; e = y.next()) {
            if (e == XmlScanner.START && "conditionalFormatting".equals(y.name)) {
                readConditional(y, out, looks);
                break;
            }
        }
        if (raw.indexOf("<cfRule") >= 0 || raw.indexOf(":cfRule") >= 0) {
            // every block is kept as written: an unedited sheet writes its rules back with
            // their priorities, stop flags and the rules the model cannot hold
            pendingRawConditionals.add(new Object[] {sheet, standalone(raw, rootNs), Boolean.valueOf(out.size() != before)});
        }
    }

    // gives each sheet its rules, now that the dxf records they name are known
    private void resolveConditionals() {
        for (int i = 0; i < dxfs.size(); i++) {
            CellStyle s = dxfs.get(i);
            if (s.getTextThemeColor() >= 0 || s.getFillThemeColor() >= 0) {
                s = s.resolvedTheme(themeColor(s.getTextThemeColor(), s.getTextThemeTint()),
                        themeColor(s.getFillThemeColor(), s.getFillThemeTint()));
                dxfs.set(i, s);
            }
            if (dxfRaws.get(i) != null) {
                if (book.xlsxDxfs == null) {
                    book.xlsxDxfs = new HashMap<CellStyle, String>();
                }
                if (!book.xlsxDxfs.containsKey(s)) {
                    book.xlsxDxfs.put(s, dxfRaws.get(i));
                }
            }
        }
        if (!dxfs.isEmpty()) {
            Object[] all = new Object[dxfs.size()];
            for (int i = 0; i < all.length; i++) {
                all[i] = dxfRaws.get(i) != null ? (Object) dxfRaws.get(i) : dxfs.get(i);
            }
            book.xlsxSourceDxfs = all;
        }
        for (Object[] p : pendingConditionals) {
            if (!(p[0] instanceof Sheet) || !(p[1] instanceof List) || !(p[2] instanceof List)) {
                continue;
            }
            List<?> rules = (List<?>) p[1];
            List<?> looks = (List<?>) p[2];
            ArrayList<ConditionalFormat> out = new ArrayList<ConditionalFormat>(rules.size());
            for (int i = 0; i < rules.size(); i++) {
                Object r = rules.get(i);
                Object l = looks.get(i);
                if (!(r instanceof ConditionalFormat)) {
                    continue;
                }
                ConditionalFormat f = (ConditionalFormat) r;
                int d = l instanceof Integer ? ((Integer) l).intValue() : -1;
                if (f.getType() != ConditionalFormat.COLOR_SCALE && d >= 0 && d < dxfs.size()) {
                    f = f.withFormat(dxfs.get(d));
                }
                out.add(f);
            }
            ((Sheet) p[0]).loadConditionalFormats(out);
        }
        pendingConditionals.clear();
        resolveTableStyles();
        java.util.HashSet<Sheet> broken = new java.util.HashSet<Sheet>();
        for (Object[] p : pendingRawConditionals) {
            if (!(p[0] instanceof Sheet) || !(p[1] instanceof String)) {
                continue;
            }
            String raw = (String) p[1];
            Sheet sheet = (Sheet) p[0];
            // each dxfId as its source markup, so two records the model reads alike stay two
            ArrayList<Object> ids = new ArrayList<Object>();
            boolean ok = true;
            for (int at = raw.indexOf(" dxfId=\""); at >= 0; at = raw.indexOf(" dxfId=\"", at + 1)) {
                int d = 0;
                int i = at + 8;
                while (i < raw.length() && raw.charAt(i) >= '0' && raw.charAt(i) <= '9' && d < 100000) {
                    d = d * 10 + raw.charAt(i) - '0';
                    i++;
                }
                if (i == at + 8 || i >= raw.length() || raw.charAt(i) != '"' || d >= dxfs.size()) {
                    ok = false;
                    break;
                }
                ids.add(dxfRaws.get(d) != null ? (Object) dxfRaws.get(d) : dxfs.get(d));
            }
            if (!ok) {
                broken.add(sheet);
                continue;
            }
            Object[] block = new Object[] {raw, ids.toArray()};
            if (sheet.xlsxCfSource == null) {
                sheet.xlsxCfSource = new ArrayList<Object[]>();
            }
            sheet.xlsxCfSource.add(block);
            if (!Boolean.TRUE.equals(p[2])) {
                if (sheet.xlsxRawConditionals == null) {
                    sheet.xlsxRawConditionals = new ArrayList<Object[]>();
                }
                sheet.xlsxRawConditionals.add(block);
            }
        }
        for (Object[] p : pendingRawConditionals) {
            if (!(p[0] instanceof Sheet)) {
                continue;
            }
            Sheet sheet = (Sheet) p[0];
            if (broken.contains(sheet)) {
                sheet.xlsxCfSource = null;
            } else if (sheet.xlsxCfSource != null) {
                // what the rules were read as: while they still are, the source is written
                sheet.xlsxCfModel = sheet.getConditionalFormats();
            }
        }
        pendingRawConditionals.clear();
    }

    private ConditionalFormat rule(String type, String op, String text, int rank, boolean bottom,
            List<String> formulas, List<Integer> colors, int cfvos) {
        CellStyle look = CellStyle.DEFAULT;
        if ("colorScale".equals(type)) {
            if (cfvos != 2 || colors.size() != 2) {
                return null;
            }
            return ConditionalFormat.colorScale(0, 0, 0, 0, colors.get(0).intValue(), colors.get(1).intValue());
        }
        if ("containsText".equals(type) && text != null && "containsText".equals(op)) {
            return ConditionalFormat.contains(0, 0, 0, 0, text, look);
        }
        if ("top10".equals(type)) {
            return ConditionalFormat.compare(bottom ? ConditionalFormat.BOTTOM : ConditionalFormat.TOP, 0, 0, 0, 0,
                    Math.max(1, rank), 0, look);
        }
        if (!"cellIs".equals(type) || formulas.isEmpty()) {
            return null;
        }
        int t;
        if ("greaterThan".equals(op)) {
            t = ConditionalFormat.GREATER;
        } else if ("lessThan".equals(op)) {
            t = ConditionalFormat.LESS;
        } else if ("equal".equals(op)) {
            t = ConditionalFormat.EQUAL;
        } else if ("between".equals(op) && formulas.size() == 2) {
            t = ConditionalFormat.BETWEEN;
        } else {
            return null;
        }
        double a;
        double b = 0;
        try {
            // only a constant: a rule over a formula is dropped rather than evaluated wrongly
            a = Double.parseDouble(formulas.get(0).trim());
            if (t == ConditionalFormat.BETWEEN) {
                b = Double.parseDouble(formulas.get(1).trim());
            }
        } catch (NumberFormatException e) {
            return null;
        }
        return ConditionalFormat.compare(t, 0, 0, 0, 0, a, b, look);
    }

    /// An element such as `<b/>` that is on unless its value says otherwise.
    private static boolean on(XmlScanner x) {
        String v = x.attr("val");
        return v == null || !("0".equals(v) || "false".equals(v) || "none".equals(v));
    }

    /// An `rgb` colour attribute, `FFRRGGBB` or `RRGGBB`; theme and indexed colours are none.
    private static int rgb(XmlScanner x) {
        String v = x.attr("rgb");
        if (v == null || v.length() < 6) {
            return CellStyle.NO_COLOR;
        }
        try {
            return Integer.parseInt(v.substring(v.length() - 6), 16);
        } catch (NumberFormatException e) {
            return CellStyle.NO_COLOR;
        }
    }

    /// A `font` element as the text part of a style.
    private static CellStyle readFont(XmlScanner x) throws IOException {
        CellStyle s = CellStyle.DEFAULT;
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.END && "font".equals(x.name)) {
                break;
            }
            if (e != XmlScanner.START) {
                continue;
            }
            if ("b".equals(x.name)) {
                s = s.withBold(on(x));
            } else if ("i".equals(x.name)) {
                s = s.withItalic(on(x));
            } else if ("u".equals(x.name)) {
                s = s.withUnderline(on(x));
            } else if ("strike".equals(x.name)) {
                s = s.withStrikethrough(on(x));
            } else if ("color".equals(x.name)) {
                int theme = x.intAttr("theme", -1);
                s = theme >= 0 ? s.withTextTheme(theme, x.attr("tint"), CellStyle.NO_COLOR) : s.withTextColor(rgb(x));
            } else if ("sz".equals(x.name)) {
                String v = x.attr("val");
                if (v != null) {
                    try {
                        s = s.withFontSize((int) (Double.parseDouble(v) + 0.5));
                    } catch (NumberFormatException bad) {
                        // a size that is not a number leaves the default
                    }
                }
            } else if ("name".equals(x.name)) {
                s = s.withFontName(x.attr("val"));
            }
        }
        return s;
    }

    /// The colour scheme of a theme part, in the order cells index it: the scheme lists
    /// `dk1, lt1, dk2, lt2`, a cell's theme index means `lt1, dk1, lt2, dk2`.
    private static int[] readTheme(XmlScanner x) throws IOException {
        int[] colors = new int[12];
        for (int i = 0; i < colors.length; i++) {
            colors[i] = CellStyle.NO_COLOR;
        }
        String[] names = {"lt1", "dk1", "lt2", "dk2", "accent1", "accent2", "accent3", "accent4", "accent5",
            "accent6", "hlink", "folHlink"};
        boolean inScheme = false;
        int slot = -1;
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.END) {
                if ("clrScheme".equals(x.name)) {
                    return colors;
                }
                continue;
            }
            if (e != XmlScanner.START) {
                continue;
            }
            if ("clrScheme".equals(x.name)) {
                inScheme = true;
            } else if (inScheme && ("srgbClr".equals(x.name) || "sysClr".equals(x.name))) {
                String v = "srgbClr".equals(x.name) ? x.attr("val") : x.attr("lastClr");
                if (slot >= 0 && v != null && v.length() >= 6) {
                    try {
                        colors[slot] = Integer.parseInt(v.substring(v.length() - 6), 16);
                    } catch (NumberFormatException bad) {
                        // a colour that is not hex leaves the slot without one
                    }
                }
            } else if (inScheme) {
                slot = -1;
                for (int i = 0; i < names.length; i++) {
                    if (names[i].equals(x.name)) {
                        slot = i;
                    }
                }
            }
        }
        return colors;
    }

    /// The theme the workbook's relations name, else the first one read.
    private void chooseTheme() throws IOException {
        if (themes.isEmpty()) {
            return;
        }
        int slash = workbookPath.lastIndexOf('/');
        String dir = slash < 0 ? "" : workbookPath.substring(0, slash + 1);
        HashMap<String, String> rels = relations.get(dir + "_rels/" + workbookPath.substring(slash + 1) + ".rels");
        String raw = null;
        if (rels != null) {
            for (String target : rels.values()) {
                String path = target.startsWith("/") ? target.substring(1) : normalize(dir + target);
                String t = themes.get(path);
                if (t != null) {
                    raw = t;
                    break;
                }
            }
        }
        if (raw == null) {
            raw = themes.values().iterator().next();
        }
        book.xlsxTheme = raw;
        themeColors = readTheme(new XmlScanner(new java.io.ByteArrayInputStream(raw.getBytes("UTF-8"))));
    }

    /// Shows every look's theme colours as the workbook theme defines them. Runs once the
    /// whole package is read, since the theme part may come after the styles.
    private void resolveThemeColors() {
        for (int i = 0; i < styleLooks.size(); i++) {
            CellStyle s = styleLooks.get(i);
            if (s.getTextThemeColor() >= 0 || s.getFillThemeColor() >= 0) {
                styleLooks.set(i, s.resolvedTheme(themeColor(s.getTextThemeColor(), s.getTextThemeTint()),
                        themeColor(s.getFillThemeColor(), s.getFillThemeTint())));
            }
        }
    }

    /// Theme colour `index` with `tint` applied, none when the theme lacks it.
    private int themeColor(int index, String tint) {
        if (themeColors == null || index < 0 || index >= themeColors.length
                || themeColors[index] == CellStyle.NO_COLOR) {
            return CellStyle.NO_COLOR;
        }
        double t = 0;
        if (tint != null) {
            try {
                t = Double.parseDouble(tint);
            } catch (NumberFormatException bad) {
                t = 0;
            }
        }
        return CellStyle.tint(themeColors[index], t);
    }

    private String defaultFontName;
    private int defaultFontSize;

    /// A `border` element: the sides that have a line of any style.
    private static int readBorder(XmlScanner x) throws IOException {
        int sides = 0;
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.END && "border".equals(x.name)) {
                break;
            }
            if (e != XmlScanner.START) {
                continue;
            }
            String style = x.attr("style");
            if (style == null || "none".equals(style)) {
                continue;
            }
            if ("left".equals(x.name) || "start".equals(x.name)) {
                sides |= CellStyle.BORDER_LEFT;
            } else if ("right".equals(x.name) || "end".equals(x.name)) {
                sides |= CellStyle.BORDER_RIGHT;
            } else if ("top".equals(x.name)) {
                sides |= CellStyle.BORDER_TOP;
            } else if ("bottom".equals(x.name)) {
                sides |= CellStyle.BORDER_BOTTOM;
            }
        }
        return sides;
    }

    /// A `fill` element: the colour of a solid pattern, none for anything else, as an
    /// Integer rgb value or a `{theme index, tint}` pair.
    // the legacy palette an indexed colour names, 8 to 63; 0 to 7 repeat its first eight
    private static final int[] INDEXED = {
        0x000000, 0xFFFFFF, 0xFF0000, 0x00FF00, 0x0000FF, 0xFFFF00, 0xFF00FF, 0x00FFFF,
        0x800000, 0x008000, 0x000080, 0x808000, 0x800080, 0x008080, 0xC0C0C0, 0x808080,
        0x9999FF, 0x993366, 0xFFFFCC, 0xCCFFFF, 0x660066, 0xFF8080, 0x0066CC, 0xCCCCFF,
        0x000080, 0xFF00FF, 0xFFFF00, 0x00FFFF, 0x800080, 0x800000, 0x008080, 0x0000FF,
        0x00CCFF, 0xCCFFFF, 0xCCFFCC, 0xFFFF99, 0x99CCFF, 0xFF99CC, 0xCC99FF, 0xFFCC99,
        0x3366FF, 0x33CCCC, 0x99CC00, 0xFFCC00, 0xFF9900, 0xFF6600, 0x666699, 0x969696,
        0x003366, 0x339966, 0x003300, 0x333300, 0x993300, 0x993366, 0x333399, 0x333333
    };

    /// Whether the style sheet declares a palette of its own, under which an indexed colour
    /// is not the legacy one and so is read as none.
    private boolean customPalette;

    /// An `indexed` colour attribute in the legacy palette; the system colours (64 and up),
    /// one under a palette of the file's own, or none at all, are no colour.
    static int indexedColor(String v, boolean customPalette) {
        if (v == null || customPalette || v.length() == 0 || v.length() > 2) {
            return CellStyle.NO_COLOR;
        }
        int i = 0;
        for (int k = 0; k < v.length(); k++) {
            char c = v.charAt(k);
            if (c < '0' || c > '9') {
                return CellStyle.NO_COLOR;
            }
            i = i * 10 + c - '0';
        }
        return i < 8 ? INDEXED[i] : i < 64 ? INDEXED[i - 8] : CellStyle.NO_COLOR;
    }

    private Object readFill(XmlScanner x) throws IOException {
        boolean solid = false;
        Object color = Integer.valueOf(CellStyle.NO_COLOR);
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.END && "fill".equals(x.name)) {
                break;
            }
            if (e != XmlScanner.START) {
                continue;
            }
            if ("patternFill".equals(x.name)) {
                solid = "solid".equals(x.attr("patternType"));
            } else if ("fgColor".equals(x.name)) {
                int theme = x.intAttr("theme", -1);
                int c = x.attr("rgb") == null ? indexedColor(x.attr("indexed"), customPalette) : rgb(x);
                color = theme >= 0 ? (Object) new String[] {String.valueOf(theme), x.attr("tint")}
                        : (Object) Integer.valueOf(c);
            }
        }
        return solid ? color : Integer.valueOf(CellStyle.NO_COLOR);
    }

    /// An `xf` element of the cell formats: its font, fill and alignment as a style.
    private CellStyle readXf(XmlScanner x) throws IOException {
        int font = x.intAttr("fontId", 0);
        int fill = x.intAttr("fillId", 0);
        int border = x.intAttr("borderId", 0);
        CellStyle s = font >= 0 && font < fonts.size() ? fonts.get(font) : CellStyle.DEFAULT;
        if (border > 0 && border < borders.size()) {
            s = s.withBorders(borders.get(border).intValue());
        }
        if (fill >= 0 && fill < fills.size()) {
            Object f = fills.get(fill);
            if (f instanceof String[]) {
                String[] t = (String[]) f;
                s = s.withFillTheme(Integer.parseInt(t[0]), t[1], CellStyle.NO_COLOR);
            } else {
                s = s.withFillColor(((Integer) f).intValue());
            }
        }
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.END && "xf".equals(x.name)) {
                break;
            }
            if (e == XmlScanner.START && "protection".equals(x.name)) {
                // held in the look itself, so an unlocked cell or a hidden formula survives
                // an edit of the look and is never merged into a look without it
                if (x.attr("locked") != null) {
                    s = s.withLocked(x.boolAttr("locked"));
                }
                s = s.withFormulaHidden(x.boolAttr("hidden"));
            } else if (e == XmlScanner.START && "alignment".equals(x.name)) {
                String h = x.attr("horizontal");
                if ("left".equals(h)) {
                    s = s.withAlignment(CellStyle.ALIGN_LEFT);
                } else if ("center".equals(h) || "centerContinuous".equals(h)) {
                    s = s.withAlignment(CellStyle.ALIGN_CENTER);
                } else if ("right".equals(h)) {
                    s = s.withAlignment(CellStyle.ALIGN_RIGHT);
                }
                String v = x.attr("vertical");
                if ("top".equals(v)) {
                    s = s.withVerticalAlignment(CellStyle.VALIGN_TOP);
                } else if ("center".equals(v)) {
                    s = s.withVerticalAlignment(CellStyle.VALIGN_MIDDLE);
                }
                s = s.withWrap(x.boolAttr("wrapText"));
                String rot = x.attr("textRotation");
                if (rot != null) {
                    try {
                        int r = Integer.parseInt(rot.trim());
                        s = s.withRotation(r > 90 && r <= 180 ? 90 - r : r);
                    } catch (NumberFormatException ex) {
                        // an angle that is not a number leaves the text level
                    }
                }
            }
        }
        return s;
    }

    private static final int T_NUMBER = 0;
    private static final int T_SHARED = 1;
    private static final int T_STRING = 2;
    private static final int T_BOOLEAN = 3;
    private static final int T_ERROR = 4;
    private static final int T_INLINE = 5;
    private static final int T_DATE = 6;

    private void readSheet(Sheet sheet, XmlScanner x) throws IOException {
        HashMap<Integer, Node> sharedFormulas = new HashMap<Integer, Node>();
        HashMap<Integer, int[]> sharedOrigins = new HashMap<Integer, int[]>();
        StringBuilder sb = new StringBuilder();
        ArrayList<ConditionalFormat> conditionals = new ArrayList<ConditionalFormat>();
        ArrayList<Integer> conditionalLooks = new ArrayList<Integer>();
        int row = -1;
        int col = -1;
        // a height a row states without customHeight is the one Excel last fitted to its
        // cells, which a cell-less row cannot be fitted to again: such a row keeps it (an
        // image anchored below it stands where the file put it), decided when the row ends
        int fittedRow = -1;
        double fittedHeight = 0;
        // one past the last row element, where every row without one is hidden; -1 where not
        int unnamed = -1;
        // the root's prefixed namespaces, which kept markup naming a prefix carries with it
        // (the scanner stands on the worksheet element when called)
        StringBuilder rootNs = new StringBuilder();
        for (int i = 0; i < x.attrCount(); i++) {
            String an = x.attrName(i);
            if (an.startsWith("xmlns:")) {
                rootNs.append(' ').append(an).append("=\"").append(quoteSafe(x.attrValue(i))).append('"');
            }
        }
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e != XmlScanner.START) {
                continue;
            }
            String tag = x.name;
            if ("row".equals(tag) && fittedRow >= 0) {
                sheet.setRowHeight(fittedRow, fittedHeight);
                fittedRow = -1;
            }
            if ("row".equals(tag)) {
                String r = x.attr("r");
                if (r == null) {
                    row++;
                } else {
                    // a row number that is no number, or past the last row, is a damaged file:
                    // never a row guessed from the one before it
                    if (!isDigits(r) || r.length() > 8 || Integer.parseInt(r) < 1 || Integer.parseInt(r) > Node.MAX_ROW + 1) {
                        throw new IllegalArgumentException("No such row: " + r);
                    }
                    row = Integer.parseInt(r) - 1;
                }
                col = -1;
                if (unnamed >= 0) {
                    sheet.loadHidden(true, unnamed, row - 1);
                    unnamed = Math.max(unnamed, row + 1);
                }
                int level = x.count("outlineLevel", 0, 0, 7);
                if (level > 0) {
                    sheet.setRowOutlineLevel(row, level);
                }
                if (x.boolAttr("hidden")) {
                    sheet.setRowHidden(row, true);
                }
                if (x.boolAttr("customFormat")) {
                    pending(pendingRowStyles, sheet).add(new int[] {row, x.count("s", 0, 0, Integer.MAX_VALUE)});
                }
                String ht = x.attr("ht");
                if (ht != null && !x.boolAttr("customHeight") && sheet.getRowHeight(row) <= 0) {
                    try {
                        double h = Double.parseDouble(ht);
                        if (h > 0 && h <= 409) {
                            fittedRow = row;
                            fittedHeight = h;
                        }
                    } catch (NumberFormatException err) {
                        // not a height; the row keeps the default
                    }
                } else if (ht != null && x.boolAttr("customHeight")) {
                    // a height no file can hold is the default, not a damaged file: Excel
                    // writes customHeight with odd values and opens them all
                    try {
                        double h = Double.parseDouble(ht);
                        if (h > 0 && h <= 409) {
                            sheet.setRowHeight(row, h);
                        }
                    } catch (NumberFormatException err) {
                        // not a height; the row keeps the default
                    }
                }
            } else if ("hyperlink".equals(tag)) {
                int[] at = range(x.attr("ref"));
                String id = x.attr("r:id");
                String place = x.attr("location");
                String[] shown = null;
                for (int i = 0; i < x.attrCount(); i++) {
                    String an = x.attrName(i);
                    if ("tooltip".equals(an) || "display".equals(an)) {
                        String[] grown = new String[shown == null ? 2 : shown.length + 2];
                        if (shown != null) {
                            System.arraycopy(shown, 0, grown, 0, shown.length);
                        }
                        grown[grown.length - 2] = an;
                        grown[grown.length - 1] = x.attrValue(i);
                        shown = grown;
                    }
                }
                if (at != null && (id != null || place != null || shown != null)) {
                    // one with no target (a macro's) still shows its tooltip and text
                    links.add(new Object[]{at, id != null ? id : place != null ? "#" + place : null, shown});
                }
            } else if ("sheetPr".equals(tag)) {
                // the VBA code name and the flags that do not follow the sheet's content; the
                // filter and scroll-sync ones describe state the model rewrites, so they go
                String[] kept = new String[0];
                for (int i = 0; i < x.attrCount(); i++) {
                    String an = x.attrName(i);
                    if ("codeName".equals(an) || "published".equals(an)
                            || "enableFormatConditionsCalculation".equals(an)
                            || "transitionEvaluation".equals(an) || "transitionEntry".equals(an)) {
                        String[] grown = new String[kept.length + 2];
                        System.arraycopy(kept, 0, grown, 0, kept.length);
                        grown[kept.length] = an;
                        grown[kept.length + 1] = x.attrValue(i);
                        kept = grown;
                    }
                }
                sheet.sheetPrAttributes = kept.length == 0 ? null : kept;
            } else if ("outlinePr".equals(tag) || "pageSetUpPr".equals(tag)) {
                String[] kept = new String[x.attrCount() * 2];
                for (int i = 0; i < x.attrCount(); i++) {
                    kept[i * 2] = x.attrName(i);
                    kept[i * 2 + 1] = x.attrValue(i);
                }
                if ("outlinePr".equals(tag)) {
                    sheet.outlinePrAttributes = kept;
                } else {
                    sheet.pageSetUpPrAttributes = kept;
                }
            } else if ("sheetFormatPr".equals(tag)) {
                unnamed = x.boolAttr("zeroHeight") ? 0 : -1;
            } else if ("tabColor".equals(tag)) {
                int c = rgb(x);
                if (c != CellStyle.NO_COLOR) {
                    sheet.setTabColor(c);
                } else if (x.attrCount() > 0) {
                    // a theme or palette colour: kept as written for the save
                    String[] kept = new String[x.attrCount() * 2];
                    for (int i = 0; i < x.attrCount(); i++) {
                        kept[i * 2] = x.attrName(i);
                        kept[i * 2 + 1] = x.attrValue(i);
                    }
                    sheet.tabColorAttributes = kept;
                }
            } else if ("sheetProtection".equals(tag)) {
                sheet.setProtected(x.boolAttr("sheet"));
                String[] kept = new String[x.attrCount() * 2];
                for (int i = 0; i < x.attrCount(); i++) {
                    kept[i * 2] = x.attrName(i);
                    kept[i * 2 + 1] = x.attrValue(i);
                }
                sheet.protectionAttributes = kept;
            } else if ("c".equals(tag)) {
                fittedRow = -1;
                String ref = x.attr("r");
                if (ref == null || ref.length() == 0 || !FormulaParser.isLetter(ref.charAt(0))) {
                    // no reference, or one that does not even start as A1 does ("1_1"): Excel
                    // and LibreOffice put the cell after the one before it
                    col++;
                } else {
                    int letters = 0;
                    while (letters < ref.length() && FormulaParser.isLetter(ref.charAt(letters))) {
                        letters++;
                    }
                    if (letters > 3) {
                        throw new IllegalArgumentException("No such cell: " + ref);
                    }
                    col = FormulaParser.column(ref, 0, letters);
                    if (letters < ref.length()) {
                        // the cell's own row wins over the row element's, as it does in Excel;
                        // a row past the last one is a damaged file, not row 1
                        long r = 0;
                        for (int i = letters; i < ref.length(); i++) {
                            char d = ref.charAt(i);
                            if (d < '0' || d > '9' || r > Node.MAX_ROW + 1) {
                                throw new IllegalArgumentException("No such cell: " + ref);
                            }
                            r = r * 10 + (d - '0');
                        }
                        if (r < 1 || r > Node.MAX_ROW + 1) {
                            throw new IllegalArgumentException("No such cell: " + ref);
                        }
                        row = (int) r - 1;
                    }
                    if (row < 0) {
                        row = 0;
                    }
                }
                readCell(sheet, x, row, col, sharedFormulas, sharedOrigins, sb);
            } else if ("col".equals(tag)) {
                // what Excel writes for "every column from here on" runs to the last column;
                // anything past it is not a column, and each column set is counted
                int min = x.count("min", 1, 1, Node.MAX_COL + 1) - 1;
                int max = x.count("max", min + 1, 1, Node.MAX_COL + 1) - 1;
                if (min > max) {
                    throw new IllegalArgumentException("a column set that ends before it starts");
                }
                book.allocated(max - min + 1);
                if (x.attr("style") != null) {
                    pending(pendingColumnStyles, sheet).add(new int[] {min, max, x.count("style", 0, 0, Integer.MAX_VALUE)});
                }
                if (x.boolAttr("hidden")) {
                    sheet.loadHidden(false, min, max);
                }
                String width = x.attr("width");
                if (width != null && (x.boolAttr("customWidth") || x.attr("customWidth") == null)) {
                    double w;
                    try {
                        w = Double.parseDouble(width);
                    } catch (NumberFormatException err) {
                        throw new IllegalArgumentException("Not a column width: " + width); //NOPMD PreserveStackTrace - the message names the attribute, the parse error adds nothing
                    }
                    for (int c = min; c <= max; c++) {
                        sheet.setColumnWidth(c, w);
                    }
                }
            } else if ("mergeCell".equals(tag)) {
                int[] r = range(x.attr("ref"));
                if (r == null || r[0] > r[2] || r[1] > r[3]) {
                    throw new IllegalArgumentException("Not a merged range: " + x.attr("ref"));
                }
                // one over another merge is repaired on opening by Excel; dropped here too
                sheet.loadMergedRegion(r[0], r[1], r[2], r[3]);
            } else if ("drawing".equals(tag)) {
                drawingId = x.attr("r:id");
                if (drawingId == null) {
                    drawingId = x.attr("id");
                }
            } else if ("sheetView".equals(tag)) {
                // XML booleans: "0" and "false" are false, anything else true
                String lines = x.attr("showGridLines");
                if (lines != null) {
                    sheet.setGridLinesShown(!"0".equals(lines) && !"false".equals(lines));
                }
                String formulas = x.attr("showFormulas");
                if (formulas != null) {
                    sheet.setFormulasShown(!"0".equals(formulas) && !"false".equals(formulas));
                }
            } else if ("pane".equals(tag)) {
                String state = x.attr("state");
                boolean frozen = "frozen".equals(state) || "frozenSplit".equals(state);
                // only a frozen pane counts cells
                int ys = frozen ? split(x, "ySplit", Node.MAX_ROW) : 0;
                int xs = frozen ? split(x, "xSplit", Node.MAX_COL) : 0;
                if (frozen && (ys > 0 || xs > 0)) {
                    sheet.setFrozenPanes(ys, xs);
                } else if (frozen || state == null || "split".equals(state)) {
                    // (a frozen pane that freezes nothing freezes nothing in the model either,
                    // and goes back as written while nothing else is frozen)
                    // a split window: its positions are in twips, not cells, so they hold
                    // whatever the sheet holds; kept as written
                    String[] kept = new String[x.attrCount() * 2];
                    for (int i = 0; i < x.attrCount(); i++) {
                        kept[i * 2] = x.attrName(i);
                        kept[i * 2 + 1] = x.attrValue(i);
                    }
                    sheet.splitPaneAttributes = kept.length == 0 ? null : kept;
                }
            } else if ("conditionalFormatting".equals(tag)) {
                readConditionalBlock(sheet, x, conditionals, conditionalLooks, rootNs);
            } else if ("dataValidations".equals(tag)) {
                String raw = x.rawElement();
                XmlScanner y = new XmlScanner(new java.io.ByteArrayInputStream(raw.getBytes("UTF-8")), budget);
                readValidations(y, sheet);
                // kept as written: prompts, titles, blank and drop-down flags, formula
                // sources and kinds the model has no field for go back while unedited; a
                // prefixed element (an x12ac:list in mc:AlternateContent, an xr:uid) carries
                // the root's namespace declarations with it
                sheet.xlsxDvSource = standalone(raw, rootNs);
                sheet.xlsxDvModel = sheet.getDataValidations();
            } else if ("extLst".equals(tag)) {
                readSparklines(sheet, x);
            }
        }
        if (unnamed >= 0) {
            sheet.loadHidden(true, unnamed, Node.MAX_ROW);
        }
        if (fittedRow >= 0) {
            sheet.setRowHeight(fittedRow, fittedHeight);
        }
        if (!conditionals.isEmpty()) {
            pendingConditionals.add(new Object[] {sheet, conditionals, conditionalLooks});
        }
    }

    // list, whole, decimal and textLength rules between two bounds (or a list); one rule per
    // rectangle of the sqref, other kinds dropped
    // markup kept as written, able to stand in another part: without the revision ids, which
    // mean nothing once anything is edited and need the root to call them ignorable, and with
    // the root's declarations when a name in it has a prefix
    private static String standalone(String raw, CharSequence ns) {
        StringBuilder b = new StringBuilder(raw.length());
        int done = 0;
        for (int at = raw.indexOf(" xr:uid=\""); at >= 0; at = raw.indexOf(" xr:uid=\"", done)) {
            int end = raw.indexOf('"', at + 9);
            if (end < 0) {
                break;
            }
            b.append(raw.substring(done, at));
            done = end + 1;
        }
        String s = b.append(raw.substring(done)).toString();
        return hasPrefix(s) ? withNamespaces(s, ns) : s;
    }

    // whether the name of an element or an attribute in `raw` has a prefix
    private static boolean hasPrefix(String raw) {
        boolean tag = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (!tag) {
                tag = c == '<';
            } else if (c == '>') {
                tag = false;
            } else if (c == ':') {
                return true;
            } else if (c == '"' || c == '\'') {
                i = raw.indexOf(c, i + 1);
                if (i < 0) {
                    return false;
                }
            }
        }
        return false;
    }

    private void readValidations(XmlScanner x, Sheet sheet) throws IOException {
        ArrayList<DataValidation> out = new ArrayList<DataValidation>();
        String type = null;
        String sqref = null;
        String error = null;
        String op = null;
        ArrayList<String> formulas = new ArrayList<String>();
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.END) {
                if ("dataValidations".equals(x.name)) {
                    break;
                }
                if ("dataValidation".equals(x.name) && type != null && sqref != null) {
                    validation(type, op, sqref, error, formulas, out);
                    type = null;
                }
                continue;
            }
            if (e != XmlScanner.START) {
                continue;
            }
            if ("dataValidation".equals(x.name)) {
                type = x.attr("type");
                op = x.attr("operator");
                sqref = x.attr("sqref");
                error = x.attr("error");
                formulas.clear();
            } else if ("formula1".equals(x.name) || "formula2".equals(x.name)) {
                formulas.add(x.elementText());
            }
        }
        sheet.loadDataValidations(out);
    }

    private void validation(String type, String op, String sqref, String error, List<String> formulas,
            List<DataValidation> out) {
        if (formulas.isEmpty()) {
            return;
        }
        int kind = "list".equals(type) ? DataValidation.LIST : "whole".equals(type) ? DataValidation.WHOLE
                : "decimal".equals(type) ? DataValidation.DECIMAL
                : "textLength".equals(type) ? DataValidation.TEXT_LENGTH : -1;
        if (kind < 0 || kind != DataValidation.LIST && op != null && !"between".equals(op)) {
            return;
        }
        double lo = 0;
        double hi = 0;
        if (kind != DataValidation.LIST) {
            try {
                lo = Double.parseDouble(formulas.get(0).trim());
                hi = formulas.size() > 1 ? Double.parseDouble(formulas.get(1).trim()) : lo;
            } catch (NumberFormatException bad) {
                return;
            }
        }
        String source = formulas.get(0).trim();
        if (kind == DataValidation.LIST && source.length() > 1 && source.startsWith("\"") && source.endsWith("\"")) {
            // a text of a formula, which has its own quotes twice
            source = '"' + source.substring(1, source.length() - 1).replace("\"\"", "\"") + '"';
        }
        if (kind == DataValidation.LIST && !source.startsWith("\"")
                && !DataValidation.list(0, 0, 0, 0, source).isRangeSource()) {
            // a name, a cell or a function: the file writes every formula bare
            source = "=" + source;
        }
        int start = 0;
        DataValidation first = null;
        boolean moves = false;
        for (int i = 0; i <= sqref.length(); i++) {
            if (i == sqref.length() || sqref.charAt(i) == ' ') {
                int[] r = i > start ? range(sqref.substring(start, i)) : null;
                if (r != null && r[0] <= r[2] && r[1] <= r[3]) {
                    DataValidation d = kind == DataValidation.LIST
                            ? DataValidation.list(r[0], r[1], r[2], r[3], source)
                            : DataValidation.between(kind, r[0], r[1], r[2], r[3], lo, hi);
                    if (first == null) {
                        first = d;
                        moves = d.sourceMoves();
                    } else {
                        // the references are written for the first range and follow to the others
                        if (moves) {
                            book.allocated(1 + source.length() / 16);
                            d = d.withSource(d.sourceMoved(r[0] - first.getFirstRow(), r[1] - first.getFirstColumn()));
                        } else {
                            d = d.withSource(first.getSource());
                        }
                    }
                    out.add(d.withMessage(error));
                }
                start = i + 1;
            }
        }
    }

    private static int split(XmlScanner x, String name, int max) {
        String v = x.attr(name);
        if (v == null) {
            return 0;
        }
        double d;
        try {
            d = Double.parseDouble(v);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Not a split: " + v); //NOPMD PreserveStackTrace - the message names the attribute, the parse error adds nothing
        }
        // a frozen split counts whole rows or columns
        if (!(d >= 0 && d <= max) || d != Math.floor(d)) {
            throw new IllegalArgumentException("Not a split: " + v);
        }
        return (int) d;
    }

    private static boolean isDigits(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) < '0' || s.charAt(i) > '9') {
                return false;
            }
        }
        return s.length() > 0;
    }

    /// `B2:D7` as first row, first column, last row, last column; null for anything else.
    static int[] range(String ref) {
        if (ref == null) {
            return null;
        }
        int colon = ref.indexOf(':');
        int[] a = cellRef(colon < 0 ? ref : ref.substring(0, colon));
        int[] b = colon < 0 ? a : cellRef(ref.substring(colon + 1));
        if (a == null || b == null) {
            return null;
        }
        return new int[] {a[0], a[1], b[0], b[1]};
    }

    private static int[] cellRef(String ref) {
        int n = ref.length();
        int letters = 0;
        while (letters < n && FormulaParser.isLetter(ref.charAt(letters))) {
            letters++;
        }
        if (letters == 0 || letters == n || letters > 3) {
            return null;
        }
        try {
            return new int[] {Integer.parseInt(ref.substring(letters)) - 1, FormulaParser.column(ref, 0, letters)};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // whether the row or the column of a cell has a style, which is stored once all are read
    private boolean inStyled(Sheet sheet, int row, int col) {
        ArrayList<int[]> rows = pendingRowStyles.get(sheet);
        if (rows != null && rows.get(rows.size() - 1)[0] == row) {
            return true;
        }
        ArrayList<int[]> columns = pendingColumnStyles.get(sheet);
        if (columns == null || col > Node.MAX_COL) {
            return false;
        }
        if (sheet != styledSheet) { //NOPMD CompareObjectsWithEquals - a sheet is an identity
            styledSheet = sheet;
            styledColumns = new boolean[Node.MAX_COL + 1];
            styledSpans = 0;
        }
        // each span is looked at once, and not for every cell
        for (; styledSpans < columns.size(); styledSpans++) {
            int[] c = columns.get(styledSpans);
            for (int i = Math.max(0, c[0]); i <= Math.min(c[1], Node.MAX_COL); i++) {
                styledColumns[i] = true;
            }
        }
        return styledColumns[col];
    }

    // the columns of a sheet that have a style, from the first so many of its spans
    private Sheet styledSheet;
    private boolean[] styledColumns;
    private int styledSpans;

    private void readCell(Sheet sheet, XmlScanner x, int row, int col, HashMap<Integer, Node> sharedFormulas,
            HashMap<Integer, int[]> sharedOrigins, StringBuilder sb) throws IOException {
        int style = x.count("s", 0, 0, Integer.MAX_VALUE);
        String t = x.attr("t");
        int type = T_NUMBER;
        if (t != null) {
            if ("s".equals(t)) {
                type = T_SHARED;
            } else if ("str".equals(t)) {
                type = T_STRING;
            } else if ("b".equals(t)) {
                type = T_BOOLEAN;
            } else if ("e".equals(t)) {
                type = T_ERROR;
            } else if ("inlineStr".equals(t)) {
                type = T_INLINE;
            } else if ("d".equals(t)) {
                type = T_DATE;
            }
        }
        String raw = null;
        String inlineRich = null;
        String formula = null;
        Node sharedNode = null;
        boolean array = false;
        String arrayRef = null;
        boolean hasFormula = false;
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.END && "c".equals(x.name)) {
                break;
            }
            if (e != XmlScanner.START) {
                continue;
            }
            if ("v".equals(x.name)) {
                raw = x.elementText();
            } else if ("is".equals(x.name)) {
                // runs of an inline string are kept as a shared string's are: the writer
                // moves every string into the table of strings, where they still format it
                String element = x.rawElement();
                raw = richText(element, sb, "is");
                if (keepsRuns(element, "<is") && element.endsWith("</is>")) {
                    inlineRich = "<si" + element.substring(3, element.length() - 5) + "</si>";
                }
            } else if ("f".equals(x.name)) {
                String kind = x.attr("t");
                int si = x.count("si", -1, 0, Integer.MAX_VALUE);
                arrayRef = x.attr("ref");
                String text = x.elementText();
                if ("dataTable".equals(kind)) {
                    continue;
                }
                hasFormula = true;
                array = "array".equals(kind);
                if ("shared".equals(kind) && si >= 0) {
                    Integer key = Integer.valueOf(si);
                    if (text.length() > 0) {
                        formula = text;
                        sharedOrigins.put(key, new int[] {row, col});
                        try {
                            sharedFormulas.put(key, FormulaParser.parse(text, false));
                        } catch (FormulaSyntaxException err) {
                            // the cells that share it keep the values the file has for them
                            sharedFormulas.remove(key);
                        }
                    } else {
                        Node master = sharedFormulas.get(key);
                        int[] origin = sharedOrigins.get(key);
                        // a share of a formula no cell defines keeps the value the file has
                        if (master != null && origin != null) {
                            sharedNode = FormulaParser.shift(master, row - origin[0], col - origin[1]);
                        } else {
                            hasFormula = false;
                        }
                    }
                } else if (text.length() > 0) {
                    formula = text;
                } else {
                    hasFormula = false;
                }
            } else if ("extLst".equals(x.name)) {
                x.skipElement();
            }
        }
        Object value = null;
        boolean isoDate = false;
        boolean hasValue = raw != null && (raw.length() > 0 || type == T_STRING || type == T_INLINE);
        if (hasValue) {
            switch (type) {
                case T_SHARED:
                    try {
                        // resolved when the table of strings has been read
                        value = Integer.valueOf(Integer.parseInt(raw.trim()));
                    } catch (NumberFormatException err) {
                        throw new IllegalArgumentException("Not a shared string index: " + raw); //NOPMD PreserveStackTrace - the message names the value
                    }
                    break;
                case T_STRING:
                    value = unescape(raw);
                    break;
                case T_INLINE:
                    value = raw;
                    break;
                case T_BOOLEAN:
                    String b = raw.trim();
                    if ("1".equals(b) || "true".equalsIgnoreCase(b)) {
                        value = Boolean.TRUE;
                    } else if ("0".equals(b) || "false".equalsIgnoreCase(b)) {
                        value = Boolean.FALSE;
                    } else {
                        throw new IllegalArgumentException("Not a boolean: " + raw);
                    }
                    break;
                case T_ERROR: {
                    CellError err = CellError.valueOf(raw.trim());
                    value = err == null ? CellError.VALUE : err;
                    break;
                }
                case T_DATE: {
                    Double d = Values.parseDateTime(raw.trim());
                    value = d == null ? (Object) raw : d;
                    isoDate = d != null;
                    break;
                }
                default:
                    String number = raw.trim();
                    try {
                        value = Values.isDecimal(number) ? (Object) Double.valueOf(Double.parseDouble(number)) : raw;
                    } catch (NumberFormatException err) {
                        value = raw;
                    }
                    break;
            }
        }
        if (hasFormula) {
            if (sharedNode != null) {
                sheet.loadFormula(row, col, sharedNode, value, hasValue, false);
                sheet.cell(row, col).implicit = true;
                fileSaysScalar(sheet.cell(row, col));
            } else {
                sheet.loadFormula(row, col, formula, false, value, hasValue, array);
                sheet.cell(row, col).implicit = !array;
                if (!array) {
                    fileSaysScalar(sheet.cell(row, col));
                }
                int[] span = array && arrayRef != null ? range(arrayRef) : null;
                if (array && arrayRef != null && (span == null || span[0] > span[2] || span[1] > span[3])) {
                    throw new IllegalArgumentException("Not an array range: " + arrayRef);
                }
                if (span != null && span[0] == row && span[1] == col) {
                    book.arraySpan(sheet, row, col, span[2] - span[0] + 1, span[3] - span[1] + 1);
                }
            }
        } else if (value != null) {
            sheet.storeRaw(row, col, value);
            if (inlineRich != null && type == T_INLINE && value instanceof String) {
                Cell kept = sheet.rowCells(row)[col];
                kept.rich = inlineRich;
                kept.richText = (String) value;
            }
        } else if (style == 0) {
            if (inStyled(sheet, row, col)) {
                // a plain cell, in a row or a column that is not
                sheet.storeFormat(row, col, 0);
            }
            return;
        }
        if (isoDate) {
            isoDates.add(sheet.rowCells(row)[col]);
        }
        if (style != 0) {
            sheet.storeFormat(row, col, style);
        }
    }

    /// Gives every cell the text and the format its indices stand for, and the sheets their
    /// names and their order.
    private void finish() throws IOException {
        chooseTheme();
        resolveThemeColors();
        resolveConditionals();
        int[] formats = new int[styleFormats.size()];
        for (int i = 0; i < formats.length; i++) {
            int id = styleFormats.get(i).intValue();
            String code = formatCodes.get(Integer.valueOf(id));
            if (code == null) {
                code = CellFormat.builtin(id);
            }
            if (code == null) {
                // the ids between the built-in ones belong to the locale of whoever wrote
                // the file: 27 to 36 and 50 to 58 are dates in the East Asian locales
                code = id >= 27 && id <= 36 || id >= 50 && id <= 58 ? "m/d/yyyy" : CellFormat.GENERAL;
            }
            formats[i] = book.formatId(code);
        }
        int slash = workbookPath.lastIndexOf('/');
        String dir = slash < 0 ? "" : workbookPath.substring(0, slash + 1);
        HashMap<String, String> rels = relations.get(dir + "_rels/" + workbookPath.substring(slash + 1) + ".rels");
        for (int i = 0; i < sheetNames.size(); i++) {
            String target = rels == null ? null : rels.get(sheetRelations.get(i));
            if (target == null) {
                continue;
            }
            String path = target.startsWith("/") ? target.substring(1) : normalize(dir + target);
            Sheet sheet = parts.get(path);
            if (sheet == null) {
                // a chart sheet, a macro sheet
                continue;
            }
            parts.remove(path);
            resolve(sheet, formats);
            attachCharts(sheet, path);
            attachPictures(sheet, path);
            attachNotes(sheet, path);
            attachTables(sheet, path);
            book.attach(sheet, sheetNames.get(i));
            String state = sheetStates.get(i);
            sheet.fileState = "hidden".equals(state) || "veryHidden".equals(state) ? state : null;
            ownData(sheet);
            // the names local to the sheet are the sheet's, and hide a workbook name there
            for (String[] d : localNames) {
                if (String.valueOf(i).equals(d[2].trim())) {
                    defineLocal(sheet, d);
                }
            }
        }
        if (book.xlsxBuiltinNames != null) {
            book.xlsxBuiltinSheets = sheetNames.toArray(new String[sheetNames.size()]);
            for (int i = 0; i < book.getSheetCount(); i++) {
                book.getSheet(i).xlsxReadName = book.getSheet(i).getName();
            }
        }
        for (String[] d : localNames) {
            // only a sheet the file has: the check of sheetFor
            sheetFor(d[2]);
        }
        for (String[] d : definedNames) {
            Node node = null;
            String text = d[1];
            try {
                node = FormulaParser.parse(d[1], false);
                // a name belongs to no sheet here, so a reference that left its sheet out
                // gets one: a local name's own sheet, otherwise the first, and then follows
                // that sheet's edits
                String home = sheetFor(d.length > 2 ? d[2] : null);
                if (home != null && FormulaParser.hasSheetlessRef(node)) {
                    FormulaParser.qualify(node, home);
                    text = FormulaParser.print(node, false);
                }
            } catch (FormulaSyntaxException e) {
                // kept as text and written back; a formula that uses it gives #NAME?
                node = null;
            }
            book.defineName(d[0], text, node);
        }
    }

    private void defineLocal(Sheet sheet, String[] d) {
        Node node;
        String text = d[1];
        try {
            node = FormulaParser.parse(d[1], false);
            if (FormulaParser.hasSheetlessRef(node)) {
                FormulaParser.qualify(node, sheet.getName());
                text = FormulaParser.print(node, false);
            }
        } catch (FormulaSyntaxException e) {
            // kept as text and written back; a formula that uses it gives #NAME?
            node = null;
        }
        book.defineLocalName(sheet, d[0], text, node);
    }

    private String sheetFor(String localSheetId) {
        int i = 0;
        if (localSheetId != null) {
            try {
                i = Integer.parseInt(localSheetId.trim());
            } catch (NumberFormatException e) {
                i = -1;
            }
            if (i < 0 || i >= sheetNames.size()) {
                throw new IllegalArgumentException("A name local to a sheet the file does not have: " + localSheetId);
            }
        }
        if (i >= 0 && i < sheetNames.size()) {
            Sheet s = book.getSheet(sheetNames.get(i));
            if (s != null) {
                return s.getName();
            }
        }
        return book.getSheetCount() > 0 ? book.getSheet(0).getName() : null;
    }

    static String normalize(String path) {
        int at = path.indexOf("/../");
        while (at > 0) {
            int before = path.lastIndexOf('/', at - 1);
            path = path.substring(0, before + 1) + path.substring(at + 4);
            at = path.indexOf("/../");
        }
        return path;
    }

    private static ArrayList<int[]> pending(HashMap<Sheet, ArrayList<int[]>> map, Sheet sheet) {
        ArrayList<int[]> list = map.get(sheet);
        if (list == null) {
            list = new ArrayList<int[]>();
            map.put(sheet, list);
        }
        return list;
    }

    private int xfStyle(int xf) {
        // 0 is a format like any other: a file may have a bold or a filled one there
        return xf >= 0 && xf < styleLooks.size() ? book.styleId(styleLooks.get(xf)) : 0;
    }

    private static int xfFormat(int xf, int[] formats) {
        return xf >= 0 && xf < formats.length ? formats[xf] : 0;
    }

    private void resolve(Sheet sheet, int[] formats) {
        ArrayList<int[]> rowStyles = pendingRowStyles.remove(sheet);
        if (rowStyles != null) {
            for (int[] r : rowStyles) {
                sheet.storeRowStyle(r[0], xfFormat(r[1], formats), xfStyle(r[1]));
            }
        }
        ArrayList<int[]> columnStyles = pendingColumnStyles.remove(sheet);
        if (columnStyles != null) {
            for (int[] c : columnStyles) {
                sheet.storeColumnStyle(c[0], c[1], xfFormat(c[2], formats), xfStyle(c[2]));
            }
        }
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
                if (cell.value instanceof Integer) {
                    int index = ((Integer) cell.value).intValue();
                    if (index < 0 || index >= strings.size()) {
                        throw new IllegalArgumentException("No such shared string: " + index);
                    }
                    cell.value = strings.get(index);
                    String rich = richStrings.get(index);
                    if (rich != null) {
                        cell.rich = rich;
                        cell.richText = strings.get(index);
                    }
                }
                // until now the format is the index of the cell format, which also names its style
                cell.style = xfStyle(cell.format);
                cell.format = xfFormat(cell.format, formats);
                // A cell written as an ISO date says it is a date by its type alone and need
                // not have a date format; without one it would read as a bare day number.
                if (cell.value instanceof Double && isoDates.contains(cell) && book.isDate1904()
                        && ((Double) cell.value).doubleValue() >= 1462) {
                    // the text of the date was numbered from 1900
                    cell.value = Double.valueOf(((Double) cell.value).doubleValue() - 1462);
                }
                if (cell.value instanceof Double && isoDates.contains(cell) && !book.format(cell.format).isDate()) {
                    double day = ((Double) cell.value).doubleValue();
                    cell.format = book.formatId(day - Math.floor(day) > 0 ? "yyyy-mm-dd hh:mm:ss" : "yyyy-mm-dd");
                }
            }
        }
    }

    /// A chart part as read: its kind, its title and the block its references cover.
    private static final class ChartPart {
        int type = -1;
        String title;
        int[] block;
        int grouping;
        int trendline;
        int trendPeriod = 2;
        boolean labels;
        // a chart with no c:legend element shows none
        boolean legend;
        boolean secondaryAxis;
        // the sheet the formulas name, and the part as written where the series are not the
        // columns of one block
        String dataSheet;
        String source;
    }

    /// The directory of a part, with its slash.
    private static String dirOf(String path) {
        int slash = path.lastIndexOf('/');
        return slash < 0 ? "" : path.substring(0, slash + 1);
    }

    /// The relations of a part, null when it has none.
    private HashMap<String, String> relationsOf(String path) {
        int slash = path.lastIndexOf('/');
        return relations.get(dirOf(path) + "_rels/" + path.substring(slash + 1) + ".rels");
    }

    private static String target(String from, String target) {
        return target.startsWith("/") ? target.substring(1) : normalize(dirOf(from) + target);
    }

    // a namespace name as an attribute value: the few characters that cannot stand in one
    private static String quoteSafe(String v) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '&') {
                b.append("&amp;");
            } else if (c == '"') {
                b.append("&quot;");
            } else if (c == '<') {
                b.append("&lt;");
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    // an element's markup with the given namespace declarations added to its start tag,
    // leaving out any it declares itself
    static String withNamespaces(String raw, CharSequence ns) {
        int end = raw.indexOf('>');
        if (end < 0 || ns.length() == 0) {
            return raw;
        }
        int at = end;
        if (raw.charAt(at - 1) == '/') {
            at--;
        }
        String head = raw.substring(0, at);
        StringBuilder add = new StringBuilder();
        String all = ns.toString();
        int i = 0;
        while (i < all.length()) {
            int next = all.indexOf(' ', i + 1);
            String decl = next < 0 ? all.substring(i) : all.substring(i, next);
            int eq = decl.indexOf('=');
            if (eq > 0 && head.indexOf(decl.substring(0, eq + 1)) < 0) {
                add.append(decl);
            }
            i = next < 0 ? all.length() : next;
        }
        return head + add + raw.substring(at);
    }

    /// The charts of a sheet, through its drawing. A chart that cannot be found or read is
    /// left out; the rest of the workbook does not depend on it.
    // an Excel table part, the scanner standing on its root; null when it names no range
    private static TableDefinition readTable(XmlScanner x) throws IOException {
        String name = x.attr("displayName");
        if (name == null || name.length() == 0) {
            name = x.attr("name");
        }
        int[] r = range(x.attr("ref"));
        if (name == null || name.length() == 0 || r == null || r[0] > r[2] || r[1] > r[3]) {
            return null;
        }
        TableDefinition t = new TableDefinition(name, r[0], r[1], r[2], r[3]);
        t.headerRow(x.intAttr("headerRowCount", 1) != 0);
        t.autoFilter(false);
        t.styleName(null);
        t.totalsRows = Math.max(0, Math.min(x.intAttr("totalsRowCount", 0), r[2] - r[0]));
        ArrayList<String> names = new ArrayList<String>();
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e != XmlScanner.START) {
                continue;
            }
            if ("autoFilter".equals(x.name)) {
                t.autoFilter(true);
            } else if ("filterColumn".equals(x.name)) {
                int c = x.intAttr("colId", -1);
                String raw = x.rawElement();
                // (a filter by colour names a style by its place in the file)
                if (c >= 0 && c <= r[3] - r[1] && !hasPrefix(raw) && raw.indexOf("dxfId") < 0) {
                    t.column(c).filter = raw;
                }
            } else if ("tableColumn".equals(x.name)) {
                String n = x.attr("name");
                int c = names.size();
                names.add(n == null ? "" : unescape(n));
                if (c <= r[3] - r[1]) {
                    TableDefinition.Column column = t.column(c);
                    column.totalLabel = x.attr("totalsRowLabel");
                    column.totalFunction = x.attr("totalsRowFunction");
                }
            } else if ("calculatedColumnFormula".equals(x.name) && !names.isEmpty() && names.size() <= r[3] - r[1] + 1) {
                t.column(names.size() - 1).formula = x.elementText();
            } else if ("totalsRowFormula".equals(x.name) && !names.isEmpty() && names.size() <= r[3] - r[1] + 1) {
                t.column(names.size() - 1).totalFormula = x.elementText();
            } else if ("tableStyleInfo".equals(x.name)) {
                t.styleName(x.attr("name"));
                String stripes = x.attr("showRowStripes");
                t.rowStripes(stripes != null && !"0".equals(stripes) && !"false".equals(stripes));
            }
        }
        return t.columnNames(names);
    }

    // whether relationship id a sorts after b: a shorter id first, so rId2 precedes rId10
    private static boolean idAfter(String a, String b) {
        return a.length() != b.length() ? a.length() > b.length() : a.compareTo(b) > 0;
    }

    private void attachTables(Sheet sheet, String sheetPath) {
        HashMap<String, String> rels = relationsOf(sheetPath);
        if (rels == null) {
            return;
        }
        ArrayList<TableDefinition> found = new ArrayList<TableDefinition>();
        // in the order of the relationship ids, so a save writes the tables back in a
        // stable order: the relationships are held in a hash map
        ArrayList<String> ids = new ArrayList<String>(rels.keySet());
        for (int i = 1; i < ids.size(); i++) {
            for (int j = i; j > 0 && idAfter(ids.get(j - 1), ids.get(j)); j--) {
                ids.set(j, ids.set(j - 1, ids.get(j)));
            }
        }
        for (String id : ids) {
            TableDefinition d = tableParts.get(target(sheetPath, rels.get(id)));
            if (d != null) {
                found.add(d);
            }
        }
        if (!found.isEmpty()) {
            sheet.loadTables(found);
        }
    }

    private static ArrayList<Object[]> readThreads(XmlScanner x) throws IOException {
        ArrayList<Object[]> out = new ArrayList<Object[]>();
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.START && "threadedComment".equals(x.name)) {
                int[] at = range(x.attr("ref"));
                String id = x.attr("id");
                String parent = x.attr("parentId");
                String person = x.attr("personId");
                String date = x.attr("dT");
                String done = x.attr("done");
                String text = "";
                for (int c = x.next(); c != XmlScanner.EOF; c = x.next()) {
                    if (c == XmlScanner.END && "threadedComment".equals(x.name)) {
                        break;
                    }
                    if (c == XmlScanner.START && "text".equals(x.name)) {
                        text = x.elementText();
                    }
                }
                if (at != null && id != null) {
                    out.add(new Object[]{at, id, parent, person, date, text,
                            Boolean.valueOf("1".equals(done) || "true".equals(done))});
                }
            }
        }
        return out;
    }

    private static ArrayList<Object[]> readComments(XmlScanner x) throws IOException {
        ArrayList<Object[]> out = new ArrayList<Object[]>();
        ArrayList<String> authors = new ArrayList<String>();
        StringBuilder sb = new StringBuilder();
        // the root's prefixed namespaces, which a kept comment's extra markup may name
        // (the scanner stands on the root element when called)
        StringBuilder ns = new StringBuilder();
        for (int i = 0; i < x.attrCount(); i++) {
            String an = x.attrName(i);
            if (an.startsWith("xmlns:")) {
                ns.append(' ').append(an).append("=\"").append(quoteSafe(x.attrValue(i))).append('"');
            }
        }
        // the Open XML SDK puts the part under the prefix x: its runs are kept under the
        // writer's default namespace instead, or they would not be recognized as runs
        boolean prefixed = ns.indexOf(" xmlns:x=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"") >= 0;
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.START && "author".equals(x.name)) {
                authors.add(x.elementText());
            } else if (e == XmlScanner.START && "comment".equals(x.name)) {
                int[] at = range(x.attr("ref"));
                int author = x.intAttr("authorId", -1);
                String text = "";
                String raw = null;
                StringBuilder tail = null;
                for (int c = x.next(); c != XmlScanner.EOF; c = x.next()) {
                    if (c == XmlScanner.END && "comment".equals(x.name)) {
                        break;
                    }
                    if (c == XmlScanner.START && "text".equals(x.name) && raw == null) {
                        raw = x.rawElement();
                        if (prefixed && raw.startsWith("<x:")) {
                            raw = withoutXPrefix(raw, 0);
                        }
                        text = richText(raw, sb, "text");
                    } else if (c == XmlScanner.START) {
                        // the comment's box (commentPr, often in an mc:AlternateContent): kept
                        // whole while the text stays, carrying the root's namespaces with it
                        if (tail == null) {
                            tail = new StringBuilder();
                        }
                        tail.append(withNamespaces(x.rawElement(), ns));
                    }
                }
                if (at != null && text.length() > 0) {
                    out.add(new Object[]{at, text, raw != null && keepsRuns(raw, "<text") ? raw : null,
                            author >= 0 && author < authors.size() ? authors.get(author) : null,
                            tail == null ? null : tail.toString()});
                }
            }
        }
        return out;
    }

    // a sheet's links and the comments of its comments part
    private void attachNotes(Sheet sheet, String sheetPath) {
        int slash = sheetPath.lastIndexOf('/');
        String relsPath = dirOf(sheetPath) + "_rels/" + sheetPath.substring(slash + 1) + ".rels";
        HashMap<String, String> outside = externals.get(relsPath);
        ArrayList<Object[]> list = sheetLinks.get(sheetPath);
        if (list != null) {
            for (Object[] l : list) {
                String t = (String) l[1];
                if (t != null && !t.startsWith("#")) {
                    t = outside == null ? null : outside.get(t);
                }
                int[] at = (int[]) l[0];
                if (t != null) {
                    sheet.setCellLink(at[0], at[1], t);
                }
                if (l[2] != null && (t != null || l[1] == null)) {
                    sheet.keepLinkAttributes(at[0], at[1], (String[]) l[2]);
                }
            }
        }
        HashMap<String, String> rels = relationsOf(sheetPath);
        if (rels == null) {
            return;
        }
        for (String t : rels.values()) {
            ArrayList<Object[]> notes = commentParts.get(target(sheetPath, t));
            if (notes != null) {
                for (Object[] n : notes) {
                    int[] at = (int[]) n[0];
                    sheet.setCellComment(at[0], at[1], (String) n[1]);
                    sheet.keepCommentSource(at[0], at[1], (String) n[2], (String) n[1], (String) n[3],
                            (String) n[4]);
                }
            }
        }
        // a thread wins over the legacy note Excel keeps beside it, so it goes on last
        for (String t : rels.values()) {
            ArrayList<Object[]> threads = threadParts.get(target(sheetPath, t));
            if (threads != null) {
                attachThreads(sheet, threads);
            }
        }
    }

    private void attachThreads(Sheet sheet, ArrayList<Object[]> entries) {
        ArrayList<int[]> order = new ArrayList<int[]>();
        HashMap<String, ArrayList<ThreadedComment>> byCell = new HashMap<String, ArrayList<ThreadedComment>>();
        for (Object[] n : entries) {
            int[] at = (int[]) n[0];
            String key = at[0] + ":" + at[1];
            ArrayList<ThreadedComment> list = byCell.get(key);
            if (list == null) {
                list = new ArrayList<ThreadedComment>();
                byCell.put(key, list);
                order.add(at);
            }
            String name = (String) n[3] == null ? null : personNames.get((String) n[3]);
            boolean reply = n[2] != null && ((String) n[2]).length() > 0;
            // the root first, replies in file order after it
            ThreadedComment tc = new ThreadedComment((String) n[1], reply ? (String) n[2] : null, name,
                    (String) n[4], (String) n[5], ((Boolean) n[6]).booleanValue());
            if (reply || list.isEmpty()) {
                list.add(tc);
            } else {
                list.add(0, tc);
            }
        }
        for (int[] at : order) {
            sheet.setThreadedComments(at[0], at[1], byCell.get(at[0] + ":" + at[1]));
        }
    }

    private void attachCharts(Sheet sheet, String sheetPath) {
        String drawingId = sheetDrawings.get(sheetPath);
        HashMap<String, String> rels = relationsOf(sheetPath);
        if (drawingId == null || rels == null || rels.get(drawingId) == null) {
            return;
        }
        String drawingPath = target(sheetPath, rels.get(drawingId));
        ArrayList<int[]> anchors = drawingAnchors.get(drawingPath);
        ArrayList<String> ids = drawingCharts.get(drawingPath);
        ArrayList<String[]> kinds = drawingChartAnchors.get(drawingPath);
        HashMap<String, String> drawingRels = relationsOf(drawingPath);
        if (anchors == null || ids == null || drawingRels == null) {
            return;
        }
        ArrayList<SheetChart> list = new ArrayList<SheetChart>();
        for (int i = 0; i < anchors.size(); i++) {
            String t = drawingRels.get(ids.get(i));
            ChartPart part = t == null ? null : chartParts.get(target(drawingPath, t));
            if (part == null || part.type < 0 || part.block == null) {
                continue;
            }
            int[] a = anchors.get(i);
            int[] b = part.block;
            try {
                SheetChart c = new SheetChart(part.type, b[0], b[1], b[2], b[3]).withTitle(part.title)
                        .withPlace(a[0], a[1], Math.max(1, a[2] - a[0]), Math.max(1, a[3] - a[1]))
                        .withGrouping(part.grouping).withTrendline(part.trendline, part.trendPeriod)
                        .withDataLabels(part.labels).withLegend(part.legend)
                        .withSecondaryAxis(part.secondaryAxis).withDataSheet(part.dataSheet);
                c.xlsxSource = part.source;
                String[] k = kinds == null || i >= kinds.size() ? null : kinds.get(i);
                if (k != null) {
                    c.xlsxAnchorKind = k[0];
                    c.xlsxAnchorHead = k[1];
                    c.xlsxAnchorPlace = new int[] {c.getRow(), c.getColumn(), c.getRows(), c.getColumns()};
                }
                list.add(c);
            } catch (IllegalArgumentException e) {
                // a block or a place past the sheet: the chart is left out
                continue;
            }
        }
        if (!list.isEmpty()) {
            sheet.loadCharts(list);
        }
    }

    /// The pictures of a sheet, through its drawing. A picture whose image is missing is
    /// left out.
    private void attachPictures(Sheet sheet, String sheetPath) {
        String id = sheetDrawings.get(sheetPath);
        HashMap<String, String> rels = relationsOf(sheetPath);
        if (id == null || rels == null || rels.get(id) == null) {
            return;
        }
        String drawingPath = target(sheetPath, rels.get(id));
        ArrayList<int[]> anchors = pictureAnchors.get(drawingPath);
        ArrayList<String[]> pics = drawingPictures.get(drawingPath);
        HashMap<String, String> drawingRels = relationsOf(drawingPath);
        if (anchors == null || pics == null || drawingRels == null) {
            return;
        }
        ArrayList<SheetPicture> list = new ArrayList<SheetPicture>();
        for (int i = 0; i < anchors.size(); i++) {
            String t = drawingRels.get(pics.get(i)[0]);
            String imagePath = t == null ? null : target(drawingPath, t);
            byte[] data = imagePath == null ? null : media.get(imagePath);
            if (data == null || data.length == 0) {
                continue;
            }
            int[] a = anchors.get(i);
            SheetPicture p = SheetPicture.sharing(data, XlsxWriter.imageMime(imagePath), a[0], a[1],
                    Math.max(1, a[2] - a[0]), Math.max(1, a[3] - a[1])).withName(pics.get(i)[1]);
            p.xlsxShapeStyle = pics.get(i)[2];
            p.xlsxCrop = pics.get(i)[4];
            p.xlsxBlipEffects = pics.get(i)[5];
            String svgRel = pics.get(i)[6] == null ? null : drawingRels.get(pics.get(i)[6]);
            byte[] svg = svgRel == null ? null : media.get(target(drawingPath, svgRel));
            p.xlsxSvg = svg == null || svg.length == 0 ? null : svg;
            if (pics.get(i).length > 8 && pics.get(i)[8] != null) {
                p.xlsxAnchorKind = pics.get(i)[7];
                p.xlsxAnchorHead = pics.get(i)[8];
                p.xlsxAnchorPlace = new int[] {p.getRow(), p.getColumn(), p.getRows(), p.getColumns()};
            }
            if (pics.get(i).length > 9) {
                p.xlsxMacro = pics.get(i)[9];
            }
            String link = pics.get(i)[3];
            HashMap<String, String> outside = link == null ? null
                    : externals.get(dirOf(drawingPath) + "_rels/"
                    + drawingPath.substring(drawingPath.lastIndexOf('/') + 1) + ".rels");
            p.xlsxLink = outside == null ? null : outside.get(link);
            String inside = link == null ? null : drawingRels.get(link);
            if (p.xlsxLink == null && inside != null && inside.startsWith("#")) {
                // a place in this workbook, written without a target mode
                p.xlsxLink = inside;
            }
            list.add(p);
        }
        if (!list.isEmpty()) {
            sheet.loadPictures(list);
        }
    }

    /// What a picture's shape properties hold after its preset geometry -- its fill, outline
    /// and effects -- when every element there is in the DrawingML namespace under the `a`
    /// prefix the writer declares; null otherwise.
    static String shapeStyle(String spPr) {
        String geom = "</a:prstGeom>";
        int start = spPr.indexOf(geom);
        int end = spPr.lastIndexOf("</");
        if (start < 0 || end < start + geom.length()) {
            return null;
        }
        String style = withoutDrawingNamespace(spPr.substring(start + geom.length(), end));
        for (int i = style.indexOf('<'); i >= 0; i = style.indexOf('<', i + 1)) {
            int n = style.charAt(i + 1) == '/' ? i + 2 : i + 1;
            int colon = style.indexOf(':', n);
            int gt = style.indexOf('>', n);
            if (colon < 0 || gt < colon) {
                return null;
            }
            // another prefix (a14 in an extension) is fine where the markup declares it itself
            String prefix = style.substring(n, colon);
            if (!"a".equals(prefix) && style.indexOf("xmlns:" + prefix + "=\"") < 0) {
                return null;
            }
        }
        if (style.indexOf("xmlns:a=") >= 0 || style.indexOf("xmlns=") >= 0 || style.indexOf(" r:") >= 0) {
            return null;
        }
        return style.length() == 0 ? null : style;
    }

    /// Markup without the declarations of the DrawingML namespace under `a` that some
    /// generators repeat on every element; the writer declares it once on the drawing.
    private static String withoutDrawingNamespace(String s) {
        String decl = " xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\"";
        int at = s.indexOf(decl);
        if (at < 0) {
            return s;
        }
        StringBuilder b = new StringBuilder(s.length());
        int from = 0;
        while (at >= 0) {
            b.append(s, from, at);
            from = at + decl.length();
            at = s.indexOf(decl, from);
        }
        return b.append(s, from, s.length()).toString();
    }

    /// A drawing: the two-cell anchors that hold a chart, as from row, from column, to row,
    /// to column, beside the relation of each chart; and those that hold a picture.
    private void readDrawing(String path, XmlScanner x) throws IOException {
        ArrayList<int[]> anchors = new ArrayList<int[]>();
        ArrayList<String> ids = new ArrayList<String>();
        ArrayList<String[]> chartKinds = new ArrayList<String[]>();
        int[] anchor = null;
        String chartId = null;
        String picId = null;
        String picName = null;
        String picStyle = null;
        String picCrop = null;
        String picEffects = null;
        String picLink = null;
        String picMacro = null;
        String picSvg = null;
        // a one-cell or absolute anchor: its kind, its own xdr:pos and xdr:ext as written
        // again, and whether its head (before the shape) is still being read
        String kind = null;
        String head = null;
        long[] pos = null;
        long[] ext = null;
        boolean inHead = false;
        boolean inPicture = false;
        ArrayList<int[]> picAnchors = new ArrayList<int[]>();
        ArrayList<String[]> pics = new ArrayList<String[]>();
        int corner = -1;
        for (int e = x.next(); e != XmlScanner.EOF; e = x.next()) {
            if (e == XmlScanner.END) {
                if (anchor != null && kind != null && x.name.equals(kind)) {
                    // the size the anchor gives in EMU, as whole default cells (64 by 20
                    // pixels), stands for the place the model needs to draw it
                    if ("absoluteAnchor".equals(kind) && pos != null) {
                        anchor[0] = cellIndex(String.valueOf(pos[1] / ROW_EMU), Node.MAX_ROW);
                        anchor[1] = cellIndex(String.valueOf(pos[0] / COL_EMU), Node.MAX_COL);
                    }
                    if (ext != null && anchor[0] >= 0 && anchor[1] >= 0 && chartId != null && picId == null) {
                        anchor[2] = anchor[0] + (int) Math.max(1, (ext[1] + ROW_EMU - 1) / ROW_EMU);
                        anchor[3] = anchor[1] + (int) Math.max(1, (ext[0] + COL_EMU - 1) / COL_EMU);
                        anchors.add(anchor);
                        ids.add(chartId);
                        chartKinds.add(new String[] {kind, head});
                    } else if (ext != null && anchor[0] >= 0 && anchor[1] >= 0 && picId != null) {
                        anchor[2] = anchor[0] + (int) Math.max(1, (ext[1] + ROW_EMU - 1) / ROW_EMU);
                        anchor[3] = anchor[1] + (int) Math.max(1, (ext[0] + COL_EMU - 1) / COL_EMU);
                        picAnchors.add(anchor);
                        pics.add(new String[] {picId, picName, picStyle, picLink, picCrop, picEffects, picSvg,
                                kind, head, picMacro});
                    }
                    anchor = null;
                    kind = null;
                } else if ("twoCellAnchor".equals(x.name)) {
                    boolean placed = anchor != null && anchor[0] >= 0 && anchor[1] >= 0 && anchor[2] >= 0
                            && anchor[3] >= 0;
                    if (placed && chartId != null) {
                        anchors.add(anchor);
                        ids.add(chartId);
                        chartKinds.add(null);
                    } else if (placed && picId != null) {
                        picAnchors.add(anchor);
                        pics.add(new String[] {picId, picName, picStyle, picLink, picCrop, picEffects, picSvg,
                                null, null, picMacro});
                    }
                    anchor = null;
                } else if ("pic".equals(x.name)) {
                    inPicture = false;
                } else if ("from".equals(x.name) || "to".equals(x.name)) {
                    corner = -1;
                }
                continue;
            }
            if (e != XmlScanner.START) {
                continue;
            }
            String tag = x.name;
            if (inHead && ("pic".equals(tag) || "sp".equals(tag) || "graphicFrame".equals(tag)
                    || "grpSp".equals(tag) || "cxnSp".equals(tag) || "contentPart".equals(tag))) {
                inHead = false;
                head = (pos == null ? "" : "<xdr:pos x=\"" + pos[0] + "\" y=\"" + pos[1] + "\"/>")
                        + (ext == null ? "" : "<xdr:ext cx=\"" + ext[0] + "\" cy=\"" + ext[1] + "\"/>");
            }
            if (anchor == null && ("oneCellAnchor".equals(tag) || "absoluteAnchor".equals(tag))) {
                anchor = new int[] {"absoluteAnchor".equals(tag) ? 0 : -1, "absoluteAnchor".equals(tag) ? 0 : -1,
                    -1, -1};
                kind = tag;
                inHead = true;
                head = null;
                pos = null;
                ext = null;
                chartId = null;
                picId = null;
                picName = null;
                picStyle = null;
                picCrop = null;
                picEffects = null;
                picLink = null;
                picSvg = null;
                picMacro = null;
            } else if (inHead && "pos".equals(tag)) {
                pos = new long[] {emu(x.attr("x")), emu(x.attr("y"))};
            } else if (inHead && "ext".equals(tag)) {
                ext = new long[] {emu(x.attr("cx")), emu(x.attr("cy"))};
            } else if ("twoCellAnchor".equals(tag)) {
                anchor = new int[] {-1, -1, -1, -1};
                chartId = null;
                picId = null;
                picName = null;
                picStyle = null;
                picCrop = null;
                picEffects = null;
                picLink = null;
                picSvg = null;
                picMacro = null;
            } else if (anchor == null) {
                continue;
            } else if ("from".equals(tag)) {
                corner = 0;
            } else if ("to".equals(tag)) {
                corner = 2;
            } else if (corner >= 0 && ("row".equals(tag) || "col".equals(tag))) {
                int at = corner + ("row".equals(tag) ? 0 : 1);
                anchor[at] = cellIndex(x.elementText(), "row".equals(tag) ? Node.MAX_ROW : Node.MAX_COL);
            } else if ("chart".equals(tag) && chartId == null) {
                // an mc:Choice's chartex chart comes before its Fallback's c:chart
                chartId = x.attr("r:id");
                if (chartId == null) {
                    chartId = x.attr("id");
                }
            } else if ("pic".equals(tag)) {
                inPicture = true;
                // the macro the picture runs when clicked, kept as its name; never run here
                String macro = x.attr("macro");
                picMacro = macro == null || macro.length() == 0 ? null : macro;
            } else if (inPicture && "spPr".equals(tag)) {
                picStyle = shapeStyle(x.rawElement());
            } else if (inPicture && "cNvPr".equals(tag)) {
                picName = x.attr("name");
            } else if (inPicture && "hlinkClick".equals(tag) && picId == null) {
                picLink = x.attr("r:id");
            } else if (inPicture && "srcRect".equals(tag)) {
                picCrop = x.rawElement();
            } else if (inPicture && "blip".equals(tag)) {
                picId = x.attr("r:embed");
                if (picId == null) {
                    picId = x.attr("embed");
                }
                String raw = x.rawElement();
                picEffects = blipEffects(raw);
                picSvg = svgEmbed(raw);
            }
        }
        drawingAnchors.put(path, anchors);
        drawingCharts.put(path, ids);
        drawingChartAnchors.put(path, chartKinds);
        pictureAnchors.put(path, picAnchors);
        drawingPictures.put(path, pics);
    }

    // the EMU in a default column (64 pixels) and row (20 pixels)
    private static final long COL_EMU = 609600L;
    private static final long ROW_EMU = 190500L;

    // a non-negative EMU length, 0 for anything else
    private static long emu(String v) {
        if (v == null) {
            return 0;
        }
        try {
            long n = Long.parseLong(v.trim());
            return n < 0 ? 0 : n;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    // the relation of the SVG original a blip's extension list names, null for none
    static String svgEmbed(String raw) {
        int at = raw.indexOf("svgBlip");
        int id = at < 0 ? -1 : raw.indexOf("embed=\"", at);
        int end = id < 0 ? -1 : raw.indexOf('"', id + 7);
        if (end < 0 || raw.indexOf('>', at) < id) {
            return null;
        }
        return raw.substring(id + 7, end);
    }

    // the a: children of a blip, its image effects, as written; its extension list (which
    // names namespaces of its own) left out, and null when there are none or a child has
    // another prefix this part could not declare
    static String blipEffects(String raw) {
        int open = raw.indexOf('>');
        int close = raw.lastIndexOf("</");
        if (open < 0 || raw.charAt(open - 1) == '/' || close <= open) {
            return null;
        }
        String in = raw.substring(open + 1, close);
        int ext = in.indexOf("<a:extLst");
        if (ext >= 0) {
            int end = in.indexOf("</a:extLst>", ext);
            int self = in.indexOf("/>", ext);
            if (end < 0 && (self < 0 || in.indexOf('>', ext) != self + 1)) {
                return null;
            }
            in = in.substring(0, ext) + (end >= 0 ? in.substring(end + 11) : in.substring(self + 2));
        }
        for (int i = in.indexOf('<'); i >= 0; i = in.indexOf('<', i + 1)) {
            int n = i + 1 < in.length() && in.charAt(i + 1) == '/' ? i + 2 : i + 1;
            if (!in.startsWith("a:", n)) {
                return null;
            }
        }
        in = in.trim();
        return in.length() == 0 ? null : in;
    }

    private static int cellIndex(String text, int max) {
        try {
            int v = Integer.parseInt(text.trim());
            return v >= 0 && v <= max ? v : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /// A chart part, read by the reader the PPTX reader shares (`ChartXml.read`). The kind is
    /// that of the first plot in it; a kind there is no `SheetChart` type for leaves the
    /// chart out.
    private static ChartPart readChart(XmlScanner x) throws IOException {
        String raw = x.rawElement();
        ChartXml.Space space = ChartXml.read(raw.getBytes("UTF-8"));
        if (space == null) {
            return null;
        }
        ChartPart part = new ChartPart();
        List<String> plots = space.getPlots();
        if (!plots.isEmpty()) {
            String first = plots.get(0);
            if ("barChart".equals(first)) {
                part.type = space.isHorizontal() ? SheetChart.BAR : SheetChart.COLUMN;
            } else if ("lineChart".equals(first)) {
                part.type = SheetChart.LINE;
            } else if ("pieChart".equals(first)) {
                part.type = SheetChart.PIE;
            } else if ("scatterChart".equals(first)) {
                part.type = SheetChart.SCATTER;
            } else if ("areaChart".equals(first)) {
                part.type = SheetChart.AREA;
            } else if ("bubbleChart".equals(first)) {
                part.type = SheetChart.BUBBLE;
            } else if ("radarChart".equals(first)) {
                part.type = SheetChart.RADAR;
            } else {
                return null;
            }
            // a line plot after a column plot is a combo chart; other mixes keep the first
            if (part.type == SheetChart.COLUMN && plots.subList(1, plots.size()).contains("lineChart")) {
                part.type = SheetChart.COMBO;
                part.secondaryAxis = space.isSecondary();
            }
        }
        if (space.hasExtension(XlsxWriter.HISTOGRAM_EXT) || space.isBinned()) {
            part.type = SheetChart.HISTOGRAM;
        }
        String g = space.getGrouping();
        part.grouping = "stacked".equals(g) ? SheetChart.STACKED
                : "percentStacked".equals(g) ? SheetChart.PERCENT_STACKED : SheetChart.STANDARD;
        String t = space.getTrendType();
        part.trendline = "linear".equals(t) ? SheetChart.TREND_LINEAR : "exp".equals(t)
                ? SheetChart.TREND_EXPONENTIAL : "movingAvg".equals(t) ? SheetChart.TREND_MOVING_AVERAGE
                : part.trendline;
        if (space.getTrendPeriod() >= 2) {
            part.trendPeriod = space.getTrendPeriod();
        }
        part.legend = space.isLegend();
        part.labels = space.isValues();
        part.title = space.getTitle();
        ArrayList<int[]> data = new ArrayList<int[]>();
        boolean oneSheet = true;
        for (String f : space.getDataFormulas()) {
            int[] r = chartRange(f);
            if (r == null) {
                return null;
            }
            String on = sheetOf(f);
            if (data.isEmpty()) {
                part.dataSheet = on;
            } else {
                oneSheet &= on == null ? part.dataSheet == null : on.equalsIgnoreCase(part.dataSheet);
            }
            data.add(r);
            if (on == null ? part.dataSheet == null : on.equalsIgnoreCase(part.dataSheet)) {
                part.block = grow(part.block, r);
            }
        }
        // a series name may be a literal or a defined name rather than a cell; it names no
        // data, so the chart keeps its place in the model
        for (String f : space.getNameFormulas()) {
            int[] r = chartRange(f);
            if (r != null && (sheetOf(f) == null ? part.dataSheet == null : sheetOf(f).equalsIgnoreCase(part.dataSheet))) {
                part.block = grow(part.block, r);
            }
        }
        if (part.type != SheetChart.HISTOGRAM && !(oneSheet && laidOutAsWritten(data, part, raw))
                && raw.indexOf(" r:") < 0) {
            // (one that names other parts, a picture it is filled with, cannot go without them)
            part.source = raw;
        }
        return part;
    }

    // where the text of the next formula of a chart part starts and ends, whatever prefix its
    // element has and whatever else is in its tag; null when there is no other
    static int[] formulaText(String xml, int from) {
        for (int lt = xml.indexOf('<', from); lt >= 0; lt = xml.indexOf('<', lt + 1)) {
            int end = lt + 1;
            while (end < xml.length() && "<>/ \t\r\n".indexOf(xml.charAt(end)) < 0) {
                end++;
            }
            if (end < lt + 2 || xml.charAt(end - 1) != 'f' || end > lt + 2 && xml.charAt(end - 2) != ':') {
                continue;
            }
            int open = xml.indexOf('>', end);
            int close = open < 0 ? -1 : xml.indexOf('<', open);
            if (close < 0) {
                break;
            }
            if (xml.charAt(open - 1) != '/') {
                return new int[] {open + 1, close};
            }
        }
        return null; //NOPMD ReturnEmptyCollectionRatherThanNull - no formula is not an empty one
    }

    // the chart with its block where the first series left in the part it is kept as is; null
    // when none is left
    static SheetChart chartOfSource(SheetChart c) {
        int[] block = null;
        String on = null;
        String s = c.xlsxSource;
        for (int[] at = formulaText(s, 0); at != null; at = formulaText(s, at[1])) {
            String f = unescapeXml(s.substring(at[0], at[1]));
            int[] r = f.indexOf('!') < 0 ? null : chartRange(f);
            if (r != null && (on == null || on.equalsIgnoreCase(sheetOf(f)))) {
                on = sheetOf(f);
                block = grow(block, r);
            }
        }
        return block == null ? null
                : c.sourced(c.withDataSheet(on).withData(block[0], block[1], block[2], block[3]), s);
    }

    // Whether the series read what `XlsxWriter.plot` would give this block, which is all a chart
    // here says of its data: columns over the same rows, the first of them the categories of
    // each, the others the series in their order. Anything else is another chart once rewritten.
    private static boolean laidOutAsWritten(List<int[]> data, ChartPart part, String raw) {
        if (part.block == null) {
            return true;
        }
        int first = part.block[1];
        int last = part.block[3];
        boolean bubble = part.type == SheetChart.BUBBLE;
        boolean categories = last > first;
        if (categories && raw.indexOf("cat>") < 0 && raw.indexOf("xVal>") < 0) {
            return false;
        }
        int i = 0;
        for (int col = categories ? first + 1 : first; col <= last; col += bubble ? 2 : 1) {
            int[] expected = {categories ? first : -1, col, bubble ? Math.min(col + 1, last) : -1};
            for (int c : expected) {
                if (c < 0) {
                    continue;
                }
                int[] r = i < data.size() ? data.get(i) : null;
                i++;
                if (r == null || r[1] != c || r[3] != c || r[0] != data.get(0)[0] || r[2] != data.get(0)[2]) {
                    return false;
                }
            }
        }
        return i == data.size();
    }

    private static int[] grow(int[] b, int[] r) {
        return b == null ? r : new int[] {Math.min(b[0], r[0]), Math.min(b[1], r[1]),
            Math.max(b[2], r[2]), Math.max(b[3], r[3])};
    }

    // the worksheet's extension list, read for its x14 sparkline groups; the rest of it is
    // left out. A sparkline whose formula is not one block is left out.
    private static void readSparklines(Sheet sheet, XmlScanner x) throws IOException {
        List<SheetSparkline> out = new ArrayList<SheetSparkline>();
        int depth = 1;
        int type = SheetSparkline.LINE;
        boolean markers = false;
        int color = 0x376092;
        String f = null;
        String at = null;
        while (depth > 0) {
            int e = x.next();
            if (e == XmlScanner.EOF) {
                break;
            }
            if (e == XmlScanner.END) {
                depth--;
                continue;
            }
            if (e != XmlScanner.START) {
                continue;
            }
            String tag = x.name;
            if ("sparklineGroup".equals(tag)) {
                String t = x.attr("type");
                type = "column".equals(t) ? SheetSparkline.COLUMN
                        : "stacked".equals(t) ? SheetSparkline.WIN_LOSS : SheetSparkline.LINE;
                markers = x.boolAttr("markers");
                color = 0x376092;
                depth++;
            } else if ("colorSeries".equals(tag)) {
                String rgb = x.attr("rgb");
                if (rgb != null && rgb.length() >= 6) {
                    try {
                        color = Integer.parseInt(rgb.substring(rgb.length() - 6), 16);
                    } catch (NumberFormatException ex) {
                        // a theme colour, or nonsense: keeps the default
                    }
                }
                depth++;
            } else if ("f".equals(tag)) {
                f = x.elementText();
            } else if ("sqref".equals(tag)) {
                at = x.elementText();
            } else if ("sparkline".equals(tag)) {
                f = null;
                at = null;
                depth++;
            } else {
                depth++;
            }
            if (f != null && at != null) {
                SheetSparkline p = sparkline(type, f, at);
                if (p != null) {
                    out.add(p.withColor(color).withMarkers(markers));
                }
                f = null;
                at = null;
            }
        }
        if (!out.isEmpty()) {
            sheet.loadSparklines(out);
        }
    }

    // a formula names its own sheet by name; once the sheet has its name, those are the sheet's
    // own values, which move with its rows
    private static void ownData(Sheet sheet) {
        List<SheetSparkline> list = sheet.getSparklines();
        boolean changed = false;
        for (int i = 0; i < list.size(); i++) {
            SheetSparkline p = list.get(i);
            if (sheet.getName().equalsIgnoreCase(p.getDataSheet())) {
                list.set(i, p.withDataSheet(null));
                changed = true;
            }
        }
        if (changed) {
            sheet.loadSparklines(list);
        }
        sheet.ownChartData();
    }

    private static SheetSparkline sparkline(int type, String f, String at) {
        int[] data = chartRange(f);
        int[] cell = range(at.trim());
        if (data == null || cell == null || cell[0] < 0 || cell[1] < 0) {
            return null;
        }
        SheetSparkline p = new SheetSparkline(type, cell[0], cell[1], data[0], data[1], data[2], data[3]);
        String name = sheetOf(f);
        return name == null ? p : p.withDataSheet(name);
    }

    // the sheet `'Sheet name'!$A$2` names, null for none
    private static String sheetOf(String f) {
        int bang = f.lastIndexOf('!');
        if (bang <= 0) {
            return null;
        }
        String name = f.substring(0, bang).trim();
        if (name.length() > 1 && name.charAt(0) == '\'' && name.charAt(name.length() - 1) == '\'') {
            return name.substring(1, name.length() - 1).replace("''", "'");
        }
        return name;
    }

    /// `'Sheet name'!$A$2:$A$5` as the block it names; null for anything else.
    private static int[] chartRange(String f) {
        String text = f.trim();
        int bang = text.lastIndexOf('!');
        if (bang >= 0) {
            text = text.substring(bang + 1);
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c != '$') {
                sb.append(c);
            }
        }
        int[] r = range(sb.toString());
        if (r == null || r[0] < 0 || r[1] < 0 || r[0] > r[2] || r[1] > r[3] || r[2] > Node.MAX_ROW
                || r[3] > Node.MAX_COL) {
            return null;
        }
        return r;
    }

    /// A plain `<f>` in the file is already an answer to whether the formula spreads: it does
    /// not, it is implicitly intersected. Recording that keeps a save from evaluating every
    /// formula of the file to ask again, which on whole column arrays such as
    /// `MATCH(B:B,B:B,0)` was minutes of work for one save.
    private static void fileSaysScalar(Cell c) {
        c.spreads = false;
        c.spreadsKnown = true;
    }
}
