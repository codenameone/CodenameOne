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
package com.codename1.payment.terminal;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProviderSupportTest {

    @Test
    void decimalsFollowTheCurrencyExponent() {
        assertEquals("10.50", ProviderSupport.toDecimal(1050, "usd"));
        assertEquals("0.05", ProviderSupport.toDecimal(5, "EUR"));
        assertEquals("-0.05", ProviderSupport.toDecimal(-5, "EUR"));
        assertEquals("450", ProviderSupport.toDecimal(450, "JPY"));
        assertEquals("1.500", ProviderSupport.toDecimal(1500, "KWD"));
        assertEquals("-1.005", ProviderSupport.toDecimal(-1005, "KWD"));
    }

    @Test
    void decimalTextParsesToMinorUnits() {
        assertEquals(1050, ProviderSupport.fromDecimal("10.5", "USD"));
        assertEquals(1000, ProviderSupport.fromDecimal("10", "USD"));
        assertEquals(450, ProviderSupport.fromDecimal("450", "JPY"));
        assertEquals(-1, ProviderSupport.fromDecimal("10.505", "USD"));
        assertEquals(-1, ProviderSupport.fromDecimal("abc", "USD"));
        assertEquals(-1, ProviderSupport.fromDecimal(null, "USD"));
        assertEquals(1050, ProviderSupport.minorUnits(Double.valueOf(10.5), "USD"));
        assertEquals(-1, ProviderSupport.minorUnits("10.5", "USD"));
    }

    @Test
    void parsedValuesAreReadByType() {
        Map<String, Object> m = ProviderSupport.parseJson("{\"a\":\"x\",\"n\":12,\"s\":\"34\",\"o\":{}}");
        assertEquals("x", ProviderSupport.string(m.get("a")));
        assertNull(ProviderSupport.string(m.get("n")));
        assertEquals(12, ProviderSupport.number(m.get("n")));
        assertEquals(34, ProviderSupport.number(m.get("s")));
        assertEquals(-1, ProviderSupport.number(m.get("a")));
        assertTrue(ProviderSupport.map(m.get("o")).isEmpty());
        assertNull(ProviderSupport.map(m.get("a")));
        assertNull(ProviderSupport.parseJson(""));
        assertNull(ProviderSupport.parseJson(null));
        assertNull(ProviderSupport.map(new HashMap<String, Object>().get("missing")));
    }

    @Test
    void keysAreUniqueAndShort() {
        String a = ProviderSupport.idempotencyKey();
        String b = ProviderSupport.idempotencyKey();
        assertNotEquals(a, b);
        assertTrue(a.length() <= 32);
        assertEquals("ISO", ProviderSupport.asciiUpper("iso"));
        assertNull(ProviderSupport.asciiUpper(null));
    }
}
