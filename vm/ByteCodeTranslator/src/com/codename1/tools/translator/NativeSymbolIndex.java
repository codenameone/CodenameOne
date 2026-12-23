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

import java.util.HashSet;

/**
 * Inverts the "is this symbol referenced by native code" scan.
 *
 * The old code did, per Java method/class, a full substring scan of every
 * native source string -- O(methods x native_bytes). Native symbols are CN1
 * mangled identifiers ([A-Za-z0-9_]+), and a query string X matches the native
 * text iff X is a substring of some maximal identifier token in it. So we:
 *   1. tokenize all native sources into the DISTINCT set of identifier tokens
 *      (this dedups repeated symbols across files, bounding the structure),
 *   2. build a suffix array over those tokens (joined by '\n' so a query
 *      can never span two tokens), giving O(|X| log N) substring membership.
 *
 * This was a suffix automaton with one HashMap<Character,Integer> per state
 * (2N states). For a large app (the Flutter runtime's natives) that is
 * gigabytes of boxed maps and the translator died with OutOfMemoryError. The
 * suffix array costs the text plus about five int arrays of length N during
 * construction (prefix doubling with radix sort, O(N log N)) and two (text
 * codes + array) afterwards, and answers exactly the same queries.
 *
 * Result: native cost becomes O(native_bytes log) once + O(|X| log N) per query, instead
 * of O(methods x native_bytes). Semantics are identical to String.contains over
 * the raw native text because queries are themselves delimiter-free identifiers.
 */
final class NativeSymbolIndex {
    /** Text as small codes: '\n' is 1, identifier chars 2..64. */
    private final byte[] text;
    /** Suffix start offsets in lexicographic order. */
    private final int[] sa;

    NativeSymbolIndex(String[] nativeSources) {
        HashSet<String> tokens = new HashSet<String>();
        if (nativeSources != null) {
            for (String s : nativeSources) {
                if (s == null) {
                    continue;
                }
                int n = s.length();
                int i = 0;
                while (i < n) {
                    if (isIdent(s.charAt(i))) {
                        int j = i + 1;
                        while (j < n && isIdent(s.charAt(j))) {
                            j++;
                        }
                        tokens.add(s.substring(i, j));
                        i = j;
                    } else {
                        i++;
                    }
                }
            }
        }
        int total = 0;
        for (String t : tokens) {
            total += t.length() + 1;
        }
        text = new byte[total];
        int pos = 0;
        for (String t : tokens) {
            for (int i = 0; i < t.length(); i++) {
                text[pos++] = (byte) code(t.charAt(i));
            }
            text[pos++] = 1;
        }
        sa = buildSuffixArray(text);
    }

    /** Prefix doubling with two counting-sort passes per round. */
    static int[] buildSuffixArray(byte[] s) {
        int n = s.length;
        int[] sa = new int[n];
        if (n == 0) {
            return sa;
        }
        int[] rank = new int[n];
        int[] tmp = new int[n];
        int[] sa2 = new int[n];
        int[] cnt = new int[Math.max(n, 66) + 1];
        for (int i = 0; i < n; i++) {
            rank[i] = s[i];
            cnt[rank[i]]++;
        }
        for (int i = 1; i < 66; i++) {
            cnt[i] += cnt[i - 1];
        }
        for (int i = n - 1; i >= 0; i--) {
            sa[--cnt[rank[i]]] = i;
        }
        int classes = 66;
        for (int k = 1; ; k <<= 1) {
            // Order by second key (rank[i + k], or 0 past the end): suffixes
            // with no second half come first, then sa order shifted back by k.
            int p = 0;
            for (int i = n - k; i < n; i++) {
                if (i >= 0) {
                    sa2[p++] = i;
                }
            }
            for (int i = 0; i < n; i++) {
                if (sa[i] >= k) {
                    sa2[p++] = sa[i] - k;
                }
            }
            // Stable counting sort by first key.
            java.util.Arrays.fill(cnt, 0, classes + 1, 0);
            for (int i = 0; i < n; i++) {
                cnt[rank[i]]++;
            }
            for (int i = 1; i <= classes; i++) {
                cnt[i] += cnt[i - 1];
            }
            for (int i = n - 1; i >= 0; i--) {
                int j = sa2[i];
                sa[--cnt[rank[j]]] = j;
            }
            // Re-rank; class ids start at 1 so 0 can mean "past the end".
            tmp[sa[0]] = 1;
            int r = 1;
            for (int i = 1; i < n; i++) {
                int a = sa[i - 1];
                int b = sa[i];
                int ra = a + k < n ? rank[a + k] : 0;
                int rb = b + k < n ? rank[b + k] : 0;
                if (rank[a] != rank[b] || ra != rb) {
                    r++;
                }
                tmp[b] = r;
            }
            int[] t = rank;
            rank = tmp;
            tmp = t;
            classes = r;
            if (r == n || k >= n) {
                break;
            }
        }
        return sa;
    }

    /** True iff pat occurs as a substring of some native identifier token. */
    boolean contains(String pat) {
        int m = pat.length();
        if (m == 0) {
            return true;
        }
        byte[] p = new byte[m];
        for (int i = 0; i < m; i++) {
            int c = code(pat.charAt(i));
            if (c == 0) {
                return false;
            }
            p[i] = (byte) c;
        }
        // Lower bound: first suffix whose m-prefix is >= p.
        int lo = 0;
        int hi = sa.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (compare(sa[mid], p) < 0) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo < sa.length && compare(sa[lo], p) == 0;
    }

    /** Compares the suffix at off, truncated to p.length, with p. */
    private int compare(int off, byte[] p) {
        int n = text.length;
        for (int i = 0; i < p.length; i++) {
            if (off + i >= n) {
                return -1;
            }
            int d = text[off + i] - p[i];
            if (d != 0) {
                return d;
            }
        }
        return 0;
    }

    /** 0 for a char that never occurs in the indexed text. */
    private static int code(char c) {
        if (c == '\n') {
            return 1;
        }
        if (c >= '0' && c <= '9') {
            return 2 + (c - '0');
        }
        if (c >= 'A' && c <= 'Z') {
            return 12 + (c - 'A');
        }
        if (c == '_') {
            return 38;
        }
        if (c >= 'a' && c <= 'z') {
            return 39 + (c - 'a');
        }
        return 0;
    }

    private static boolean isIdent(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                || (c >= '0' && c <= '9') || c == '_';
    }
}
