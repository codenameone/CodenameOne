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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.codename1.impl.orm.Attribute;
import com.codename1.impl.orm.sync.SyncCodec;
import java.io.IOException;
import org.junit.jupiter.api.Test;

/// Values as they travel. One that does not fit is an error, never another value.
class SyncCodecTest {
    private static Object decode(int kind, String text) throws IOException {
        return SyncCodec.decode(new Attribute("f", "f", kind, false, false, true, false), text);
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
    }

    @Test
    void aCounterDoesNotRunOver() throws Exception {
        Attribute count = new Attribute("f", "f", Attribute.BIGINT, false, false, true, false);
        String most = String.valueOf(Long.MAX_VALUE);
        String least = String.valueOf(Long.MIN_VALUE);
        assertEquals("7", SyncCodec.add(count, "5", "1", "3"));
        assertEquals("2", SyncCodec.add(count, null, null, "2"));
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
