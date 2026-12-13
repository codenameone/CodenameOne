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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// SmartArt, charts and ink: the editable source, its marks, and every format.
class DrawingGraphicTest extends UITestBase {
    private static final String OUTLINE = "Plan\n\tScope\n\tBudget\nBuild\nShip";
    private static final String DATA = "\tNorth\tSouth\nQ1\t4\t2.5\nQ2\t6\t3\nQ3\t5|x\t7";

    private static DrawingGraphic[] samples() {
        return new DrawingGraphic[] {
            DrawingGraphic.smartArt("list", 1, OUTLINE),
            DrawingGraphic.smartArt("process", 2, OUTLINE),
            DrawingGraphic.smartArt("cycle", 3, OUTLINE),
            DrawingGraphic.smartArt("hierarchy", 4, OUTLINE),
            DrawingGraphic.smartArt("pyramid", 0, OUTLINE),
            DrawingGraphic.chart("column", "Sales", DATA, DrawingGraphic.LEGEND | DrawingGraphic.LABELS),
            DrawingGraphic.chart("bar", "", DATA, DrawingGraphic.LABELS),
            DrawingGraphic.chart("line", "Trend", DATA, DrawingGraphic.LEGEND),
            DrawingGraphic.chart("pie", "Share", DATA, DrawingGraphic.LEGEND | DrawingGraphic.LABELS),
            DrawingGraphic.ink().withStroke(DrawingGraphic.PEN, 0x112233, 2, new float[] {1, 2, 30, 40, 60, 5})
                .withStroke(DrawingGraphic.HIGHLIGHTER, 0xffff00, 12, new float[] {5, 50, 90, 50})};
    }

    private static Picture pic(DrawingShape s) {
        return Picture.shape("i1", s, 288, 144).withWrap(Picture.SQUARE, Picture.LEFT, 6, 9);
    }

    private static Document doc(Picture p) {
        List<Block> blocks = new ArrayList<Block>();
        blocks.add(new Paragraph("p0", RichText.of("before", TextStyle.DEFAULT)));
        blocks.add(new Paragraph("p1", RichText.of(p, TextStyle.DEFAULT)));
        return new Document(blocks, PageSpec.LETTER, "t", 1, new ArrayList<Comment>(), false);
    }

