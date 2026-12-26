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
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Content controls: the model, the boundary the layout draws, and the formats that carry them.
class ContentControlTest extends UITestBase {
    private static ContentControl[] samples() {
        return new ContentControl[] {
            new ContentControl(ContentControl.RICH_TEXT, "rt", "Rich", "Hello"),
            new ContentControl(ContentControl.PLAIN_TEXT, "pt", "Plain", null, "Type a name", null,
                    null, null, false, false, true, false),
            new ContentControl(ContentControl.PICTURE, "pic", "Logo", null),
            new ContentControl(ContentControl.BUILDING_BLOCK, "bb", "Block", "Quick part", null, null,
                    null, "Quick Parts", false, false, false, false),
            new ContentControl(ContentControl.CHECK_BOX, "cb", "Agree", null, null, null, null, null,
                    true, false, false, false),
            new ContentControl(ContentControl.COMBO_BOX, "co", "Color", "Red", null,
                    new String[] {"Red", "Gr|een", "Blue"}, null, null, false, false, false, false),
            new ContentControl(ContentControl.DROP_DOWN, "dd", "Size", "M", null,
                    new String[] {"S", "M", "L"}, null, null, false, true, true, false),
            new ContentControl(ContentControl.DATE, "dt", "Due", "3/4/2026", null, null, "M/d/yyyy",
                    null, false, false, false, false),
            new ContentControl(ContentControl.REPEATING_SECTION, "rs", "Lines", null, null,
                    new String[] {"First item", "Second item"}, null, null, false, false, false, false)
        };
    }

    private static Document doc(ContentControl[] cs) {
        List<Block> blocks = new ArrayList<Block>();
        for (int i = 0; i < cs.length; i++) {
            RichText t = new RichText.Builder().append("A ", TextStyle.DEFAULT)
                    .append(cs[i], TextStyle.DEFAULT).append(" z", TextStyle.DEFAULT).build();
            blocks.add(new Paragraph("p" + i, t));
        }
        return new Document(blocks, DocumentLayoutTest.SMALL, null, 1000);
    }

    private static List<ContentControl> controls(Document d) {
        List<ContentControl> out = new ArrayList<ContentControl>();
        for (Block b : d.blocks) {
            if (b instanceof Paragraph) {
                RichText t = ((Paragraph) b).text;
                for (int i = 0; i < t.runCount(); i++) {
                    if (t.runObject(i) instanceof ContentControl) {
                        out.add((ContentControl) t.runObject(i));
                    }
                }
            }
        }
        return out;
    }

