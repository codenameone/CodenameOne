/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
import com.codename1.presentation.KeynoteReaderTest.Archive;
import com.codename1.presentation.KeynoteReaderTest.Pb;
import java.io.IOException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Keynote charts (`TSCH.ChartDrawableArchive`, type 5021) read into `ChartElement`, from
/// synthetic archives built field by field.
class KeynoteChartTest extends UITestBase {

    // a TSCH.ChartGridArchive value: numeric_value, a double in field 1
    private static Pb value(double d) {
        Pb p = new Pb();
        Pb.varint(p.out, 1 << 3 | 1);
        long bits = Double.doubleToLongBits(d);
        for (int i = 0; i < 8; i++) {
            p.out.write((int) (bits >>> (8 * i)) & 0xff);
        }
        return p;
    }

    private static Pb row(double... v) {
        Pb r = new Pb();
        for (double d : v) {
            r.m(1, value(d));
        }
        return r;
    }

    private static ChartElement read(int chartType) throws IOException {
        Pb grid = new Pb().s(1, "Apples").s(1, "Pears").s(2, "Q1").s(2, "Q2").s(2, "Q3")
                .m(3, row(1, 2, 3)).m(3, row(4, 5, 6));
        Pb chart = new Pb().v(1, chartType).m(4, grid);
        Archive a = KeynoteReaderTest.oneSlide(new Pb().ref(7, 90));
        a.add(90, 5021, new Pb().m(1, KeynoteReaderTest.drawable(100, 50, 640, 360))
                .m(10000, chart));
        Presentation p = KeynoteReaderTest.read(KeynoteReaderTest.pack(a, false));
        for (SlideElement e : p.slides.get(0).elements) {
            if (e instanceof ChartElement) {
                return (ChartElement) e;
            }
        }
        return null;
    }

    @Test
    void columnChartKeepsItsGrid() throws IOException {
        ChartElement c = read(1);
        assertNotNull(c);
        assertEquals(ChartElement.COLUMN, c.kind);
        assertEquals(100, c.x, 0.01);
        assertEquals(360, c.height, 0.01);
        assertArrayEquals(new String[] {"Q1", "Q2", "Q3"}, new String[] {c.category(0),
            c.category(1), c.category(2)});
        assertEquals(2, c.seriesCount());
        assertEquals("Pears", c.seriesName(1));
        assertArrayEquals(new double[] {4, 5, 6}, c.values(1), 1e-9);
        assertFalse(c.stacked);
        assertNull(c.view3D);
    }

    @Test
    void chartTypesMapToKindsStackingAndDepth() throws IOException {
        Object[][] cases = {{2, ChartElement.BAR, false, false},
            {3, ChartElement.LINE, false, false}, {4, ChartElement.AREA, false, false},
            {5, ChartElement.PIE, false, false}, {6, ChartElement.COLUMN, true, false},
            {7, ChartElement.BAR, true, false}, {8, ChartElement.AREA, true, false},
            {9, ChartElement.SCATTER, false, false}, {12, ChartElement.COLUMN, false, true},
            {13, ChartElement.BAR, false, true}, {14, ChartElement.LINE, false, true},
            {15, ChartElement.AREA, false, true}, {16, ChartElement.PIE, false, true},
            {17, ChartElement.COLUMN, true, true}, {18, ChartElement.BAR, true, true},
            {19, ChartElement.AREA, true, true}};
        for (Object[] k : cases) {
            int t = ((Integer) k[0]).intValue();
            ChartElement c = read(t);
            assertNotNull(c, "type " + t);
            assertEquals(k[1], c.kind, "type " + t);
            assertEquals(k[2], Boolean.valueOf(c.stacked), "type " + t);
            assertEquals(k[3], Boolean.valueOf(c.is3D()), "type " + t);
        }
    }

    @Test
    void unknownChartTypeIsSkippedWithAWarning() throws IOException {
        assertNull(read(10));
        assertNull(read(40));
    }
}
