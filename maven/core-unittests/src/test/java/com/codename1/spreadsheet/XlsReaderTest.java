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
package com.codename1.spreadsheet;

import com.codename1.impl.office.CompoundFile;
import com.codename1.impl.office.CompoundFileWriter;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The `.xls` fixture was written by Python's xlwt, an independent BIFF8 writer; the
/// hand-built streams cover records xlwt never writes (cached formula values, MULRK, errors).
class XlsReaderTest {
    private static byte[] fixture(String name) throws IOException {
        InputStream in = XlsReaderTest.class.getResourceAsStream("/xls/" + name);
        assertNotNull(in, name);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[4096];
        int n;
        while ((n = in.read(b)) > 0) {
            out.write(b, 0, n);
        }
        in.close();
        return out.toByteArray();
    }

    @Test
    void detectsByContentAndName() throws IOException {
        byte[] d = fixture("basic.xls");
        byte[] head = new byte[8];
        System.arraycopy(d, 0, head, 0, 8);
        assertEquals(Workbook.Format.XLS, Workbook.Format.detect("a.xls", head));
        // a compound file named .xlsx is still read as what it holds
        Workbook b = Workbook.read(new ByteArrayInputStream(d), Workbook.Format.detect("a.xlsx", head));
        assertEquals(2, b.getSheetCount());
    }

    @Test
    void readsXlwtWorkbook() throws IOException {
        Workbook b = Workbook.read(new ByteArrayInputStream(fixture("basic.xls")), Workbook.Format.XLS);
        assertEquals(2, b.getSheetCount());
        Sheet s = b.getSheet(0);
        assertEquals("Prices", s.getName());
        assertEquals("Other", b.getSheet(1).getName());
        assertEquals("Item", s.getCellValue(0, 0));
        assertEquals("Apple", s.getCellValue(1, 0));
        assertEquals(1.25, ((Number) s.getCellValue(1, 1)).doubleValue(), 1e-9);
        assertEquals(3.0, ((Number) s.getCellValue(2, 1)).doubleValue(), 1e-9);
        assertEquals(-12345678.0, ((Number) s.getCellValue(6, 0)).doubleValue(), 1e-9);
        assertEquals(Boolean.TRUE, s.getCellValue(4, 0));
        assertEquals("=SUM(B2:B3)", s.getCellFormula(3, 1));
        assertEquals(4.25, ((Number) s.getCellValue(3, 1)).doubleValue(), 1e-9);
        assertEquals("=IF(B4>2,\"big\",\"small\")", s.getCellFormula(4, 1));
        assertEquals("big", s.getCellValue(4, 1));
        assertEquals("=ROUND(B2*2+1,1)", s.getCellFormula(5, 0));
        assertEquals("=Other!A1&\"x\"", s.getCellFormula(5, 1));
        assertEquals("hellox", s.getCellValue(5, 1));
        assertEquals("0.00", s.getCellFormat(1, 1));
        CellStyle h = s.getCellStyle(0, 0);
        assertTrue(h.isBold());
        assertTrue(h.isItalic());
        assertEquals(CellStyle.ALIGN_CENTER, h.getAlignment());
        assertEquals(0xFFFF00, h.getFillColor());
        assertFalse(s.getCellStyle(1, 0) != null && s.getCellStyle(1, 0).isBold());
        assertEquals(20.0, s.getColumnWidth(0), 0.01);
        assertEquals(30.0, s.getRowHeight(1), 0.01);
        assertEquals("Merged", s.getCellValue(7, 0));
        assertEquals(42.0, ((Number) b.getSheet(1).getCellValue(1, 0)).doubleValue(), 1e-9);
        // and it saves as XLSX, never as XLS
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.write(out, Workbook.Format.XLSX);
        Workbook again = Workbook.read(new ByteArrayInputStream(out.toByteArray()), Workbook.Format.XLSX);
        assertEquals("=SUM(B2:B3)", again.getSheet(0).getCellFormula(3, 1));
        assertThrows(IOException.class, new org.junit.jupiter.api.function.Executable() {
            public void execute() throws Throwable {
                again.write(new ByteArrayOutputStream(), Workbook.Format.XLS);
            }
        });
    }

