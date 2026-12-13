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

/// The pieces of a DrawingML `c:chartSpace` every office format writes alike: a series' data
/// labels and its trendline. The XLSX, PPTX and DOCX writers take them from here so a
/// chart's options are spelled the same way in every file.
public final class ChartXml {
    private ChartXml() {
    }

    /// A `c:dLbls` that prints each value and nothing else.
    ///
    /// #### Returns
    ///
    /// the element
    public static String dataLabels() {
        return "<c:dLbls><c:showLegendKey val=\"0\"/><c:showVal val=\"1\"/>"
                + "<c:showCatName val=\"0\"/><c:showSerName val=\"0\"/>"
                + "<c:showPercent val=\"0\"/><c:showBubbleSize val=\"0\"/></c:dLbls>";
    }

    /// The `c:trendlineType` of one of `ChartSpec`'s `TREND_*` constants.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the trendline kind
    ///
    /// #### Returns
    ///
    /// `linear`, `exp` or `movingAvg`, or null for `TREND_NONE`
    public static String trendType(int kind) {
        switch (kind) {
            case ChartSpec.TREND_LINEAR:
                return "linear";
            case ChartSpec.TREND_EXPONENTIAL:
                return "exp";
            case ChartSpec.TREND_MOVING_AVERAGE:
                return "movingAvg";
            default:
                return null;
        }
    }

    /// A `c:trendline`.
    ///
    /// #### Parameters
    ///
    /// - `type`: the `c:trendlineType`, such as `linear` or `movingAvg`
    ///
    /// - `period`: the moving average period, written only for `movingAvg`
    ///
    /// #### Returns
    ///
    /// the element
    public static String trendline(String type, int period) {
        StringBuilder b = new StringBuilder("<c:trendline><c:trendlineType val=\"")
                .append(type).append("\"/>");
        if ("movingAvg".equals(type)) {
            b.append("<c:period val=\"").append(Math.max(2, period)).append("\"/>");
        }
        return b.append("<c:dispRSqr val=\"0\"/><c:dispEq val=\"0\"/></c:trendline>").toString();
    }
}
