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
package com.codename1.io;

import com.codename1.junit.UITestBase;
import com.codename1.util.StringUtil;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SharedHelpersTest extends UITestBase {

    @Test
    void encodeUriComponentKeepsOnlyUnreservedAndUsesUpperCaseHex() {
        assertEquals("AZaz09-_.~", Util.encodeUriComponent("AZaz09-_.~"));
        assertEquals("a%20b%2Fc%3F%26%3D%28%29%2B%25", Util.encodeUriComponent("a b/c?&=()+%"));
        assertEquals("%C3%A9", Util.encodeUriComponent("\u00e9"));
        assertEquals("", Util.encodeUriComponent(""));
    }

    @Test
    void encodeUriComponentIgnoresTheGlobalIgnoreSet() {
        Util.setIgnorCharsWhileEncoding("/ ");
        try {
            assertEquals("a%2Fb%20c", Util.encodeUriComponent("a/b c"));
        } finally {
            Util.setIgnorCharsWhileEncoding("");
        }
    }

    @Test
    void encodeUriPathKeepsSlashes() {
        assertEquals("a/b%20c/%28d%29", Util.encodeUriPath("a/b c/(d)"));
    }

    @Test
    void randomTokenIsUrlSafeAndUnpadded() {
        String a = Util.randomToken(24);
        assertEquals(32, a.length());
        assertTrue(a.matches("[A-Za-z0-9_-]+"), a);
        assertNotEquals(a, Util.randomToken(24));
    }

    @Test
    void asciiLowerCaseFoldsOnlyAscii() {
        assertEquals("content-type", StringUtil.asciiLowerCase("Content-Type"));
        assertEquals("i\u0130", StringUtil.asciiLowerCase("I\u0130"));
        String lower = "already";
        assertSame(lower, StringUtil.asciiLowerCase(lower));
        assertNull(StringUtil.asciiLowerCase(null));
    }

    @Test
    void parseJsonTypedKeepsTypesAndNulls() throws Exception {
        Map<String, Object> m = com.codename1.cloud.CloudHttp.parseJson(StringUtil.getBytes("{\"b\":true,\"l\":3,\"d\":1.5,\"n\":null}"));
        assertEquals(Boolean.TRUE, m.get("b"));
        assertEquals(Long.valueOf(3), m.get("l"));
        assertEquals(Double.valueOf(1.5), m.get("d"));
        assertTrue(m.containsKey("n"));
        assertNull(m.get("n"));
        assertTrue(com.codename1.cloud.CloudHttp.parseJson(StringUtil.getBytes(" \n ")).isEmpty());
        assertTrue(com.codename1.cloud.CloudHttp.parseJson(null).isEmpty());
    }
}