    @Test
    void refusesEncryptedWorkbook() throws IOException {
        Map<String, byte[]> streams = CompoundFile.read(fixture("basic.xls"));
        byte[] wb = streams.get("Workbook");
        int bofLen = 4 + ((wb[2] & 0xFF) | ((wb[3] & 0xFF) << 8));
        // FILEPASS (RC4, 54 bytes of salt and verifier) right after the globals' BOF; the
        // sheet offsets no longer matter, the reader stops at FILEPASS
        byte[] filepass = new byte[4 + 54];
        filepass[0] = 0x2F;
        filepass[2] = 54;
        filepass[4] = 1;
        byte[] enc = new byte[wb.length + filepass.length];
        System.arraycopy(wb, 0, enc, 0, bofLen);
        System.arraycopy(filepass, 0, enc, bofLen, filepass.length);
        System.arraycopy(wb, bofLen, enc, bofLen + filepass.length, wb.length - bofLen);
        Map<String, byte[]> out = new HashMap<String, byte[]>();
        out.put("Workbook", enc);
        final byte[] file = CompoundFileWriter.write(out);
        IOException e = assertThrows(IOException.class, new org.junit.jupiter.api.function.Executable() {
            public void execute() throws Throwable {
                Workbook.read(new ByteArrayInputStream(file), Workbook.Format.XLS);
            }
        });
        // a FILEPASS whose header is all zeros names no encryption this reader knows
        assertTrue(e.getMessage().indexOf("not supported") >= 0, e.getMessage());
    }

    @Test
    void readsCachedValuesRkAndErrors() throws IOException {
        ByteArrayOutputStream g = new ByteArrayOutputStream();
        record(g, 0x809, new byte[]{0, 6, 5, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
        int boundAt = g.size();
        record(g, 0x85, new byte[]{0, 0, 0, 0, 0, 0, 2, 0, 'S', '1'});
        record(g, 0x0A, new byte[0]);
        int sheetAt = g.size();
        ByteArrayOutputStream s = new ByteArrayOutputStream();
        record(s, 0x809, new byte[]{0, 6, 0x10, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
        // RK: row 0 col 0, integer 7 (7 << 2 | 2)
        record(s, 0x27E, new byte[]{0, 0, 0, 0, 0, 0, 30, 0, 0, 0});
        // MULRK: row 1, cols 0-1: 12.34 (1234 as integer, divided by 100) and -3
        int m1 = (1234 << 2) | 3;
        int m2 = (-3 << 2) | 2;
        record(s, 0xBD, new byte[]{1, 0, 0, 0, 0, 0, (byte) m1, (byte) (m1 >> 8), (byte) (m1 >> 16),
            (byte) (m1 >> 24), 0, 0, (byte) m2, (byte) (m2 >> 8), (byte) (m2 >> 16), (byte) (m2 >> 24), 1, 0});
        // BOOLERR: row 2 col 0, #DIV/0!
        record(s, 0x205, new byte[]{2, 0, 0, 0, 0, 0, 7, 1});
        // FORMULA at row 3 col 0: =A1*2 with the cached 99 (not what it computes: kept)
        byte[] f = new byte[22 + 9];
        f[0] = 3;
        long bits = Double.doubleToLongBits(99);
        for (int i = 0; i < 8; i++) {
            f[6 + i] = (byte) (bits >>> (8 * i));
        }
        f[20] = 9;
        // PtgRef A1 (both relative), PtgInt 2, PtgMul
        byte[] tokens = {0x24, 0, 0, 0, (byte) 0xC0, 0x1E, 2, 0, 0x05};
        System.arraycopy(tokens, 0, f, 22, tokens.length);
        record(s, 0x06, f);
        record(s, 0x0A, new byte[0]);
        byte[] globals = g.toByteArray();
        globals[boundAt + 4] = (byte) sheetAt;
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        all.write(globals);
        all.write(s.toByteArray());
        Map<String, byte[]> streams = new HashMap<String, byte[]>();
        streams.put("Workbook", all.toByteArray());
        Workbook b = Workbook.read(new ByteArrayInputStream(CompoundFileWriter.write(streams)), Workbook.Format.XLS);
        Sheet sh = b.getSheet(0);
        assertEquals("S1", sh.getName());
        assertEquals(7.0, ((Number) sh.getCellValue(0, 0)).doubleValue(), 1e-9);
        assertEquals(12.34, ((Number) sh.getCellValue(1, 0)).doubleValue(), 1e-9);
        assertEquals(-3.0, ((Number) sh.getCellValue(1, 1)).doubleValue(), 1e-9);
        assertEquals(CellError.DIV0, sh.getCellValue(2, 0));
        assertEquals("=A1*2", sh.getCellFormula(3, 0));
        assertEquals(99.0, ((Number) sh.getCellValue(3, 0)).doubleValue(), 1e-9);
        assertNull(sh.getCellFormula(0, 0));
    }

    private static void record(ByteArrayOutputStream out, int type, byte[] body) {
        out.write(type & 0xFF);
        out.write(type >> 8);
        out.write(body.length & 0xFF);
        out.write(body.length >> 8);
        out.write(body, 0, body.length);
    }
}
