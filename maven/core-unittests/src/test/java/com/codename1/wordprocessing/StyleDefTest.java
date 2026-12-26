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

import com.codename1.junit.UITestBase;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Named style definitions: kept in the document, resolved by layout and kept by every codec.
class StyleDefTest extends UITestBase {
    private static final StyleDef BLUE = new StyleDef("Blue Note", "Arial", 16, 0x2050a0, true,
            true, false);

    private static Document doc() {
        List<Block> b = new ArrayList<Block>();
        b.add(new Paragraph("p1", RichText.of("Styled", TextStyle.DEFAULT)).withStyle("Blue Note"));
        b.add(new Paragraph("p2", RichText.of("Plain", TextStyle.DEFAULT)));
        return new Document(b, null, null, 10).withStyles(Arrays.asList(BLUE,
                new StyleDef("Heading1", null, 30, -1, false, false, false)));
    }

    private static Document roundTrip(Document d, Document.Format f) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, f);
        return Document.read(new ByteArrayInputStream(out.toByteArray()), f);
    }

    @Test
    void builtInNamesTakeNoDefinition() {
        Document d = doc();
        assertEquals(1, d.styles.size());
        assertNull(d.styleDef("Heading1"));
        assertEquals(BLUE, d.styleDef("Blue Note"));
    }

    @Test
    void layoutResolvesTheStyleByName() {
        DocumentLayout l = new DocumentLayout(doc(), DocumentLayoutTest.FIXED);
        boolean styled = false;
        boolean plain = false;
        for (LayoutItem i : l.getPage(0).getItems()) {
            if (i.kind == LayoutItem.TEXT && i.text.startsWith("Styled")) {
                assertEquals(16f, i.style.size, 0.01f);
                assertTrue(i.style.bold && i.style.italic);
                assertEquals(0x2050a0, i.style.color);
                styled = true;
            } else if (i.kind == LayoutItem.TEXT && i.text.startsWith("Plain")) {
                assertEquals(TextStyle.DEFAULT.size, i.style.size, 0.01f);
                plain = true;
            }
        }
        assertTrue(styled && plain);
    }

    @Test
    void everyFormatKeepsTheDefinitions() throws IOException {
        Document.Format[] fs = {Document.Format.DOCX, Document.Format.ODT, Document.Format.NATIVE};
        for (Document.Format f : fs) {
            Document back = roundTrip(doc(), f);
            assertEquals(BLUE, back.styleDef("Blue Note"), f.toString());
            assertEquals("Blue Note", ((Paragraph) back.get(0)).style, f.toString());
        }
    }
}
