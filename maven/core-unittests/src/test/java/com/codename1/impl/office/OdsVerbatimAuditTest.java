/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.impl.office;

import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.Workbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The verbatim sheet carry of an OpenDocument spreadsheet, through the real pipeline: a file
/// is read, edited through the model, written, and carried the way the office app saves it.
/// Every source table holds a marker the model never reads, so a table that came back
/// verbatim says so; sheet `C` is never touched and must always come back.
class OdsVerbatimAuditTest {

    interface Edit {
        void apply(Workbook book);
    }

    private static byte[] source() throws IOException {
        Workbook b = new Workbook();
        Sheet a = b.addSheet("A");
        a.setValueAt(0, 0, Double.valueOf(1));
        a.setValueAt(1, 0, Double.valueOf(5));
        Sheet s = b.addSheet("B");
        s.setValueAt(0, 0, "=A!A1*2");
        s.setValueAt(1, 0, "=rate*3");
        Sheet c = b.addSheet("C");
        c.setValueAt(0, 0, Double.valueOf(7));
        b.setDefinedName("rate", "A!$A$1");
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        b.write(o, Workbook.Format.ODS);
        return mark(o.toByteArray());
    }

    /// The package with a foreign element at the head of every table, naming it.
    private static byte[] mark(byte[] ods) throws IOException {
        Map<String, byte[]> parts = unzip(ods);
        String c = new String(parts.get("content.xml"), StandardCharsets.UTF_8);
        StringBuilder r = new StringBuilder();
        int from = 0;
        String open = "<table:table ";
        for (int i = c.indexOf(open); i >= 0; i = c.indexOf(open, i + 1)) {
            int gt = c.indexOf('>', i);
            int n = c.indexOf("table:name=\"", i) + 12;
            String name = c.substring(n, c.indexOf('"', n));
            r.append(c, from, gt + 1).append("<cn1t:mark xmlns:cn1t=\"urn:cn1-test\" n=\"").append(name)
                    .append("\"/>");
            from = gt + 1;
        }
        r.append(c, from, c.length());
        parts.put("content.xml", r.toString().getBytes(StandardCharsets.UTF_8));
        return zip(parts);
    }

    private static String save(byte[] src, Edit edit) throws IOException {
        Workbook book = Workbook.read(new ByteArrayInputStream(src), Workbook.Format.ODS);
        if (edit != null) {
            edit.apply(book);
        }
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        book.write(o, Workbook.Format.ODS);
        Set<String> unedited = new HashSet<String>();
        for (int i = 0; i < book.getSheetCount(); i++) {
            if (book.getSheet(i).isUneditedSinceRead()) {
                unedited.add(book.getSheet(i).getName());
            }
        }
        byte[] saved = PackagePassthrough.carry(src, o.toByteArray(), unedited);
        return new String(unzip(saved).get("content.xml"), StandardCharsets.UTF_8);
    }

    private static Workbook reread(byte[] src, Edit edit) throws IOException {
        Workbook book = Workbook.read(new ByteArrayInputStream(src), Workbook.Format.ODS);
        edit.apply(book);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        book.write(o, Workbook.Format.ODS);
        Set<String> unedited = new HashSet<String>();
        for (int i = 0; i < book.getSheetCount(); i++) {
            if (book.getSheet(i).isUneditedSinceRead()) {
                unedited.add(book.getSheet(i).getName());
            }
        }
        byte[] saved = PackagePassthrough.carry(src, o.toByteArray(), unedited);
        return Workbook.read(new ByteArrayInputStream(saved), Workbook.Format.ODS);
    }

    /// The marker inside the table named `name` in `content`, or null when it is the model's.
    private static String markerOf(String content, String name) {
        int t = content.indexOf("<table:table table:name=\"" + name + "\"");
        if (t < 0) {
            t = content.indexOf("table:name=\"" + name + "\"");
        }
        assertTrue(t >= 0, "no table " + name);
        int end = content.indexOf("</table:table>", t);
        int m = content.indexOf("<cn1t:mark", t);
        if (m < 0 || m > end) {
            return null;
        }
        int n = content.indexOf("n=\"", m) + 3;
        return content.substring(n, content.indexOf('"', n));
    }

