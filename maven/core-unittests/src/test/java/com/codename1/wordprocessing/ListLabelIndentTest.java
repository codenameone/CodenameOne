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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A list label reaching back by a hanging indent wider than the default label room stands
/// at that indent, with the text where it was: Keynote's check mark sat flush against its
/// words because the label was always drawn just left of the text.
class ListLabelIndentTest {

    private static float[] labelAndText(Paragraph p) {
        DocumentLayout l = new DocumentLayout(new Document(java.util.Collections.<Block>singletonList(p),
                new PageSpec(400, 400, 0, 0, 0, 0), null, 1000), DocumentLayoutTest.FIXED);
        float label = -1;
        float text = -1;
        for (LayoutItem i : l.getPage(0).getItems()) {
            if (i.kind == LayoutItem.TEXT && i.paragraphId == null) {
                label = i.x;
            } else if (i.kind == LayoutItem.TEXT && text < 0) {
                text = i.x;
            }
        }
        return new float[] {label, text};
    }

    @Test
    void wideHangingIndentPlacesTheLabelThere() {
        Paragraph base = new Paragraph("p", RichText.of("Step Over"))
                .withList(Paragraph.BULLET, 0).withListFormat("x");
        float[] plain = labelAndText(base.withIndent(20));
        float[] hung = labelAndText(base.withIndents(20, -38, 0));
        assertEquals(plain[1], hung[1], 0.01f, "the text stays at its indent");
        assertEquals(hung[1] - 38, hung[0], 0.01f, "the label stands at the hanging indent");
        assertTrue(hung[1] - hung[0] > plain[1] - plain[0] + 10, "a wider gap than the default");
    }

    @Test
    void narrowHangingIndentKeepsTheDefaultPlace() {
        Paragraph base = new Paragraph("p", RichText.of("Item"))
                .withList(Paragraph.BULLET, 0).withListFormat("x");
        float[] plain = labelAndText(base.withIndent(20));
        float[] word = labelAndText(base.withIndents(20, -18, 0));
        assertEquals(plain[0], word[0], 0.01f, "a Word-sized hanging indent is unchanged");
    }
}
