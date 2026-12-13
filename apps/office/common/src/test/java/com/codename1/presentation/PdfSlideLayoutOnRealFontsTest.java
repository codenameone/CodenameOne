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

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.wordprocessing.LayoutItem;
import com.codename1.wordprocessing.PdfMeasurer;
import com.codename1.wordprocessing.ScreenMeasurer;
import com.codename1.wordprocessing.TextStyle;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// On the JavaSE port's real fonts, a code listing's lines sit in the slide PDF where the
/// screen puts them. The standard PDF fonts' own metrics set Menlo a little looser than the
/// screen does, which put a box drawn round one line about 10 pixels off by the end.
@CodenameOneTest
public class PdfSlideLayoutOnRealFontsTest {

    private static List<float[]> lines(TextBoxLayout l) {
        List<float[]> out = new ArrayList<float[]>();
        for (LayoutItem i : l.layout.getPage(0).getItems()) {
            if (i.kind == LayoutItem.TEXT) {
                out.add(new float[] {l.offsetX + i.x * l.shrink, l.offsetY + i.baseline * l.shrink});
            }
        }
        return out;
    }

    @Test
    public void codeListingLinesMatchTheScreen() {
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            code.append(i == 0 ? "" : "\n").append("    int value").append(i).append(" = compute(")
                    .append(i).append(");");
        }
        for (String font : new String[] {"Menlo", "Courier New", "Helvetica", "Times New Roman"}) {
            TextStyle st = TextStyle.DEFAULT.withFont(font).withSize(22);
            TextFrame f = TextFrame.of("c", code.toString(), st, null).withAnchor(TextFrame.MIDDLE);
            List<float[]> screen = lines(TextBoxLayout.of(f, 800, 500, new ScreenMeasurer()));
            List<float[]> pdf = lines(TextBoxLayout.of(f, 800, 500, SlidePdfExport.layoutMeasurer()));
            List<float[]> own = lines(TextBoxLayout.of(f, 800, 500, new PdfMeasurer()));
            float[] last = screen.get(screen.size() - 1);
            float[] ownLast = own.get(own.size() - 1);
            System.out.println("PDF-LAYOUT " + font + " last baseline screen " + last[1]
                    + " pdf-font metrics " + ownLast[1]);
            assertEquals(screen.size(), pdf.size(), font + ": the same runs");
            for (int i = 0; i < screen.size(); i++) {
                assertEquals(screen.get(i)[0], pdf.get(i)[0], 0.01f, font + " run " + i + " x");
                assertEquals(screen.get(i)[1], pdf.get(i)[1], 0.01f, font + " run " + i + " baseline");
            }
        }
    }
}
