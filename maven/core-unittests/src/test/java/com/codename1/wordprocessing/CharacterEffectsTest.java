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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Character effects: double lines, capitals, hidden text, relief, spacing, position and scale,
/// through every format that stores them and through layout.
class CharacterEffectsTest extends UITestBase {
    private static final int ALL = TextStyle.SMALL_CAPS | TextStyle.OUTLINE | TextStyle.SHADOW
            | TextStyle.EMBOSS | TextStyle.HIDDEN;

    private static TextStyle effects() {
        return TextStyle.DEFAULT.withSize(10).withEffect(TextStyle.DOUBLE_UNDERLINE, true)
                .withEffect(TextStyle.DOUBLE_STRIKE, true).withEffects(ALL
                        | TextStyle.DOUBLE_UNDERLINE | TextStyle.DOUBLE_STRIKE)
                .withSpacing(1.5f).withPosition(2).withScale(150);
    }

    private static Document doc(TextStyle s) {
        RichText text = new RichText.Builder().append("plain ", TextStyle.DEFAULT.withSize(10))
                .append("effects", s).build();
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(new Paragraph("p1", text));
        return new Document(blocks, PageSpec.LETTER, "t", 1, new ArrayList<Comment>(), false);
    }

    private static TextStyle back(TextStyle s, Document.Format f) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc(s).write(out, f);
        Document d = Document.read(new ByteArrayInputStream(out.toByteArray()), f);
        Paragraph p = (Paragraph) d.get(0);
        assertEquals("plain effects", p.plainText(), f + " kept the hidden run's text");
        return p.text.styleAt(8);
    }

    private static void assertEffects(TextStyle want, TextStyle got, String where) {
        assertEquals(want.effects, got.effects, where + " effects");
        assertTrue(got.underline && got.strike, where + " lines");
        assertEquals(want.spacing, got.spacing, 0.01f, where + " spacing");
        assertEquals(want.position, got.position, 0.01f, where + " position");
        assertEquals(want.scale, got.scale, where + " scale");
    }

    @Test
    void derivedStylesCarryEffects() {
        TextStyle s = effects();
        assertTrue(s.has(TextStyle.SMALL_CAPS) && s.underline && s.strike);
        assertEquals(s.effects, s.withBold(true).withSize(14).withColor(1).effects);
        assertNotEquals(s, s.withEffect(TextStyle.SHADOW, false));
        assertNotEquals(TextStyle.DEFAULT, TextStyle.DEFAULT.withSpacing(1));
        assertEquals(s.hashCode(), effects().hashCode());
        assertFalse(s.withUnderline(false).has(TextStyle.DOUBLE_UNDERLINE));
        assertFalse(s.withStrike(false).has(TextStyle.DOUBLE_STRIKE));
        assertEquals("ABC DEF-1", TextStyle.DEFAULT.withEffect(TextStyle.ALL_CAPS, true)
                .displayText("abc Def-1"));
        assertEquals("abc", TextStyle.DEFAULT.displayText("abc"));
    }

    @Test
    void docxKeepsEffects() throws IOException {
        assertEffects(effects(), back(effects(), Document.Format.DOCX), "docx");
        TextStyle caps = TextStyle.DEFAULT.withEffect(TextStyle.ALL_CAPS, true)
                .withEffect(TextStyle.ENGRAVE, true);
        assertEquals(caps.effects, back(caps, Document.Format.DOCX).effects);
    }

    @Test
    void odtKeepsEffects() throws IOException {
        assertEffects(effects(), back(effects(), Document.Format.ODT), "odt");
        TextStyle caps = TextStyle.DEFAULT.withEffect(TextStyle.ALL_CAPS, true)
                .withEffect(TextStyle.ENGRAVE, true);
        assertEquals(caps.effects, back(caps, Document.Format.ODT).effects);
    }

    @Test
    void nativeKeepsEffects() throws IOException {
        TextStyle got = back(effects(), Document.Format.NATIVE);
        assertEffects(effects(), got, "native");
        assertEquals(effects().withSize(got.size).withFont(got.font), got);
    }

    @Test
    void rtfKeepsVisibleEffects() throws IOException {
        TextStyle s = effects().withEffect(TextStyle.HIDDEN, false);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc(s).write(out, Document.Format.RTF);
        Document d = Document.read(new ByteArrayInputStream(out.toByteArray()), Document.Format.RTF);
        assertEffects(s, ((Paragraph) d.get(0)).text.styleAt(8), "rtf");
    }

    @Test
    void capitalsHiddenSpacingAndScaleMeasure() {
        Measurer m = EffectsMeasurer.wrap(DocumentLayoutTest.FIXED);
        TextStyle plain = TextStyle.DEFAULT.withSize(10);
        assertEquals(15, m.width("abc", plain), 0.01f);
        assertEquals(0, m.width("abc", plain.withEffect(TextStyle.HIDDEN, true)), 0.01f);
        assertEquals(15, new EffectsMeasurer(DocumentLayoutTest.FIXED, true)
                .width("abc", plain.withEffect(TextStyle.HIDDEN, true)), 0.01f);
        // small capitals: "A" at full size, "bc" folded at 80%
        assertEquals(5 + 8, m.width("Abc", plain.withEffect(TextStyle.SMALL_CAPS, true)), 0.01f);
        assertEquals(15 + 3, m.width("abc", plain.withSpacing(1)), 0.01f);
        assertEquals(30, m.width("abc", plain.withScale(200)), 0.01f);
    }

    @Test
    void hiddenTextTakesNoRoomInLayout() {
        TextStyle plain = TextStyle.DEFAULT.withSize(10);
        RichText shown = new RichText.Builder().append("one ", plain).append("two", plain).build();
        RichText hidden = new RichText.Builder().append("one ", plain)
                .append("two", plain.withEffect(TextStyle.HIDDEN, true)).build();
        assertTrue(right(shown) > right(hidden) + 10, right(shown) + " vs " + right(hidden));
        TextStyle raised = plain.withPosition(3);
        RichText up = new RichText.Builder().append("up", raised).build();
        LayoutItem a = first(new RichText.Builder().append("up", plain).build());
        LayoutItem b = first(up);
        assertEquals(a.baseline - 3, b.baseline, 0.01f);
    }

    private static DocumentLayout layout(RichText t) {
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(new Paragraph("p1", t));
        return new DocumentLayout(new Document(blocks, DocumentLayoutTest.SMALL, null, 1000),
                DocumentLayoutTest.FIXED);
    }

    private static float right(RichText t) {
        float r = 0;
        for (LayoutItem it : layout(t).getPage(0).getItems()) {
            if (it.kind == LayoutItem.TEXT) {
                r = Math.max(r, it.x + it.width);
            }
        }
        return r;
    }

    private static LayoutItem first(RichText t) {
        for (LayoutItem it : layout(t).getPage(0).getItems()) {
            if (it.kind == LayoutItem.TEXT && it.text != null && it.text.length() > 0) {
                return it;
            }
        }
        throw new AssertionError("no text item");
    }
}
