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
package com.codename1.tools.translator;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Holds NativeSymbolIndex.contains to its definition: true exactly when the
/// pattern is a substring of some identifier token in the native sources.
class NativeSymbolIndexTest {

    private static final String ALPHA = "abAB_0z\u0100\u4e00 .";

    private static String randomText(Random r, int len) {
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            sb.append(ALPHA.charAt(r.nextInt(ALPHA.length())));
        }
        return sb.toString();
    }

    private static boolean isIdent(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                || (c >= '0' && c <= '9') || c == '_';
    }

    /// Reference answer: any maximal identifier token of any source contains pat.
    private static boolean reference(String[] sources, String pat) {
        for (String s : sources) {
            if (s == null) {
                continue;
            }
            int i = 0;
            while (i < s.length()) {
                if (!isIdent(s.charAt(i))) {
                    i++;
                    continue;
                }
                int j = i;
                while (j < s.length() && isIdent(s.charAt(j))) {
                    j++;
                }
                if (s.substring(i, j).contains(pat)) {
                    return true;
                }
                i = j;
            }
        }
        return false;
    }

    @Test
    void agreesWithReferenceOnRandomText() {
        Random r = new Random(5236);
        for (int round = 0; round < 40; round++) {
            String[] sources = {randomText(r, 1 + r.nextInt(400)), null, randomText(r, r.nextInt(50))};
            NativeSymbolIndex idx = new NativeSymbolIndex(sources);
            for (int q = 0; q < 300; q++) {
                String pat;
                if (q % 2 == 0 && sources[0].length() > 0) {
                    int a = r.nextInt(sources[0].length());
                    int b = Math.min(sources[0].length(), a + 1 + r.nextInt(8));
                    pat = sources[0].substring(a, b);
                } else {
                    pat = randomText(r, 1 + r.nextInt(5));
                }
                assertEquals(reference(sources, pat), idx.contains(pat), "pattern '" + pat + "'");
            }
        }
    }

    @Test
    void emptyAndEdgeCases() {
        NativeSymbolIndex empty = new NativeSymbolIndex(null);
        assertTrue(empty.contains(""));
        assertEquals(false, empty.contains("a"));
        NativeSymbolIndex idx = new NativeSymbolIndex(new String[] {"aaaa", "foo_bar(x)"});
        assertTrue(idx.contains("aaaa"));
        assertEquals(false, idx.contains("aaaaa"));
        assertTrue(idx.contains("o_b"));
        assertEquals(false, idx.contains("bar("));
        assertEquals(false, idx.contains("\u0100"));
    }

    /// A few MB of distinct tokens, the shape that ran the old per-state
    /// HashMap automaton out of heap.
    @Test
    void largeInputBuildsAndAnswers() {
        Random r = new Random(42);
        StringBuilder sb = new StringBuilder();
        int tokens = 0;
        while (sb.length() < 4000000) {
            sb.append("com_codename1_Sym").append(Long.toString(r.nextLong() & Long.MAX_VALUE, 36))
                    .append("___R_int(").append(tokens++).append(");\n");
        }
        String src = sb.toString();
        NativeSymbolIndex idx = new NativeSymbolIndex(new String[] {src});
        assertTrue(idx.contains("com_codename1_Sym"));
        assertTrue(idx.contains("___R_int"));
        assertEquals(false, idx.contains("___R_int("));
        assertEquals(false, idx.contains("com_codename2"));
        for (int q = 0; q < 200; q++) {
            int a = r.nextInt(src.length() - 20);
            String pat = src.substring(a, a + 1 + r.nextInt(12));
            boolean allIdent = true;
            for (int i = 0; i < pat.length(); i++) {
                allIdent &= isIdent(pat.charAt(i));
            }
            if (allIdent) {
                assertTrue(idx.contains(pat), pat);
            }
        }
    }
}
