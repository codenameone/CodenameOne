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
package com.codename1.wordprocessing;

import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/// Every AsciiDoc file of the developer guide read and written back: the write is idempotent,
/// an unedited document is written back exactly, and the canonical form (what an edited block
/// gets, and what survives the native format) is idempotent and drops no word.
class AsciiDocCorpusTest extends UITestBase {

    static List<File> corpus() {
        File dir = new File("../../docs/developer-guide");
        List<File> out = new ArrayList<File>();
        collect(dir, out);
        assertTrue(out.size() >= 150, "developer guide not found at " + dir.getAbsolutePath()
                + " (" + out.size() + " files)");
        return out;
    }

    private static void collect(File dir, List<File> out) {
        File[] fs = dir.listFiles();
        if (fs == null) {
            return;
        }
        for (File f : fs) {
            if (f.isDirectory()) {
                collect(f, out);
            } else if (f.getName().endsWith(".adoc") || f.getName().endsWith(".asciidoc")) {
                out.add(f);
            }
        }
    }

    static String text(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    static Document nativeRoundTrip(Document d) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        d.write(out, Document.Format.NATIVE);
        return Document.read(new ByteArrayInputStream(out.toByteArray()), Document.Format.NATIVE);
    }

    static String rw(String s) throws IOException {
        return Document.fromString(s, Document.Format.ASCIIDOC).toString(Document.Format.ASCIIDOC);
    }

    /// Lines of `a` not matched in `b` (longest common subsequence).
    static int changedLines(String a, String b) {
        String[] x = a.split("\n", -1);
        String[] y = b.split("\n", -1);
        int[] prev = new int[y.length + 1];
        int[] cur = new int[y.length + 1];
        for (int i = 1; i <= x.length; i++) {
            for (int j = 1; j <= y.length; j++) {
                cur[j] = x[i - 1].equals(y[j - 1]) ? prev[j - 1] + 1 : Math.max(prev[j], cur[j - 1]);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return Math.max(x.length, y.length) - prev[y.length];
    }

    private static Map<String, Integer> words(String s) {
        Map<String, Integer> m = new HashMap<String, Integer>();
        StringBuilder w = new StringBuilder();
        for (int i = 0; i <= s.length(); i++) {
            char c = i < s.length() ? s.charAt(i) : ' ';
            if (Character.isLetterOrDigit(c)) {
                w.append(c);
            } else if (w.length() > 0) {
                String k = w.toString();
                if (!"empty".equals(k) && !"link".equals(k)) {
                    Integer n = m.get(k);
                    m.put(k, n == null ? 1 : n + 1);
                }
                w.setLength(0);
            }
        }
        return m;
    }

    @Test
    void everyGuideFileRoundTrips() throws IOException {
        int total = 0;
        int exact = 0;
        int canonical = 0;
        List<String> failures = new ArrayList<String>();
        for (File f : corpus()) {
            String x = text(f);
            total += x.split("\n", -1).length;
            String once = rw(x);
            if (!once.equals(rw(once))) {
                failures.add("not idempotent: " + f.getName());
            }
            exact += changedLines(x, once);
            Document m = nativeRoundTrip(Document.fromString(x, Document.Format.ASCIIDOC));
            String c = m.toString(Document.Format.ASCIIDOC);
            String again = nativeRoundTrip(Document.fromString(c, Document.Format.ASCIIDOC))
                    .toString(Document.Format.ASCIIDOC);
            if (!c.equals(again)) {
                failures.add("canonical form not idempotent: " + f.getName() + " "
                        + firstDifference(c, again));
            }
            // <<id,id>> is written <<id>>, which names the same thing once
            Map<String, Integer> before = words(x.replaceAll("<<([^,>]+),\\s*\\1>>", "<<$1>>"));
            Map<String, Integer> after = words(c);
            for (Map.Entry<String, Integer> e : before.entrySet()) {
                Integer n = after.get(e.getKey());
                if (n == null || n < e.getValue()) {
                    failures.add("canonical form lost '" + e.getKey() + "' in " + f.getName()
                            + " near " + around(x, e.getKey()));
                    break;
                }
            }
            canonical += changedLines(x, c);
        }
        System.out.println("ASCIIDOC CORPUS: " + total + " lines; unedited write differs on "
                + exact + "; canonical (memo-less) write differs on " + canonical);
        if (!failures.isEmpty()) {
            fail(failures.size() + " failures, first: " + failures.subList(0,
                    Math.min(8, failures.size())));
        }
        assertEquals(0, exact);
    }

    private static String around(String x, String word) {
        int i = x.indexOf(word);
        return "[" + x.substring(Math.max(0, i - 80), Math.min(x.length(), i + 40)) + "]";
    }

    static String firstDifference(String a, String b) {
        int i = 0;
        while (i < a.length() && i < b.length() && a.charAt(i) == b.charAt(i)) {
            i++;
        }
        int from = Math.max(0, i - 60);
        return "at " + i + ": [" + a.substring(from, Math.min(a.length(), i + 60)) + "] vs ["
                + b.substring(from, Math.min(b.length(), i + 60)) + "]";
    }
}
