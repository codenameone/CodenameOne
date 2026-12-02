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
package com.codename1.impl.office;

import com.codename1.spreadsheet.DataValidation;
import com.codename1.spreadsheet.Workbook;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Moved rows and columns, and removed sheets, as the writer marks them for the carry and the
/// carry follows them: addresses and anchors move linearly or go, and no mark reaches a file.
class XlsxCarryMovesTest {
    private static final String X14_DV = "<extLst><ext uri=\"{CCE6A557-97BC-4b89-ADB6-D9C93CAAB3DF}\" "
            + "xmlns:x14=\"http://schemas.microsoft.com/office/spreadsheetml/2009/9/main\">"
            + "<x14:dataValidations xmlns:xm=\"http://schemas.microsoft.com/office/excel/2006/main\" count=\"1\">"
            + "<x14:dataValidation type=\"list\"><x14:formula1><xm:f>Lists!$A$1:$A$3</xm:f></x14:formula1>"
            + "<xm:sqref>C3:C5</xm:sqref></x14:dataValidation></x14:dataValidations></ext></extLst>";

    private static Map<String, String> parts(byte[] file) throws IOException {
        Map<String, String> m = new HashMap<String, String>();
        ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(file));
        ZipEntry e = in.getNextEntry();
        while (e != null) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n = in.read(buf);
            while (n > 0) {
                b.write(buf, 0, n);
                n = in.read(buf);
            }
            m.put(e.getName(), new String(b.toByteArray(), "UTF-8"));
            e = in.getNextEntry();
        }
        return m;
    }

    private static byte[] zip(Map<String, String> p) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        ZipOutputStream z = new ZipOutputStream(b);
        for (Map.Entry<String, String> e : p.entrySet()) {
            z.putNextEntry(new ZipEntry(e.getKey()));
            z.write(e.getValue().getBytes("UTF-8"));
            z.closeEntry();
        }
        z.close();
        return b.toByteArray();
    }

    // a two sheet workbook whose first sheet has a main validation and an x14 one
    private static byte[] source() throws IOException {
        Workbook w = new Workbook();
        w.addSheet("Data").addDataValidation(DataValidation.list(1, 1, 3, 1, "\"a,b\""));
        w.addSheet("Lists");
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        w.write(o, Workbook.Format.XLSX);
        Map<String, String> p = parts(o.toByteArray());
        String s = p.get("xl/worksheets/sheet1.xml");
        p.put("xl/worksheets/sheet1.xml", s.substring(0, s.lastIndexOf("</worksheet>")) + X14_DV + "</worksheet>");
        return zip(p);
    }

    private static Workbook read(byte[] b) throws IOException {
        return Workbook.read(new ByteArrayInputStream(b), Workbook.Format.XLSX);
    }

    private static byte[] forCarry(Workbook w) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        w.writeForCarry(o);
        return o.toByteArray();
    }

    @Test
    void insertedRowMovesMainAndX14ValidationsAndLeavesNoMark() throws IOException {
        byte[] src = source();
        Workbook w = read(src);
        w.getSheet(0).insertRows(0, 1);
        byte[] saved = PackagePassthrough.carry(src, forCarry(w), new HashSet<String>());
        String sheet = parts(saved).get("xl/worksheets/sheet1.xml");
        assertFalse(sheet.indexOf("cn1-ext") >= 0, sheet);
        assertTrue(sheet.indexOf("<xm:sqref>C4:C6</xm:sqref>") >= 0, sheet);
        assertFalse(sheet.indexOf("C3:C5") >= 0, sheet);
        assertTrue(sheet.indexOf("Lists!$A$1:$A$3") >= 0, sheet);
        Workbook again = read(saved);
        assertEquals(1, again.getSheet(0).getDataValidations().size());
        assertEquals(DataValidation.list(2, 1, 4, 1, "\"a,b\""), again.getSheet(0).getDataValidations().get(0));
    }

    @Test
    void removedRowsThroughAnAddressDropIt() throws IOException {
        byte[] src = source();
        Workbook w = read(src);
        w.getSheet(0).removeRows(4, 1);
        String sheet = parts(PackagePassthrough.carry(src, forCarry(w), new HashSet<String>()))
                .get("xl/worksheets/sheet1.xml");
        assertFalse(sheet.indexOf("x14:dataValidation") >= 0, sheet);
    }

    @Test
    void removedSheetMarksTheOthersElsewhere() throws IOException {
        Workbook w = read(source());
        Workbook copy = read(source());
        copy.removeSheet(1);
        assertTrue(parts(forCarry(copy)).get("xl/worksheets/sheet1.xml").indexOf("<!--cn1-ext elsewhere-->") >= 0);
        assertFalse(parts(forCarry(w)).get("xl/worksheets/sheet1.xml").indexOf("cn1-ext") >= 0);
        copy = read(source());
        copy.moveSheet(1, 0);
        assertTrue(parts(forCarry(copy)).get("xl/worksheets/sheet2.xml").indexOf("<!--cn1-ext elsewhere-->") >= 0);
        // the x14 validation names Lists, which is gone
        copy = read(source());
        byte[] src = source();
        copy.removeSheet(1);
        String sheet = parts(PackagePassthrough.carry(src, forCarry(copy), new HashSet<String>()))
                .get("xl/worksheets/sheet1.xml");
        assertFalse(sheet.indexOf("Lists!") >= 0, sheet);
    }

    @Test
    void plainWriteCarriesNoMark() throws IOException {
        Workbook w = read(source());
        w.getSheet(0).insertRows(0, 1);
        w.removeSheet(1);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        w.write(o, Workbook.Format.XLSX);
        for (Map.Entry<String, String> e : parts(o.toByteArray()).entrySet()) {
            assertFalse(e.getValue().indexOf("cn1-ext") >= 0, e.getKey());
        }
    }

    @Test
    void anchorsFollowLinearMovesOnly() {
        String a = "<xdr:twoCellAnchor><xdr:from><xdr:col>1</xdr:col><xdr:colOff>5</xdr:colOff><xdr:row>2</xdr:row>"
                + "</xdr:from><xdr:to><xdr:col>3</xdr:col><xdr:row>6</xdr:row></xdr:to></xdr:twoCellAnchor>";
        String r = PackagePassthrough.shiftedAnchors(a, new int[][] {{1, 0, 2}, {0, 2, 1}});
        assertNotNull(r);
        assertTrue(r.indexOf("<xdr:row>4</xdr:row>") > 0 && r.indexOf("<xdr:row>8</xdr:row>") > 0, r);
        assertTrue(r.indexOf("<xdr:col>1</xdr:col>") > 0 && r.indexOf("<xdr:col>4</xdr:col>") > 0, r);
        assertTrue(r.indexOf("<xdr:colOff>5</xdr:colOff>") > 0, r);
        assertNull(PackagePassthrough.shiftedAnchors(a, new int[][] {{1, 2, -1}}));
        assertNotNull(PackagePassthrough.shiftedAnchors(a, new int[][] {{1, 3, -1}}));
        assertNull(PackagePassthrough.shiftedAnchors(a.replace("<xdr:twoCellAnchor>",
                "<xdr:twoCellAnchor editAs=\"oneCell\">"), new int[][] {{1, 4, 1}}));
    }

    @Test
    void refsFollowOrGo() {
        String ext = "<ext><xm:f>$A$1:A4</xm:f><xm:sqref>B2 D5:E6</xm:sqref></ext>";
        assertEquals("<ext><xm:f>$A$2:A5</xm:f><xm:sqref>B3 D6:E7</xm:sqref></ext>",
                PackagePassthrough.shiftedRefs(ext, new int[][] {{1, 0, 1}}, null));
        assertEquals("<ext><xm:f>'S''1'!A2 Other!A1</xm:f></ext>", PackagePassthrough.shiftedRefs(
                "<ext><xm:f>'S''1'!A1 Other!A1</xm:f></ext>", new int[][] {{1, 0, 1}}, "S'1"));
        assertNull(PackagePassthrough.shiftedRefs("<ext><xm:f>SUM(A1)</xm:f></ext>", new int[][] {{1, 0, 1}}, null));
        assertNull(PackagePassthrough.shiftedRefs(ext, new int[][] {{1, 1, -1}}, null));
    }
}
