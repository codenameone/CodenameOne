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
package com.codename1.pdf;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// A font collection loads the face whose style name matches the request, as macOS ships
/// Helvetica and Helvetica Neue, rather than its first face.
class TtcFaceTest {
    private static final String[][] FACES = {
        {"Light", "F-Light"}, {"Condensed Bold", "F-CondBold"}, {"Bold", "F-Bold"},
        {"Regular", "F-Regular"}, {"Bold Oblique", "F-BoldOblique"}, {"Italic", "F-Italic"}};

    @Test
    void picksTheFaceByStyleName() throws IOException {
        byte[] ttc = ttc();
        assertEquals("F-Regular", PdfFont.loadTrueType(ttc).getName());
        assertEquals("F-Regular", PdfFont.loadTrueType(ttc, false, false).getName());
        assertEquals("F-Bold", PdfFont.loadTrueType(ttc, true, false).getName());
        assertEquals("F-Italic", PdfFont.loadTrueType(ttc, false, true).getName());
        assertEquals("F-BoldOblique", PdfFont.loadTrueType(ttc, true, true).getName());
    }

    // every face shares the tables of one OpenType font and has a name table of its own
    private static byte[] ttc() throws IOException {
        byte[] otf = CffSubsetTest.otf(CffSubsetTest.cff(true, 10), 10);
        int tables = u16(otf, 4);
        int n = FACES.length;
        int dirLen = 12 + (tables + 1) * 16;
        int shared = 12 + 4 * n + dirLen * n;
        int sharedLen = otf.length - (12 + tables * 16);
        byte[][] names = new byte[n][];
        for (int i = 0; i < n; i++) {
            names[i] = nameTable(FACES[i][0], FACES[i][1]);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        w32(out, 0x74746366);
        w32(out, 0x10000);
        w32(out, n);
        for (int i = 0; i < n; i++) {
            w32(out, 12 + 4 * n + dirLen * i);
        }
        int nameOff = shared + ((sharedLen + 3) & ~3);
        for (int i = 0; i < n; i++) {
            w32(out, 0x4f54544f);
            w16(out, tables + 1);
            w16(out, 0);
            w16(out, 0);
            w16(out, 0);
            for (int t = 0; t < tables; t++) {
                int rec = 12 + t * 16;
                out.write(otf, rec, 8);
                w32(out, u32(otf, rec + 8) - (12 + tables * 16) + shared);
                w32(out, u32(otf, rec + 12));
            }
            out.write('n');
            out.write('a');
            out.write('m');
            out.write('e');
            w32(out, 0);
            w32(out, nameOff);
            w32(out, names[i].length);
            nameOff += (names[i].length + 3) & ~3;
        }
        out.write(otf, 12 + tables * 16, sharedLen);
        pad(out);
        for (byte[] nm : names) {
            out.write(nm);
            pad(out);
        }
        return out.toByteArray();
    }

    private static byte[] nameTable(String sub, String ps) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        w16(o, 0);
        w16(o, 2);
        w16(o, 6 + 2 * 12);
        int[] ids = {2, 6};
        String[] values = {sub, ps};
        int off = 0;
        for (int i = 0; i < 2; i++) {
            w16(o, 3);
            w16(o, 1);
            w16(o, 0x409);
            w16(o, ids[i]);
            w16(o, values[i].length() * 2);
            w16(o, off);
            off += values[i].length() * 2;
        }
        for (String v : values) {
            for (int k = 0; k < v.length(); k++) {
                w16(o, v.charAt(k));
            }
        }
        return o.toByteArray();
    }

    private static void pad(ByteArrayOutputStream o) {
        while ((o.size() & 3) != 0) {
            o.write(0);
        }
    }

    private static int u16(byte[] b, int p) {
        return ((b[p] & 0xff) << 8) | (b[p + 1] & 0xff);
    }

    private static int u32(byte[] b, int p) {
        return (u16(b, p) << 16) | u16(b, p + 2);
    }

    private static void w16(ByteArrayOutputStream o, int v) {
        o.write((v >> 8) & 0xff);
        o.write(v & 0xff);
    }

    private static void w32(ByteArrayOutputStream o, int v) {
        w16(o, v >>> 16);
        w16(o, v & 0xffff);
    }
}
