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

import com.codename1.impl.pdf.CffFont;
import com.codename1.impl.pdf.GlyphSink;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A CFF font is embedded as a subset: the used charstrings and the subroutines they call,
/// every glyph id, CID and FD in place, so a CJK document does not carry the whole face.
class CffSubsetTest {
    private static final int GLYPHS = 3000;

    @Test
    void cidKeyedSubsetKeepsUsedOutlinesAndIsSmall() throws IOException {
        byte[] font = cff(true, GLYPHS);
        CffFont whole = new CffFont(font);
        int[] used = {1, 2, 3, 2500};
        byte[] sub = whole.subset(used);
        assertTrue(sub.length * 10 < font.length, "subset " + sub.length + " of " + font.length);
        CffFont cut = new CffFont(sub);
        assertEquals(GLYPHS, cut.getNumGlyphs());
        for (int g : used) {
            assertEquals(path(whole, g), path(cut, g), "glyph " + g);
            assertTrue(path(cut, g).length() > 100, "glyph " + g + " draws");
            assertEquals(whole.cidForGlyph(g), cut.cidForGlyph(g));
        }
        assertEquals("", path(cut, 7), "an unused glyph is empty");
        assertEquals(2999, cut.glyphForCid(1000 + 2999), "the charset still maps every CID");
    }

    @Test
    void nameKeyedSubsetKeepsUsedOutlines() throws IOException {
        byte[] font = cff(false, 600);
        CffFont whole = new CffFont(font);
        int[] used = {5, 6};
        CffFont cut = new CffFont(whole.subset(used));
        assertEquals(path(whole, 5), path(cut, 5));
        assertEquals(path(whole, 6), path(cut, 6));
        assertEquals("", path(cut, 9));
        assertEquals(9, cut.glyphForName("g9"));
        assertTrue(whole.subset(used).length * 5 < font.length);
    }

    @Test
    void cjkPdfStaysSmallAndExtracts() throws IOException {
        byte[] otf = otf(cff(true, GLYPHS), GLYPHS);
        PdfFont f = PdfFont.loadTrueType(otf);
        PdfDocument doc = new PdfDocument();
        PdfPage page = doc.addPage(PdfPageSize.A4);
        page.getCanvas().setFont(f, 12).drawText("ABC", 50, 50);
        byte[] pdf = doc.toByteArray();
        // the whole font compresses to ~117 KB here, the subset to ~14 KB
        assertTrue(pdf.length < 40000, "pdf " + pdf.length + " for a font of " + otf.length);
        String text = PdfReader.open(pdf).extractText();
        assertTrue(text.indexOf("ABC") >= 0, "the text extracts: " + text);
    }

    private static String path(CffFont f, int g) {
        final StringBuilder sb = new StringBuilder();
        f.outline(g, new GlyphSink() {
            @Override
            public void moveTo(double x, double y) {
                sb.append('M').append(x).append(',').append(y);
            }

            @Override
            public void lineTo(double x, double y) {
                sb.append('L').append(x).append(',').append(y);
            }

            @Override
            public void quadTo(double cx, double cy, double x, double y) {
                sb.append('Q').append(x).append(',').append(y);
            }

            @Override
            public void curveTo(double a, double b, double c, double e, double x, double y) {
                sb.append('C').append(x).append(',').append(y);
            }

            @Override
            public void closePath() {
                sb.append('Z');
            }
        });
        return sb.toString();
    }

    private static byte[] subr(int seed) {
        Bytes b = new Bytes();
        for (int k = 0; k < 4; k++) {
            b.u8(139 + (seed + k) % 50).u8(139 - k).u8(5);
        }
        return b.u8(11).bytes();
    }

    // glyph g: rmoveto, a global and a local subroutine, then 288 bytes of lines
    private static byte[] charString(int g) {
        Bytes b = new Bytes().u8(139 + g % 30).u8(139).u8(21);
        b.u8(139 + g % 100 - 107).u8(29);
        b.u8(139 + g % 50 - 107).u8(10);
        for (int r = 0; r < 12; r++) {
            for (int k = 0; k < 24; k++) {
                // scrambled, so a compressed stream of the whole font stays large
                b.u8(139 + (int) (((g * 7919L + r * 131L + k * 31L) * 2654435761L >>> 13) % 90) - 45);
            }
            b.u8(5);
        }
        return b.u8(14).bytes();
    }

