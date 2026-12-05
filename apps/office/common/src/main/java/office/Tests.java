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
package office;

import java.util.ArrayList;
import java.util.List;

/// What a `*.test.java` macro calls, imported into every Java macro:
///
/// ```java
/// test("doubles", () -> {
///     office.setCell("A1", "=2*2");
///     assertEqual(office.cell("A1"), 4);
/// });
/// ```
///
/// Each case runs against a fresh document of its own.
public final class Tests {
    private static List<String> names;
    private static int only = -1;
    private static String failure;

    private Tests() {
    }

    /// Declares a test case.
    ///
    /// #### Parameters
    ///
    /// - `name`: the case's name
    /// - `body`: the case; it fails by throwing
    public static void test(String name, Runnable body) {
        if (names == null) {
            return;
        }
        int index = names.size();
        names.add(name);
        if (index != only) {
            return;
        }
        try {
            body.run();
        } catch (Throwable t) { //NOPMD AvoidCatchingThrowable - whatever the case threw is its failure
            String m = t.getMessage();
            failure = m == null || m.length() == 0 ? t.getClass().getName() : m;
        }
    }

    /// Fails the case unless a condition holds.
    ///
    /// #### Parameters
    ///
    /// - `condition`: what must be true
    public static void expect(boolean condition) {
        expect(condition, "expectation failed");
    }

    /// Fails the case with a message unless a condition holds.
    ///
    /// #### Parameters
    ///
    /// - `condition`: what must be true
    /// - `message`: the failure's message
    public static void expect(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }

    /// Fails the case unless two values are equal; numbers compare by value.
    ///
    /// #### Parameters
    ///
    /// - `actual`: the value the macro got
    /// - `expected`: the value it should have
    public static void assertEqual(Object actual, Object expected) {
        boolean same;
        if (actual instanceof Number && expected instanceof Number) {
            same = ((Number) actual).doubleValue() == ((Number) expected).doubleValue();
        } else {
            same = String.valueOf(actual).equals(String.valueOf(expected));
        }
        if (!same) {
            throw new IllegalStateException("expected " + expected + " but got " + actual);
        }
    }

    /// For the macro host: starts collecting cases, running only the one at `index`.
    ///
    /// #### Parameters
    ///
    /// - `index`: the case to run, or -1 to only collect their names
    public static void begin(int index) {
        names = new ArrayList<String>();
        only = index;
        failure = null;
    }

    /// For the macro host: the names declared since [#begin], and stops collecting.
    ///
    /// #### Returns
    ///
    /// the names, in order
    public static List<String> end() {
        List<String> out = names == null ? new ArrayList<String>() : names;
        names = null;
        only = -1;
        return out;
    }

    /// For the macro host: why the case that ran failed.
    ///
    /// #### Returns
    ///
    /// the failure, or null when it passed
    public static String failure() {
        return failure;
    }
}
