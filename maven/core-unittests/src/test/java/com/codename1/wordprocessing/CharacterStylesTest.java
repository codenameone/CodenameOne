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
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Character styles: a named style on runs, kept by every format that stores one.
class CharacterStylesTest extends UITestBase {
    private static Document doc() {
        StyleDef strong = new StyleDef("Key Term", null, 0, 0x2050a0, true, false, false)
                .withCharacter(true);
        TextStyle styled = strong.applyToRun(TextStyle.DEFAULT.withSize(10));
        RichText text = new RichText.Builder().append("plain ", TextStyle.DEFAULT.withSize(10))
                .append("styled", styled).build();
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(new Paragraph("p1", text));
        List<StyleDef> defs = new ArrayList<StyleDef>();
        defs.add(strong);
        return new Document(blocks, PageSpec.LETTER, "t", 1, new ArrayList<Comment>(), false)
                .withStyles(defs);
    }

    private static Document back(Document.Format f) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc().write(out, f);
        return Document.read(new ByteArrayInputStream(out.toByteArray()), f);
    }

    @Test
    void applyingStyleSetsPropertiesAndName() {
        TextStyle s = ((Paragraph) doc().get(0)).text.styleAt(8);
        assertTrue(s.bold);
        assertEquals(0x2050a0, s.color);
        assertEquals("Key Term", s.charStyle);
        assertEquals("", s.withCharStyle(null).charStyle);
    }

    @Test
    void formatsKeepCharacterStyle() throws IOException {
        Document.Format[] formats = {Document.Format.DOCX, Document.Format.ODT, Document.Format.NATIVE};
        for (Document.Format f : formats) {
            Document d = back(f);
            Paragraph p = (Paragraph) d.get(0);
            assertEquals("plain styled", p.plainText(), f + " text");
            TextStyle s = p.text.styleAt(8);
            assertEquals("Key Term", s.charStyle, f + " run style");
            assertTrue(s.bold, f + " bold");
            assertEquals("", p.text.styleAt(1).charStyle, f + " plain run");
            StyleDef def = d.styleDef("Key Term");
            assertNotNull(def, f + " definition");
            assertTrue(def.character, f + " is a character style");
        }
    }
}
