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

/// Which texts are the same but for a number, which is what tells a counter from new words.
class WordingTest {
    private static void assertWorded(boolean same, String a, String b) {
        assertEquals(same, Wording.isWorded(a, b), a + " / " + b);
        assertEquals(same, Wording.isWorded(b, a), b + " / " + a);
    }

    @Test
    void anotherNumberBringsAnotherFormOfItsWord() {
        assertWorded(true, "3 items", "1 item");
        assertWorded(true, "1 city", "3 cities");
        assertWorded(true, "2 boxes left", "1 box left");
        assertWorded(true, "900 m", "1.2 km");
        assertWorded(true, "5 minutes ago", "1 hour ago");
        assertWorded(true, "12 345 items", "7 items");
        assertWorded(true, "12\u202f345 items", "7 items");
        assertWorded(true, "+3.5K views", "-12 views");
        assertWorded(true, "1 Karte", "2 Karten");
        assertWorded(true, "1 Kind", "2 Kinder");
        assertWorded(true, "1 bil", "2 bilar");
        assertWorded(true, "1 soubor", "5 soubor\u016f");
        assertWorded(true, "2 soubory", "5 soubor\u016f");
        assertWorded(true, "1 plik", "5 plik\u00f3w");
        assertWorded(true, "1 lucru", "2 lucruri");
        assertWorded(true, "1 \u0442\u043e\u0432\u0430\u0440", "5 \u0442\u043e\u0432\u0430\u0440\u043e\u0432");
    }

    @Test
    void anotherWordIsAnotherText() {
        assertWorded(false, "3 items", "3 orders");
        assertWorded(false, "1 city", "3 citizens");
        assertWorded(false, "1 car", "2 carpet");
        assertWorded(false, "1 post", "2 postage");
        assertWorded(false, "900 m", "900 kg");
        assertWorded(false, "items in the cart: 3", "item in the cart: 3");
        assertWorded(false, "3 items", "3 items left");
    }

    /// A Chinese letter takes twice the room of most Latin ones, and half of a pair takes none.
    @Test
    void howWideATextIs() {
        assertEquals(2, Wording.wide("\u8d2d\u7269"), 0.001);
        assertEquals(1, Wording.wide("\ud83d\ude00"), 0.001);
        assertTrue(Wording.wide("ill") < Wording.wide("abc") && Wording.wide("abc") < Wording.wide("ABC")
                && Wording.wide("ABC") < Wording.wide("WWW"));
        assertFalse(Wording.wide("\u00e4") > Wording.wide("A"));
    }
}
