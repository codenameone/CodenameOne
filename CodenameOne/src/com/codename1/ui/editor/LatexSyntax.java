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
package com.codename1.ui.editor;

import com.codename1.ui.CodeDiagnostic;
import com.codename1.ui.CodeEditor;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/// Highlighting and validation for LaTeX source in a `CodeEditor`.
///
/// `register()` makes the language available as `LATEX` (and "tex"). Commands are keywords,
/// the name of an environment a type, math a string, braces punctuation and a comment a
/// comment; math left open at the end of a line carries on into the next. `validate`
/// reports unbalanced braces and environments, references to labels nobody defined and
/// citations of keys the bibliography lacks.
///
/// ```java
/// String source = "\\cite{knuth84} and $x^2$";
/// List<String> bibKeys = Arrays.asList("knuth84");
/// LatexSyntax.register();
/// CodeEditor ed = new CodeEditor(LatexSyntax.LATEX, source);
/// ed.setDiagnostics(LatexSyntax.validate(source, bibKeys));
/// ```
public final class LatexSyntax implements SyntaxHighlighter {
    /// The language name LaTeX is registered under.
    public static final String LATEX = "latex";

    private static final int NORMAL = 0;
    private static final int MATH = 1;
    // a formula opened with two dollar signs, which only two close
    private static final int DISPLAY = 2;
    // plus the index in CODE_ENVIRONMENTS, so only the end of the one that is open closes it
    private static final int VERBATIM = 3;

    // the environments whose body is shown as written
    private static final String[] CODE_ENVIRONMENTS = {"verbatim", "verbatim*", "lstlisting", "verbatimtab"};

    private LatexSyntax() {
    }

    // Whether the character is escaped: an odd run of backslashes stands before it, where
    // two of them are a line break of their own.
    private static boolean escaped(String line, int at) {
        int i = at - 1;
        while (i >= 0 && line.charAt(i) == '\\') {
            i--;
        }
        return (at - 1 - i) % 2 != 0;
    }

    /// Registers the LaTeX highlighter with `CodeEditor`.
    public static void register() {
        CodeEditor.registerSyntaxHighlighter(LATEX, new LatexSyntax());
        CodeEditor.registerSyntaxHighlighter("tex", new LatexSyntax());
    }

    @Override
    public SyntaxHighlightResult tokenize(String line, int startState) {
        List<SyntaxToken> out = new ArrayList<SyntaxToken>();
        boolean display = startState == DISPLAY;
        boolean math = display || startState == MATH;
        int mathStart = 0;
        int i = 0;
        int n = line.length();
        if (startState >= VERBATIM) {
            i = line.indexOf(codeEnd(startState - VERBATIM));
            if (i < 0) {
                return new SyntaxHighlightResult(out, startState);
            }
        }
        while (i < n) {
            char c = line.charAt(i);
            if (c == '%' && !escaped(line, i)) {
                closeMath(out, math, mathStart, i);
                out.add(new SyntaxToken(i, n - i, SyntaxToken.COMMENT));
                return new SyntaxHighlightResult(out, display ? DISPLAY : math ? MATH : NORMAL);
            }
            if (c == '\\' && i + 1 < n && (line.charAt(i + 1) == '[' || line.charAt(i + 1) == ']')) {
                display = false;
                if (line.charAt(i + 1) == '[') {
                    math = true;
                    mathStart = i;
                } else {
                    closeMath(out, math, mathStart, i + 2);
                    math = false;
                }
                i += 2;
                continue;
            }
            if (c == '$') {
                int len = i + 1 < n && line.charAt(i + 1) == '$' ? 2 : 1;
                if (display && len == 1) {
                    // a formula in the text of this one
                    i++;
                    continue;
                }
                if (math) {
                    // $x$$y$ is two formulas
                    len = display ? 2 : 1;
                    closeMath(out, true, mathStart, i + len);
                    math = false;
                    display = false;
                } else {
                    math = true;
                    display = len == 2;
                    mathStart = i;
                }
                i += len;
                continue;
            }
            if (math) {
                i += c == '\\' ? 2 : 1;
                continue;
            }
            if (c == '\\') {
                int verb = verbEnd(line, i);
                if (verb > 0) {
                    // \verb|...|: shown as written, whatever stands between the bars
                    out.add(new SyntaxToken(i, verb - i, SyntaxToken.STRING));
                    i = verb;
                    continue;
                }
                int address = addressEnd(line, i);
                if (address > 0) {
                    // the address is shown as written: a % in it starts no comment
                    int open = line.indexOf('{', i);
                    out.add(new SyntaxToken(i, open - i, SyntaxToken.KEYWORD));
                    out.add(new SyntaxToken(open, 1, SyntaxToken.PROPERTY));
                    out.add(new SyntaxToken(address - 1, 1, SyntaxToken.PROPERTY));
                    i = address;
                    continue;
                }
                int code = -1;
                for (int k = 0; k < CODE_ENVIRONMENTS.length; k++) {
                    if (line.startsWith("\\begin{" + CODE_ENVIRONMENTS[k] + "}", i)) {
                        code = k;
                    }
                }
                i = command(line, i, out);
                if (code >= 0) {
                    // shown as written: a dollar sign in it starts no formula
                    i = line.indexOf(codeEnd(code), i);
                    if (i < 0) {
                        return new SyntaxHighlightResult(out, VERBATIM + code);
                    }
                }
                continue;
            }
            if (c == '{' || c == '}' || c == '[' || c == ']') {
                out.add(new SyntaxToken(i, 1, SyntaxToken.PROPERTY));
            }
            i++;
        }
        closeMath(out, math, mathStart, n);
        return new SyntaxHighlightResult(out, display ? DISPLAY : math ? MATH : NORMAL);
    }

