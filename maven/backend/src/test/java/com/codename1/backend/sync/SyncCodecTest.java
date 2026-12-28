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
package com.codename1.backend.sync;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.impl.orm.Attribute;
import com.codename1.impl.orm.sync.SyncCodec;
import java.io.IOException;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/// Values as they travel. One that does not fit is an error, never another value.
class SyncCodecTest {
    private static Object decode(int kind, String text) throws IOException {
        return SyncCodec.decode(new Attribute("f", "f", kind, false, false, true, false), text);
    }

    private static void travels(int kind, String text, Object value) throws IOException {
        Attribute attribute = new Attribute("f", "f", kind, false, false, true, false);
        assertEquals(text, SyncCodec.encode(attribute, value));
        assertEquals(text, SyncCodec.encode(attribute, SyncCodec.decode(attribute, text)));
    }

    @Test
    void everyKindArrivesAsItWasSent() throws Exception {
        travels(Attribute.INTEGER, "-2147483648", Integer.valueOf(Integer.MIN_VALUE));
        travels(Attribute.BIGINT, "9223372036854775807", Long.valueOf(Long.MAX_VALUE));
        travels(Attribute.BOOLEAN, "1", Boolean.TRUE);
        travels(Attribute.BOOLEAN, "0", Boolean.FALSE);
        travels(Attribute.TIMESTAMP, "-1", Long.valueOf(-1));
        travels(Attribute.TEXT, "caf\u00e9 \ud83d\ude00\n", "caf\u00e9 \ud83d\ude00\n");
        travels(Attribute.TEXT, "", "");
        travels(Attribute.TEXT, null, null);
        for (double real : new double[] {0.1, -1.5, 1e300, Double.MIN_VALUE, Double.MAX_VALUE, 0}) {
            travels(Attribute.REAL, String.valueOf(real), Double.valueOf(real));
            assertEquals(Double.valueOf(real), decode(Attribute.REAL, String.valueOf(real)));
        }
        byte[] all = new byte[256];
        for (int i = 0; i < all.length; i++) {
            all[i] = (byte) i;
        }
        for (int length : new int[] {0, 1, 2, 3, 256}) {
            byte[] some = Arrays.copyOf(all, length);
            String text = SyncCodec.encode(new Attribute("f", "f", Attribute.BLOB, false, false, true, false), some);
            assertArrayEquals(some, (byte[]) decode(Attribute.BLOB, text));
        }
    }

    private static boolean same(int kind, String a, String b) {
        Attribute attribute = new Attribute("f", "f", kind, false, false, true, false);
        boolean result = SyncCodec.same(attribute, a, b);
        assertEquals(result, SyncCodec.same(attribute, b, a));
        return result;
    }

    @Test
    void oneValueCanHaveTwoTexts() {
        assertTrue(same(Attribute.TEXT, null, ""));
        assertFalse(same(Attribute.TEXT, "a", "A"));
        assertFalse(same(Attribute.TEXT, "1", "1.0"));
        assertTrue(same(Attribute.INTEGER, null, null));
        assertFalse(same(Attribute.INTEGER, null, "0"));
        assertTrue(same(Attribute.REAL, "1.0", "1"));
        assertTrue(same(Attribute.REAL, "-0.0", "0"));
        assertFalse(same(Attribute.REAL, "1.0", "1.0000001"));
        assertFalse(same(Attribute.REAL, "x", "1"));
        assertFalse(same(Attribute.REAL, null, "0"));
    }

    @Test
    void aFileReferenceTellsItsSize() {
        byte[] content = new byte[1234];
        String ref = SyncCodec.fileReference(content);
        String hash = ref.substring(0, 64);
        assertEquals(1234, SyncCodec.fileSize(ref));
        assertEquals(1, SyncCodec.fileSize(hash + ".1"));
        assertEquals(Integer.MAX_VALUE, SyncCodec.fileSize(hash + ".2147483647"));
        for (String wrong : new String[] {null, "", hash, hash + ".", hash + ".0", hash + ".01", hash + ".-1",
            hash + ".2147483648", hash + ".99999999999", hash + ".12a", hash + "-12", hash.substring(1) + ".1234",
            "A" + hash.substring(1) + ".12", "g" + hash.substring(1) + ".12", hash + "0.12"}) {
            assertEquals(-1, SyncCodec.fileSize(wrong), String.valueOf(wrong));
        }
        assertThrows(IllegalArgumentException.class, () -> SyncCodec.fileReference(new byte[0]));
    }

