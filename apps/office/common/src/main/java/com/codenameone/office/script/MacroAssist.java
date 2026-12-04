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
import com.codename1.ui.CodeCompletion;
import com.codename1.ui.CodeDiagnostic;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/// What the macro editor knows about a macro while it is typed: the syntax errors our own
/// parsers report, and completions for the `office` API, the language's keywords and the
/// names the macro already uses. Nothing here runs the macro.
public final class MacroAssist {
    static final String[] JS_KEYWORDS = {
        "break", "case", "catch", "const", "continue", "default", "delete", "do", "else", "false",
        "finally", "for", "function", "if", "in", "instanceof", "let", "new", "null", "of", "return",
        "switch", "this", "throw", "true", "try", "typeof", "undefined", "var", "while", "print", "office",
    };
    static final String[] PY_KEYWORDS = {
        "and", "as", "break", "class", "continue", "def", "del", "elif", "else", "except", "False",
        "finally", "for", "from", "if", "in", "is", "lambda", "None", "not", "or", "pass", "raise",
        "return", "True", "try", "while", "with", "yield", "print", "len", "range", "str", "int",
        "float", "office",
    };

    private MacroAssist() {
    }

    /// Whether a macro name is Python.
    ///
    /// #### Parameters
    ///
    /// - `name`: the macro's name
    ///
    /// #### Returns
    ///
    /// true for a `.py` name
    public static boolean isPython(String name) {
        return name != null && name.endsWith(".py");
    }

    /// The problems in a macro, as editor markers: the first syntax error our parser finds,
    /// and a note on line 1 when the macro is a draft that will not run.
    ///
    /// #### Parameters
    ///
    /// - `python`: whether the macro is Python
    /// - `code`: its source
    ///
    /// #### Returns
    ///
    /// the markers, empty when the macro parses
    public static List<CodeDiagnostic> diagnose(boolean python, String code) {
        List<CodeDiagnostic> out = new ArrayList<CodeDiagnostic>();
        if (code == null) {
            return out;
        }
        if (MacroGuidelines.isDisabled(code)) {
            out.add(new CodeDiagnostic(1, 1, 1, lineLength(code, 1) + 1,
                    "Disabled: review it, then enable it to run").setSeverity(CodeDiagnostic.INFO));
        }
        try {
            (python ? ScriptEngine.python() : ScriptEngine.javascript()).compile(code);
        } catch (ScriptException e) {
            // our parsers report a line, not a column, so the whole line is marked
            int line = Math.max(1, e.getLine());
            out.add(new CodeDiagnostic(line, 1, line, lineLength(code, line) + 1, e.getMessage()));
        }
        return out;
    }

    static int lineLength(String code, int line) {
        int at = 0;
        for (int l = 1; l < line; l++) {
            int nl = code.indexOf('\n', at);
            if (nl < 0) {
                return 0;
            }
            at = nl + 1;
        }
        int end = code.indexOf('\n', at);
        return (end < 0 ? code.length() : end) - at;
    }

    private static boolean ident(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '$';
    }

    /// Completions at the cursor: after `office.` the API with each call's description;
    /// elsewhere the language's keywords and the names already in the macro.
    ///
    /// #### Parameters
    ///
    /// - `python`: whether the macro is Python
    /// - `code`: its source
    /// - `cursor`: the cursor offset
    ///
    /// #### Returns
    ///
    /// the completions for the word being typed
    public static List<CodeCompletion> complete(boolean python, String code, int cursor) {
        int end = Math.max(0, Math.min(cursor, code.length()));
        int start = end;
        while (start > 0 && ident(code.charAt(start - 1))) {
            start--;
        }
        String prefix = code.substring(start, end);
        List<CodeCompletion> out = new ArrayList<CodeCompletion>();
        if (start >= 7 && code.startsWith("office.", start - 7)) {
            for (String[] f : OfficeScripting.apiReference()) {
                if (f[0].startsWith(prefix)) {
                    String call = f[0].substring(0, f[0].indexOf('('));
                    out.add(new CodeCompletion("office." + f[0], call + "(").setType("function").setDetail(f[1]));
                }
            }
            return out;
        }
        if (start > 0 && code.charAt(start - 1) == '.' || prefix.length() == 0) {
            return out;
        }
        Set<String> seen = new LinkedHashSet<String>();
        for (String k : python ? PY_KEYWORDS : JS_KEYWORDS) {
            if (k.startsWith(prefix) && !k.equals(prefix) && seen.add(k)) {
                out.add(new CodeCompletion(k).setType("keyword"));
            }
        }
        int i = 0;
        while (i < code.length()) {
            if (!ident(code.charAt(i)) || i > 0 && ident(code.charAt(i - 1))) {
                i++;
                continue;
            }
            int j = i;
            while (j < code.length() && ident(code.charAt(j))) {
                j++;
            }
            String w = code.substring(i, j);
            if (i != start && w.startsWith(prefix) && !w.equals(prefix) && !Character.isDigit(w.charAt(0))
                    && seen.add(w)) {
                out.add(new CodeCompletion(w).setType("variable"));
            }
            i = j;
        }
        return out;
    }
}
