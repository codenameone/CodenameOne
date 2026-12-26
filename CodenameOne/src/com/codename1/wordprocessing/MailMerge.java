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
package com.codename1.wordprocessing;

import com.codename1.l10n.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/// Fields and mail merge over a document: updating fields, and merging a data source -- comma
/// separated text or the cells of a sheet, header row first -- into the `MERGEFIELD`,
/// `ADDRESSBLOCK` and `GREETINGLINE` fields of a template, previewing one record, or finishing
/// into one document per record or a combined one. Envelopes and labels are documents built from
/// the same records. Fields are visited in the paragraphs of the body.
public final class MailMerge {
    private static final char OPEN_QUOTE = (char) 0xab;
    private static final char CLOSE_QUOTE = (char) 0xbb;
    private static final char BACKSLASH = (char) 92;
    private static final String MERGEFIELD = "MERGEFIELD";
    private static final String ADDRESSBLOCK = "ADDRESSBLOCK";
    private static final String GREETINGLINE = "GREETINGLINE";
    private static final String SKIPIF = "SKIPIF";

    private final String[] header;
    private final List<String[]> records;

    /// Rewrites one field.
    public interface FieldMapper {
        /// Answers what a field becomes.
        ///
        /// #### Parameters
        ///
        /// - `field`: the field
        ///
        /// #### Returns
        ///
        /// null to keep it, a `Field` to replace it, or a `String` to put plain text in its place
        Object map(Field field);
    }

    /// Creates a data source.
    ///
    /// #### Parameters
    ///
    /// - `rows`: the header row followed by one row per record
    public MailMerge(List<String[]> rows) {
        if (rows == null || rows.isEmpty()) {
            header = new String[0];
            records = new ArrayList<String[]>();
        } else {
            String[] h = rows.get(0);
            header = new String[h.length];
            System.arraycopy(h, 0, header, 0, h.length);
            records = new ArrayList<String[]>(rows.subList(1, rows.size()));
        }
    }

    /// A data source read from comma separated text, with quoted cells and doubled quotes.
    ///
    /// #### Parameters
    ///
    /// - `csv`: the text, header row first
    ///
    /// #### Returns
    ///
    /// the source
    public static MailMerge fromCsv(String csv) {
        return new MailMerge(parseCsv(csv));
    }

