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
package com.codenameone.examples.plaza;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// The UTC day arithmetic the statistics and the demo data count in.
class DaysTest {
    /// 2026-03-01 00:00:00 UTC.
    private static final long MIDNIGHT = 20513L * Days.MILLIS;

    @Test
    void aMomentIsReadAsItsDay() {
        assertEquals(20513L, Days.number(MIDNIGHT + 86399999L));
        assertEquals(MIDNIGHT, Days.start(MIDNIGHT + 40000L));
        assertEquals(MIDNIGHT, Days.start(MIDNIGHT));
    }

    @Test
    void aDayIsSpelledAsADate() {
        assertEquals("2026-03-01", Days.iso(MIDNIGHT));
        assertEquals("2026-02-28", Days.iso(MIDNIGHT - 1L));
        assertEquals("2024-02-29", Days.iso(19782L * Days.MILLIS));
    }
}
