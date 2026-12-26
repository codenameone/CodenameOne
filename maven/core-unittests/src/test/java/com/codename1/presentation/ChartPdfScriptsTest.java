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
package com.codename1.presentation;

import com.codename1.junit.UITestBase;
import com.codename1.pdf.PdfFont;
import com.codename1.pdf.PdfReader;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Comment;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentLayout;
import com.codename1.wordprocessing.DrawingGraphic;
import com.codename1.wordprocessing.DrawingShape;
import com.codename1.wordprocessing.PageSpec;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.PdfExport;
import com.codename1.wordprocessing.PdfMeasurer;
import com.codename1.wordprocessing.Picture;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.TextStyle;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/// Chart text in scripts the standard PDF fonts cannot encode is set in the document's
/// registered TrueType font, so it is embedded and extracts as the characters typed.
public class ChartPdfScriptsTest extends UITestBase {
    private static final String HEBREW = "\u05e9\u05dc\u05d5\u05dd";
    private static final String CJK = "\u4e2d\u6587";

    @Test
    void hebrewAndCjkSeriesNamesExtract() throws IOException {
        DrawingGraphic g = DrawingGraphic.chart("column", "Sales",
                "\t" + HEBREW + "\t" + CJK + "\nQ1\t4\t2\nQ2\t6\t3", DrawingGraphic.LEGEND);
        Picture chart = Picture.shape("i1", DrawingShape.of(g), 460, 340);
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(new Paragraph("p1", RichText.of(chart, TextStyle.DEFAULT)));
        Document d = new Document(blocks, PageSpec.LETTER, "t", 1, new ArrayList<Comment>(), false);
        PdfMeasurer m = new PdfMeasurer();
        m.register("Serif", false, false, PdfFont.loadTrueType(font()));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PdfExport.toPdf(new DocumentLayout(d, m), m).save(out);
        String text = PdfReader.open(out.toByteArray()).extractText();
        assertTrue(text.indexOf(HEBREW) >= 0, "Hebrew series name in " + text);
        assertTrue(text.indexOf(CJK) >= 0, "CJK series name in " + text);
        assertTrue(text.indexOf("Sales") >= 0, "Latin title in " + text);
    }

    // a TrueType font with blank glyphs for ASCII, Hebrew and the CJK unified ideographs:
    // enough for the PDF to embed it and map every glyph back to its character
    public static byte[] font() {
        int[][] ranges = {{0x20, 0x7e}, {0x5d0, 0x5ea}, {0x4e00, 0x9fff}};
        int glyphs = 1;
        for (int[] r : ranges) {
            glyphs += r[1] - r[0] + 1;
        }
        Bytes cmap = new Bytes().u16(0).u16(1).u16(3).u16(10).u32(12)
                .u16(12).u16(0).u32(16 + 12 * ranges.length).u32(0).u32(ranges.length);
        int next = 1;
        for (int[] r : ranges) {
            cmap.u32(r[0]).u32(r[1]).u32(next);
            next += r[1] - r[0] + 1;
        }
        Bytes head = new Bytes().u32(0x10000).u32(0x10000).u32(0).u32(0x5f0f3cf5).u16(0)
                .u16(1000).u32(0).u32(0).u32(0).u32(0).u16(0).u16(-200).u16(1000).u16(800)
                .u16(0).u16(8).u16(2).u16(0).u16(0);
        Bytes hhea = new Bytes().u32(0x10000).u16(800).u16(-200).u16(0).u16(600).u16(0)
                .u16(0).u16(600).u16(1).u16(0).u16(0).u16(0).u16(0).u16(0).u16(0).u16(0)
                .u16(0).u16(1);
        Bytes maxp = new Bytes().u32(0x5000).u16(glyphs);
        Bytes hmtx = new Bytes().u16(600).u16(0);
        Bytes loca = new Bytes();
        for (int i = 0; i <= glyphs; i++) {
            loca.u16(0);
        }
        String[] tags = {"cmap", "glyf", "head", "hhea", "hmtx", "loca", "maxp"};
        Bytes[] tables = {cmap, new Bytes().u32(0), head, hhea, hmtx, loca, maxp};
        Bytes out = new Bytes().u32(0x10000).u16(tags.length).u16(0).u16(0).u16(0);
        int offset = 12 + 16 * tags.length;
        for (int i = 0; i < tags.length; i++) {
            for (int c = 0; c < 4; c++) {
                out.b.write(tags[i].charAt(c));
            }
            out.u32(0).u32(offset).u32(tables[i].b.size());
            offset += (tables[i].b.size() + 3) & ~3;
        }
        for (Bytes t : tables) {
            byte[] a = t.b.toByteArray();
            out.b.write(a, 0, a.length);
            for (int p = a.length; (p & 3) != 0; p++) {
                out.b.write(0);
            }
        }
        return out.b.toByteArray();
    }

    private static final class Bytes {
        final ByteArrayOutputStream b = new ByteArrayOutputStream();

        Bytes u16(int v) {
            b.write((v >> 8) & 0xff);
            b.write(v & 0xff);
            return this;
        }

        Bytes u32(int v) {
            return u16(v >>> 16).u16(v & 0xffff);
        }
    }
}