    // a CFF with `n` glyphs; CID-keyed (CID 1000 + gid, two FDs) or name-keyed ("g" + gid)
    static byte[] cff(boolean cid, int n) {
        byte[][] gs = new byte[100][];
        for (int i = 0; i < gs.length; i++) {
            gs[i] = subr(i);
        }
        byte[][] ls = new byte[50][];
        for (int i = 0; i < ls.length; i++) {
            ls[i] = subr(i + 7);
        }
        byte[][] cs = new byte[n][];
        cs[0] = new byte[] {14};
        for (int g = 1; g < n; g++) {
            cs[g] = charString(g);
        }
        byte[][] names = cid ? new byte[][] {ascii("Adobe"), ascii("Identity")} : new byte[n - 1][];
        if (!cid) {
            for (int g = 1; g < n; g++) {
                names[g - 1] = ascii("g" + g);
            }
        }
        Bytes charset = new Bytes().u8(0);
        for (int g = 1; g < n; g++) {
            charset.u16(cid ? 1000 + g : 390 + g);
        }
        Bytes fdSelect = new Bytes().u8(0);
        for (int g = 0; g < n; g++) {
            fdSelect.u8(g % 2);
        }
        byte[] header = {1, 0, 4, 4};
        byte[] nameIndex = index(new byte[][] {ascii("F")});
        byte[] strings = index(names);
        byte[] gsubrs = index(gs);
        byte[] chars = index(cs);
        byte[] lsubrs = index(ls);
        byte[] privDict = new Bytes().i(6).op(19).bytes();
        int topLen = cid ? 5 * 3 + 2 + 5 + 1 + 5 + 1 + 5 + 2 + 5 + 2 : 5 + 1 + 5 + 1 + 10 + 1;
        int topIndexLen = 2 + 1 + 2 + topLen;
        int p = header.length + nameIndex.length + topIndexLen + strings.length + gsubrs.length;
        int charsetPos = p;
        p += charset.bytes().length;
        int fdSelPos = p;
        if (cid) {
            p += fdSelect.bytes().length;
        }
        int charsPos = p;
        p += chars.length;
        Bytes top = new Bytes();
        Bytes rest = new Bytes();
        if (cid) {
            int fdArrayPos = p;
            int fdDictLen = 11;
            int fdIndexLen = 2 + 1 + 3 + 2 * fdDictLen;
            int priv0 = fdArrayPos + fdIndexLen;
            int priv1 = priv0 + privDict.length + lsubrs.length;
            byte[] fd0 = new Bytes().i(privDict.length).i(priv0).op(18).bytes();
            byte[] fd1 = new Bytes().i(privDict.length).i(priv1).op(18).bytes();
            rest.raw(index(new byte[][] {fd0, fd1})).raw(privDict).raw(lsubrs).raw(privDict).raw(lsubrs);
            top.i(391).i(392).i(0).op(12, 30).i(charsetPos).op(15).i(charsPos).op(17)
                    .i(fdArrayPos).op(12, 36).i(fdSelPos).op(12, 37);
        } else {
            rest.raw(privDict).raw(lsubrs);
            top.i(charsetPos).op(15).i(charsPos).op(17).i(privDict.length).i(p).op(18);
        }
        if (top.bytes().length != topLen) {
            throw new IllegalStateException("top " + top.bytes().length);
        }
        Bytes out = new Bytes().raw(header).raw(nameIndex).raw(index(new byte[][] {top.bytes()}))
                .raw(strings).raw(gsubrs).raw(charset.bytes());
        if (cid) {
            out.raw(fdSelect.bytes());
        }
        out.raw(chars).raw(rest.bytes());
        return out.bytes();
    }

    private static byte[] ascii(String s) {
        Bytes b = new Bytes();
        for (int k = 0; k < s.length(); k++) {
            b.u8(s.charAt(k));
        }
        return b.bytes();
    }

    // always offSize 2 for small indexes, 4 otherwise, which every reader accepts
    private static byte[] index(byte[][] items) {
        int total = 1;
        for (byte[] it : items) {
            total += it.length;
        }
        int offSize = total < 0x10000 && items.length < 3 ? 1 : 4;
        if (offSize == 1 && total >= 0x100) {
            offSize = 4;
        }
        Bytes b = new Bytes().u16(items.length).u8(offSize);
        int off = 1;
        for (int i = 0; i <= items.length; i++) {
            for (int k = offSize - 1; k >= 0; k--) {
                b.u8(off >> (8 * k));
            }
            if (i < items.length) {
                off += items[i].length;
            }
        }
        for (byte[] it : items) {
            b.raw(it);
        }
        return b.bytes();
    }

    // an OpenType wrapper mapping 'A'..'C' to glyphs 1..3
    static byte[] otf(byte[] cff, int n) {
        Bytes cmap = new Bytes().u16(0).u16(1).u16(3).u16(10).u32(12)
                .u16(12).u16(0).u32(28).u32(0).u32(1).u32(0x41).u32(0x43).u32(1);
        Bytes head = new Bytes().u32(0x10000).u32(0x10000).u32(0).u32(0x5f0f3cf5).u16(0)
                .u16(1000).u32(0).u32(0).u32(0).u32(0).u16(0).u16(-200).u16(1000).u16(800)
                .u16(0).u16(8).u16(2).u16(0).u16(0);
        Bytes hhea = new Bytes().u32(0x10000).u16(800).u16(-200).u16(0).u16(600).u16(0)
                .u16(0).u16(600).u16(1).u16(0).u16(0).u16(0).u16(0).u16(0).u16(0).u16(0)
                .u16(0).u16(1);
        Bytes maxp = new Bytes().u32(0x5000).u16(n);
        Bytes hmtx = new Bytes().u16(600).u16(0);
        String[] tags = {"CFF ", "cmap", "head", "hhea", "hmtx", "maxp"};
        byte[][] tables = {cff, cmap.bytes(), head.bytes(), hhea.bytes(), hmtx.bytes(), maxp.bytes()};
        Bytes out = new Bytes().u32(0x4f54544f).u16(tags.length).u16(0).u16(0).u16(0);
        int offset = 12 + 16 * tags.length;
        for (int i = 0; i < tags.length; i++) {
            out.raw(ascii(tags[i])).u32(0).u32(offset).u32(tables[i].length);
            offset += (tables[i].length + 3) & ~3;
        }
        for (byte[] a : tables) {
            out.raw(a);
            for (int p = a.length; (p & 3) != 0; p++) {
                out.u8(0);
            }
        }
        return out.bytes();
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

        Bytes i(int v) {
            return u8(29).u32(v);
        }

        Bytes op(int... codes) {
            for (int c : codes) {
                u8(c);
            }
            return this;
        }

        Bytes raw(byte[] a) {
            b.write(a, 0, a.length);
            return this;
        }

        byte[] bytes() {
            return b.toByteArray();
        }
    }
}
