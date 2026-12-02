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

import com.codename1.io.EncryptedFileException;
import com.codename1.junit.UITestBase;
import com.codename1.spreadsheet.Sheet;
import com.codename1.spreadsheet.Workbook;
import com.codename1.wordprocessing.Document;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Valid packages, and encrypted ones, that office applications open but the readers once
/// refused: each test is one root cause found in a corpus of real files, built by hand here.
class UnusualPackageReadingTest extends UITestBase {

    private static final String CT = "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
            + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument."
            + "spreadsheetml.sheet.main+xml\"/></Types>";
    private static final String ROOT_RELS = "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/"
            + "relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/"
            + "2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>";
    private static final String WORKBOOK = "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/"
            + "main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets>"
            + "<sheet name=\"S\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>";

    private static String bookRels(String kind, String target) {
        return "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/"
                + "relationships/" + kind + "\" Target=\"" + target + "\"/>"
                + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/"
                + "relationships/sharedStrings\" Target=\"sharedStrings.xml\"/></Relationships>";
    }

    private static String sheet(String rows) {
        return "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>"
                + rows + "</sheetData></worksheet>";
    }

    /// A ZIP written byte by byte: `{name, text, method}` triples, method 0 or 8. A null
    /// text is an entry with no data at all, whatever its method says.
    private static byte[] zip(String[] entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream central = new ByteArrayOutputStream();
        int count = 0;
        for (int i = 0; i < entries.length; i += 3) {
            byte[] name = entries[i].getBytes("UTF-8");
            byte[] plain = entries[i + 1] == null ? new byte[0] : entries[i + 1].getBytes("UTF-8");
            int method = Integer.parseInt(entries[i + 2]);
            byte[] data = plain;
            if (method == 8 && entries[i + 1] != null) {
                Deflater d = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
                d.setInput(plain);
                d.finish();
                byte[] buf = new byte[plain.length + 64];
                int n = d.deflate(buf);
                d.end();
                data = new byte[n];
                System.arraycopy(buf, 0, data, 0, n);
            }
            CRC32 crc = new CRC32();
            crc.update(plain);
            int offset = out.size();
            header(out, 0x04034b50, method, crc.getValue(), data.length, plain.length, name, false, 0);
            out.write(data);
            header(central, 0x02014b50, method, crc.getValue(), data.length, plain.length, name, true, offset);
            count++;
        }
        int cdStart = out.size();
        byte[] cd = central.toByteArray();
        out.write(cd);
        le(out, 0x06054b50, 4);
        le(out, 0, 4);
        le(out, count, 2);
        le(out, count, 2);
        le(out, cd.length, 4);
        le(out, cdStart, 4);
        le(out, 0, 2);
        return out.toByteArray();
    }

    private static void header(ByteArrayOutputStream o, int sig, int method, long crc, int csize, int size,
            byte[] name, boolean central, int offset) throws IOException {
        le(o, sig, 4);
        if (central) {
            le(o, 20, 2);
        }
        le(o, 20, 2);
        le(o, 0, 2);
        le(o, method, 2);
        le(o, 0, 4);
        le(o, crc, 4);
        le(o, csize, 4);
        le(o, size, 4);
        le(o, name.length, 2);
        le(o, 0, 2);
        if (central) {
            le(o, 0, 2);
            le(o, 0, 2);
            le(o, 0, 2);
            le(o, 0, 4);
            le(o, offset, 4);
        }
        o.write(name);
    }

    private static void le(ByteArrayOutputStream o, long v, int bytes) {
        for (int i = 0; i < bytes; i++) {
            o.write((int) (v >> (8 * i)) & 0xff);
        }
    }

    private static double num(Sheet s, int row, int col) {
        return ((Number) s.getValueAt(row, col)).doubleValue();
    }

    private static Workbook xlsx(byte[] b) throws IOException {
        return Workbook.read(new ByteArrayInputStream(b), Workbook.Format.XLSX);
    }

