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
import com.codename1.ui.chart.View3D;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// An editor changing one chart option through `ChartSpec.applyTo` keeps everything the
/// spec has no word for: the 3D view, axis scale, per-point colors, name and rotation.
class ChartSpecApplyTest extends UITestBase {
    private static final View3D VIEW = new View3D(25, 40, 150, false, 45, 220, "cylinder");

    private static ChartElement rich() {
        ChartElement c = new ChartElement("c1", "Revenue chart", ChartElement.COLUMN, 10, 20, 300,
                200, 15, "Old", false, true, new String[] {"Q1", "Q2", "Q3"},
                new String[] {"A", "B"}, new double[][] {{1, 2, 3}, {3, 2, 1}},
                new int[] {0x112233, 0x445566}, VIEW, false);
        ChartElement.Style s = new ChartElement.Style(-1, false, Double.valueOf(0),
                Double.valueOf(50), null, null, Boolean.TRUE, null, null, null, null,
                new ChartElement.AxisStyle(Double.valueOf(0), Double.valueOf(50),
                        Double.valueOf(10), "0.0", null), null,
                new int[][] {{0xff0000, -1, 0x00ff00}, null}, "outEnd", false, null, null, null, null);
        return c.withStyle(s);
    }

    private static void assertKept(ChartElement c, String what) {
        assertEquals("Revenue chart", c.name, what + " keeps the name");
        assertEquals(15f, c.rotation, 0.001f, what + " keeps the rotation");
        assertEquals(VIEW, c.view3D, what + " keeps the 3D view");
        ChartElement.Style s = c.getStyle();
        assertEquals(Double.valueOf(50), s.max, what + " keeps the axis maximum");
        assertNotNull(s.primaryAxis, what + " keeps the axis scale");
        assertEquals(Double.valueOf(10), s.primaryAxis.majorUnit, what + " keeps the major unit");
        assertNotNull(s.seriesPointColors, what + " keeps the point colors");
        assertEquals(0xff0000, s.seriesPointColors[0][0], what + " keeps the point colors");
        assertEquals("outEnd", s.labelPosition, what + " keeps the label place");
        assertEquals(0x445566, c.seriesColor(1), what + " keeps the series colors");
    }

    @Test
    void everyOptionKeepsWhatTheSpecCannotSay() {
        assertKept(ChartSpec.of(rich()).setTitle("New").applyTo(rich()), "title");
        assertEquals("New", ChartSpec.of(rich()).setTitle("New").applyTo(rich()).title);
        ChartElement g = ChartSpec.of(rich()).setGrouping(ChartSpec.STACKED).applyTo(rich());
        assertKept(g, "grouping");
        assertTrue(g.stacked);
        ChartElement l = ChartSpec.of(rich()).setDataLabels(true).applyTo(rich());
        assertKept(l, "data labels");
        assertTrue(l.getStyle().showValues);
        ChartElement leg = ChartSpec.of(rich()).setLegend(false).applyTo(rich());
        assertKept(leg, "legend");
        assertFalse(leg.legend);
        ChartElement t = ChartSpec.of(rich()).setTrendline(ChartSpec.TREND_LINEAR, 2).applyTo(rich());
        assertKept(t, "trendline");
        assertEquals(ChartSpec.TREND_LINEAR, ChartSpec.of(t).getTrendline());
        ChartElement k = ChartSpec.of(rich()).setKind(ChartElement.BAR).applyTo(rich());
        assertKept(k, "type");
        assertEquals(ChartElement.BAR, k.kind);
        ChartElement combo = ChartSpec.of(rich()).setKind(ChartSpec.COMBO).applyTo(rich());
        ChartElement sec = ChartSpec.of(combo).setSecondaryAxis(true).applyTo(combo);
        assertKept(sec, "secondary axis");
        assertTrue(ChartSpec.of(sec).isSecondaryAxis());
    }

    @Test
    void unchangedSpecIsTheSameChart() {
        assertEquals(rich(), ChartSpec.of(rich()).applyTo(rich()));
    }
}
