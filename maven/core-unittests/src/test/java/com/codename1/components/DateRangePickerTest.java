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
package com.codename1.components;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Calendar;
import com.codename1.ui.spinner.Picker;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;

class DateRangePickerTest extends UITestBase {
    private static final long DAY = 24L * 3600 * 1000;

    @FormTest
    void calendarRangeFillsTheMultipleSelection() {
        Calendar cal = new Calendar();
        cal.setRangeSelectionEnabled(true);
        assertTrue(cal.isMultipleSelectionEnabled());
        Date a = new Date(System.currentTimeMillis());
        Date b = new Date(a.getTime() + 4 * DAY);
        cal.setSelectedDays(java.util.Arrays.asList(b, a));
        assertEquals(5, cal.getSelectedDays().size());
        Date prev = null;
        for (Date d : cal.getSelectedDays()) {
            assertTrue(prev == null || prev.getTime() < d.getTime());
            prev = d;
        }
        cal.getSelectedDays().clear();
        cal.setSelectedDays(java.util.Collections.singletonList(a));
        assertEquals(1, cal.getSelectedDays().size());
    }

    @FormTest
    void pickerShowsHintThenRange() {
        Picker p = new Picker();
        p.setRangeSelection(true);
        p.setHint("When?");
        assertEquals("When?", p.getText());
        Date a = new Date();
        Date b = new Date(a.getTime() + 2 * DAY);
        p.setRange(b, a);
        assertEquals(a, p.getRangeStart());
        assertEquals(b, p.getRangeEnd());
        assertTrue(p.getText().contains(" - "));
        p.setRange(null, b);
        assertNull(p.getRangeEnd());
        assertEquals("When?", p.getText());
    }
}
