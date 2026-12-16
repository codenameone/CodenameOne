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
package com.codename1.impl.backend;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonStreamTest {
    private static final JsonCodec.Path ROOT = JsonCodec.Path.ROOT;

    private static JsonStream of(String json) {
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        return new JsonStream(b, 0, b.length);
    }

    @Test
    @DisplayName("a nested record is read member by member, skipping unknown members")
    void nestedRecord() throws IOException {
        JsonStream in = of("{\"name\":\"a\",\"extra\":{\"x\":[1,2,{\"y\":null}]},"
                + "\"address\":{\"city\":\"Springfield\"},\"qty\":3,\"price\":9.5}");
        assertTrue(in.beginObject());
        String name = null;
        String city = null;
        long qty = -1;
        double price = -1;
        boolean first = true;
        while (in.nextMember(first)) {
            first = false;
            if (in.nameIs(utf8("name"), "name")) {
                name = in.readString(ROOT, "name", -1);
            } else if (in.nameIs(utf8("address"), "address")) {
                assertTrue(in.beginObject());
                boolean f = true;
                while (in.nextMember(f)) {
                    f = false;
                    if (in.nameIs(utf8("city"), "city")) {
                        city = in.readString(ROOT, "city", -1);
                    } else {
                        in.skip();
                    }
                }
            } else if (in.nameIs(utf8("qty"), "qty")) {
                qty = in.readLong(ROOT, "qty", -1, 1, 100);
            } else if (in.nameIs(utf8("price"), "price")) {
                price = in.readDouble(ROOT, "price", -1);
            } else {
                in.skip();
            }
        }
        in.finish();
        assertEquals("a", name);
        assertEquals("Springfield", city);
        assertEquals(3L, qty);
        assertEquals(9.5, price, 0.0);
    }

    @Test
    @DisplayName("escapes and non-ASCII text decode to the same string either way")
    void escapes() throws IOException {
        assertEquals("a\"b\\c\n\u00e9\u20ac", of("\"a\\\"b\\\\c\\n\\u00e9\u20ac\"").readString(ROOT, "s", -1));
        assertEquals("plain ascii", of("\"plain ascii\"").readString(ROOT, "s", -1));
        assertEquals("\u00fcber", of("\"\u00fcber\"").readString(ROOT, "s", -1));
    }

    @Test
    @DisplayName("numbers: exponents and negatives are read, out-of-range whole numbers refused")
    void numbers() throws IOException {
        assertEquals(-1.5e3, of("-1.5e3").readDouble(ROOT, "d", -1), 0.0);
        assertEquals(-7L, of("-7").readLong(ROOT, "n", -1, Long.MIN_VALUE, Long.MAX_VALUE));
        assertThrows(IllegalArgumentException.class, () -> of("101").readLong(ROOT, "n", -1, 0, 100));
        assertThrows(Exception.class, () -> of("\"7\"").readLong(ROOT, "n", -1, 0, 100));
    }

    @Test
    @DisplayName("null is consumed only when present")
    void nulls() throws IOException {
        assertTrue(of("null").nullNext());
        JsonStream in = of("{}");
        assertFalse(in.nullNext());
        assertTrue(in.beginObject());
        assertFalse(in.nextMember(true));
        in.finish();
    }

    @Test
    @DisplayName("malformed documents are refused with an IOException")
    void malformed() {
        assertThrows(IOException.class, () -> walk("{\"a\":1"));
        assertThrows(IOException.class, () -> walk("{\"a\" 1}"));
        assertThrows(IOException.class, () -> walk("{\"a\":1 \"b\":2}"));
        assertThrows(IOException.class, () -> walk("{\"a\":1} trailing"));
        assertThrows(IOException.class, () -> of("\"unterminated").readString(ROOT, "s", -1));
        assertThrows(IOException.class, () -> of("\"bad \\x escape\"").readString(ROOT, "s", -1));
    }

    private static void walk(String json) throws IOException {
        JsonStream in = of(json);
        assertTrue(in.beginObject());
        boolean first = true;
        while (in.nextMember(first)) {
            first = false;
            in.skip();
        }
        in.finish();
    }

    private static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }
}