    @Test
    void whatDoesNotFitIsAnError() throws Exception {
        assertEquals(Long.valueOf(Integer.MAX_VALUE), decode(Attribute.INTEGER, "2147483647"));
        assertThrows(IOException.class, () -> decode(Attribute.INTEGER, "2147483648"));
        assertThrows(IOException.class, () -> decode(Attribute.INTEGER, "-2147483649"));
        assertEquals(Long.valueOf(2147483648L), decode(Attribute.BIGINT, "2147483648"));
        assertEquals(Long.valueOf(1), decode(Attribute.BOOLEAN, "1"));
        for (String text : new String[] {"true", "2", "", "01"}) {
            assertThrows(IOException.class, () -> decode(Attribute.BOOLEAN, text), text);
        }
        assertThrows(IOException.class, () -> decode(Attribute.BLOB, "?"));
        assertNull(decode(Attribute.INTEGER, null));
        for (String text : new String[] {"NaN", "Infinity", "-Infinity", "1e999"}) {
            assertThrows(IOException.class, () -> decode(Attribute.REAL, text), text);
        }
        assertThrows(IOException.class, () -> decode(Attribute.TEXT, "a\0b"));
    }

    /// The server and the device know a row by one text.
    @Test
    void aRowHasOneName() throws Exception {
        Fixture.JobModel job = new Fixture.JobModel();
        assertEquals("a|b", SyncCodec.id(job, "a%7Cb"));
        assertThrows(IOException.class, () -> SyncCodec.id(job, "a|b"));
        assertThrows(IOException.class, () -> SyncCodec.id(job, "5%"));
        SyncReferenceTest.PlaceModel place = new SyncReferenceTest.PlaceModel();
        assertEquals(Long.valueOf(7), SyncCodec.keyValues(place, "acme|7")[1]);
        for (String key : new String[] {"acme|+7", "acme|007", "acme|7|", "acme"}) {
            assertThrows(IOException.class, () -> SyncCodec.keyValues(place, key), key);
        }
        // A column of another build, whose numbers go further.
        SyncReferenceTest.PlaceModel small = new SyncReferenceTest.PlaceModel() {
            @Override
            public long maximumIntegralValue(int attribute) {
                return Byte.MAX_VALUE;
            }
        };
        assertEquals(Long.valueOf(127), SyncCodec.keyValues(small, "acme|127")[1]);
        assertThrows(IOException.class, () -> SyncCodec.keyValues(small, "acme|128"));
    }

    @Test
    void aCounterDoesNotRunOver() throws Exception {
        Attribute count = new Attribute("f", "f", Attribute.BIGINT, false, false, true, false);
        String most = String.valueOf(Long.MAX_VALUE);
        String least = String.valueOf(Long.MIN_VALUE);
        assertEquals("7", SyncCodec.add(count, "5", "1", "3"));
        assertEquals("2", SyncCodec.add(count, null, null, "2"));
        // Every way through the ends, against what is exact.
        long[] ends = {Long.MIN_VALUE, Long.MIN_VALUE + 1, -1, 0, 1, Long.MAX_VALUE - 1, Long.MAX_VALUE};
        for (long value : ends) {
            for (long from : ends) {
                for (long to : ends) {
                    java.math.BigInteger exact = java.math.BigInteger.valueOf(value)
                            .add(java.math.BigInteger.valueOf(to)).subtract(java.math.BigInteger.valueOf(from));
                    String[] parts = {String.valueOf(value), String.valueOf(from), String.valueOf(to)};
                    if (exact.bitLength() < 64) {
                        assertEquals(exact.toString(), SyncCodec.add(count, parts[0], parts[1], parts[2]));
                    } else {
                        assertThrows(IOException.class, () -> SyncCodec.add(count, parts[0], parts[1], parts[2]));
                    }
                }
            }
        }
        assertEquals(most, SyncCodec.add(count, most, "3", "3"));
        assertEquals("-1", SyncCodec.add(count, most, "0", least));
        assertThrows(IOException.class, () -> SyncCodec.add(count, most, "0", "1"));
        assertThrows(IOException.class, () -> SyncCodec.add(count, least, "1", "0"));
        assertThrows(IOException.class, () -> SyncCodec.add(count, "0", least, most));
        assertThrows(IOException.class, () -> SyncCodec.add(count, "x", "0", "1"));
        Attribute small = new Attribute("f", "f", Attribute.INTEGER, false, false, true, false);
        assertEquals("2147483647", SyncCodec.add(small, "2147483644", "0", "3"));
        assertThrows(IOException.class, () -> SyncCodec.add(small, "2147483644", "0", "10"));
        assertThrows(IOException.class, () -> SyncCodec.add(small, "-2147483648", "1", "0"));
    }
}