    private static void control(String content) {
        assertEquals("C", markerOf(content, "C"), content);
    }

    @Test
    void nothingEditedCarriesEverySheet() throws IOException {
        String c = save(source(), null);
        assertEquals("A", markerOf(c, "A"));
        assertEquals("B", markerOf(c, "B"));
        control(c);
    }

    @Test
    void swappedNamesNeverCarryTheOtherSheet() throws IOException {
        String c = save(source(), new Edit() {
            public void apply(Workbook b) {
                b.renameSheet(0, "X");
                b.renameSheet(1, "A");
                b.renameSheet(0, "B");
            }
        });
        String a = markerOf(c, "A");
        String b = markerOf(c, "B");
        // the sheet now named B was read as A, and the other way round: neither is the
        // source table of its new name
        assertEquals(null, a, c);
        assertEquals(null, b, c);
        control(c);
    }

    @Test
    void renamingAReferencedSheetDropsTheReferrer() throws IOException {
        String c = save(source(), new Edit() {
            public void apply(Workbook b) {
                b.renameSheet(0, "Z");
            }
        });
        assertEquals(null, markerOf(c, "B"), c);
        assertEquals(null, markerOf(c, "Z"), c);
        control(c);
    }

    @Test
    void deletingAReferencedSheetDropsTheReferrer() throws IOException {
        String c = save(source(), new Edit() {
            public void apply(Workbook b) {
                b.removeSheet(0);
            }
        });
        assertEquals(null, markerOf(c, "B"), c);
        control(c);
    }

    @Test
    void insertingAndMovingSheetsKeepsEachSheetItsOwn() throws IOException {
        String c = save(source(), new Edit() {
            public void apply(Workbook b) {
                b.addSheet("D");
                b.moveSheet(2, 0);
            }
        });
        assertEquals("A", markerOf(c, "A"), c);
        assertEquals("B", markerOf(c, "B"), c);
        assertTrue(c.indexOf("table:name=\"C\"") < c.indexOf("table:name=\"A\""), c);
        control(c);
    }

    @Test
    void anEditedNameDropsTheSheetThatUsesIt() throws IOException {
        byte[] src = source();
        Edit edit = new Edit() {
            public void apply(Workbook b) {
                b.setDefinedName("rate", "A!$A$2");
            }
        };
        String c = save(src, edit);
        assertEquals(null, markerOf(c, "B"), c);
        control(c);
        Workbook back = reread(src, edit);
        assertEquals(15.0, ((Number) back.getSheet("B").getValueAt(1, 0)).doubleValue(), 1e-9);
    }

    @Test
    void aNameRedefinedToTheSameValueKeepsTheNewDefinition() throws IOException {
        String c = save(source(), new Edit() {
            public void apply(Workbook b) {
                b.setDefinedName("rate", "A!$A$1:$A$1");
            }
        });
        control(c);
        int n = c.indexOf("table:name=\"rate\"");
        assertTrue(n > 0, c);
        String tag = c.substring(c.lastIndexOf('<', n), c.indexOf('>', n));
        assertTrue(tag.indexOf("$A$1:") > 0, tag);
    }

    @Test
    void aRecalculatedValueIsNeverLeftStale() throws IOException {
        byte[] src = source();
        Edit edit = new Edit() {
            public void apply(Workbook b) {
                b.getSheet("A").setValueAt(0, 0, Double.valueOf(10));
            }
        };
        String c = save(src, edit);
        assertEquals(null, markerOf(c, "A"), c);
        assertEquals(null, markerOf(c, "B"), c);
        control(c);
        Workbook back = reread(src, edit);
        assertEquals(20.0, ((Number) back.getSheet("B").getValueAt(0, 0)).doubleValue(), 1e-9);
        assertEquals(30.0, ((Number) back.getSheet("B").getValueAt(1, 0)).doubleValue(), 1e-9);
    }