    // the command that ends one of CODE_ENVIRONMENTS
    private static String codeEnd(int environment) {
        return "\\end{" + CODE_ENVIRONMENTS[environment] + "}";
    }

    private static boolean isCodeEnvironment(String name) {
        for (String e : CODE_ENVIRONMENTS) {
            if (e.equals(name)) {
                return true;
            }
        }
        return false;
    }

    // Past the closing delimiter of a \verb or \verb* at `at`, or -1 when there is none
    // there or it is not closed on its line.
    private static int verbEnd(String text, int at) {
        if (!text.startsWith("\\verb", at)) {
            return -1;
        }
        int n = text.length();
        int i = at + 5;
        if (i < n && text.charAt(i) == '*') {
            i++;
        }
        if (i >= n || isLetter(text.charAt(i)) || text.charAt(i) == ' ' || text.charAt(i) == '\n') {
            return -1;
        }
        char delimiter = text.charAt(i);
        for (i++; i < n && text.charAt(i) != '\n'; i++) {
            if (text.charAt(i) == delimiter) {
                return i + 1;
            }
        }
        return -1;
    }

    // Past the braced address of a url or href command at `at`, or -1 when there is none there or
    // it is not closed on its line.
    private static int addressEnd(String text, int at) {
        int i = text.startsWith("\\url", at) ? at + 4 : text.startsWith("\\href", at) ? at + 5 : -1;
        int n = text.length();
        if (i < 0 || i >= n || text.charAt(i) != '{') {
            return -1;
        }
        int depth = 0;
        for (; i < n && text.charAt(i) != '\n'; i++) {
            char c = text.charAt(i);
            if (c == '\\') {
                i++;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return i + 1;
                }
            }
        }
        return -1;
    }

    // Where the braced argument that opens at `open` closes, or -1 when it does not on its
    // line. It stops at a second brace: the names it is read for hold none.
    private static int argumentEnd(String text, int open) {
        for (int i = open + 1; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '}') {
                return i;
            }
            if (c == '\n' || c == '{') {
                return -1;
            }
        }
        return -1;
    }

    // Past the star, the spaces and the optional arguments between a citation command and
    // its keys: \cite[p. 2]{key}
    private static int pastOptional(String text, int from) {
        int n = text.length();
        int i = from;
        if (i < n && text.charAt(i) == '*') {
            i++;
        }
        while (i < n) {
            char c = text.charAt(i);
            if (c == '[') {
                int close = i + 1;
                while (close < n && text.charAt(close) != ']' && text.charAt(close) != '\n') {
                    close++;
                }
                if (close >= n || text.charAt(close) != ']') {
                    return from;
                }
                i = close + 1;
            } else if (c == ' ') {
                i++;
            } else {
                break;
            }
        }
        return i;
    }

    // a command at i, and the environment name after begin or end; answers where it ends
    private static int command(String line, int i, List<SyntaxToken> out) {
        int n = line.length();
        int e = i + 1;
        while (e < n && isLetter(line.charAt(e))) {
            e++;
        }
        if (e == i + 1 && e < n) {
            e++;
        }
        out.add(new SyntaxToken(i, e - i, SyntaxToken.KEYWORD));
        String name = line.substring(i + 1, e);
        if (("begin".equals(name) || "end".equals(name)) && e < n && line.charAt(e) == '{') {
            int close = line.indexOf('}', e);
            if (close > e) {
                out.add(new SyntaxToken(e, 1, SyntaxToken.PROPERTY));
                out.add(new SyntaxToken(e + 1, close - e - 1, SyntaxToken.TYPE));
                out.add(new SyntaxToken(close, 1, SyntaxToken.PROPERTY));
                return close + 1;
            }
        }
        return e;
    }

    private static void closeMath(List<SyntaxToken> out, boolean math, int from, int to) {
        if (math && to > from) {
            out.add(new SyntaxToken(from, to - from, SyntaxToken.STRING));
        }
    }

    private static boolean isLetter(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
    }

    /// Checks LaTeX source for unbalanced braces and environments, `ref` and `eqref` to
    /// labels it never defines, and `cite` of keys the bibliography lacks.
    ///
    /// #### Parameters
    ///
    /// - `text`: the source
    ///
    /// - `bibKeys`: the keys of the bibliography, or null to skip the citation check
    ///
    /// #### Returns
    ///
    /// the diagnostics
    public static List<CodeDiagnostic> validate(String text, Collection<String> bibKeys) {
        List<CodeDiagnostic> out = new ArrayList<CodeDiagnostic>();
        Set<String> labels = new HashSet<String>();
        List<int[]> refAt = new ArrayList<int[]>();
        List<String> refs = new ArrayList<String>();
        List<int[]> braces = new ArrayList<int[]>();
        List<String> envs = new ArrayList<String>();
        List<int[]> envAt = new ArrayList<int[]>();
        int line = 1;
        int lineStart = 0;
        int n = text.length();
        int i = 0;
        while (i < n) {
            char c = text.charAt(i);
            int[] at = {line, i - lineStart + 1};
            if (c == '\n') {
                line++;
                lineStart = i + 1;
            } else if (c == '%') {
                while (i + 1 < n && text.charAt(i + 1) != '\n') {
                    i++;
                }
            } else if (c == '{') {
                braces.add(at);
            } else if (c == '}') {
                if (braces.isEmpty()) {
                    out.add(diag(at, CodeDiagnostic.ERROR, "Unmatched closing brace"));
                } else {
                    braces.remove(braces.size() - 1);
                }
            } else if (c == '\\') {
                int e = i + 1;
                while (e < n && isLetter(text.charAt(e))) {
                    e++;
                }
                if (e == i + 1) {
                    // an escaped character; a backslash ending the line leaves the newline counted
                    i += i + 1 < n && text.charAt(i + 1) != '\n' ? 2 : 1;
                    continue;
                }
                int verb = Math.max(verbEnd(text, i), addressEnd(text, i));
                if (verb > 0) {
                    i = verb;
                    continue;
                }
                String name = text.substring(i + 1, e);
                int open = name.startsWith("cite") ? pastOptional(text, e) : e;
                int close = open < n && text.charAt(open) == '{' ? argumentEnd(text, open) : -1;
                String arg = close > 0 ? text.substring(open + 1, close).trim() : null;
                if (arg != null && ("begin".equals(name) || "end".equals(name))) {
                    environment(name, arg, at, envs, envAt, out);
                    i = close + 1;
                    if ("begin".equals(name) && isCodeEnvironment(arg)) {
                        // code, shown as written: its braces and backslashes mean nothing
                        int end = text.indexOf("\\end{" + arg + "}", i);
                        end = end < 0 ? n : end;
                        String listed = "lstlisting".equals(arg) ? listingLabel(text, i, end) : null;
                        if (listed != null) {
                            labels.add(listed);
                        }
                        for (; i < end; i++) {
                            if (text.charAt(i) == '\n') {
                                line++;
                                lineStart = i + 1;
                            }
                        }
                    }
                    continue;
                }
                if (arg != null) {
                    if ("label".equals(name)) {
                        labels.add(arg);
                    } else if ("ref".equals(name) || "eqref".equals(name) || "pageref".equals(name)) {
                        refAt.add(at);
                        refs.add(arg);
                    } else if (name.startsWith("cite") && !"citestyle".equals(name) && bibKeys != null) {
                        citations(arg, at, bibKeys, out);
                    }
                }
                i = e;
                continue;
            }
            i++;
        }
        for (int[] b : braces) {
            out.add(diag(b, CodeDiagnostic.ERROR, "Unclosed brace"));
        }
        for (int k = 0; k < envs.size(); k++) {
            out.add(diag(envAt.get(k), CodeDiagnostic.ERROR, "\\begin{" + envs.get(k) + "} is never closed"));
        }
        for (int k = 0; k < refs.size(); k++) {
            if (!labels.contains(refs.get(k))) {
                out.add(diag(refAt.get(k), CodeDiagnostic.WARNING, "No \\label{" + refs.get(k) + "} for this reference"));
            }
        }
        return out;
    }

    // The label= of a listing's options, [language=C,label={lst:x}], or null.
    private static String listingLabel(String text, int from, int to) {
        if (from >= to || text.charAt(from) != '[') {
            return null;
        }
        String label = null;
        int depth = 0;
        int start = from + 1;
        for (int i = start; i < to; i++) {
            char c = text.charAt(i);
            if (c == '\\') {
                // an escaped brace groups nothing
                i++;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
            } else if (depth == 0 && (c == ',' || c == ']')) {
                String option = text.substring(start, i).trim();
                int eq = option.indexOf('=');
                if (eq > 0 && "label".equals(option.substring(0, eq).trim())) {
                    String value = option.substring(eq + 1).trim();
                    label = value.startsWith("{") && value.endsWith("}") ? value.substring(1, value.length() - 1).trim() : value;
                }
                if (c == ']') {
                    return label;
                }
                start = i + 1;
            }
        }
        return null;
    }

    private static void environment(String name, String env, int[] at, List<String> envs, List<int[]> envAt,
            List<CodeDiagnostic> out) {
        if ("begin".equals(name)) {
            envs.add(env);
            envAt.add(at);
            return;
        }
        if (envs.isEmpty()) {
            out.add(diag(at, CodeDiagnostic.ERROR, "\\end{" + env + "} without a matching \\begin"));
            return;
        }
        String open = envs.remove(envs.size() - 1);
        envAt.remove(envAt.size() - 1);
        if (!open.equals(env)) {
            out.add(diag(at, CodeDiagnostic.ERROR, "\\end{" + env + "} closes \\begin{" + open + "}"));
        }
    }

    private static void citations(String arg, int[] at, Collection<String> bibKeys, List<CodeDiagnostic> out) {
        int k = 0;
        while (k <= arg.length()) {
            int comma = arg.indexOf(',', k);
            int end = comma < 0 ? arg.length() : comma;
            String key = arg.substring(k, end).trim();
            if (key.length() > 0 && !bibKeys.contains(key)) {
                out.add(diag(at, CodeDiagnostic.WARNING, "Citation " + key + " is not in the bibliography"));
            }
            k = end + 1;
        }
    }

    private static CodeDiagnostic diag(int[] at, String severity, String message) {
        return new CodeDiagnostic(at[0], at[1], at[0], at[1] + 1, message).setSeverity(severity);
    }
}
