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
import org.junit.jupiter.api.Test;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/// A gradient's stops keep their theme colors (with `tint`, `hueMod`...) through a PPTX round
/// trip while the fill is unedited, and an edited fill forgets them.
class PptxGradientSourceTest extends UITestBase {
    private static final String SRC = "<a:gsLst><a:gs pos=\"0\"><a:schemeClr val=\"accent1\">"
            + "<a:tint val=\"66000\"/><a:satMod val=\"160000\"/></a:schemeClr></a:gs>"
            + "<a:gs pos=\"50000\"><a:schemeClr val=\"accent1\"><a:hueMod val=\"90000\"/>"
            + "</a:schemeClr></a:gs><a:gs pos=\"100000\"><a:srgbClr val=\"FF0000\"/></a:gs>"
            + "</a:gsLst><a:path path=\"circle\"><a:fillToRect l=\"50000\" t=\"50000\" r=\"50000\""
            + " b=\"50000\"/></a:path><a:tileRect l=\"-1\" t=\"2\"/>";

    @Test
    void stopsAndThemeColorsRoundTrip() throws Exception {
        Fill g = Fill.gradient(0x4472c4, 0xff0000, 90).withGradientSource(SRC);
        Slide s = new Slide("s1").withBackground(g);
        Presentation p = new Presentation().withSlides(Collections.singletonList(s));
        Fill back = Presentation.read(p.toBytes(Presentation.Format.PPTX)).getSlides().get(0)
                .background;
        assertEquals(Fill.GRADIENT, back.kind);
        assertEquals(SRC, back.getGradientSource());
        assertEquals(0xff0000, back.color2);
    }

    @Test
    void anEditForgetsTheSource() {
        Fill g = Fill.gradient(1, 2, 0).withGradientSource(SRC);
        assertNull(g.withAlpha(0.5f).getGradientSource());
        assertNull(Fill.solid(1).withGradientSource(SRC).getGradientSource());
        assertNull(Fill.gradient(1, 2, 0).getGradientSource());
    }
}
