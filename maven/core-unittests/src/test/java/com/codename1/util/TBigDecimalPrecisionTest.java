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
package com.codename1.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The digits of a decimal are counted exactly on both sides of every power of ten. */
class TBigDecimalPrecisionTest {
    @Test
    void precisionIsExactAroundPowersOfTen() {
        StringBuilder nines = new StringBuilder();
        StringBuilder one = new StringBuilder("1");
        for (int digits = 1; digits <= 320; digits++) {
            nines.append('9');
            assertEquals(digits, new TBigDecimal(new TBigInteger(nines.toString())).precision());
            assertEquals(digits, new TBigDecimal(new TBigInteger("-" + nines)).precision());
            assertEquals(digits, new TBigDecimal(new TBigInteger(one.toString())).precision());
            one.append('0');
        }
        assertEquals(19, TBigDecimal.valueOf(Long.MIN_VALUE).precision());
        assertEquals(1, TBigDecimal.valueOf(0).precision());
    }

    @Test
    void roundingToAPrecisionKeepsItsDigits() {
        assertEquals("9.9999999999999E+14", new TBigDecimal(999999999999999L,
                new TMathContext(14, TRoundingMode.DOWN)).toString());
        // rounding up to fifteen nines is not rounding up to a power of ten
        assertEquals("9.99999999999999E+15", new TBigDecimal(9999999999999989L,
                new TMathContext(15, TRoundingMode.HALF_UP)).toString());
        assertEquals("1.0000E+15", new TBigDecimal(999999999999999L,
                new TMathContext(5, TRoundingMode.HALF_UP)).toString());
    }

    @Test
    void aSignDoesNotEndTheLeadingZeros() {
        assertEquals("-1", new TBigDecimal("-00000000000000000001", new TMathContext(19)).toString());
        assertEquals(1, new TBigDecimal("-0.5").precision());
        assertEquals(3, new TBigDecimal("-0012.3").precision());
        assertEquals("-0.12", new TBigDecimal("-0.123", new TMathContext(2)).toString());
        assertEquals(2, new TBigDecimal("-12").precision());
    }
}
