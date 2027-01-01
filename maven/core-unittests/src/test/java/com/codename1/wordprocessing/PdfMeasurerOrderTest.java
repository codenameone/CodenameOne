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

import com.codename1.pdf.PdfDocument;
import com.codename1.pdf.PdfFont;
import com.codename1.pdf.PdfPageSize;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The parts of a line in two fonts, one of them for a right-to-left script, stand where the
/// line as a whole puts them.
class PdfMeasurerOrderTest {
    private static byte[] shorts(int... v) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(b);
        for (int s : v) {
            d.writeShort(s);
        }
        return b.toByteArray();
    }

    // a font of an empty glyph, half as wide as it is high, for each Hebrew letter
    private static PdfFont hebrew() throws IOException {
        String[] names = {"cmap", "glyf", "head", "hhea", "hmtx", "loca", "maxp"};
        int[] metrics = new int[2 + 27];
        metrics[0] = 500;
        byte[][] tables = {
            shorts(0, 1, 3, 10, 0, 12, 12, 0, 0, 28, 0, 0, 0, 1, 0, 0x5D0, 0, 0x5EA, 0, 1),
            new byte[4],
            shorts(1, 0, 1, 0, 0, 0, 0x5F0F, 0x3CF5, 0, 1000, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1000, 1000, 0, 8, 2, 0, 0),
            shorts(1, 0, 800, -200, 0, 500, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 1),
            shorts(metrics), shorts(new int[29]), shorts(1, 0, 28, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)};
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(b);
        d.writeInt(0x10000);
        d.write(shorts(names.length, 64, 2, 48));
        int at = 12 + 16 * names.length;
        for (int i = 0; i < names.length; i++) {
            d.writeBytes(names[i]);
            d.writeInt(0);
            d.writeInt(at);
            d.writeInt(tables[i].length);
            at += tables[i].length + 3 & ~3;
        }
        for (byte[] t : tables) {
            d.write(t);
            d.write(new byte[(4 - t.length % 4) % 4]);
        }
        return PdfFont.loadTrueType(b.toByteArray());
    }

    // the left of each piece of text on the page, in the order they are drawn
    private static List<Float> lefts(String text) throws Exception {
        PdfDocument doc = new PdfDocument().setCompress(false);
        PdfMeasurer.drawText(doc.addPage(PdfPageSize.A4).getCanvas(), PdfFont.HELVETICA, 10, text, 100, 100);
        List<Float> found = new ArrayList<Float>();
        Matcher m = Pattern.compile("Tf 1 0 0 -1 ([-0-9.]+) [-0-9.]+ Tm")
                .matcher(new String(doc.toByteArray(), "ISO-8859-1"));
        while (m.find()) {
            found.add(Float.valueOf(m.group(1)));
        }
        return found;
    }

    @AfterEach
    void forget() {
        PdfMeasurer.setFallbackFonts(null);
    }

    @Test
    void aHebrewLineWithALatinWordReadsFromTheRight() throws Exception {
        PdfMeasurer.setFallbackFonts(Collections.singletonList(hebrew()));
        float latin = PdfFont.HELVETICA.getStringWidth("abc", 10);
        // Latin first: it is on the left
        List<Float> ltr = lefts("abc \u05D0\u05D1");
        assertEquals(100f, ltr.get(0), 0.01f);
        assertTrue(ltr.get(ltr.size() - 1) >= 100 + latin, ltr.toString());
        // Hebrew first: the Latin word after it is on its left, where it was on its right
        List<Float> rtl = lefts("\u05D0\u05D1 abc");
        assertEquals(100f, rtl.get(0), 0.01f);
        assertEquals(100f + latin, rtl.get(1), 0.01f, rtl.toString());
    }
}