    /// Parses comma separated text into rows; blank lines are skipped.
    ///
    /// #### Parameters
    ///
    /// - `csv`: the text
    ///
    /// #### Returns
    ///
    /// the rows
    public static List<String[]> parseCsv(String csv) {
        List<String[]> rows = new ArrayList<String[]>();
        List<String> row = new ArrayList<String>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        int n = csv == null ? 0 : csv.length();
        for (int i = 0; i < n; i++) {
            char c = csv.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < n && csv.charAt(i + 1) == '"') {
                    cell.append('"');
                    i++;
                } else if (c == '"') {
                    quoted = false;
                } else {
                    cell.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',') {
                row.add(cell.toString().trim());
                cell.setLength(0);
            } else if (c == '\n' || c == '\r') {
                endRow(rows, row, cell);
                row = new ArrayList<String>();
            } else {
                cell.append(c);
            }
        }
        endRow(rows, row, cell);
        return rows;
    }

    private static void endRow(List<String[]> rows, List<String> row, StringBuilder cell) {
        String last = cell.toString().trim();
        cell.setLength(0);
        if (row.isEmpty() && last.length() == 0) {
            return;
        }
        row.add(last);
        rows.add(row.toArray(new String[row.size()]));
    }

    /// The column names.
    ///
    /// #### Returns
    ///
    /// a copy of the header row
    public String[] getHeader() {
        String[] out = new String[header.length];
        System.arraycopy(header, 0, out, 0, header.length);
        return out;
    }

    /// How many records the source has.
    ///
    /// #### Returns
    ///
    /// the count
    public int size() {
        return records.size();
    }

    /// Changes one cell of a record.
    ///
    /// #### Parameters
    ///
    /// - `index`: the record
    ///
    /// - `column`: the column name
    ///
    /// - `value`: the new value
    ///
    /// #### Returns
    ///
    /// false when there is no such record or column
    public boolean set(int index, String column, String value) {
        int c = column(column);
        if (index < 0 || index >= records.size() || c < 0) {
            return false;
        }
        String[] r = records.get(index);
        String[] w = new String[Math.max(r.length, header.length)];
        System.arraycopy(r, 0, w, 0, r.length);
        w[c] = value;
        records.set(index, w);
        return true;
    }

    /// Renames a column, so that a template's field name matches the source.
    ///
    /// #### Parameters
    ///
    /// - `column`: the existing column
    ///
    /// - `name`: the name the template uses
    ///
    /// #### Returns
    ///
    /// false when there is no such column
    public boolean match(String column, String name) {
        int c = column(column);
        if (c < 0) {
            return false;
        }
        header[c] = name.trim();
        return true;
    }

    /// The index of a column, compared without regard to case.
    ///
    /// #### Parameters
    ///
    /// - `name`: the column name
    ///
    /// #### Returns
    ///
    /// the index, or -1
    public int column(String name) {
        String n = name == null ? "" : name.trim();
        for (int i = 0; i < header.length; i++) {
            if (header[i].equalsIgnoreCase(n)) {
                return i;
            }
        }
        return -1;
    }

    /// One value of a record.
    ///
    /// #### Parameters
    ///
    /// - `index`: the record
    ///
    /// - `name`: the column
    ///
    /// #### Returns
    ///
    /// the value, or the empty string
    public String value(int index, String name) {
        int c = column(name);
        if (c < 0 || index < 0 || index >= records.size()) {
            return "";
        }
        String[] r = records.get(index);
        return c < r.length && r[c] != null ? r[c] : "";
    }

    /// The first record one of whose cells contains a text, searching after a record and wrapping.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text, compared without regard to case
    ///
    /// - `after`: the record to search after, or -1
    ///
    /// #### Returns
    ///
    /// the record, or -1
    public int find(String text, int after) {
        int n = records.size();
        for (int k = 1; k <= n; k++) {
            int i = ((after + k) % n + n) % n;
            String[] r = records.get(i);
            for (String cell : r) {
                if (contains(cell, text)) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static boolean contains(String s, String text) {
        if (s == null || text == null) {
            return false;
        }
        for (int i = 0; i + text.length() <= s.length(); i++) {
            if (s.regionMatches(true, i, text, 0, text.length())) {
                return true;
            }
        }
        return false;
    }

    /// A merge field for a column, showing the column's name in chevrons until a record is merged.
    ///
    /// #### Parameters
    ///
    /// - `name`: the column
    ///
    /// #### Returns
    ///
    /// the field
    public static Field mergeField(String name) {
        return new Field(MERGEFIELD + " " + quote(name), placeholder(name), false);
    }

    /// An address block field: the name, company and address columns of a record on one line.
    ///
    /// #### Returns
    ///
    /// the field
    public static Field addressBlock() {
        return new Field(ADDRESSBLOCK, placeholder("AddressBlock"), false);
    }

    /// A greeting line field.
    ///
    /// #### Parameters
    ///
    /// - `greeting`: the salutation, such as `Dear`
    ///
    /// #### Returns
    ///
    /// the field
    public static Field greetingLine(String greeting) {
        return new Field(GREETINGLINE + " " + BACKSLASH + "l \"" + greeting + "\"", placeholder("GreetingLine"), false);
    }

    /// A rule that skips every record whose column equals a value.
    ///
    /// #### Parameters
    ///
    /// - `name`: the column
    ///
    /// - `value`: the value
    ///
    /// #### Returns
    ///
    /// the field
    public static Field skipIf(String name, String value) {
        return new Field(SKIPIF + " " + quote(name) + " = \"" + value + "\"", "", false);
    }

    private static String quote(String name) {
        return name.indexOf(' ') >= 0 ? "\"" + name + "\"" : name;
    }

    private static String placeholder(String name) {
        return OPEN_QUOTE + name + CLOSE_QUOTE;
    }

    /// Whether a field takes part in a merge.
    ///
    /// #### Parameters
    ///
    /// - `f`: the field
    ///
    /// #### Returns
    ///
    /// true for merge fields, address blocks, greeting lines and rules
    public static boolean isMergeField(Field f) {
        String t = f.type();
        return MERGEFIELD.equals(t) || ADDRESSBLOCK.equals(t) || GREETINGLINE.equals(t) || SKIPIF.equals(t);
    }

    /// The column a merge field or rule names.
    ///
    /// #### Parameters
    ///
    /// - `f`: the field
    ///
    /// #### Returns
    ///
    /// the column name
    public static String fieldName(Field f) {
        return DocumentReferences.argument(f);
    }

    private String address(int index) {
        StringBuilder b = new StringBuilder(name(index));
        String[] parts = {"Company", "Address", "Address 1", "Address 2", "City", "State", "Postal Code", "Zip",
            "Country"};
        for (String part : parts) {
            String v = value(index, part);
            if (v.length() > 0) {
                if (b.length() > 0) {
                    b.append(", ");
                }
                b.append(v);
            }
        }
        return b.toString();
    }

    private String name(int index) {
        String n = value(index, "Name");
        if (n.length() > 0) {
            return n;
        }
        String first = value(index, "First Name");
        String last = value(index, "Last Name");
        return first.length() > 0 && last.length() > 0 ? first + " " + last : first + last;
    }

    /// The text a merge field shows for a record.
    ///
    /// #### Parameters
    ///
    /// - `f`: the field
    ///
    /// - `index`: the record
    ///
    /// #### Returns
    ///
    /// the text
    public String resultFor(Field f, int index) {
        String t = f.type();
        if (ADDRESSBLOCK.equals(t)) {
            return address(index);
        }
        if (GREETINGLINE.equals(t)) {
            String g = DocumentReferences.switchValue(f, 'l');
            String n = name(index);
            return (g == null ? "Dear" : g) + " " + (n.length() > 0 ? n : "Sir or Madam") + ",";
        }
        if (SKIPIF.equals(t)) {
            return "";
        }
        return value(index, fieldName(f));
    }

    /// Whether a template's rules skip a record.
    ///
    /// #### Parameters
    ///
    /// - `template`: the template
    ///
    /// - `index`: the record
    ///
    /// #### Returns
    ///
    /// true when a `SKIPIF` rule matches it
    public boolean skipped(Document template, final int index) {
        final boolean[] skip = new boolean[1];
        mapFields(template, new FieldMapper() {
            @Override
            public Object map(Field f) {
                if (SKIPIF.equals(f.type()) && rule(f, index)) {
                    skip[0] = true;
                }
                return null;
            }
        });
        return skip[0];
    }

    private boolean rule(Field f, int index) {
        String rest = f.instruction.substring(SKIPIF.length());
        int eq = rest.indexOf('=');
        if (eq < 0) {
            return false;
        }
        String v = rest.substring(eq + 1).trim();
        if (v.length() >= 2 && v.charAt(0) == '"' && v.charAt(v.length() - 1) == '"') {
            v = v.substring(1, v.length() - 1);
        }
        boolean not = eq > 0 && rest.charAt(eq - 1) == '>';
        return value(index, fieldName(f)).equalsIgnoreCase(v) != not;
    }

    /// The template with every merge field showing a record, or its placeholder for -1.
    ///
    /// #### Parameters
    ///
    /// - `template`: the template
    ///
    /// - `index`: the record, or -1 for the placeholders
    ///
    /// #### Returns
    ///
    /// the previewed document, its fields kept
    public Document preview(Document template, final int index) {
        return mapFields(template, new FieldMapper() {
            @Override
            public Object map(Field f) {
                String t = f.type();
                if (!isMergeField(f) || SKIPIF.equals(t)) {
                    return null;
                }
                if (index >= 0) {
                    return f.withResult(resultFor(f, index));
                }
                String name = MERGEFIELD.equals(t) ? fieldName(f)
                        : ADDRESSBLOCK.equals(t) ? "AddressBlock" : "GreetingLine";
                return f.withResult(placeholder(name));
            }
        });
    }

    /// The merge field names a template uses that the source has no column for.
    ///
    /// #### Parameters
    ///
    /// - `template`: the template
    ///
    /// #### Returns
    ///
    /// the missing names, each once
    public List<String> missingFields(Document template) {
        final List<String> out = new ArrayList<String>();
        mapFields(template, new FieldMapper() {
            @Override
            public Object map(Field f) {
                if (MERGEFIELD.equals(f.type()) || SKIPIF.equals(f.type())) {
                    String n = fieldName(f);
                    if (column(n) < 0 && !out.contains(n)) {
                        out.add(n);
                    }
                }
                return null;
            }
        });
        return out;
    }

    /// Finishes the merge into one document per record the rules keep, fields replaced by text.
    ///
    /// #### Parameters
    ///
    /// - `template`: the template
    ///
    /// #### Returns
    ///
    /// the documents
    public List<Document> mergeEach(Document template) {
        List<Document> out = new ArrayList<Document>();
        for (int i = 0; i < records.size(); i++) {
            if (!skipped(template, i)) {
                out.add(unlinkMerge(preview(template, i)));
            }
        }
        return out;
    }

    /// Finishes the merge into one document, each kept record starting a new page.
    ///
    /// #### Parameters
    ///
    /// - `template`: the template
    ///
    /// #### Returns
    ///
    /// the combined document
    public Document mergeCombined(Document template) {
        List<Document> each = mergeEach(template);
        List<Block> blocks = new ArrayList<Block>();
        long next = template.nextId;
        for (int d = 0; d < each.size(); d++) {
            List<Block> part = each.get(d).blocks;
            for (int b = 0; b < part.size(); b++) {
                Block blk = part.get(b).withId("p" + next++);
                if (d > 0 && b == 0 && blk instanceof Paragraph) {
                    blk = ((Paragraph) blk).withPageBreak(true);
                }
                blocks.add(blk);
            }
        }
        if (blocks.isEmpty()) {
            blocks.add(new Paragraph("p" + next++, RichText.EMPTY));
        }
        return template.withBlocks(blocks).withNextId(next);
    }

    private static Document unlinkMerge(Document d) {
        return mapFields(d, new FieldMapper() {
            @Override
            public Object map(Field f) {
                return isMergeField(f) ? f.result : null;
            }
        });
    }

    /// An envelope: the return address top left and the recipient's address in the middle, on a
    /// size 10 envelope (9.5 by 4.125 inches).
    ///
    /// #### Parameters
    ///
    /// - `to`: the recipient's address, lines separated by newlines
    ///
    /// - `from`: the return address, or null
    ///
    /// #### Returns
    ///
    /// the document
    public static Document envelope(String to, String from) {
        List<Block> blocks = new ArrayList<Block>();
        int n = 1;
        if (from != null && from.length() > 0) {
            List<String> lines = lines(from);
            for (String line : lines) {
                blocks.add(new Paragraph("p" + n++, RichText.of(line)));
            }
        }
        for (int i = 0; i < 3; i++) {
            blocks.add(new Paragraph("p" + n++, RichText.EMPTY));
        }
        List<String> lines = lines(to == null ? "" : to);
        for (String line : lines) {
            blocks.add(new Paragraph("p" + n++, RichText.of(line)).withIndents(288, 0, 0));
        }
        return new Document(blocks, new PageSpec(684, 297, 27, 36, 27, 36), "Envelope", n);
    }

    /// A sheet of address labels in a grid, one cell per record.
    ///
    /// #### Parameters
    ///
    /// - `columns`: labels across the page
    ///
    /// #### Returns
    ///
    /// the document
    public Document labels(int columns) {
        int cols = Math.max(1, columns);
        int rows = Math.max(1, (records.size() + cols - 1) / cols);
        String[][] cells = new String[rows][cols];
        for (int i = 0; i < rows * cols; i++) {
            cells[i / cols][i % cols] = i < records.size() ? address(i) : "";
        }
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(Table.ofText("t1", cells));
        return new Document(blocks, PageSpec.LETTER, "Labels", 2);
    }

    private static List<String> lines(String s) {
        List<String> out = new ArrayList<String>();
        int start = 0;
        for (int i = 0; i <= s.length(); i++) {
            if (i == s.length() || s.charAt(i) == '\n') {
                out.add(s.substring(start, i).trim());
                start = i + 1;
            }
        }
        return out;
    }

    /// Updates every unlocked date, time, title, author and file name field. Page numbers are
    /// computed by the layout and are left as they are.
    ///
    /// #### Parameters
    ///
    /// - `d`: the document
    ///
    /// - `author`: the author's name, or null
    ///
    /// - `fileName`: the file name, or null
    ///
    /// - `now`: the time to stamp, in milliseconds
    ///
    /// #### Returns
    ///
    /// the updated document
    public static Document updateFields(final Document d, final String author, final String fileName,
            final long now) {
        return mapFields(d, new FieldMapper() {
            @Override
            public Object map(Field f) {
                if (f.locked) {
                    return null;
                }
                String t = f.type();
                String pattern = DocumentReferences.switchValue(f, '@');
                if ("DATE".equals(t) || "CREATEDATE".equals(t) || "SAVEDATE".equals(t)) {
                    return f.withResult(format(pattern == null ? "d MMMM yyyy" : pattern, now));
                }
                if ("TIME".equals(t)) {
                    return f.withResult(format(pattern == null ? "HH:mm" : pattern, now));
                }
                if ("TITLE".equals(t)) {
                    return f.withResult(d.title == null || d.title.length() == 0 ? "Untitled" : d.title);
                }
                if ("AUTHOR".equals(t)) {
                    return f.withResult(author == null ? "" : author);
                }
                if ("FILENAME".equals(t)) {
                    return f.withResult(fileName == null ? "" : fileName);
                }
                return null;
            }
        });
    }

    private static String format(String pattern, long now) {
        return new SimpleDateFormat(pattern).format(new Date(now));
    }

    /// Rewrites the fields of a text.
    ///
    /// #### Parameters
    ///
    /// - `text`: the text
    ///
    /// - `mapper`: what each field becomes
    ///
    /// #### Returns
    ///
    /// the text, the same instance when nothing changed
    public static RichText mapFields(RichText text, FieldMapper mapper) {
        if (!text.hasObjects()) {
            return text;
        }
        RichText.Builder b = new RichText.Builder();
        boolean changed = false;
        for (int i = 0; i < text.runCount(); i++) {
            Inline o = text.runObject(i);
            TextStyle st = text.runStyle(i);
            Object m = o instanceof Field ? mapper.map((Field) o) : null;
            if (m instanceof Field) {
                b.append((Field) m, st);
                changed = changed || !m.equals(o);
            } else if (m instanceof String) {
                b.append((String) m, st);
                changed = true;
            } else if (o != null) {
                b.append(o, st);
            } else {
                b.append(text.runText(i), st);
            }
        }
        return changed ? b.build() : text;
    }

    /// Rewrites the fields of every paragraph of a document's body.
    ///
    /// #### Parameters
    ///
    /// - `d`: the document
    ///
    /// - `mapper`: what each field becomes
    ///
    /// #### Returns
    ///
    /// the document, the same instance when nothing changed
    public static Document mapFields(Document d, FieldMapper mapper) {
        List<Block> out = null;
        for (int i = 0; i < d.blocks.size(); i++) {
            Block blk = d.blocks.get(i);
            if (blk instanceof Paragraph) {
                Paragraph p = (Paragraph) blk;
                RichText t = mapFields(p.text, mapper);
                if (t != p.text) { //NOPMD CompareObjectsWithEquals - mapFields answers the same instance when unchanged
                    if (out == null) {
                        out = new ArrayList<Block>(d.blocks);
                    }
                    out.set(i, p.withText(t));
                }
            }
        }
        return out == null ? d : d.withBlocks(out);
    }
}