    @Test
    void entryWithNoDataReadsThroughTheCentralDirectory() throws IOException {
        // LibreOffice's tdf124525: a deflated "directory" entry with no trailing slash and no
        // deflate stream, which java.util.zip.ZipInputStream answers with "invalid stored
        // block lengths"; Excel and LibreOffice open it
        byte[] b = zip(new String[] {"[Content_Types].xml", CT, "8", "_rels", null, "8",
            "_rels/.rels", ROOT_RELS, "8", "xl/workbook.xml", WORKBOOK, "8",
            "xl/_rels/workbook.xml.rels", bookRels("worksheet", "worksheets/sheet1.xml"), "8",
            "xl/worksheets/sheet1.xml", sheet("<row r=\"1\"><c r=\"A1\"><v>7</v></c></row>"), "8"});
        assertEquals(7.0, num(xlsx(b).getSheet(0), 0, 0), 0);
    }

    @Test
    void partNamesMatchWhateverTheirCase() throws IOException {
        // tdf131575 and POI's 49609: lower-case part names behind Windows separators, while
        // the relationships spell them "sharedStrings.xml"
        byte[] b = zip(new String[] {"[content_types].xml", CT, "8", "_rels\\.rels", ROOT_RELS, "8",
            "xl\\workbook.xml", WORKBOOK, "8",
            "xl\\_rels\\workbook.xml.rels", bookRels("worksheet", "worksheets/sheet1.xml"), "8",
            "xl\\worksheets\\sheet1.xml", sheet("<row r=\"1\"><c r=\"A1\" t=\"s\"><v>0</v></c></row>"), "8",
            "xl\\sharedstrings.xml", "<sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                    + "<si><t>hello</t></si></sst>", "0"});
        assertEquals("hello", String.valueOf(xlsx(b).getSheet(0).getValueAt(0, 0)));
        Map<String, byte[]> parts = ZipParts.read(new ByteArrayInputStream(b), "test package");
        assertTrue(parts.containsKey("[Content_Types].xml"));
        assertTrue(parts.containsKey("xl/sharedStrings.xml"));
        assertFalse(parts.containsKey("xl/sharedstrings.xml"));
    }

    @Test
    void exactNameWinsOverOneThatDiffersInCase() {
        Map<String, byte[]> parts = new java.util.LinkedHashMap<String, byte[]>();
        parts.put("_rels/.rels", ROOT_RELS.getBytes());
        parts.put("xl/workbook.xml", new byte[] {1});
        parts.put("XL/WORKBOOK.XML", new byte[] {2});
        Map<String, byte[]> out = ZipParts.canonicalCase(parts);
        assertEquals(1, out.get("xl/workbook.xml")[0]);
        assertEquals(2, out.get("XL/WORKBOOK.XML")[0]);
    }

    @Test
    void unreadableCellReferenceTakesTheNextColumn() throws IOException {
        // tdf122336: r="1_1" is no A1 reference; LibreOffice places the cell as if r were absent
        byte[] b = zip(new String[] {"[Content_Types].xml", CT, "8", "_rels/.rels", ROOT_RELS, "8",
            "xl/workbook.xml", WORKBOOK, "8",
            "xl/_rels/workbook.xml.rels", bookRels("worksheet", "worksheets/sheet1.xml"), "8",
            "xl/worksheets/sheet1.xml", sheet("<row r=\"2\"><c r=\"1_1\"><v>1</v></c><c r=\"1_2\"><v>2</v></c>"
                    + "</row>"), "8"});
        Sheet s = xlsx(b).getSheet(0);
        assertEquals(1.0, num(s, 1, 0), 0);
        assertEquals(2.0, num(s, 1, 1), 0);
    }

    @Test
    void cellsPastTheLastRowOrColumnAreDropped() throws IOException {
        // too-many-cols-rows.xlsx: LibreOffice opens it and drops what does not fit
        byte[] b = zip(new String[] {"[Content_Types].xml", CT, "8", "_rels/.rels", ROOT_RELS, "8",
            "xl/workbook.xml", WORKBOOK, "8",
            "xl/_rels/workbook.xml.rels", bookRels("worksheet", "worksheets/sheet1.xml"), "8",
            "xl/worksheets/sheet1.xml", sheet("<row r=\"1\"><c r=\"A1\"><v>1</v></c><c r=\"XFD1\"><v>2</v></c>"
                    + "<c r=\"XFE1\"><v>3</v></c><c><v>4</v></c></row><row r=\"16777214\"><c r=\"A16777214\">"
                    + "<v>5</v></c><c><v>6</v></c></row><row r=\"3\"><c r=\"B3\"><v>9</v></c></row>"), "8"});
        Sheet s = xlsx(b).getSheet(0);
        assertEquals(1.0, num(s, 0, 0), 0);
        assertEquals(2.0, num(s, 0, 16383), 0);
        assertEquals(9.0, num(s, 2, 1), 0);
    }

    @Test
    void workbookOfChartSheetsAloneOpens() throws IOException {
        // tdf107586: the one sheet is a chart sheet
        byte[] b = zip(new String[] {"[Content_Types].xml", CT, "8", "_rels/.rels", ROOT_RELS, "8",
            "xl/workbook.xml", WORKBOOK, "8",
            "xl/_rels/workbook.xml.rels", bookRels("chartsheet", "chartsheets/sheet1.xml"), "8",
            "xl/chartsheets/sheet1.xml", "<chartsheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/"
                    + "2006/main\"/>", "8"});
        Workbook w = xlsx(b);
        assertEquals(1, w.getSheetCount());
        assertEquals("S", w.getSheet(0).getName());
    }

    @Test
    void encryptedPackageCutShortStillAsksForItsPassword() throws IOException {
        // POI's protect.xlsx and extenxls_pwd123.xlsx: the compound file ends inside its last
        // sector, or its encrypted stream is shorter than it says; Office asks for the password
        Workbook book = new Workbook();
        book.addSheet("S");
        ByteArrayOutputStream plain = new ByteArrayOutputStream();
        book.write(plain, Workbook.Format.XLSX);
        byte[] cfb = OoxmlCrypto.encrypt(plain.toByteArray(), "pw");
        for (int cut = 1; cut <= 400; cut += 199) {
            byte[] shorter = new byte[cfb.length - cut];
            System.arraycopy(cfb, 0, shorter, 0, shorter.length);
            assertTrue(OoxmlCrypto.isEncrypted(shorter), "cut " + cut);
            assertThrows(EncryptedFileException.class, () -> xlsx(shorter));
        }
    }

    @Test
    void compoundFileWithAShortLastSectorReads() throws IOException {
        byte[] cfb = OoxmlCrypto.encrypt(new byte[] {'P', 'K', 3, 4}, "pw");
        // the writer pads to whole sectors; trailing zeros of the last one are left out
        int len = cfb.length;
        while (len > 512 && cfb[len - 1] == 0) {
            len--;
        }
        byte[] trimmed = new byte[len];
        System.arraycopy(cfb, 0, trimmed, 0, len);
        assertEquals(CompoundFile.read(cfb).keySet(), CompoundFile.read(trimmed).keySet());
    }

    @Test
    void openDocumentTextUnderAWordNameReadsAsWhatItIs() throws IOException {
        // tdf171025_pageAfter.docx is an ODT; Word and LibreOffice open files by content
        Document d = Document.read(new ByteArrayInputStream("hello odt".getBytes("UTF-8")), Document.Format.TEXT);
        ByteArrayOutputStream odt = new ByteArrayOutputStream();
        d.write(odt, Document.Format.ODT);
        Document back = Document.read(new ByteArrayInputStream(odt.toByteArray()), Document.Format.DOCX);
        ByteArrayOutputStream text = new ByteArrayOutputStream();
        back.write(text, Document.Format.TEXT);
        assertTrue(new String(text.toByteArray(), "UTF-8").indexOf("hello odt") >= 0);
        assertEquals(Document.Format.ODT, Document.Format.forFileName("letter.ott"));
        assertEquals(Document.Format.DOCX, Document.Format.forFileName("letter.dotm"));
    }
}
