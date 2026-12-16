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
package com.codename1.backend.test;

import static com.codename1.backend.test.TextMatcher.allOf;
import static com.codename1.backend.test.TextMatcher.anyOf;
import static com.codename1.backend.test.TextMatcher.containsString;
import static com.codename1.backend.test.TextMatcher.endsWith;
import static com.codename1.backend.test.TextMatcher.equalTo;
import static com.codename1.backend.test.TextMatcher.not;
import static com.codename1.backend.test.TextMatcher.nullValue;
import static com.codename1.backend.test.TextMatcher.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/// The Hamcrest-named text matchers Spring's MockMvc takes, and the failure
/// message each overload gives.
class TextMatcherTest {
    @Test
    void eachMatcherMatchesWhatItNames() {
        assertTrue(containsString("ell").matches("hello"));
        assertFalse(containsString("x").matches("hello"));
        assertFalse(containsString("x").matches(null));
        assertTrue(startsWith("he").matches("hello"));
        assertFalse(startsWith("lo").matches("hello"));
        assertTrue(endsWith("lo").matches("hello"));
        assertTrue(equalTo("a").matches("a"));
        assertFalse(equalTo("a").matches("A"));
        assertTrue(nullValue().matches(null));
        assertFalse(nullValue().matches(""));
        assertTrue(not(containsString("x")).matches("hello"));
        assertTrue(not(containsString("x")).matches(null));
        assertTrue(allOf(containsString("h"), not(containsString("action="))).matches("<form method=\"post\">h"));
        assertFalse(allOf(containsString("h"), containsString("z")).matches("h"));
        assertTrue(anyOf(containsString("z"), containsString("h")).matches("h"));
        assertFalse(anyOf(containsString("z")).matches("h"));
    }

    @Test
    void aMismatchNamesTheExpectationAndTheValue() {
        AssertionError e = assertThrows(AssertionError.class,
                () -> TextMatcher.check("Response content", allOf(containsString("a"), not(startsWith("b"))), "bcd"));
        assertEquals("Response content: expected (a string containing \"a\" and not a string starting with \"b\")"
                + " but was \"bcd\"", e.getMessage());
        e = assertThrows(AssertionError.class, () -> TextMatcher.check("Header", containsString("a"), null));
        assertTrue(e.getMessage().endsWith("but was null"), e.getMessage());
        TextMatcher.check("Response content", containsString("c"), "bcd");
    }
}