    @Test
    void roundTripsThroughDocxOdtAndNative() throws IOException {
        ContentControl[] cs = samples();
        Document d = doc(cs);
        Document.Format[] formats = {Document.Format.DOCX, Document.Format.ODT, Document.Format.NATIVE};
        for (Document.Format f : formats) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            d.write(out, f);
            List<ContentControl> got = controls(Document.read(new ByteArrayInputStream(out.toByteArray()), f));
            assertEquals(cs.length, got.size(), f.toString());
            for (int i = 0; i < cs.length; i++) {
                ContentControl a = cs[i];
                ContentControl b = got.get(i);
                String m = f + " " + a.typeName();
                assertEquals(a.type, b.type, m);
                assertEquals(a.tag, b.tag, m);
                assertEquals(a.title, b.title, m);
                assertEquals(a.text, b.text, m);
                assertEquals(a.checked, b.checked, m);
                assertEquals(a.lockContent, b.lockContent, m);
                assertEquals(a.lockControl, b.lockControl, m);
                assertEquals(a.itemCount(), b.itemCount(), m);
                for (int k = 0; k < a.itemCount(); k++) {
                    assertEquals(a.item(k), b.item(k), m);
                }
                if (a.isShowingPlaceholder()) {
                    assertEquals(a.placeholder, b.placeholder, m);
                }
                if (a.type == ContentControl.DATE) {
                    assertEquals(a.dateFormat, b.dateFormat, m);
                }
                if (a.type == ContentControl.BUILDING_BLOCK) {
                    assertEquals(a.gallery, b.gallery, m);
                }
            }
        }
    }

    @Test
    void readsWordBlockRepeatingSection() throws IOException {
        ContentControl rs = samples()[8];
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc(new ContentControl[] {rs}).write(out, Document.Format.DOCX);
        assertTrue(controls(Document.read(new ByteArrayInputStream(out.toByteArray()),
                Document.Format.DOCX)).get(0).equals(rs));
    }

    @Test
    void showsValuesPlaceholdersAndDesignLabels() {
        ContentControl[] cs = samples();
        assertEquals("Hello", cs[0].displayText());
        assertEquals("Type a name", cs[1].displayText());
        assertTrue(cs[1].isShowingPlaceholder());
        assertEquals("[X]", cs[4].displayText());
        assertEquals("[ ]", cs[4].withChecked(false).displayText());
        assertEquals("First item / Second item", cs[8].displayText());
        assertEquals("[Rich: Hello]", cs[0].withDesign(true).displayText());
        assertEquals("pt", cs[1].withProperties("pt", null, null).label());
        assertEquals("Click here to enter text.", cs[1].withProperties("pt", "", "").placeholder);
        assertEquals(ContentControl.DROP_DOWN, ContentControl.typeOf("dropDownList"));
        assertEquals(-1, ContentControl.typeOf("nope"));
        String[] items = {"a|b", "c\\d", ""};
        String[] back = ContentControl.splitItems(ContentControl.joinItems(items));
        assertEquals(3, back.length);
        assertEquals("a|b", back[0]);
        assertEquals("c\\d", back[1]);
        assertEquals("", back[2]);
    }

    @Test
    void formatsDates() {
        assertEquals("3/4/2026", ContentControl.formatDate("M/d/yyyy", 2026, 3, 4));
        assertEquals("04 March 26", ContentControl.formatDate("dd MMMM yy", 2026, 3, 4));
        assertEquals("2026-03-04", ContentControl.formatDate("yyyy-MM-dd", 2026, 3, 4));
        assertEquals("Mar", ContentControl.formatDate("MMM", 2026, 3, 4));
        assertEquals("1/2/2027", samples()[7].withDate(2027, 1, 2).text);
    }

    @Test
    void layoutDrawsBoundaryAndPdfExports() throws IOException {
        Document d = doc(new ContentControl[] {samples()[1].withDesign(true)});
        DocumentLayout l = new DocumentLayout(d, DocumentLayoutTest.FIXED);
        int lines = 0;
        boolean label = false;
        boolean shade = false;
        for (LayoutItem it : l.getPage(0).getItems()) {
            if (it.kind == LayoutItem.LINE) {
                lines++;
            } else if (it.kind == LayoutItem.FILL) {
                shade = true;
            } else if (it.kind == LayoutItem.TEXT && it.text.indexOf("[Plain:") >= 0) {
                label = true;
            }
        }
        assertEquals(4, lines);
        assertTrue(shade);
        assertTrue(label);
        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        PdfExport.write(d, pdf);
        assertTrue(pdf.size() > 100);
    }

    @Test
    void unnamedUntypedSdtKeepsItsContent() throws IOException {
        ContentControl plain = new ContentControl(ContentControl.RICH_TEXT, null, null, "x");
        assertFalse(plain.isShowingPlaceholder());
        assertEquals("x", plain.valueText());
    }

    @Test
    void sourcePropsSurviveUntilAPropertyChanges() {
        ContentControl c = new ContentControl(ContentControl.PLAIN_TEXT, "t", "T", "v")
                .withSourceProps("<w:sdtPr><w:id w:val=\"5\"/></w:sdtPr>", "<w:sdtEndPr/>");
        assertEquals("<w:sdtPr><w:id w:val=\"5\"/></w:sdtPr><w:sdtEndPr/>", c.withText("w").sourceMarkup());
        assertEquals(null, c.withProperties("u", "T", null).sourceMarkup());
        assertEquals(null, c.withText("").sourceMarkup());
        assertEquals(null, new ContentControl(ContentControl.PLAIN_TEXT, "t", "T", "v").sourceMarkup());
    }
}
