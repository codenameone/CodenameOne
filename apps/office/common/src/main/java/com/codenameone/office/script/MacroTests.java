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
package com.codenameone.office.script;

import com.codename1.script.ScriptEngine;
import com.codename1.script.ScriptException;
import com.codename1.script.ScriptFunction;
import com.codenameone.office.edit.EditorTools;
import com.codenameone.office.edit.PartEditor;
import com.codenameone.office.edit.PartEditors;
import com.codenameone.office.model.PartKind;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/// Runs macro tests: `macros/<name>.test.js` (or `.test.py`) declares cases with
/// `test(name, fn)` and checks them with `expect(condition, message)` and
/// `assertEqual(actual, expected)` (JavaScript also has `assert`). Each case runs against
/// an in-memory document, so a test never touches the file the user has open.
public final class MacroTests {
    private MacroTests() {
    }

    /// The outcome of one case.
    public static final class Result {
        private final String name;
        private final boolean passed;
        private final String message;
        private final int line;

        Result(String name, boolean passed, String message, int line) {
            this.name = name;
            this.passed = passed;
            this.message = message;
            this.line = line;
        }

        /// The case's name, as `test` was given it.
        ///
        /// #### Returns
        ///
        /// the name
        public String getName() {
            return name;
        }

        /// Whether the case passed.
        ///
        /// #### Returns
        ///
        /// true when every check held
        public boolean isPassed() {
            return passed;
        }

        /// Why the case failed.
        ///
        /// #### Returns
        ///
        /// the message, or null when it passed
        public String getMessage() {
            return message;
        }

        /// The line the case failed on.
        ///
        /// #### Returns
        ///
        /// the 1 based line, or 0 when it passed or the line is unknown
        public int getLine() {
            return line;
        }

        @Override
        public String toString() {
            return (passed ? "PASS " : "FAIL ") + name + (passed ? "" : ": " + message);
        }
    }

    /// Whether a macro name is a test.
    ///
    /// #### Parameters
    ///
    /// - `name`: the macro name
    ///
    /// #### Returns
    ///
    /// true for `*.test.js`, `*.test.py` and `*.test.java`
    public static boolean isTestName(String name) {
        return name != null && (name.endsWith(".test.js") || name.endsWith(".test.py")
                || name.endsWith(".test.java"));
    }

    /// A scripting host over a new, empty in-memory document.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the kind of document the tests act on
    ///
    /// #### Returns
    ///
    /// the host
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the empty document cannot be opened
    public static OfficeScripting scratchHost(PartKind kind) throws IOException {
        EditorTools.Current c = new EditorTools.Current();
        PartEditor ed = PartEditors.open(kind, kind.empty());
        c.set(ed, "test");
        return new OfficeScripting(EditorTools.create(c));
    }

    /// Runs a test macro's cases.
    ///
    /// #### Parameters
    ///
    /// - `kind`: the kind of document each case gets, fresh
    /// - `name`: the test macro's name, which picks the language
    /// - `source`: the test macro
    ///
    /// #### Returns
    ///
    /// one result per case, in order; a script that fails before declaring its cases is
    /// a single failed result named after the file
    ///
    /// #### Throws
    ///
    /// - `IOException`: when the empty document cannot be opened
    public static List<Result> run(PartKind kind, String name, String source) throws IOException {
        if (name != null && name.endsWith(".java")) {
            return runJava(kind, name, source);
        }
        final List<String> names = new ArrayList<String>();
        final List<ScriptFunction> cases = new ArrayList<ScriptFunction>();
        List<Result> out = new ArrayList<Result>();
        OfficeScripting host = scratchHost(kind);
        ScriptEngine e = host.engine(name);
        install(e, names, cases);
        try {
            e.eval(source);
        } catch (ScriptException ex) {
            out.add(new Result(name, false, ex.getMessage(), ex.getLine()));
            return out;
        }
        for (int i = 0; i < cases.size(); i++) {
            // each case gets a document of its own, so one case's edits cannot pass another
            OfficeScripting fresh = i == 0 ? host : scratchHost(kind);
            ScriptEngine ce = i == 0 ? e : fresh.engine(name);
            List<String> n2 = new ArrayList<String>();
            List<ScriptFunction> c2 = new ArrayList<ScriptFunction>();
            ScriptFunction f = cases.get(i);
            if (i > 0) {
                install(ce, n2, c2);
                try {
                    ce.eval(source);
                } catch (ScriptException ex) {
                    out.add(new Result(names.get(i), false, ex.getMessage(), ex.getLine()));
                    continue;
                }
                if (c2.size() <= i) {
                    out.add(new Result(names.get(i), false, "the cases changed between runs", 0));
                    continue;
                }
                f = c2.get(i);
            }
            try {
                f.call(new Object[0]);
                out.add(new Result(names.get(i), true, null, 0));
            } catch (ScriptException ex) {
                out.add(new Result(names.get(i), false, ex.getMessage(), ex.getLine()));
            }
        }
        return out;
    }

    /// A Java test macro: one run to collect the case names, then one run per case on a
    /// fresh document, in which `office.Tests` runs only that case.
    private static List<Result> runJava(PartKind kind, String name, String source) throws IOException {
        List<Result> out = new ArrayList<Result>();
        OfficeScripting host = scratchHost(kind);
        office.Tests.begin(-1);
        List<String> names;
        try {
            host.run(name, source);
        } finally {
            names = office.Tests.end();
        }
        if (host.getErrorMessage() != null) {
            out.add(new Result(name, false, host.getErrorMessage(), host.getErrorLine()));
            return out;
        }
        for (int i = 0; i < names.size(); i++) {
            OfficeScripting fresh = scratchHost(kind);
            office.Tests.begin(i);
            String failed;
            try {
                fresh.run(name, source);
                failed = fresh.getErrorMessage() != null ? fresh.getErrorMessage() : office.Tests.failure();
            } finally {
                office.Tests.end();
            }
            out.add(new Result(names.get(i), failed == null, failed, failed == null ? 0 : fresh.getErrorLine()));
        }
        return out;
    }

    private static void install(ScriptEngine e, final List<String> names, final List<ScriptFunction> cases) {
        e.set("test", (ScriptFunction) a -> {
            if (a.length < 2 || !(a[1] instanceof ScriptFunction)) {
                throw new ScriptException("test(name, function)", 0, null);
            }
            names.add(String.valueOf(a[0]));
            cases.add((ScriptFunction) a[1]);
            return null;
        });
        ScriptFunction expect = a -> {
            Object v = a.length > 0 ? a[0] : null;
            if (!(v instanceof Boolean) || !((Boolean) v).booleanValue()) {
                throw new ScriptException(a.length > 1 && a[1] != null ? String.valueOf(a[1]) : "expectation failed",
                        0, null);
            }
            return null;
        };
        e.set("expect", expect);
        if (!e.isPython()) {
            e.set("assert", expect);
        }
        e.set("assertEqual", (ScriptFunction) a -> {
            String got = OfficeScripting.fmt(a.length > 0 ? a[0] : null);
            String want = OfficeScripting.fmt(a.length > 1 ? a[1] : null);
            if (!got.equals(want)) {
                throw new ScriptException("expected " + want + " but got " + got, 0, null);
            }
            return null;
        });
    }
}
