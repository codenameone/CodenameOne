/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.backend;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// Json.writeString copies a string that needs no escape in one pass and falls
/// back to the escaping loop for any other. Every length around the eight-byte
/// step of the native copy, with each character that ends the fast path at each
/// position, must come out as the escaping loop alone would write it -- and
/// what was in the sink before it must still be there.
class JsonPlainStringTest {
    private static final String PLAIN = "abcdefghijklmnopqrstuvwxyz0123456789 ~";

    private static String written(String value) throws Exception {
        ByteSink out = new ByteSink(16);
        out.putAscii("[");
        Json.writeString(value, out);
        out.putAscii("]");
        return new String(out.bytes(), 0, out.length(), "UTF-8");
    }

    @Test
    void aPlainStringIsItsOwnSpellingAtEveryLength() throws Exception {
        for (int n = 0 ; n <= PLAIN.length() ; n++) {
            String value = PLAIN.substring(0, n);
            assertEquals("[\"" + value + "\"]", written(value));
        }
    }

    @Test
    void aCharacterThatNeedsEscapingIsEscapedWhereverItStands() throws Exception {
        String[] special = {"\"", "\\", "\n", "\t", String.valueOf((char) 1),
                String.valueOf((char) 0), String.valueOf((char) 0xe9), String.valueOf((char) 0x4e2d)};
        String[] spelled = {"\\\"", "\\\\", "\\n", "\\t", "\\u0001",
                "\\u0000", String.valueOf((char) 0xe9), String.valueOf((char) 0x4e2d)};
        for (int n = 0 ; n <= 20 ; n++) {
            for (int at = 0 ; at <= n ; at++) {
                for (int which = 0 ; which < special.length ; which++) {
                    String head = PLAIN.substring(0, at);
                    String tail = PLAIN.substring(at, n);
                    assertEquals("[\"" + head + spelled[which] + tail + "\"]",
                            written(head + special[which] + tail));
                }
            }
        }
    }

    @Test
    void deleteIsNotAControlCharacterJsonEscapes() throws Exception {
        String value = "a" + (char) 0x7f + "b";
        assertEquals("[\"" + value + "\"]", written(value));
    }
}
