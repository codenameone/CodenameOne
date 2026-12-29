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
package com.codename1.ui.plaf;

import com.codename1.ui.Component;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class StyleTest {
    @Test
    public void restoringMarginsKeepsEachOnItsSide() {
        Style s = new Style();
        s.setMarginUnit(Style.UNIT_TYPE_PIXELS);
        s.setMargin(1, 2, 3, 4);
        s.cacheMargins(false);
        s.setMargin(0, 0, 0, 0);
        s.restoreCachedMargins();
        assertEquals(1, s.getMarginTop());
        assertEquals(2, s.getMarginBottom());
        assertEquals(3, s.getMarginLeft(false));
        assertEquals(4, s.getMarginRight(false));
    }

    @Test
    public void testSetMarginUnitLeft() {
        Style s = new Style();
        s.setMarginUnitLeft(Style.UNIT_TYPE_PIXELS);
        assertEquals(Style.UNIT_TYPE_PIXELS, s.getMarginUnit()[Component.LEFT]);
        s.setMarginUnitLeft(Style.UNIT_TYPE_DIPS);
        assertEquals(Style.UNIT_TYPE_DIPS, s.getMarginUnit()[Component.LEFT]);
    }

    @Test
    public void testSetMarginUnitRight() {
        Style s = new Style();
        s.setMarginUnitRight(Style.UNIT_TYPE_PIXELS);
        assertEquals(Style.UNIT_TYPE_PIXELS, s.getMarginUnit()[Component.RIGHT]);
        s.setMarginUnitRight(Style.UNIT_TYPE_DIPS);
        assertEquals(Style.UNIT_TYPE_DIPS, s.getMarginUnit()[Component.RIGHT]);
    }

    @Test
    public void testSetMarginUnitBottom() {
        Style s = new Style();
        s.setMarginUnitBottom(Style.UNIT_TYPE_PIXELS);
        assertEquals(Style.UNIT_TYPE_PIXELS, s.getMarginUnit()[Component.BOTTOM]);
        s.setMarginUnitBottom(Style.UNIT_TYPE_DIPS);
        assertEquals(Style.UNIT_TYPE_DIPS, s.getMarginUnit()[Component.BOTTOM]);
    }

    @Test
    public void testSetMarginUnitTop() {
        Style s = new Style();
        s.setMarginUnitTop(Style.UNIT_TYPE_PIXELS);
        assertEquals(Style.UNIT_TYPE_PIXELS, s.getMarginUnit()[Component.TOP]);
        s.setMarginUnitTop(Style.UNIT_TYPE_DIPS);
        assertEquals(Style.UNIT_TYPE_DIPS, s.getMarginUnit()[Component.TOP]);
    }

    @Test
    public void testSetPaddingUnitTop() {
        Style s = new Style();
        s.setPaddingUnitTop(Style.UNIT_TYPE_PIXELS);
        assertEquals(Style.UNIT_TYPE_PIXELS, s.getPaddingUnit()[Component.TOP]);
        s.setPaddingUnitTop(Style.UNIT_TYPE_DIPS);
        assertEquals(Style.UNIT_TYPE_DIPS, s.getPaddingUnit()[Component.TOP]);
    }

    @Test
    public void testSetPaddingUnitBottom() {
        Style s = new Style();
        s.setPaddingUnitBottom(Style.UNIT_TYPE_PIXELS);
        assertEquals(Style.UNIT_TYPE_PIXELS, s.getPaddingUnit()[Component.BOTTOM]);
        s.setPaddingUnitBottom(Style.UNIT_TYPE_DIPS);
        assertEquals(Style.UNIT_TYPE_DIPS, s.getPaddingUnit()[Component.BOTTOM]);
    }

    @Test
    public void testSetPaddingUnitLeft() {
        Style s = new Style();
        s.setPaddingUnitLeft(Style.UNIT_TYPE_PIXELS);
        assertEquals(Style.UNIT_TYPE_PIXELS, s.getPaddingUnit()[Component.LEFT]);
        s.setPaddingUnitLeft(Style.UNIT_TYPE_DIPS);
        assertEquals(Style.UNIT_TYPE_DIPS, s.getPaddingUnit()[Component.LEFT]);
    }

    @Test
    public void testSetPaddingUnitRight() {
        Style s = new Style();
        s.setPaddingUnitRight(Style.UNIT_TYPE_PIXELS);
        assertEquals(Style.UNIT_TYPE_PIXELS, s.getPaddingUnit()[Component.RIGHT]);
        s.setPaddingUnitRight(Style.UNIT_TYPE_DIPS);
        assertEquals(Style.UNIT_TYPE_DIPS, s.getPaddingUnit()[Component.RIGHT]);
    }

}
