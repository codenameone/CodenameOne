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
package com.codenameone.office.edit;

import com.codename1.pdf.PdfReader;
import com.codename1.presentation.Fill;
import com.codename1.presentation.Presentation;
import com.codename1.presentation.ShapeElement;
import com.codename1.presentation.Slide;
import com.codename1.presentation.SlideElement;
import com.codename1.presentation.SlidePdfExport;
import com.codename1.presentation.TextFrame;
import com.codename1.presentation.Theme;
import com.codename1.presentation.Transition;
import com.codename1.spreadsheet.SheetPdfExport;
import com.codename1.spreadsheet.Workbook;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Comment;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.PageSpec;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.PdfExport;
import com.codename1.wordprocessing.PdfMeasurer;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.TextStyle;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/// Docs, Sheets and Slides PDF export of text mixing Latin, Hebrew, CJK and Cyrillic: every
/// script extracts as typed, in reading order, from fonts embedded as subsets. Before
/// `PdfFonts` nothing registered a TrueType font, so all but the Latin came out as `?`.
/// The fonts are synthetic files standing in for the system's: one covering Hebrew and
/// Cyrillic, one CJK, found through `PdfFonts.setCandidates` as the real ones are.
@CodenameOneTest
public class PdfFontsScriptsTest {
    private static final String LATIN = "Quarterly";
    private static final String HEBREW = "\u05e9\u05dc\u05d5\u05dd";
    private static final String CJK = "\u4e2d\u6587";
    private static final String CYRILLIC = "\u041f\u0440\u0438\u0432\u0435\u0442";
    private static final String TEXT = LATIN + " " + HEBREW + " " + CJK + " " + CYRILLIC;

    private final List<File> files = new ArrayList<File>();

    @BeforeEach
    public void fonts() throws Exception {
        String general = write(font(new int[][] {{0x20, 0x7e}, {0x400, 0x44f}, {0x5d0, 0x5ea}}));
        String cjk = write(font(new int[][] {{0x20, 0x7e}, {0x4e00, 0x9fff}}));
        PdfFonts.setCandidates(new String[][] {{"/no/such/font.ttf", general}, {cjk}});
        PdfFonts.install();
    }

    @AfterEach
    public void reset() {
        PdfFonts.setCandidates(null);
        PdfMeasurer.setFallbackFonts(null);
        for (File f : files) {
            f.delete();
        }
    }

    @Test
    public void docsParagraph() throws Exception {
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(new Paragraph("p1", RichText.of(TEXT, TextStyle.DEFAULT)));
        Document d = new Document(blocks, PageSpec.LETTER, "t", 1, new ArrayList<Comment>(), false);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PdfExport.write(d, out);
        check("docs", out.toByteArray());
    }

    @Test
    public void namedFamilyIsSetInItsOwnFile() throws Exception {
        // a paragraph in Arial embeds the file the family table names for Arial, not Helvetica
        String arial = write(font(new int[][] {{0x20, 0x7e}}));
        PdfFonts.setFamilyFiles(new String[][] {{"Arial", arial, null, null, null}});
        try {
            List<Block> blocks = new ArrayList<Block>();
            blocks.add(new Paragraph("p1", RichText.of("Plain Latin words",
                    TextStyle.DEFAULT.withFont("Arial"))));
            Document d = new Document(blocks, PageSpec.LETTER, "t", 1, new ArrayList<Comment>(), false);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            PdfExport.write(d, out);
            String raw = new String(out.toByteArray(), "ISO-8859-1");
            assertTrue(raw.indexOf("/Helvetica") < 0, "no standard font stands in for Arial");
            assertTrue(raw.indexOf("/FontFile2") >= 0, "the Arial file is embedded");
            assertTrue(PdfReader.open(out.toByteArray()).extractText().indexOf("Plain Latin words") >= 0);
            assertTrue(PdfFonts.familyFont("arial", false, false) == PdfFonts.familyFont("ARIAL", false, false),
                    "one font per family and face");
        } finally {
            PdfFonts.setFamilyFiles(null);
        }
    }

    @Test
    public void sheetCell() throws Exception {
        Workbook book = new Workbook();
        com.codename1.spreadsheet.Sheet s = book.addSheet("S");
        s.setCellValue("A1", TEXT);
        s.setColumnWidth(0, 60);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        SheetPdfExport.toPdf(book).save(out);
        check("sheet", out.toByteArray());
    }

    @Test
    public void slideTextBox() throws Exception {
        TextFrame f = TextFrame.of("t", TEXT, TextStyle.DEFAULT.withSize(28), null);
        List<SlideElement> els = new ArrayList<SlideElement>();
        els.add(ShapeElement.textBox("b", 60, 60, 840, 120, f));
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(new Slide("s", null, Fill.NO_FILL, els, null, Transition.DEFAULT, null, false));
        Presentation p = new Presentation(Presentation.WIDE_WIDTH, Presentation.WIDE_HEIGHT, slides,
                Theme.DEFAULT, "t", 10, null);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        SlidePdfExport.toPdf(p).save(out);
        check("slide", out.toByteArray());
    }

    private static void check(String what, byte[] pdf) throws Exception {
        String text = PdfReader.open(pdf).extractText();
        int a = text.indexOf(LATIN);
        int h = text.indexOf(HEBREW);
        int c = text.indexOf(CJK);
        int r = text.indexOf(CYRILLIC);
        assertTrue(a >= 0 && h > a && c > h && r > c, what + ": scripts in reading order in " + escaped(text));
        assertTrue(text.indexOf('?') < 0, what + ": no substituted characters in " + escaped(text));
        String raw = new String(pdf, "ISO-8859-1");
        assertTrue(raw.indexOf("/FontFile2") >= 0, what + ": a TrueType font is embedded");
        assertTrue(subsetTags(raw) >= 2, what + ": both fallback fonts embedded as subsets");
    }

    private static String escaped(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch < 128) {
                b.append(ch);
            } else {
                b.append("\\u").append(Integer.toHexString(ch));
            }
        }
        return b.toString();
    }

    // BaseFont names carrying the six capital letters and '+' of an embedded subset
    private static int subsetTags(String raw) {
        int n = 0;
        int i = raw.indexOf("/BaseFont /");
        while (i >= 0) {
            int s = i + "/BaseFont /".length();
            boolean tag = s + 7 <= raw.length() && raw.charAt(s + 6) == '+';
            for (int k = 0; tag && k < 6; k++) {
                char ch = raw.charAt(s + k);
                tag = ch >= 'A' && ch <= 'Z';
            }
            if (tag) {
                n++;
            }
            i = raw.indexOf("/BaseFont /", s);
        }
        return n;
    }

    private String write(byte[] font) throws Exception {
        File f = File.createTempFile("pdffont", ".ttf");
        files.add(f);
        FileOutputStream o = new FileOutputStream(f);
        try {
            o.write(font);
        } finally {
            o.close();
        }
        return f.getAbsolutePath();
    }

    // a TrueType font with blank glyphs for the ranges given, in ascending order: enough for the PDF to embed it
    // and map every glyph back to its character
    static byte[] font(int[][] ranges) {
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
