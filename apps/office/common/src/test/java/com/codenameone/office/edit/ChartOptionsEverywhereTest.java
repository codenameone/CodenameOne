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
package com.codenameone.office.edit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.presentation.ChartElement;
import com.codename1.presentation.ChartSpec;
import com.codename1.presentation.SlideElement;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.testing.junit.RunOnEdt;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DrawingGraphic;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.Picture;
import com.codenameone.office.commands.CommandSet;
import com.codenameone.office.model.PartKind;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;

/// The chart options (grouping, trendline, labels, legend, title and a combo's secondary
/// axis) are commands of the same ids in Docs, Slides and Sheets, and a Word document keeps
/// a chart as a real chart part.
@CodenameOneTest
public class ChartOptionsEverywhereTest {
    private static DrawingGraphic chart(Document d) {
        for (Paragraph p : DocWalk.paragraphs(d)) {
            for (int i = 0; i < p.text.length(); i++) {
                Object o = p.text.objectAt(i);
                if (o instanceof Picture && ((Picture) o).shape != null && ((Picture) o).shape.graphic != null
                        && ((Picture) o).shape.graphic.isChart()) {
                    return ((Picture) o).shape.graphic;
                }
            }
        }
        return null;
    }

    @Test
    @RunOnEdt
    public void docsChartOptionsAndDocxChartPart() throws Exception {
        DocCommandsTest.Doc d = new DocCommandsTest.Doc();
        assertNull(d.run("insert.chart", "Column"));
        assertNull(d.run("chart.type", "Combo"));
        assertNull(d.run("chart.grouping", "Stacked"));
        assertNull(d.run("chart.secondaryAxis", "on"));
        assertNull(d.run("chart.title", "Sales"));
        ChartSpec s = chart(d.view.getModel().getDocument()).toChartSpec();
        assertEquals(ChartSpec.COMBO, s.getKind());
        assertEquals(ChartSpec.STACKED, s.getGrouping());
        assertTrue(s.isSecondaryAxis());
        assertNull(d.run("chart.grouping", "Side by side"));
        assertNull(d.run("chart.trendline", "Linear"));
        assertNull(d.run("chart.type", "Line"));
        assertTrue(d.run("chart.trendline", "Sideways") != null);

        Document doc = d.view.getModel().getDocument();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc.write(out, Document.Format.DOCX);
        boolean part = false;
        ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(out.toByteArray()));
        for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
            part |= "word/charts/chart1.xml".equals(e.getName());
        }
        assertTrue(part, "the chart is written as a chart part");
        DrawingGraphic back = chart(Document.read(new ByteArrayInputStream(out.toByteArray()),
                Document.Format.DOCX));
        assertNotNull(back, "the chart part reads back as a chart");
        ChartSpec b = back.toChartSpec();
        assertEquals("line", b.getKind());
        assertEquals("Sales", b.getTitle());
        assertEquals(ChartSpec.TREND_LINEAR, b.getTrendline());
        assertEquals(chart(doc).body, back.body, "the data survives");

        ByteArrayOutputStream pdf = new ByteArrayOutputStream();
        com.codename1.wordprocessing.PdfExport.write(doc, pdf);
        String text = new String(pdf.toByteArray(), "ISO-8859-1");
        // charts are vectors in the PDF since the shared renderer drew them there
        // (VectorChartPdfTest checks the strings); here: drawn, and not as a raster
        assertTrue(text.indexOf("/Image") < 0, "the PDF draws the chart, not a picture of it");
        assertTrue(pdf.size() > 1000, "the page carries the chart");
    }

    @Test
    @RunOnEdt
    public void deckChartOptions() throws Exception {
        PartEditors.DeckEditor ed = (PartEditors.DeckEditor) PartEditors.open(PartKind.DECK, PartKind.DECK.empty());
        ToolStrips strips = new ToolStrips(ed);
        strips.build(ed::undo, ed::redo, k -> { });
        CommandSet set = strips.getCommands();
        assertTrue(set.run("chart.grouping", "Stacked") != null, "no chart selected");
        assertNull(set.run("insert.chart", "Column"));
        assertNull(set.run("chart.grouping", "Stacked to 100%"));
        assertNull(set.run("chart.dataLabels", "on"));
        assertNull(set.run("chart.legend", "off"));
        assertNull(set.run("chart.title", "Plan"));
        ChartElement c = selected(ed);
        ChartSpec s = ChartSpec.of(c);
        assertEquals(ChartSpec.PERCENT_STACKED, s.getGrouping());
        assertTrue(s.isDataLabels());
        assertFalse(s.isLegend());
        assertEquals("Plan", c.title);
        assertNull(set.run("chart.type", "Combo"));
        assertNull(set.run("chart.secondaryAxis", "on"));
        assertTrue(ChartSpec.of(selected(ed)).isSecondaryAxis());
        assertNull(set.run("chart.type", "Line"));
        assertNull(set.run("chart.grouping", "Side by side"));
        assertNull(set.run("chart.trendline", "Exponential"));
        assertEquals(ChartSpec.TREND_EXPONENTIAL, ChartSpec.of(selected(ed)).getTrendline());
    }

    // every chart command used to rebuild the chart from ChartSpec alone and dropped the
    // element's name, rotation, 3D view and colors; each must now change only its option
    @Test
    @RunOnEdt
    public void deckChartOptionsKeepWhatTheyDoNotTouch() throws Exception {
        PartEditors.DeckEditor ed = (PartEditors.DeckEditor) PartEditors.open(PartKind.DECK, PartKind.DECK.empty());
        ToolStrips strips = new ToolStrips(ed);
        strips.build(ed::undo, ed::redo, k -> { });
        CommandSet set = strips.getCommands();
        assertNull(set.run("insert.chart", "Column"));
        ChartElement c = selected(ed);
        com.codename1.ui.chart.View3D view = new com.codename1.ui.chart.View3D(25, 40, 150, false, 45, 220, "box");
        ChartElement rich = new ChartElement(c.id, "Revenue", ChartElement.COLUMN, c.x, c.y, c.width,
                c.height, 12, "T", false, true, new String[] {"Q1", "Q2"}, new String[] {"A", "B"},
                new double[][] {{1, 2}, {2, 1}}, new int[] {0x123456, 0x654321}, view, false);
        ed.getModel().replaceElement(ed.getView().getSlideIndex(), rich);
        String[][] runs = {{"chart.title", "Plan"}, {"chart.grouping", "Stacked"},
            {"chart.dataLabels", "on"}, {"chart.legend", "off"}, {"chart.grouping", "Side by side"},
            {"chart.trendline", "Linear"}, {"chart.type", "Bar"}};
        for (String[] r : runs) {
            assertNull(set.run(r[0], r[1]), r[0]);
            ChartElement now = selected(ed);
            assertEquals("Revenue", now.name, r[0] + " keeps the name");
            assertEquals(12f, now.rotation, 0.001f, r[0] + " keeps the rotation");
            assertEquals(view, now.view3D, r[0] + " keeps the 3D view");
            assertEquals(0x654321, now.seriesColor(1), r[0] + " keeps the colors");
        }
        assertEquals(ChartElement.BAR, selected(ed).kind);
        assertEquals("Plan", selected(ed).title);
    }

    private static ChartElement selected(PartEditors.DeckEditor ed) {
        SlideElement e = ed.getModel().getSlide(ed.getView().getSlideIndex()).find(ed.getView().getSelection());
        assertTrue(e instanceof ChartElement);
        return (ChartElement) e;
    }

    @Test
    @RunOnEdt
    public void sheetsHasTheSecondaryAxisCommand() throws Exception {
        PartEditors.SheetEditor ed = (PartEditors.SheetEditor) PartEditors.open(PartKind.SHEET, PartKind.SHEET.empty());
        ToolStrips strips = new ToolStrips(ed);
        strips.build(ed::undo, ed::redo, k -> { });
        assertNotNull(strips.getCommands().get("chart.secondaryAxis"));
        assertNotNull(strips.getCommands().get("chart.grouping"));
    }
}
