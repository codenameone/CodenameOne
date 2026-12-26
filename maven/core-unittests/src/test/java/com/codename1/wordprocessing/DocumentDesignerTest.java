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
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The design wizard: structure analysis, the typographic rules it applies, and that the
/// result survives DOCX as named styles.
class DocumentDesignerTest extends UITestBase {
    private static final TextStyle BODY = TextStyle.DEFAULT.withSize(10).withFont("Comic Sans MS")
            .withColor(0xff00ff);

    private static Paragraph para(String id, String text, TextStyle s) {
        return new Paragraph(id, RichText.of(text, s));
    }

    /// An ugly document: no heading styles, headings faked by bold and size, a skipped level.
    private static Document ugly() {
        List<Block> b = new ArrayList<Block>();
        b.add(para("p1", "Quarterly Results", BODY.withSize(20).withBold(true)));
        b.add(para("p2", "Overview", BODY.withSize(14).withBold(true)));
        b.add(para("p3", "Revenue grew this quarter across every region we serve, led by new accounts.", BODY));
        b.add(para("p4", "Details", BODY.withBold(true)));
        b.add(para("p5", "The details follow in the table below, with one row per region.", BODY));
        List<List<List<Block>>> cells = new ArrayList<List<List<Block>>>();
        String[][] data = {{"Region", "Sales"}, {"North", "1,200"}, {"South", "950"}, {"East", "1,410"}};
        int id = 0;
        for (String[] row : data) {
            List<List<Block>> r = new ArrayList<List<Block>>();
            for (String v : row) {
                List<Block> cell = new ArrayList<Block>();
                cell.add(para("c" + (id++), v, BODY));
                r.add(cell);
            }
            cells.add(r);
        }
        b.add(new Table("t1", cells, null, 0));
        b.add(para("p6", "Table 1 Sales by region", BODY));
        b.add(new Paragraph("p7", "Heading3", null, "", 0, 1, 0, 0, 0, 1, false, false,
                RichText.of("Outlook", BODY)));
        b.add(para("p8", "We expect the next quarter to continue the trend.", BODY));
        return new Document(b, PageSpec.A4, "t", 100, new ArrayList<Comment>(), false);
    }

    @Test
    void analysisFindsFakeHeadingsTitleCaptionAndTable() {
        DocumentDesigner.Analysis a = DocumentDesigner.analyse(ugly());
        assertEquals(10f, a.bodySize);
        assertEquals(DocumentDesigner.TITLE, a.role(0));
        assertEquals(DocumentDesigner.HEADING, a.role(1));
        assertTrue(a.isInferred(1));
        assertEquals(DocumentDesigner.BODY, a.role(2));
        assertEquals(DocumentDesigner.HEADING, a.role(3));
        assertEquals(DocumentDesigner.TABLE, a.role(5));
        assertEquals(DocumentDesigner.CAPTION, a.role(6));
        // the bigger fake heading outranks the smaller one, and no heading skips a level
        assertEquals(1, a.level(1));
        assertEquals(2, a.level(3));
        assertTrue(a.level(7) <= 3);
    }

    @Test
    void sentencesAndTrailingBoldLinesAreNotHeadings() {
        List<Block> b = new ArrayList<Block>();
        b.add(para("p1", "This bold sentence ends with a period.", BODY.withBold(true)));
        b.add(para("p2", "Body.", BODY));
        b.add(para("p3", "Last bold line", BODY.withBold(true)));
        DocumentDesigner.Analysis a = DocumentDesigner.analyse(
                new Document(b, PageSpec.A4, "t", 9, new ArrayList<Comment>(), false));
        assertEquals(DocumentDesigner.BODY, a.role(0));
        // nothing follows it, so it heads nothing
        assertEquals(DocumentDesigner.BODY, a.role(2));
    }

