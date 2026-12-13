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
import com.codename1.wordprocessing.PdfMeasurer;
import com.codename1.wordprocessing.TextStyle;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A text box whose text runs in columns: laid out side by side within the box, and kept by
/// every format that can say so.
class TextColumnsTest extends UITestBase {
    private static TextFrame eight() {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= 8; i++) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append("Item ").append(i);
        }
        return TextFrame.of("c", sb.toString(), TextStyle.DEFAULT.withSize(20), null);
    }

    @Test
    void twoColumnsFillTheFirstAndContinueBesideIt() {
        // eight 20pt lines at the 1.2 line and 1.15 spacing need about 290pt; the box is 160pt
        // tall, so one column overflows and two hold four lines each
        TextFrame one = eight();
        TextBoxLayout single = TextBoxLayout.of(one, 400, 160, new PdfMeasurer());
        assertTrue(single.usedHeight > 160, "one column runs past the box: "
                + single.usedHeight);
        TextBoxLayout two = TextBoxLayout.of(one.withColumns(2, 20), 400, 160,
                new PdfMeasurer());
        List<LayoutItem> items = two.layout.getPage(0).getItems();
        StringBuilder where = new StringBuilder();
        for (int pg = 0; pg < two.layout.getPageCount(); pg++) {
            for (LayoutItem it : two.layout.getPage(pg).getItems()) {
                where.append(pg).append(':').append(it.x).append(',').append(it.y).append(',')
                        .append(it.height).append(' ');
            }
        }
        assertTrue(two.usedHeight <= 160, "two columns fit the box: " + two.usedHeight
                + " " + where);
        float minX = Float.MAX_VALUE;
        float maxX = 0;
        for (LayoutItem it : items) {
            minX = Math.min(minX, it.x);
            maxX = Math.max(maxX, it.x);
        }
        // the second column starts past half the body plus half the gap
        assertTrue(maxX >= 7.2f + (400 - 14.4f - 20) / 2 + 20 - 0.5f,
                "text continues in the second column: " + minX + ".." + maxX);
    }

    @Test
    void columnsSurviveEveryWritableFormat() throws IOException {
        List<SlideElement> els = new ArrayList<SlideElement>();
        els.add(ShapeElement.textBox("c1", 60, 100, 400, 120, eight().withColumns(2, 18)));
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(new Slide("s1", null, null, els, null, Transition.DEFAULT, null, false));
        Presentation p = new Presentation(Presentation.WIDE_WIDTH, Presentation.WIDE_HEIGHT,
                slides, Theme.DEFAULT, "Columns", 100, null);
        for (Presentation.Format f : new Presentation.Format[] {Presentation.Format.PPTX,
                Presentation.Format.ODP, Presentation.Format.NATIVE}) {
            Presentation back = Presentation.read(p.toBytes(f));
            TextFrame t = null;
            for (SlideElement e : back.slides.get(0).elements) {
                if (e instanceof ShapeElement && ((ShapeElement) e).text != null
                        && ((ShapeElement) e).text.plainText().startsWith("Item 1")) {
                    t = ((ShapeElement) e).text;
                }
            }
            assertTrue(t != null, f + " kept the box");
            assertEquals(2, t.columns, f + " columns");
            assertEquals(18f, t.columnGap, 0.1f, f + " gap");
        }
    }

    @Test
    void twoColumnsShrinkOnlyAsFarAsTheyMustToFit() {
        // eight 20pt lines in two columns of a 70pt box: four of them overflow. The overflow
        // counts as running on below the box, so the proportional guess shrank the text to
        // about half, where Keynote shrinks it only until the columns hold it; that is how
        // the Debugging deck's Agenda lost its fifth line to a too-small, too-sparse layout
        TextFrame two = eight().withColumns(2, 20).withAutofit(TextFrame.FIT_SHRINK);
        TextBoxLayout l = TextBoxLayout.of(two, 400, 70, new PdfMeasurer());
        assertTrue(l.usedHeight <= 70.5f, "the text fits: " + l.usedHeight + " at " + l.shrink);
        assertTrue(l.usedHeight > 70 * 0.9f, "and fills the box, the largest that fits: "
                + l.usedHeight + " at " + l.shrink);
    }
}