    private static Picture back(Picture p, Document.Format f) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc(p).write(out, f);
        Document d = Document.read(new ByteArrayInputStream(out.toByteArray()), f);
        for (int i = 0; i < d.size(); i++) {
            if (d.get(i) instanceof Picture) {
                return (Picture) d.get(i);
            }
            if (d.get(i) instanceof Paragraph) {
                RichText t = ((Paragraph) d.get(i)).text;
                for (int c = 0; c < t.length(); c++) {
                    if (t.objectAt(c) instanceof Picture) {
                        return (Picture) t.objectAt(c);
                    }
                }
            }
        }
        throw new AssertionError(f + " lost the drawing");
    }

    @Test
    void sourceSurvivesEveryFormat() throws IOException {
        Document.Format[] formats = {Document.Format.NATIVE, Document.Format.DOCX, Document.Format.ODT};
        List<DrawingShape> shapes = new ArrayList<DrawingShape>();
        for (DrawingGraphic g : samples()) {
            shapes.add(DrawingShape.of(g));
        }
        shapes.add(DrawingShape.of(samples()[0]).withRotation(-30));
        shapes.add(DrawingShape.of("rect").withText("Down").withVerticalText(true).withRotation(45));
        for (Document.Format f : formats) {
            for (DrawingShape s : shapes) {
                Picture got = back(pic(s), f);
                assertNotNull(got.shape, f + " kept no drawing");
                assertEquals(s, got.shape, f + " drawing " + s.nativeValue() + " " + s.extraValue() + " vs " + got.shape.nativeValue() + " " + got.shape.extraValue());
            }
        }
        assertEquals(330, shapes.get(shapes.size() - 2).rotation);
    }

    private static String part(Picture p, Document.Format f, String name) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc(p).write(out, f);
        java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(
                new ByteArrayInputStream(out.toByteArray()));
        java.util.zip.ZipEntry e;
        while ((e = z.getNextEntry()) != null) {
            if (name.equals(e.getName())) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = z.read(buf)) > 0) {
                    b.write(buf, 0, n);
                }
                return new String(b.toByteArray(), "UTF-8");
            }
        }
        throw new AssertionError(name + " missing");
    }

    private static int count(String s, String what) {
        int n = 0;
        for (int i = s.indexOf(what); i >= 0; i = s.indexOf(what, i + 1)) {
            n++;
        }
        return n;
    }

    @Test
    void otherApplicationsSeeTheContent() throws IOException {
        DrawingGraphic[] g = samples();
        // SmartArt: filled shapes and every outline item's text, in both formats
        // DOCX writes real SmartArt: the data model Word edits, and a drawing part it shows
        String docx = part(pic(DrawingShape.of(g[0])), Document.Format.DOCX, "word/document.xml");
        assertTrue(docx.contains("<dgm:relIds "), "a SmartArt diagram");
        String data = part(pic(DrawingShape.of(g[0])), Document.Format.DOCX, "word/diagrams/data1.xml");
        assertTrue(data.contains("<dgm:dataModel "), "the data model");
        docx = part(pic(DrawingShape.of(g[0])), Document.Format.DOCX, "word/diagrams/drawing1.xml");
        assertTrue(count(docx, "<a:custGeom>") >= 3, "the boxes as freeform shapes");
        assertTrue(docx.contains("<a:solidFill><a:srgbClr"), "filled boxes");
        String odt = part(pic(DrawingShape.of(g[0])), Document.Format.ODT, "content.xml");
        assertTrue(odt.contains("<draw:g ") && odt.contains("cn1:cn1drawing="), "a group with the source");
        assertTrue(count(odt, "<draw:path ") >= 3, "the boxes as paths");
        assertTrue(odt.contains("draw:fill=\"solid\""), "filled boxes");
        for (String item : new String[] {"Plan", "Scope", "Budget", "Build", "Ship"}) {
            assertTrue(docx.contains(">" + item + "<"), "DOCX text " + item);
            assertTrue(odt.contains(">" + item + "<"), "ODT text " + item);
        }
        // a chart: title, legend, category labels and data labels
        docx = part(pic(DrawingShape.of(g[5])), Document.Format.DOCX, "word/document.xml");
        odt = part(pic(DrawingShape.of(g[5])), Document.Format.ODT, "content.xml");
        for (String label : new String[] {"Sales", "North", "South", "Q1", "Q3", "2.5"}) {
            assertTrue(docx.contains(">" + label + "<"), "DOCX chart " + label);
            assertTrue(odt.contains(">" + label + "<"), "ODT chart " + label);
        }
        // ink: one freeform path per stroke, the highlighter translucent
        docx = part(pic(DrawingShape.of(g[9])), Document.Format.DOCX, "word/document.xml");
        odt = part(pic(DrawingShape.of(g[9])), Document.Format.ODT, "content.xml");
        assertEquals(2, count(docx, "<a:custGeom>"));
        assertTrue(docx.contains("<a:srgbClr val=\"112233\"/>") && docx.contains("<a:alpha val=\"40000\"/>"));
        assertEquals(2, count(odt, "<draw:path "));
        assertTrue(odt.contains("svg:stroke-color=\"#112233\"") && odt.contains("draw:opacity=\"40%\""));
    }

    @Test
    void numericChartIsALiveDocxChartThatReadsBackExactly() throws IOException {
        // all numbers: Word gets a real chart part, and the source still comes back unchanged
        DrawingGraphic g = DrawingGraphic.chart("column", "Sales",
                "\tNorth\tSouth\nQ1\t4\t2.5\nQ2\t6\t3\nQ3\t5\t7", 3);
        Picture p = pic(DrawingShape.of(g));
        String chart = part(p, Document.Format.DOCX, "word/charts/chart1.xml");
        for (String label : new String[] {"Sales", "North", "South", "Q1", "Q3", "2.5"}) {
            assertTrue(chart.contains(">" + label + "<"), "DOCX chart part " + label);
        }
        assertTrue(part(p, Document.Format.DOCX, "word/document.xml").contains("<c:chart "));
        assertEquals(DrawingShape.of(g), back(p, Document.Format.DOCX).shape);
        // a cell that is not a number cannot live in a chart part, so that chart stays drawn
        String drawn = part(pic(DrawingShape.of(samples()[5])), Document.Format.DOCX, "word/document.xml");
        assertTrue(drawn.indexOf("<c:chart ") < 0, "text cell kept as a drawn group");
    }

    @Test
    void optionTheKindIgnoresStillWritesALiveChartPart() throws IOException {
        // a secondary axis left on after a combo became a line chart means nothing to a line,
        // and the part does not carry it: the chart is still a chart part, not a drawn group
        DrawingGraphic g = DrawingGraphic.chart("line", "Sales",
                "\tNorth\tSouth\nQ1\t4\t2.5\nQ2\t6\t3", DrawingGraphic.LEGEND | DrawingGraphic.SECONDARY);
        Picture p = pic(DrawingShape.of(g));
        assertTrue(part(p, Document.Format.DOCX, "word/document.xml").contains("<c:chart "));
        assertEquals(0, DrawingGraphic.flagsOf(g.toChartSpec()) & DrawingGraphic.SECONDARY);
    }

    @Test
    void encodeDecodesEscapes() {
        DrawingGraphic g = DrawingGraphic.chart("pie", "a|b\\c", DATA, 3);
        assertEquals(g, DrawingGraphic.decode(g.encode()));
        assertTrue(g.encode().indexOf('\n') < 0);
        assertNull(DrawingGraphic.decode("nonsense|x"));
        assertEquals("column", DrawingGraphic.chart("sunburst", "", "", 0).style);
        assertEquals("radar", DrawingGraphic.chart("radar", "", "", 0).style);
        assertEquals("list", DrawingGraphic.smartArt("zigzag", 99, "").style);
    }

    @Test
    void outlineEdits() {
        DrawingGraphic g = DrawingGraphic.smartArt("list", 0, OUTLINE);
        DrawingGraphic added = g.withItem(1, "People");
        assertEquals("\tPeople", added.lines().get(2));
        assertEquals("Scope", added.withLevel(1, -1).lines().get(1));
        assertEquals("\t\tBudget", g.withLevel(2, 1).lines().get(2));
        // the first line never goes deeper, and no line skips a level
        assertEquals(g, g.withLevel(0, 1));
        assertEquals(g.withLevel(2, 1), g.withLevel(2, 1).withLevel(2, 1));
    }

    @Test
    void inkEditsAndRecognition() {
        DrawingGraphic g = samples()[9];
        assertEquals(2, g.strokes().size());
        assertEquals(5, g.pointCount());
        assertEquals(1, g.erase(30, 40, 3).strokes().size());
        assertEquals(DrawingGraphic.HIGHLIGHTER, g.erase(30, 40, 3).strokes().get(0).tool);
        assertEquals(1, g.lasso(0, 0, 70, 45, true).strokes().size());
        assertEquals(1, g.lasso(0, 0, 70, 45, false).strokes().size());
        assertEquals(2, g.replay(4).strokes().size());
        assertEquals(1, g.replay(2).strokes().size());
        assertEquals(0x112233, g.strokes().get(0).color);
        assertEquals("line", DrawingGraphic.recognize(new float[] {0, 0, 50, 2, 100, 1}));
        assertEquals("rect", DrawingGraphic.recognize(new float[] {0, 0, 50, 0, 100, 0, 100, 30,
            100, 60, 50, 60, 0, 60, 0, 30, 0, 1}));
        float[] circle = new float[48];
        for (int i = 0; i < 24; i++) {
            circle[i * 2] = 50 + (float) Math.cos(i * Math.PI / 11.5) * 40;
            circle[i * 2 + 1] = 50 + (float) Math.sin(i * Math.PI / 11.5) * 40;
        }
        assertEquals("ellipse", DrawingGraphic.recognize(circle));
        assertNull(DrawingGraphic.recognize(new float[] {1, 1}));
    }

    @Test
    void everySampleMarksLaysOutPaintsAndExports() throws IOException {
        for (DrawingGraphic g : samples()) {
            List<DrawingGraphic.Mark> marks = g.marks(288, 144, 1);
            assertFalse(marks.isEmpty(), g.encode());
            Picture p = pic(DrawingShape.of(g).withRotation(15));
            com.codename1.ui.Image img = com.codename1.ui.Image.createImage(320, 200, 0xffffffff);
            LayoutPainter painter = new LayoutPainter(DocumentLayoutTest.FIXED);
            painter.paintPicture(img.getGraphics(), p, 10, 10, 288, 144);
            painter.setInkHidden(true);
            assertTrue(painter.isInkHidden());
            painter.paintPicture(img.getGraphics(), p, 10, 10, 288, 144);
            Document d = doc(p);
            DocumentLayout layout = new DocumentLayout(d, DocumentLayoutTest.FIXED);
            assertTrue(layout.getPageCount() > 0);
            ByteArrayOutputStream pdf = new ByteArrayOutputStream();
            PdfExport.write(d, pdf);
            assertTrue(pdf.size() > 100);
        }
    }

    @Test
    void chartTableReads() {
        DrawingGraphic g = DrawingGraphic.chart("column", "", DATA, 0);
        assertEquals(4, g.table().size());
        assertEquals("South", g.table().get(0).get(2));
        assertEquals("1.5", DrawingGraphic.num(1.5f));
        assertEquals("7", DrawingGraphic.num(7f));
    }
}