    @Test
    void appliedDocumentMeetsMeasureScaleAndSpacingRules() {
        for (DesignSystem d : DesignSystem.builtIn()) {
            Document out = DocumentDesigner.apply(ugly(), d);
            float cpl = DocumentDesigner.charsPerLine(out, d);
            assertTrue(cpl >= 45 && cpl <= 75, d.name + " measure " + cpl);
            float u = d.unit();
            Paragraph title = (Paragraph) out.blocks.get(0);
            Paragraph h1 = (Paragraph) out.blocks.get(1);
            Paragraph h2 = (Paragraph) out.blocks.get(3);
            Paragraph h3 = (Paragraph) out.blocks.get(7);
            Paragraph body = (Paragraph) out.blocks.get(2);
            assertEquals("Title", title.style);
            assertEquals("Heading1", h1.style);
            assertEquals("Heading2", h2.style);
            assertEquals("Heading3", h3.style);
            assertEquals(DocumentDesigner.BODY_STYLE, body.style);
            float t = title.text.runStyle(0).size;
            float s1 = h1.text.runStyle(0).size;
            float s2 = h2.text.runStyle(0).size;
            float s3 = h3.text.runStyle(0).size;
            float sb = body.text.runStyle(0).size;
            assertTrue(t > s1 && s1 > s2 && s2 > s3 && s3 > sb, d.name + " scale");
            assertEquals(d.ratio, s2 / s3, 0.08f);
            assertEquals(d.baseSize, sb, 0.01f);
            for (Paragraph h : new Paragraph[] {h1, h2, h3}) {
                assertTrue(h.before > h.after, d.name + " heading spacing");
                assertTrue(h.keepNext);
                assertEquals(d.headingFont(null), h.text.runStyle(0).font);
            }
            for (Block x : out.blocks) {
                if (x instanceof Paragraph) {
                    Paragraph p = (Paragraph) x;
                    assertEquals(0, p.before % u, 0.001f, d.name + " before on grid");
                    assertEquals(0, p.after % u, 0.001f, d.name + " after on grid");
                }
            }
            assertEquals(d.bodyFont(null), body.text.runStyle(0).font);
            assertEquals(d.textColor, body.text.runStyle(0).color);
            assertTrue(body.lineSpacing >= 1.2f && body.lineSpacing <= 1.5f);
            Table tb = (Table) out.blocks.get(5);
            assertEquals(1, tb.headerRows);
            assertEquals(Paragraph.RIGHT, ((Paragraph) tb.cell(1, 1).get(0)).align);
            assertFalse(Paragraph.RIGHT.equals(((Paragraph) tb.cell(1, 0).get(0)).align));
            assertEquals(d.headerFill, tb.cellFormat(0, 0).shading);
            assertEquals(d.bandFill, tb.cellFormat(2, 0).shading);
            assertTrue(((Paragraph) tb.cell(0, 0).get(0)).text.runStyle(0).bold);
        }
    }

    @Test
    void fontsFallBackToWhatTheTargetCarries() {
        assertEquals("Arial", DesignSystem.MODERN.bodyFont(new String[] {"arial", "Times New Roman"}));
        assertEquals("Calibri", DesignSystem.MODERN.bodyFont(new String[] {"Nothing"}));
        Document out = DocumentDesigner.apply(ugly(), DesignSystem.EDITORIAL, new String[] {"Georgia", "Arial"});
        assertEquals("Georgia", ((Paragraph) out.blocks.get(1)).text.runStyle(0).font);
        assertEquals("Arial", ((Paragraph) out.blocks.get(2)).text.runStyle(0).font);
    }

    @Test
    void applyingOnAModelIsOneUndoStep() {
        DocumentModel m = new DocumentModel(ugly());
        Document before = m.getDocument();
        DocumentDesigner.apply(m, DesignSystem.CLASSIC);
        assertFalse(before.equals(m.getDocument()));
        assertTrue(m.undo());
        assertEquals(before, m.getDocument());
    }

    @Test
    void docxRoundTripKeepsTheNamedStyles() throws Exception {
        Document out = DocumentDesigner.apply(ugly(), DesignSystem.REPORT);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        out.write(bytes, Document.Format.DOCX);
        Document back = Document.read(new ByteArrayInputStream(bytes.toByteArray()), Document.Format.DOCX);
        StyleDef bodyDef = back.styleDef(DocumentDesigner.BODY_STYLE);
        assertNotNull(bodyDef);
        assertEquals(DesignSystem.REPORT.bodyFont(null), bodyDef.font);
        assertNotNull(back.styleDef(DocumentDesigner.CAPTION_STYLE));
        List<String> styles = new ArrayList<String>();
        float bodyAfter = -1;
        for (Block x : back.blocks) {
            if (x instanceof Paragraph) {
                Paragraph p = (Paragraph) x;
                styles.add(p.style);
                if (DocumentDesigner.BODY_STYLE.equals(p.style)) {
                    bodyAfter = p.after;
                }
            }
        }
        assertTrue(styles.contains("Title"), styles.toString());
        assertTrue(styles.contains("Heading1"), styles.toString());
        assertTrue(styles.contains("Heading2"), styles.toString());
        assertTrue(styles.contains(DocumentDesigner.CAPTION_STYLE), styles.toString());
        assertEquals(2 * DesignSystem.REPORT.unit(), bodyAfter, 0.01f);
        assertTrue(((Paragraph) back.blocks.get(1)).keepNext);
        assertEquals(DesignSystem.REPORT.headingFont(null), back.theme.majorFont);
    }

    @Test
    void wideLandscapePageRunsInTwoColumns() {
        Document portrait = ugly();
        Document landscape = portrait.withPage(PageSpec.A4.rotated());
        for (DesignSystem d : DesignSystem.builtIn()) {
            assertEquals(1, DocumentDesigner.apply(portrait, d).page.columns, d.name);
            PageSpec wide = DocumentDesigner.apply(landscape, d).page;
            assertEquals(2, wide.columns, d.name);
            assertTrue(wide.left < wide.width / 4, d.name);
        }
    }
}
