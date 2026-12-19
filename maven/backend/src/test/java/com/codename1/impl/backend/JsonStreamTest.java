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

    @Test
    @DisplayName("a string is read the same whatever its length and wherever a special byte falls")
    void stringScanBoundaries() throws IOException {
        // The scan behind readString takes eight bytes a step, so every length
        // around a word, and every position of a byte that ends the plain run.
        String[] specials = {"\\\"", "\\\\", "\\n", "\\u0041", "\u00e9", "\u20ac", "\ud83d\ude00"};
        String[] decoded = {"\"", "\\", "\n", "A", "\u00e9", "\u20ac", "\ud83d\ude00"};
        for (int length = 0; length <= 20; length++) {
            StringBuilder plain = new StringBuilder();
            for (int i = 0; i < length; i++) {
                plain.append((char) ('a' + i));
            }
            assertEquals(plain.toString(),
                    of("\"" + plain + "\"").readString(ROOT, "s", -1));
            for (int at = 0; at <= length; at++) {
                for (int k = 0; k < specials.length; k++) {
                    String json = "{\"k\": \"" + plain.substring(0, at) + specials[k]
                            + plain.substring(at) + "\" ,\"n\":-12}";
                    JsonStream in = of(json);
                    assertTrue(in.beginObject());
                    assertTrue(in.nextMember(true));
                    assertEquals(plain.substring(0, at) + decoded[k] + plain.substring(at),
                            in.readString(ROOT, "k", -1), json);
                    assertTrue(in.nextMember(false));
                    assertTrue(in.nameIs(utf8("n"), "n"));
                    assertEquals(-12L, in.readLong(ROOT, "n", -1, -100, 100));
                    assertFalse(in.nextMember(false));
                    in.finish();
                }
                // A raw control character is refused wherever it falls.
                String bad = "\"" + plain.substring(0, at) + (char) 0x1f + plain.substring(at) + "\"";
                assertThrows(IOException.class, () -> of(bad).readString(ROOT, "s", -1), bad);
                String cut = "\"" + plain.substring(0, at);
                assertThrows(IOException.class, () -> of(cut).readString(ROOT, "s", -1), cut);
            }
        }
    }

    @Test
    @DisplayName("member names: escaped, outside ASCII, long, unknown and repeated")
    void memberNames() throws IOException {
        JsonStream in = of("{\"n\\u0061me\":1,\"\u00fcber\":2,\"a-rather-long-member-name\":3,"
                + "\"other\":{\"deep\":[\"x\"]},\"a-rather-long-member-name\":4}");
        assertTrue(in.beginObject());
        assertTrue(in.nextMember(true));
        assertTrue(in.nameIs(utf8("name"), "name"));
        assertEquals("name", in.name());
        in.skip();
        assertTrue(in.nextMember(false));
        assertFalse(in.nameIs(utf8("uber"), "uber"));
        assertTrue(in.nameIs(utf8("\u00fcber"), "\u00fcber"));
        assertEquals("\u00fcber", in.name());
        in.skip();
        assertTrue(in.nextMember(false));
        assertFalse(in.nameIs(utf8("a-rather-long-member-nam"), "a-rather-long-member-nam"));
        assertTrue(in.nameIs(utf8("a-rather-long-member-name"), "a-rather-long-member-name"));
        assertEquals(3L, in.readLong(ROOT, "n", -1, 0, 10));
        assertTrue(in.nextMember(false));
        assertEquals("other", in.name());
        in.skip();
        assertTrue(in.nextMember(false));
        assertTrue(in.nameIs(utf8("a-rather-long-member-name"), "a-rather-long-member-name"));
        assertEquals(4L, in.readLong(ROOT, "n", -1, 0, 10));
        assertFalse(in.nextMember(false));
        in.finish();
        assertThrows(IOException.class, () -> walk("{\"a" + (char) 1 + "b\":1}"));
        assertThrows(IOException.class, () -> walk("{\"unterminated"));
        assertThrows(IOException.class, () -> walk("{\"abcdefghijklmnop"));
        // A malformed escape fails the document even in a member nobody reads.
        assertThrows(IOException.class, () -> walk("{\"bad\\x\":1}"));
        assertThrows(IOException.class, () -> walk("{\"bad\\u12\":1}"));
    }

    @Test
    @DisplayName("a lowered cn1.json.maxDepth does not lower the depth a skipped value may have")
    void loweredDepthKeepsSkipDefault() throws IOException {
        int before = JsonCodec.maxDepth();
        JsonCodec.setMaxDepth(4);
        try {
            StringBuilder v = new StringBuilder("{\"x\":");
            for (int i = 0; i < 20; i++) {
                v.append('[');
            }
            for (int i = 0; i < 20; i++) {
                v.append(']');
            }
            walk(v.append('}').toString());
        } finally {
            JsonCodec.setMaxDepth(before);
        }
    }

    @Test
    @DisplayName("numbers in place: negatives, fractions, exponents, and what is not a number")
    void numbersInPlace() throws IOException {
        assertEquals(9.5, of("9.5").readDouble(ROOT, "d", -1), 0.0);
        assertEquals(-0.125, of("-0.125 ").readDouble(ROOT, "d", -1), 0.0);
        assertEquals(12.0, of("12").readDouble(ROOT, "d", -1), 0.0);
        assertEquals(2.5e-3, of("2.5E-3").readDouble(ROOT, "d", -1), 0.0);
        assertEquals(1e22, of("1e22").readDouble(ROOT, "d", -1), 0.0);
        assertEquals(123456789012345678L,
                of("123456789012345678").readLong(ROOT, "n", -1, Long.MIN_VALUE, Long.MAX_VALUE));
        assertThrows(Exception.class, () -> of("01").readLong(ROOT, "n", -1, 0, 100));
        assertThrows(Exception.class, () -> of("1.").readDouble(ROOT, "d", -1));
        assertThrows(Exception.class, () -> of("-").readDouble(ROOT, "d", -1));
        assertThrows(Exception.class, () -> of("1x").readLong(ROOT, "n", -1, 0, 100));
    }

    @Test
    @DisplayName("nesting past the limit is refused, at the limit it is read")
    void nestingLimit() throws IOException {
        StringBuilder deep = new StringBuilder();
        for (int i = 0; i < 513; i++) {
            deep.append('[');
        }
        JsonStream in = of(deep.toString());
        for (int i = 0; i < 512; i++) {
            assertTrue(in.beginArray());
        }
        assertThrows(IOException.class, in::beginArray);
    }

    @Test
    @DisplayName("an unknown member nested past the codec depth is refused, not parsed")
    void skippedValueDepth() throws IOException {
        int limit = JsonCodec.maxDepth();
        StringBuilder ok = new StringBuilder("{\"x\":");
        StringBuilder deep = new StringBuilder("{\"x\":");
        for (int i = 0; i < limit - 1; i++) {
            ok.append(i % 2 == 0 ? "[" : "{\"a\":");
        }
        ok.append("1");
        for (int i = limit - 2; i >= 0; i--) {
            ok.append(i % 2 == 0 ? "]" : "}");
        }
        ok.append("}");
        for (int i = 0; i < limit + 40; i++) {
            deep.append('[');
        }
        for (int i = 0; i < limit + 40; i++) {
            deep.append(']');
        }
        deep.append("}");
        walk(ok.toString());
        assertThrows(IOException.class, () -> walk(deep.toString()));
        JsonStream in = of(deep.toString());
        assertTrue(in.beginObject());
        assertTrue(in.nextMember(true));
        assertThrows(IOException.class, in::value);
    }

    @Test
    @DisplayName("the plain-run scans answer the same for every length and position")
    void scans() {
        for (int length = 0; length <= 40; length++) {
            byte[] b = new byte[length + 2];
            java.util.Arrays.fill(b, (byte) 'x');
            assertEquals(length + 1, JsonScan.plainEnd(b, 1, length + 1));
            assertEquals(length + 1, JsonScan.asciiEnd(b, 1, length + 1));
            byte[] stops = {'"', '\\', 0, 0x1f, (byte) 0x80, (byte) 0xff};
            for (int at = 1; at <= length; at++) {
                for (byte stop : stops) {
                    b[at] = stop;
                    assertEquals(at, JsonScan.plainEnd(b, 1, length + 1));
                    assertEquals(stop < 0 ? at : length + 1, JsonScan.asciiEnd(b, 1, length + 1));
                    b[at] = 'x';
                }
                b[at] = 0x7f;
                assertEquals(length + 1, JsonScan.plainEnd(b, 1, length + 1));
                b[at] = 0x20;
                assertEquals(length + 1, JsonScan.plainEnd(b, 1, length + 1));
                b[at] = 'x';
            }
        }
        byte[] b = new byte[4];
        assertEquals(-1, JsonScan.plainEnd(b, -1, 4));
        assertEquals(1, JsonScan.plainEnd(b, 1, 5));
        assertEquals(3, JsonScan.asciiEnd(b, 3, 2));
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
