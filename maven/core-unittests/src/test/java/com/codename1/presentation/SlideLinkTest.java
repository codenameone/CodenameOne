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
import com.codename1.wordprocessing.Block;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.RichText;
import com.codename1.wordprocessing.Table;
import com.codename1.wordprocessing.TextStyle;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A shape's hyperlink survives every writable format, and a tap in a show finds it.
class SlideLinkTest extends UITestBase {
    private static final String URL = "https://www.codenameone.com/";

    private static Presentation deck() {
        RichText.Builder b = new RichText.Builder();
        b.append("Visit ", TextStyle.DEFAULT);
        b.append("us", TextStyle.DEFAULT.withLink(URL).withUnderline(true));
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(new Paragraph("p1", b.build()));
        List<SlideElement> els = new ArrayList<SlideElement>();
        els.add(ShapeElement.textBox("e1", 100, 100, 300, 80, new TextFrame(blocks)));
        els.add(new TableElement("e2", Table.ofText("t1", new String[][] {{"a", "b"}, {"c", "d"}}),
                100, 300, 300, 80));
        List<Slide> slides = new ArrayList<Slide>();
        slides.add(new Slide("s1", null, Fill.solid(0xffffff), els, null, null, null, false));
        return new Presentation(Presentation.WIDE_WIDTH, Presentation.WIDE_HEIGHT, slides, null, null, 100, null);
    }

    @Test
    void linkAtFindsTheTopmostShapesLink() {
        Slide s = deck().slides.get(0);
        assertEquals(URL, SlideShow.linkAt(s, 150, 120));
        assertNull(SlideShow.linkAt(s, 150, 320), "a table carries no link here");
        assertNull(SlideShow.linkAt(s, 10, 10), "nothing under the point");
        assertNull(SlideShow.linkAt(null, 10, 10));
    }

    @Test
    void linkAndTableSurviveEveryFormat() throws Exception {
        Presentation.Format[] fs = {Presentation.Format.PPTX, Presentation.Format.ODP, Presentation.Format.NATIVE};
        for (Presentation.Format f : fs) {
            Presentation back = Presentation.read(deck().toBytes(f));
            Slide s = back.slides.get(0);
            String link = null;
            boolean table = false;
            for (SlideElement e : s.elements) {
                if (e instanceof ShapeElement && link == null) {
                    link = SlideShow.linkAt(s, e.x + 1, e.y + 1);
                }
                if (e instanceof TableElement) {
                    table = ((TableElement) e).table.cellText(1, 1).indexOf('d') >= 0;
                }
            }
            assertEquals(URL, link, f + " link");
            assertTrue(table, f + " table");
        }
    }
}
