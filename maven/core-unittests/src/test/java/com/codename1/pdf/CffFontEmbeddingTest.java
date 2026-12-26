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

import static org.junit.jupiter.api.Assertions.assertTrue;

/// An OpenType font with CFF outlines (the shape of Noto CJK) embeds as a CIDFontType0 over a
/// FontFile3 /OpenType program, its text named by CID and extracted back as written.
class CffFontEmbeddingTest {

    @Test
    void cidKeyedCffFontEmbedsAndExtracts() throws IOException {
        PdfFont f = PdfFont.loadTrueType(otf());
        assertTrue(f.canDisplay('B'), "the cmap maps the letters");
        PdfDocument doc = new PdfDocument();
        PdfPage page = doc.addPage(PdfPageSize.A4);
        page.getCanvas().setFont(f, 12).drawText("ABC", 50, 50);
        byte[] pdf = doc.toByteArray();
        String raw = new String(pdf, "ISO-8859-1");
        assertTrue(raw.indexOf("/CIDFontType0 ") >= 0, "a CFF CIDFont");
        assertTrue(raw.indexOf("/FontFile3") >= 0 && raw.indexOf("/Subtype /OpenType") >= 0,
                "the font program is OpenType");
        assertTrue(raw.indexOf("/CIDToGIDMap") < 0, "the CFF charset maps CIDs, not an identity map");
        // glyph 2 is CID 102: the width array and the content name the CID
        assertTrue(raw.indexOf("102 [") >= 0, "widths keyed by CID");
        String text = PdfReader.open(pdf).extractText();
        assertTrue(text.indexOf("ABC") >= 0, "the text extracts: " + text);
    }

    // notdef plus A, B, C as glyphs 1..3, CIDs 101..103, every outline empty
    static byte[] otf() {
        Bytes top = new Bytes().i(391).i(392).i(0).op(12, 30).i(65).op(15).i(72).op(17);
        Bytes cff = new Bytes().u8(1).u8(0).u8(4).u8(1)
                .u16(1).u8(1).u8(1).u8(2).str("F");
        byte[] t = top.b.toByteArray();
        cff.u16(1).u8(1).u8(1).u8(1 + t.length);
        cff.b.write(t, 0, t.length);
        cff.u16(2).u8(1).u8(1).u8(6).u8(14).str("AdobeIdentity");
        cff.u16(0);
        if (cff.b.size() != 65) {
            throw new IllegalStateException("charset offset " + cff.b.size());
        }
        cff.u8(0).u16(101).u16(102).u16(103);
        cff.u16(4).u8(1).u8(1).u8(2).u8(3).u8(4).u8(5).u8(14).u8(14).u8(14).u8(14);

        Bytes cmap = new Bytes().u16(0).u16(1).u16(3).u16(10).u32(12)
                .u16(12).u16(0).u32(28).u32(0).u32(1).u32(0x41).u32(0x43).u32(1);
        Bytes head = new Bytes().u32(0x10000).u32(0x10000).u32(0).u32(0x5f0f3cf5).u16(0)
                .u16(1000).u32(0).u32(0).u32(0).u32(0).u16(0).u16(-200).u16(1000).u16(800)
                .u16(0).u16(8).u16(2).u16(0).u16(0);
        Bytes hhea = new Bytes().u32(0x10000).u16(800).u16(-200).u16(0).u16(600).u16(0)
                .u16(0).u16(600).u16(1).u16(0).u16(0).u16(0).u16(0).u16(0).u16(0).u16(0)
                .u16(0).u16(1);
        Bytes maxp = new Bytes().u32(0x5000).u16(4);
        Bytes hmtx = new Bytes().u16(600).u16(0);
        String[] tags = {"CFF ", "cmap", "head", "hhea", "hmtx", "maxp"};
        Bytes[] tables = {cff, cmap, head, hhea, hmtx, maxp};
        Bytes out = new Bytes().u32(0x4f54544f).u16(tags.length).u16(0).u16(0).u16(0);
        int offset = 12 + 16 * tags.length;
        for (int i = 0; i < tags.length; i++) {
            out.str(tags[i]);
            out.u32(0).u32(offset).u32(tables[i].b.size());
            offset += (tables[i].b.size() + 3) & ~3;
        }
        for (Bytes b : tables) {
            byte[] a = b.b.toByteArray();
            out.b.write(a, 0, a.length);
            for (int p = a.length; (p & 3) != 0; p++) {
                out.b.write(0);
            }
        }
        return out.b.toByteArray();
    }

    private static final class Bytes {
        final ByteArrayOutputStream b = new ByteArrayOutputStream();

        Bytes u8(int v) {
            b.write(v & 0xff);
            return this;
        }

        Bytes u16(int v) {
            return u8(v >> 8).u8(v);
        }

        Bytes u32(int v) {
            return u16(v >>> 16).u16(v & 0xffff);
        }

        // a DICT integer operand, always the five byte form so offsets are known up front
        Bytes i(int v) {
            return u8(29).u32(v);
        }

        Bytes op(int... codes) {
            for (int c : codes) {
                u8(c);
            }
            return this;
        }

        Bytes str(String s) {
            for (int k = 0; k < s.length(); k++) {
                u8(s.charAt(k));
            }
            return this;
        }
    }
}
