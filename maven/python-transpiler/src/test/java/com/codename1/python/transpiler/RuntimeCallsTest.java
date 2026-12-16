/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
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
package com.codename1.python.transpiler;

import com.codename1.python.transpiler.codegen.RuntimeCalls;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/// `runtime-calls.txt` must name every method the Java runtime looks up by
/// a literal name on an object -- `callMethod(o, "name", ...)` with the
/// number of arguments it passes, `getattr(o, "name")` and
/// `new AttrSite("name")` as a value read (-1). In a closed program a
/// method is entered by an unseen caller under its name only through this
/// list, so a call missing from it would let the runtime run the generic
/// body of a method whose fields were typed without it.
class RuntimeCallsTest {
    @Test
    void listCoversTheRuntime() throws IOException {
        Path src = Paths.get("..", "python-runtime", "src", "main", "java");
        assertTrue(Files.isDirectory(src), "runtime sources not found at " + src.toAbsolutePath());
        Pattern call = Pattern.compile("callMethod\\(");
        Pattern value = Pattern.compile("(?:getattr\\([^;\"()]*(?:\\([^()]*\\))?[^;\"()]*,\\s*|AttrSite\\()\"([a-z_][A-Za-z0-9_]*)\"");
        List<String> missing = new ArrayList<String>();
        List<Path> files;
        try (Stream<Path> s = Files.walk(src)) {
            files = s.filter(p -> p.toString().endsWith(".java")).collect(Collectors.toList());
        }
        for (Path f : files) {
            String t = new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
            Matcher m = call.matcher(t);
            while (m.find()) {
                List<String> args = args(t, m.end());
                if (args.size() < 2 || !args.get(1).matches("\"[A-Za-z_][A-Za-z0-9_]*\"")) {
                    continue;
                }
                String n = args.get(1).substring(1, args.get(1).length() - 1);
                if (n.startsWith("__")) {
                    continue;
                }
                if (!RuntimeCalls.listed(n, args.size() - 2)) {
                    missing.add(n + " " + (args.size() - 2) + " (" + f.getFileName() + ")");
                }
            }
            Matcher v = value.matcher(t);
            while (v.find()) {
                String n = v.group(1);
                if (!n.startsWith("__") && !RuntimeCalls.listed(n, -1)) {
                    missing.add(n + " -1 (" + f.getFileName() + ")");
                }
            }
        }
        assertTrue(missing.isEmpty(), "add to runtime-calls.txt: " + missing);
    }

    /// The top-level arguments of the call whose `(` ends at `from`.
    private static List<String> args(String t, int from) {
        List<String> r = new ArrayList<String>();
        int depth = 0;
        boolean str = false;
        StringBuilder cur = new StringBuilder();
        for (int i = from; i < t.length(); i++) {
            char c = t.charAt(i);
            if (str) {
                cur.append(c);
                if (c == '\\') {
                    cur.append(t.charAt(++i));
                } else if (c == '"') {
                    str = false;
                }
                continue;
            }
            if (c == '"') {
                str = true;
            } else if (c == '(' || c == '[' || c == '{') {
                depth++;
            } else if (c == ')' || c == ']' || c == '}') {
                if (depth == 0) {
                    if (cur.toString().trim().length() > 0) {
                        r.add(cur.toString().trim());
                    }
                    return r;
                }
                depth--;
            } else if (c == ',' && depth == 0) {
                r.add(cur.toString().trim());
                cur.setLength(0);
                continue;
            }
            cur.append(c);
        }
        return r;
    }
}
