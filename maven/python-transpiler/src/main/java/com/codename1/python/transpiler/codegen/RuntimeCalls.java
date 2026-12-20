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
package com.codename1.python.transpiler.codegen;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The methods the Java runtime calls by name on objects it did not make
/// (`runtime-calls.txt`), with the number of arguments each call passes;
/// -1 for a read of the attribute as a value.
public final class RuntimeCalls {
    private static Map<String, List<Integer>> calls;

    private RuntimeCalls() {
    }

    // Outside the try above: the casts erasure puts in this loop would sit
    // under its catch-all, and ParparVM's casts never fail (cast semantics gate).
    private static void parse(String text, Map<String, List<Integer>> m) {
        for (String l : text.split("\n")) {
            String t = l.trim();
            if (t.isEmpty() || t.startsWith("#")) {
                continue;
            }
            String[] p = t.split("\\s+");
            List<Integer> a = m.get(p[0]);
            if (a == null) {
                a = new ArrayList<Integer>();
                m.put(p[0], a);
            }
            a.add(Integer.valueOf(p[1]));
        }
    }

    private static synchronized Map<String, List<Integer>> calls() {
        if (calls == null) {
            Map<String, List<Integer>> m = new HashMap<String, List<Integer>>();
            try (InputStream in = com.codename1.python.transpiler.api.TranspilerResources.open(
                    "/com/codename1/python/transpiler/runtime-calls.txt")) {
                if (in == null) {
                    throw new IllegalStateException("runtime-calls.txt is missing");
                }
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] b = new byte[4096];
                for (int n = in.read(b); n > 0; n = in.read(b)) {
                    o.write(b, 0, n);
                }
                parse(new String(o.toByteArray(), StandardCharsets.UTF_8), m);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            calls = m;
        }
        return calls;
    }

    /// The argument counts the runtime calls method `name` with; empty when
    /// it never looks the name up.
    public static List<Integer> arities(String name) {
        List<Integer> a = calls().get(name);
        return a == null ? Collections.<Integer>emptyList() : a;
    }

    /// Whether the list has `name` called with `arity` arguments, or read
    /// as a value.
    public static boolean listed(String name, int arity) {
        List<Integer> a = arities(name);
        return a.contains(Integer.valueOf(-1)) || a.contains(Integer.valueOf(arity));
    }
}
