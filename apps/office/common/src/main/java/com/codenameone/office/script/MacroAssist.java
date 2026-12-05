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
            out.add(errorMarker(code, e));
        }
        return out;
    }

    /// The problems in a macro of any language, by its name: a `.java` macro is compiled
    /// against its allow-listed library, so a class outside it is marked where it is named.
    ///
    /// #### Parameters
    ///
    /// - `name`: the macro name
    /// - `code`: its source
    ///
    /// #### Returns
    ///
    /// the markers, empty when the macro compiles
    public static List<CodeDiagnostic> diagnose(String name, String code) {
        if (name == null || !name.endsWith(".java") || code == null) {
            return diagnose(isPython(name), code);
        }
        List<CodeDiagnostic> out = new ArrayList<CodeDiagnostic>();
        if (MacroGuidelines.isDisabled(code)) {
            out.add(new CodeDiagnostic(1, 1, 1, lineLength(code, 1) + 1,
                    "Disabled: review it, then enable it to run").setSeverity(CodeDiagnostic.INFO));
        }
        for (JavaMacros.Problem p : JavaMacros.check(code)) {
            out.add(new CodeDiagnostic(p.line, p.column, p.endLine, p.endColumn, p.message));
        }
        return out;
    }

    /// Marks exactly the text a parse error names: the parsers report the offending token's
    /// offsets, and only an error without them (a runtime one) falls back to its whole line.
    static CodeDiagnostic errorMarker(String code, ScriptException e) {
        int start = e.getStartOffset();
        int end = e.getEndOffset();
        if (start < 0 || start > code.length()) {
            int line = Math.max(1, e.getLine());
            return new CodeDiagnostic(line, 1, line, lineLength(code, line) + 1, e.getMessage());
        }
        if (end <= start) {
            end = start + 1;
        }
        int[] s = lineCol(code, start);
        // the end is placed after the last marked character, so a marked newline stays on its line
        int[] f = lineCol(code, Math.min(end, code.length() + 1) - 1);
        return new CodeDiagnostic(s[0], s[1], f[0], f[1] + 1, e.getMessage());
    }

    /// The 1-based line and column of a source offset.
    static int[] lineCol(String code, int offset) {
        int line = 1;
        int lineAt = 0;
        int limit = Math.min(offset, code.length());
        for (int i = 0; i < limit; i++) {
            if (code.charAt(i) == '\n') {
                line++;
                lineAt = i + 1;
            }
        }
        return new int[] {line, offset - lineAt + 1};
    }

    /// The documentation shown when the pointer rests on a word: an `office` call's signature and
    /// what it does, from the same reference Ask AI and the Reference dialog use.
    ///
    /// #### Parameters
    ///
    /// - `code`: the macro
    /// - `offset`: the offset under the pointer
    ///
    /// #### Returns
    ///
    /// the documentation, or null for a word that has none
    public static String hoverDoc(String code, int offset) {
        if (code == null || offset < 0 || offset >= code.length() || !ident(code.charAt(offset))) {
            return null;
        }
        int start = offset;
        while (start > 0 && ident(code.charAt(start - 1))) {
            start--;
        }
        int end = offset;
        while (end < code.length() && ident(code.charAt(end))) {
            end++;
        }
        String word = code.substring(start, end);
        if ("office".equals(word)) {
            return "office\nThe open document: every macro reaches the file through it. Type office. to list its calls.";
        }
        if (!afterOffice(code, start)) {
            return null;
        }
        String[] call = apiCall(word);
        return call.length == 0 ? null : "office." + call[0] + "\n" + call[1];
    }

    /// The signature shown while the caret is inside the parentheses of an `office` call.
    ///
    /// #### Parameters
    ///
    /// - `code`: the macro
    /// - `offset`: the caret offset
    ///
    /// #### Returns
    ///
    /// the signature and what the call does, or null outside an `office` call
    public static String signatureHelp(String code, int offset) {
        if (code == null) {
            return null;
        }
        int at = Math.min(offset, code.length()) - 1;
        int depth = 0;
        while (at >= 0 && code.charAt(at) != '\n') {
            char c = code.charAt(at);
            if (c == ')' || c == ']' || c == '}') {
                depth++;
            } else if (c == '(' || c == '[' || c == '{') {
                if (depth == 0) {
                    break;
                }
                depth--;
            }
            at--;
        }
        if (at < 0 || code.charAt(at) != '(') {
            return null;
        }
        int end = at;
        int start = end;
        while (start > 0 && ident(code.charAt(start - 1))) {
            start--;
        }
        if (start == end || !afterOffice(code, start)) {
            return null;
        }
        String[] call = apiCall(code.substring(start, end));
        return call.length == 0 ? null : "office." + call[0] + " - " + call[1];
    }

    private static boolean afterOffice(String code, int nameStart) {
        return nameStart >= 7 && code.charAt(nameStart - 1) == '.'
                && code.startsWith("office", nameStart - 7)
                && (nameStart == 7 || !ident(code.charAt(nameStart - 8)));
    }

    private static String[] apiCall(String name) {
        for (String[] call : OfficeScripting.apiReference()) {
            String sig = call[0];
            int paren = sig.indexOf('(');
            if ((paren < 0 ? sig : sig.substring(0, paren)).equals(name)) {
                return call;
            }
        }
        return new String[0];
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
        if (start > 0 && code.charAt(start - 1) == '.') {
            int ve = start - 1;
            int vs = ve;
            while (vs > 0 && ident(code.charAt(vs - 1))) {
                vs--;
            }
            String type = vs < ve ? inferType(python, code, code.substring(vs, ve), vs, 0) : null;
            String[] members = members(python, type);
            for (String m : members) {
                if (m.startsWith(prefix)) {
                    boolean call = m.endsWith("()");
                    String bare = call ? m.substring(0, m.length() - 2) : m;
                    out.add(new CodeCompletion(m, call ? bare + "(" : bare).setType(call ? "function" : "property")
                            .setDetail(type));
                }
            }
            return out;
        }
        if (prefix.length() == 0) {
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

    static final String[] JS_STRING = {"length", "charAt()", "endsWith()", "includes()", "indexOf()",
        "lastIndexOf()", "padEnd()", "padStart()", "repeat()", "replace()", "replaceAll()", "slice()", "split()",
        "startsWith()", "substring()", "toLowerCase()", "toUpperCase()", "trim()", "trimEnd()", "trimStart()"};
    static final String[] JS_LIST = {"length", "concat()", "every()", "filter()", "find()", "findIndex()",
        "forEach()", "includes()", "indexOf()", "join()", "map()", "pop()", "push()", "reduce()", "reverse()",
        "shift()", "slice()", "some()", "sort()", "splice()", "unshift()"};
    static final String[] JS_NUMBER = {"toFixed()", "toString()"};
    static final String[] JS_OBJECT = {"hasOwnProperty()"};
    static final String[] PY_STRING = {"capitalize()", "count()", "endswith()", "find()", "format()", "isalpha()",
        "isdigit()", "join()", "lower()", "lstrip()", "replace()", "rfind()", "rstrip()", "split()",
        "splitlines()", "startswith()", "strip()", "title()", "upper()", "zfill()"};
    static final String[] PY_LIST = {"append()", "clear()", "copy()", "count()", "extend()", "index()", "insert()",
        "pop()", "remove()", "reverse()", "sort()"};
    static final String[] PY_DICT = {"clear()", "copy()", "get()", "items()", "keys()", "pop()", "setdefault()",
        "update()", "values()"};

    /// What an `office.*` call returns, for completing the variable it is assigned to.
    static String apiType(String call) {
        if ("read".equals(call) || "commands".equals(call) || "run".equals(call)) {
            return "string";
        }
        if ("cell".equals(call)) {
            return "value";
        }
        return null;
    }

    private static String[] members(boolean python, String type) {
        if (type == null) {
            return new String[0];
        }
        if ("string".equals(type)) {
            return python ? PY_STRING : JS_STRING;
        }
        if ("list".equals(type)) {
            return python ? PY_LIST : JS_LIST;
        }
        if ("number".equals(type)) {
            return python ? new String[0] : JS_NUMBER;
        }
        if ("object".equals(type)) {
            return python ? PY_DICT : JS_OBJECT;
        }
        // a cell is a number or its text
        String[] a = python ? PY_STRING : JS_STRING;
        String[] b = python ? new String[0] : JS_NUMBER;
        String[] r = new String[a.length + b.length];
        System.arraycopy(a, 0, r, 0, a.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }

    /// The type of a variable at an offset, from the last assignment to it before there:
    /// `string`, `number`, `list`, `object`, `value` (a cell: number or text) or null.
    ///
    /// #### Parameters
    ///
    /// - `python`: the language
    /// - `code`: the macro
    /// - `var`: the variable
    /// - `before`: the offset the type is wanted at
    /// - `depth`: how many assignments were followed to get here
    static String inferType(boolean python, String code, String var, int before, int depth) {
        if (depth > 8 || "office".equals(var)) {
            return null;
        }
        int at = before;
        while (true) {
            int i = code.lastIndexOf(var, at - 1);
            if (i < 0) {
                return null;
            }
            at = i;
            int e = i + var.length();
            if (i > 0 && ident(code.charAt(i - 1)) || e < code.length() && ident(code.charAt(e))) {
                continue;
            }
            while (e < code.length() && (code.charAt(e) == ' ' || code.charAt(e) == '\t')) {
                e++;
            }
            if (e >= code.length() || code.charAt(e) != '=' || e + 1 < code.length() && code.charAt(e + 1) == '=') {
                continue;
            }
            e++;
            while (e < code.length() && (code.charAt(e) == ' ' || code.charAt(e) == '\t')) {
                e++;
            }
            return rhsType(python, code, e, depth); //NOPMD AvoidBranchingStatementAsLastInLoop - the first real assignment answers
        }
    }

    private static String rhsType(boolean python, String code, int e, int depth) {
        if (e >= code.length()) {
            return null;
        }
        char c = code.charAt(e);
        if (c == '"' || c == '\'' || c == '`') {
            return "string";
        }
        if (c == '[') {
            return "list";
        }
        if (c == '{') {
            return "object";
        }
        if (c >= '0' && c <= '9' || c == '-') {
            return "number";
        }
        int j = e;
        while (j < code.length() && ident(code.charAt(j))) {
            j++;
        }
        String word = code.substring(e, j);
        if ("office".equals(word) && j < code.length() && code.charAt(j) == '.') {
            int k = j + 1;
            while (k < code.length() && ident(code.charAt(k))) {
                k++;
            }
            return apiType(code.substring(j + 1, k));
        }
        if (j < code.length() && code.charAt(j) == '(') {
            if ("str".equals(word) || "String".equals(word)) {
                return "string";
            }
            if ("len".equals(word) || "int".equals(word) || "float".equals(word) || "Number".equals(word)) {
                return "number";
            }
            if ("list".equals(word) || "sorted".equals(word)) {
                return "list";
            }
            if ("dict".equals(word)) {
                return "object";
            }
            return null;
        }
        if (word.length() > 0 && (j >= code.length() || code.charAt(j) != '.')) {
            return inferType(python, code, word, e, depth + 1);
        }
        return null;
    }
}
