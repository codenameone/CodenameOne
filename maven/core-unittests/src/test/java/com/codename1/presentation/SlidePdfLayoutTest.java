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
import com.codename1.wordprocessing.LayoutItem;
import com.codename1.wordprocessing.ScreenMeasurer;
import com.codename1.wordprocessing.TextStyle;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// A slide's text sits in the PDF exactly where the screen puts it, so a shape drawn round
/// a line of a code listing marks the same line in both.
class SlidePdfLayoutTest extends UITestBase {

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
    void codeListingLinesMatchTheScreen() {
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 12; i++) {
            code.append(i == 0 ? "" : "\n").append("    int value").append(i).append(" = compute(").append(i)
                    .append(");");
        }
        for (String font : new String[] {"Menlo", "Courier New", "Helvetica"}) {
            TextStyle st = TextStyle.DEFAULT.withFont(font).withSize(22);
            TextFrame f = TextFrame.of("c", code.toString(), st, null).withAnchor(TextFrame.MIDDLE);
            List<float[]> screen = lines(TextBoxLayout.of(f, 800, 500, new ScreenMeasurer()));
            List<float[]> pdf = lines(TextBoxLayout.of(f, 800, 500,
                    SlidePdfExport.layoutMeasurer()));
            assertEquals(screen.size(), pdf.size(), font + ": the same runs");
            for (int i = 0; i < screen.size(); i++) {
                assertEquals(screen.get(i)[0], pdf.get(i)[0], 0.01f, font + " run " + i + " x");
                assertEquals(screen.get(i)[1], pdf.get(i)[1], 0.01f, font + " run " + i + " y");
            }
        }
    }
}
