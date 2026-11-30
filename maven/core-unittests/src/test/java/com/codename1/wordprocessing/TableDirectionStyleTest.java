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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Right-to-left tables and custom table styles: the model, the layout, PDF export and every
/// editable format.
class TableDirectionStyleTest extends UITestBase {
    private static Table styled() {
        return Table.ofText("t1", new String[][] {{"a", "b"}, {"c", "d"}, {"e", "f"}})
                .withCustomStyle("Ledger", 0x112233, 0xaabbcc, -1).withRtl(true);
    }

    private static Document doc(Block b) {
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(b);
        return new Document(blocks, PageSpec.LETTER, null, 1);
    }

    private static Table roundTrip(Table t, Document.Format f) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc(t).write(out, f);
        Document back = Document.read(new ByteArrayInputStream(out.toByteArray()), f);
        for (Block b : back.blocks) {
            if (b instanceof Table) {
                return (Table) b;
            }
        }
        throw new AssertionError("no table in " + f);
    }

    private static void assertSameStyle(Table got) {
        assertEquals("Ledger", got.style());
        assertArrayEquals(new int[] {0x112233, 0xaabbcc, -1}, got.customStyleColors());
        assertTrue(got.rtl());
        assertEquals(0x112233, got.styleFill(0, 1));
    }

    @Test
    void survivesDocx() throws IOException {
        assertSameStyle(roundTrip(styled(), Document.Format.DOCX));
    }

    @Test
    void survivesOdt() throws IOException {
        assertSameStyle(roundTrip(styled(), Document.Format.ODT));
    }

    @Test
    void survivesNative() throws IOException {
        Table t = styled();
        assertEquals(t, roundTrip(t, Document.Format.NATIVE));
    }

    @Test
    void modelEditsAndRemoval() {
        Table t = styled();
        assertEquals(0xaabbcc, t.styleFill(1, 0));
        Table changed = t.withCustomStyle("Ledger", 0xff0000, -1, 0x00ff00);
        assertEquals(0xff0000, changed.styleFill(0, 0));
        assertFalse(t.equals(changed));
        Table gone = t.withCustomStyle(null, 0, 0, 0);
        assertEquals("", gone.style());
        assertNull(gone.customStyleColors());
        assertEquals(-1, gone.styleFill(0, 0));
        assertNull(t.withStyle("TableGrid").customStyleColors());
        assertFalse(t.withRtl(false).rtl());
        assertNull(Table.ofText("t2", new String[][] {{"x"}}).customStyleColors());
    }

    @Test
    void rtlMirrorsColumnsInLayoutAndPdf() throws IOException {
        Table plain = Table.ofText("t1", new String[][] {{"a", "b"}});
        float ltrA = find(plain, "a");
        float ltrB = find(plain, "b");
        float rtlA = find(plain.withRtl(true), "a");
        assertTrue(ltrA < ltrB, "ltr first column on the left");
        assertTrue(rtlA > ltrB - 1, "rtl first column on the right: " + rtlA + " vs " + ltrB);
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        PdfExport.write(doc(styled()), pdf);
        assertTrue(pdf.size() > 100);
        boolean fill = false;
        for (LayoutItem i : new DocumentLayout(doc(styled()), DocumentLayoutTest.FIXED).getPage(0).getItems()) {
            fill |= i.kind == LayoutItem.FILL && i.color == 0x112233;
        }
        assertTrue(fill, "custom style header fill painted");
    }

    private static float find(Table t, String s) {
        for (LayoutItem i : new DocumentLayout(doc(t), DocumentLayoutTest.FIXED).getPage(0).getItems()) {
            if (i.kind == LayoutItem.TEXT && s.equals(i.text)) {
                return i.x;
            }
        }
        throw new AssertionError("no " + s);
    }
}
