/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.fieldline.field;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// Hours are what the clocks show, also on the two days of a year that change them.
class HorizonTest {
    private static final ZoneId ZONE = ZoneId.of("America/Los_Angeles");

    private static Horizon of(int year, int month, int day) {
        return Horizon.of(LocalDate.of(year, month, day).atTime(12, 0).atZone(ZONE).toInstant().toEpochMilli(), 3,
                ZONE);
    }

    /// A day has 23 or 25 hours then, and its last one is still its own.
    @Test
    void aDayEndsAtItsMidnight() {
        for (Horizon h : new Horizon[] {of(2027, 3, 13), of(2026, 10, 31), of(2026, 7, 1)}) {
            for (int day = 0; day < 3; day++) {
                assertEquals(day, h.day(h.dayStart(day)));
                assertEquals(day, h.day(h.millis(h.at(day, 23 * 60 + 30))));
                assertEquals(day, h.day(h.dayStart(day + 1) - 1));
            }
            assertEquals(0, h.day(0));
            assertEquals(2, h.day(h.end() + 86400000L));
            assertEquals("00:00", h.time(h.dayStart(-6)));
        }
    }

    /// So that a window before it and one after it do not overlap.
    @Test
    void aTimeTheClocksSkipIsWhenTheyDo() {
        Horizon spring = of(2027, 3, 14);
        int[] shown = {60, 119, 120, 150, 179, 180, 240};
        int[] minutes = {60, 119, 120, 120, 120, 120, 180};
        for (int iter = 0; iter < shown.length; iter++) {
            assertEquals(minutes[iter], spring.at(0, shown[iter]), "at " + shown[iter]);
        }
        assertEquals(180, of(2026, 11, 1).at(0, 120));
    }

    @Test
    void eightIsEightOnTheDayTheClocksChange() {
        for (Horizon h : new Horizon[] {of(2027, 3, 13), of(2026, 10, 31), of(2026, 7, 1)}) {
            for (int day = 0; day < 3; day++) {
                assertEquals("08:00", h.time(h.millis(h.at(day, 8 * 60))));
                assertEquals("17:30", h.time(h.millis(h.at(day, 17 * 60 + 30))));
                assertEquals(h.dayStart(day), h.millis(h.at(day, 0)));
                assertEquals(h.dayStart(day + 1), h.millis(h.at(day, 24 * 60)));
            }
        }
    }
}