    @Test
    void sheetPropertiesOutsideTheCellsCountAsEdits() throws IOException {
        Workbook book = Workbook.read(new ByteArrayInputStream(source()), Workbook.Format.ODS);
        Sheet c = book.getSheet("C");
        assertTrue(c.isUneditedSinceRead());
        c.setTabColor(0xff0000);
        assertFalse(c.isUneditedSinceRead());
        byte[] src = source();
        for (int k = 0; k < 9; k++) {
            Workbook b = Workbook.read(new ByteArrayInputStream(src), Workbook.Format.ODS);
            Sheet s = b.getSheet("C");
            switch (k) {
                case 0: s.setColumnWidth(0, 30); break;
                case 1: s.setRowHidden(0, true); break;
                case 2: s.setColumnHidden(0, true); break;
                case 3: s.setFrozenPanes(1, 1); break;
                case 4: s.setProtected(true); break;
                case 5: s.setRowHeight(0, 40); break;
                case 6: s.setRowOutlineLevel(0, 1); break;
                case 7: s.setValueAt(0, 0, Double.valueOf(8)); break;
                default: b.renameSheet(2, "C2"); b.renameSheet(2, "C"); break;
            }
            if (k < 8) {
                assertFalse(s.isUneditedSinceRead(), "edit " + k);
            } else {
                // renamed back: the same sheet under the same name, unedited
                assertTrue(s.isUneditedSinceRead(), "edit " + k);
            }
        }
    }

    @Test
    void databaseRangesTravelOnlyWithTheirUneditedSheets() {
        String src = "<office:document-content><office:automatic-styles></office:automatic-styles>"
                + "<office:body><office:spreadsheet><table:table table:name=\"A\"><table:table-row/></table:table>"
                + "<table:table table:name=\"B b\"><table:table-row/></table:table>"
                + "<table:database-ranges><table:database-range table:name=\"r1\""
                + " table:target-range-address=\"A.A1:A.B4\"/><table:database-range table:name=\"r2\""
                + " table:target-range-address=\"'B b'.A1:'B b'.C2\"/></table:database-ranges>"
                + "</office:spreadsheet></office:body></office:document-content>";
        // B is edited (its cells were rewritten): only A's range comes back
        String out = "<office:document-content><office:automatic-styles></office:automatic-styles>"
                + "<office:body><office:spreadsheet><table:table table:name=\"A\"><table:table-row/></table:table>"
                + "<table:table table:name=\"B b\"><table:table-row><table:table-cell/></table:table-row></table:table>"
                + "<table:named-expressions/></office:spreadsheet></office:body></office:document-content>";
        Set<String> a = new HashSet<String>();
        a.add("A");
        String r = PackagePassthrough.odsSheets(src, out, a, null);
        assertTrue(r.indexOf("<table:named-expressions/><table:database-ranges><table:database-range"
                + " table:name=\"r1\"") > 0, r);
        assertTrue(r.indexOf("\"r2\"") < 0, r);
        // the quoted sheet is matched by its name, so with both unedited both come back
        a.add("B b");
        r = PackagePassthrough.odsSheets(src, out.replace("<table:table-row><table:table-cell/></table:table-row>",
                "<table:table-row/>"), a, null);
        assertTrue(r.indexOf("\"r1\"") > 0 && r.indexOf("\"r2\"") > 0, r);
        // a renamed sheet is no longer the range's sheet: its range is dropped, never stale
        Set<String> renamed = new HashSet<String>();
        renamed.add("A2");
        r = PackagePassthrough.odsSheets(src, out.replace("table:name=\"A\"", "table:name=\"A2\""), renamed, null);
        assertTrue(r.indexOf("database-range") < 0, r);
    }

