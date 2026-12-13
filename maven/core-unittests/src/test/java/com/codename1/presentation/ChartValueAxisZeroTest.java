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
import com.codename1.ui.chart.Chart;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A bar's length is its value, so a column, bar or area chart's value axis reaches zero on
/// its own; a line chart keeps the data's range.
class ChartValueAxisZeroTest extends UITestBase {
    private static Chart chart(String kind) {
        return new ChartElement("c", kind, 0, 0, 400, 300, new String[] {"Jan", "Feb", "Mar"},
                new String[] {"North"}, new double[][] {{14, 18, 26}}).toChart();
    }

    @Test
    void columnBarAndAreaAxesIncludeZero() {
        assertTrue(chart(ChartElement.COLUMN).getYAxis().isIncludeZero());
        assertTrue(chart(ChartElement.BAR).getYAxis().isIncludeZero());
        assertTrue(chart(ChartElement.AREA).getYAxis().isIncludeZero());
        assertFalse(chart(ChartElement.LINE).getYAxis().isIncludeZero());
    }
}
