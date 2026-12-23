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
package com.codename1.tools.uimodel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ClockTextTest {
    /// 2026-12-21T14:05:30Z, a Monday.
    private static final long THEN = 1797861930000L;

    private static String mask(String text) {
        return ClockText.mask(text, THEN);
    }

    /// A copy of the project has files of another time.
    @Test
    void theModelSaysWhenItWasCaptured() throws java.io.IOException {
        String tsv = Screens.tsv(Screens.form(), Screens.label(1, 0, "Updated 14:05"));
        long later = THEN + 7 * 3600_000L;
        assertEquals("Updated 14:05", FormModel.parse(tsv, later).nodes.get(1).steady);
        assertEquals("Updated {time nn:0n}", FormModel.parse(tsv + "TIME\t" + THEN + "\n", later).nodes.get(1).steady);
    }

    @Test
    void theMomentOfTheCaptureIsFoundHoweverItIsWritten() {
        assertEquals("Updated {time nn:0n}", mask("Updated 14:05"));
        assertEquals("{time n:0n AM}", mask("2:05 PM"));
        assertEquals("{time nn:0n:nn}", mask("14:04:59"));
        assertEquals("{weekday Weekday}, {date Mmmm nn, yyyy}", mask("Monday, December 21, 2026"));
        assertEquals("{weekday Day} {date nn Mmm}", mask("Mon 21 Dec"));
        assertEquals("{date nn'th of Mmmm}", mask("21st of December"));
        assertEquals("{date yyyy-mm-dd}", mask("2026-12-21"));
        assertEquals("{date yyyy-mm-dd}T{time nn:0n:nn}Z", mask("2026-12-21T14:05:30Z"));
        assertEquals("{date mm/dd/yy}", mask("12/21/26"));
        assertEquals("{date dd.mm.yyyy}", mask("21.12.2026"));
        assertEquals("am {date dd.mm.}", mask("am 21.12."));
        assertEquals("{date nn-Mmm-yyyy}", mask("21-Dec-2026"));
        assertEquals("{date Mmm nn} {time nn:0n}", mask("Dec 21 14:05"));
        assertEquals("{date Mmmm yyyy}", mask("December 2026"));
    }

    private final java.util.TimeZone here = java.util.TimeZone.getDefault();

    /// Every machine is somewhere, and in some places it is another half of the day.
    @org.junit.jupiter.api.BeforeEach
    void inUtc() {
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"));
    }

    @org.junit.jupiter.api.AfterEach
    void backHere() {
        java.util.TimeZone.setDefault(here);
    }

    /// A screen shows the time of the place it is in, or that of the server.
    @Test
    void theTimeIsThatOfTheMachineOrUtc() {
        java.util.TimeZone was = java.util.TimeZone.getDefault();
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Tokyo"));
            assertEquals("{time nn:0n}", mask("23:05"));
            assertEquals("{time nn:0n}", mask("14:05"));
            assertEquals("20:05", mask("20:05"));
        } finally {
            java.util.TimeZone.setDefault(was);
        }
    }

    /// At two in the morning "14:05" is this afternoon, and "2:05" in the afternoon is now.
    @Test
    void anHourPastNoonIsNotOneBeforeIt() {
        assertEquals("{time n:0n}", mask("2:05"));
        assertEquals("14:05", ClockText.mask("14:05", THEN - 12 * 3600_000L));
    }

    /// Which half of the day it is can be read, and the other one is twelve hours away.
    @Test
    void theOtherHalfOfTheDayIsNotNow() {
        assertEquals("2:05 AM", mask("2:05 AM"));
        assertEquals("{time n:0n AM}", mask("2:05 PM"));
        assertEquals("2:05 p.m.", ClockText.mask("2:05 p.m.", THEN - 12 * 3600_000L));
        assertEquals("{time nn:0n AM}", ClockText.mask("12:05 PM", THEN - 2 * 3600_000L));
        assertEquals("12:05 AM", ClockText.mask("12:05 AM", THEN - 2 * 3600_000L));
        assertEquals("{time nn:0n AM}", ClockText.mask("12:05 AM", THEN - 14 * 3600_000L));
    }

    /// What `DateFormat` writes since JDK 20, on either side of noon.
    @Test
    void theSpaceBeforeAmIsAnyOfThem() {
        String morning = ClockText.mask("10:05\u202fAM", THEN - 4 * 60 * 60000L);
        assertEquals("{time nn:0n AM}", morning);
        assertTrue(ClockText.isSame(morning, mask("2:05\u202fPM")) && ClockText.isSame(morning, mask("2:05 PM")));
        assertTrue(ClockText.isSame(ClockText.mask("10:05AM", THEN - 4 * 60 * 60000L), mask("2:05PM")));
        assertFalse(ClockText.isSame(mask("2:05PM"), mask("2:05 PM")));
        assertEquals("{time 0n:0n AM}", mask("02:05\u00a0PM"));
    }

    /// Two days of the year say less than the others, and are no reason to report a date.
    @Test
    void theFormOfADateIsTheSameEveryDay() {
        String may = ClockText.mask("May 1, 2027", 1809172800000L);
        assertTrue(ClockText.isSame(may, mask("Dec 21, 2026")) && ClockText.isSame(mask("December 21, 2026"), may),
                may);
        assertFalse(ClockText.isSame(mask("Dec 21, 2026"), mask("December 21, 2026")));
        String twelfth = ClockText.mask("12/12/2026", 1797076800000L);
        assertTrue(ClockText.isSame(twelfth, mask("12/21/2026")) && ClockText.isSame(mask("21/12/2026"), twelfth),
                twelfth);
        assertFalse(ClockText.isSame(mask("21/12/2026"), mask("12/21/2026")));
        assertFalse(ClockText.isSame(mask("14:05"), mask("2:05 pm")));
        assertEquals(ClockText.loose(twelfth), ClockText.loose(mask("12/21/2026")));
        assertTrue(ClockText.isUnsure(twelfth) && ClockText.isUnsure(may) && !ClockText.isUnsure(mask("12/21/2026")));
        assertEquals("Mondays in May", ClockText.loose("Mondays in May"));
    }

    /// The year of a short date can be the day as well, once in every month of one year.
    @Test
    void theOrderOfAShortDate() {
        assertFalse(ClockText.isSame(mask("12/21/26"), mask("21/12/26")));
        String day = ClockText.mask("26/12/26", 1798286400000L);
        assertEquals("{date zz/mm/zz}", day);
        assertTrue(ClockText.isUnsure(day) && ClockText.isSame(day, mask("21/12/26"))
                && ClockText.isSame(mask("26/12/21"), day) && !ClockText.isSame(day, mask("12/21/26")));
        assertEquals("{date mm/dd/yy}", ClockText.mask("12/26/26", 1798286400000L));
    }

    @Test
    void aZeroBeforeADayIsADifferenceOnDaysThatHaveOne() {
        String fifth = ClockText.mask("Dec 5", 1796472000000L);
        String padded = ClockText.mask("Dec 05", 1796472000000L);
        assertFalse(ClockText.isSame(fifth, padded));
        assertTrue(ClockText.isSame(fifth, mask("Dec 21")) && ClockText.isSame(padded, mask("Dec 21")));
        assertEquals(ClockText.even(fifth), ClockText.even(mask("Dec 21")));
    }

    @Test
    void anythingElseIsLeftAlone() {
        for (String s : new String[]{"21 items", "Table 12", "Open 9:00", "Dec 24", "2026-12-24", "Friday", "$12.21",
                "1.12", "1.12.", "21-Nov-2026", "21 Dec 27", "Mayor", "Sunset", "Monitor", "Version 2026", "Decide",
                "3-1", ""}) {
            assertEquals(s, mask(s));
        }
        assertEquals("14:05", ClockText.mask("14:05", 0), "no time is known");
    }
}