    @Test
    void anExternalLinksCachedSheetTravelsWithItsSource() {
        String linked = "<table:table table:name=\"'file:///x.ods'#S\" table:style-name=\"ta3\">"
                + "<table:table-source xlink:href=\"file:///x.ods\" table:table-name=\"S\"/>"
                + "<table:table-row><table:table-cell office:value=\"3\"/></table:table-row></table:table>";
        String src = "<office:document-content><office:automatic-styles><style:style style:name=\"ta3\""
                + " style:family=\"table\"/></office:automatic-styles>"
                + "<office:body><office:spreadsheet><table:table table:name=\"A\"><table:table-row/></table:table>"
                + linked + "</office:spreadsheet></office:body></office:document-content>";
        String out = "<office:document-content><office:automatic-styles></office:automatic-styles>"
                + "<office:body><office:spreadsheet><table:table table:name=\"A\"><table:table-row>"
                + "<table:table-cell/></table:table-row></table:table>"
                + "</office:spreadsheet></office:body></office:document-content>";
        Set<String> none = new HashSet<String>();
        none.add("Other");
        String r = PackagePassthrough.odsSheets(src, out, none, null);
        assertTrue(r.indexOf("</table:table><table:table table:name=\"'file:///x.ods'#S\""
                + " table:style-name=\"cn1sta3\"><table:table-source") > 0, r);
        assertTrue(r.indexOf("<style:style style:name=\"cn1sta3\"") > 0, r);
        // written once, even when the writer already holds a table of that name
        String twice = PackagePassthrough.odsSheets(src, r, none, null);
        assertEquals(r.indexOf("table-source"), twice.indexOf("table-source"));
        assertEquals(-1, twice.indexOf("table-source", twice.indexOf("table-source") + 20));
    }

    @Test
    void aSheetWhoseCommonStyleIsGoneStaysTheModels() {
        String src = "<office:document-content><office:automatic-styles><style:style style:name=\"ce1\""
                + " style:family=\"table-cell\" style:parent-style-name=\"Heading\"/></office:automatic-styles>"
                + "<office:body><office:spreadsheet><table:table table:name=\"A\"><table:table-row>"
                + "<table:table-cell table:style-name=\"ce1\"/></table:table-row></table:table><table:table"
                + " table:name=\"B\"><table:table-row><table:table-cell/></table:table-row></table:table>"
                + "</office:spreadsheet></office:body></office:document-content>";
        String out = "<office:document-content><office:automatic-styles></office:automatic-styles>"
                + "<office:body><office:spreadsheet><table:table table:name=\"A\"><table:table-row/></table:table>"
                + "<table:table table:name=\"B\"><table:table-row/></table:table>"
                + "</office:spreadsheet></office:body></office:document-content>";
        Set<String> both = new HashSet<String>();
        both.add("A");
        both.add("B");
        String r = PackagePassthrough.odsSheets(src, out, both, "<style:style style:name=\"Default\"/>");
        assertTrue(r.indexOf("<table:table table:name=\"A\"><table:table-row/>") > 0, r);
        assertTrue(r.indexOf("<table:table table:name=\"B\"><table:table-row><table:table-cell/>") > 0, r);
        String ok = PackagePassthrough.odsSheets(src, out, both, "<style:style style:name=\"Heading\"/>");
        assertTrue(ok.indexOf("style:parent-style-name=\"Heading\"") > 0, ok);
    }

    private static Map<String, byte[]> unzip(byte[] b) throws IOException {
        Map<String, byte[]> m = new LinkedHashMap<String, byte[]>();
        ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(b));
        for (ZipEntry e = z.getNextEntry(); e != null; e = z.getNextEntry()) {
            m.put(e.getName(), read(z));
        }
        return m;
    }

    private static byte[] read(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n = in.read(buf); n > 0; n = in.read(buf)) {
            o.write(buf, 0, n);
        }
        return o.toByteArray();
    }

    private static byte[] zip(Map<String, byte[]> parts) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(o);
        for (Map.Entry<String, byte[]> e : parts.entrySet()) {
            z.putNextEntry(new ZipEntry(e.getKey()));
            z.write(e.getValue());
            z.closeEntry();
        }
        z.close();
        return o.toByteArray();
    }
}
