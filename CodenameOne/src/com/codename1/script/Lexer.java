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
package com.codename1.script;

import java.util.ArrayList;
import java.util.List;

/// Splits source into tokens. Python's indentation becomes INDENT and DEDENT tokens;
/// newlines inside brackets are ignored, as Python does.
final class Lexer {
    static final int NAME = 1;
    static final int NUM = 2;
    static final int STR = 3;
    static final int OP = 4;
    static final int TEMPLATE = 5;
    static final int NEWLINE = 6;
    static final int INDENT = 7;
    static final int DEDENT = 8;
    static final int EOF = 9;

    /// One token.
    static final class Token {
        final int type;
        final String text;
        final Object value;
        final int line;
        final boolean nl;
        /// The 1-based column of the token's first character.
        final int col;
        /// The 0-based source offset of the token's first character.
        final int pos;
        /// The 0-based source offset just past the token.
        final int end;

        Token(int type, String text, Object value, int line, boolean nl, int pos, int end, int col) {
            this.type = type;
            this.text = text;
            this.value = value;
            this.line = line;
            this.nl = nl;
            this.pos = pos;
            this.end = end;
            this.col = col;
        }

        boolean is(String op) {
            return (type == OP || type == NAME) && text.equals(op);
        }

        @Override
        public String toString() {
            return type == EOF ? "end of input" : type == NEWLINE ? "end of line"
                    : type == INDENT ? "indent" : type == DEDENT ? "dedent" : "'" + text + "'";
        }
    }

    /// A template literal or f-string: literal text and the source of each `${}` / `{}`.
    static final class Parts {
        final List<String> text = new ArrayList<String>();
        final List<String> code = new ArrayList<String>();
        final List<String> specs = new ArrayList<String>();
        /// Where each piece of code starts in the script: line, column and offset.
        final List<int[]> starts = new ArrayList<int[]>();
    }

    private static final String[] JS_OPS = {">>>=", "===", "!==", "**=", "...", "<<=", ">>=",
        ">>>", "&&=", "||=", "??=", "=>", "==", "!=", "<=", ">=", "&&", "||", "??", "?.", "++",
        "--", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "**", "<<", ">>"};
    private static final String[] PY_OPS = {"**=", "//=", ">>=", "<<=", "**", "//", "==", "!=",
        "<=", ">=", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "->", "<<", ">>", ":="};

    private final String src;
    private final boolean py;
    private final List<Token> out = new ArrayList<Token>();
    private int at;
    private int line;
    /// Where `src` starts in the script: line, column and offset. Code inside a template
    /// is read by a lexer of its own and still reports places in the whole script.
    private final int[] origin;
    /// The offset [#columnAt] last answered for and the start of its line.
    private int seenAt;
    private int seenLine;
    /// How many template interpolations [#skipInterpolation] is inside.
    private int interpolations;
    private int tokStart;
    private int depth;
    private boolean nl = true;
    private final List<Integer> indents = new ArrayList<Integer>();

    private Lexer(String src, boolean py, int[] origin) {
        this.src = src;
        this.origin = origin;
        this.line = origin[0];
        this.py = py;
        indents.add(Integer.valueOf(0));
    }

    /// - `origin`: the line, column and offset in the script that `src` starts at
    static List<Token> tokenize(String src, boolean py, int[] origin) {
        Lexer l = new Lexer(src, py, origin);
        l.run();
        for (int i = 0; i < l.out.size(); i++) {
            Token t = l.out.get(i);
            if (t.value instanceof StringBuilder) {
                l.out.set(i, new Token(t.type, t.text, t.value.toString(), t.line, t.nl, t.pos, t.end, t.col));
            }
        }
        return l.out;
    }

    private ScriptException error(String m) {
        // an escape cut short leaves `at` past the end
        int p = Math.min(at, src.length());
        int c = columnAt(p);
        return new ScriptException("SyntaxError: " + m, line, c, origin[2] + p,
                origin[2] + Math.min(src.length(), p + 1),
                new ScriptError("SyntaxError", m, line, c));
    }

    /// The 1-based column in the script of an offset in `src`. Tokens are asked about in
    /// order, so the search for the line's start resumes where the last one ended: looking
    /// back from every token takes quadratic time on a script written on one line.
    private int columnAt(int pos) {
        int p = Math.min(pos, src.length());
        int start;
        if (p < seenAt) {
            start = src.lastIndexOf('\n', p - 1) + 1;
        } else {
            for (; seenAt < p; seenAt++) {
                if (src.charAt(seenAt) == '\n') {
                    seenLine = seenAt + 1;
                }
            }
            start = seenLine;
        }
        return p - start + (start == 0 ? origin[1] : 1);
    }

    /// Adds the code of an interpolation, whose first character is at offset `pos` of `src`
    /// and on line `at`. Leading blanks go, or a Python lexer would read them as indentation.
    private void addCode(Parts parts, String code, String spec, int pos, int at) {
        int lead = 0;
        int codeLine = at;
        while (lead < code.length() && code.charAt(lead) <= ' ') {
            if (code.charAt(lead) == '\n') {
                codeLine++;
            }
            lead++;
        }
        parts.code.add(code.substring(lead).trim());
        parts.specs.add(spec);
        parts.starts.add(new int[] {codeLine, columnAt(pos + lead), origin[2] + pos + lead});
    }

    private Token token(int type, String text, Object value, int tokLine, boolean tokNl) {
        int s = Math.min(tokStart, at);
        return new Token(type, text, value, tokLine, tokNl, origin[2] + s, origin[2] + at, columnAt(s));
    }

    private void add(int type, String text, Object value) {
        if (type == NEWLINE && at > 0 && src.charAt(at - 1) == '\n') {
            // the end of a line is reported at the newline, on the line it ends
            tokStart = at - 1;
        } else if (type == NEWLINE || type == INDENT || type == DEDENT || type == EOF) {
            tokStart = at;
        }
        out.add(token(type, text, value, line, nl));
        nl = false;
    }

    private void run() {
        boolean lineStart = true;
        while (at < src.length()) {
            if (py && lineStart && depth == 0) {
                lineStart = false;
                if (indentation()) {
                    // a blank or comment line was skipped; the next line starts a line too
                    lineStart = true;
                    continue;
                }
            }
            char ch = src.charAt(at);
            tokStart = at;
            if (ch == '\n') {
                at++;
                if (py && depth == 0) {
                    if (!out.isEmpty() && out.get(out.size() - 1).type != NEWLINE) {
                        add(NEWLINE, "\n", null);
                    }
                    lineStart = true;
                }
                line++;
                nl = true;
                continue;
            }
            if (ch == ' ' || ch == '\t' || ch == '\r' || ch == '\f') {
                at++;
                continue;
            }
            if (py && ch == '\\' && at + 1 < src.length() && src.charAt(at + 1) == '\n') {
                at += 2;
                line++;
                continue;
            }
            if (py && ch == '#' || !py && ch == '/' && peek(1) == '/') {
                while (at < src.length() && src.charAt(at) != '\n') {
                    at++;
                }
                continue;
            }
            if (!py && ch == '/' && peek(1) == '*') {
                int end = src.indexOf("*/", at + 2);
                if (end < 0) {
                    throw error("unterminated comment");
                }
                for (int i = at; i < end; i++) {
                    if (src.charAt(i) == '\n') {
                        line++;
                        nl = true;
                    }
                }
                at = end + 2;
                continue;
            }
            if (isDigit(ch) || ch == '.' && isDigit(peek(1))) {
                number();
                continue;
            }
            if (isNameStart(ch)) {
                int start = at;
                while (at < src.length() && isNamePart(src.charAt(at))) {
                    at++;
                }
                String word = src.substring(start, at);
                if (py && at < src.length() && (src.charAt(at) == '\'' || src.charAt(at) == '"')
                        && isPrefix(word)) {
                    pyString(word);
                    continue;
                }
                add(NAME, word, null);
                continue;
            }
            if (ch == '"' || ch == '\'') {
                if (py) {
                    pyString("");
                } else {
                    add(STR, src.substring(at, at), jsString(ch));
                }
                continue;
            }
            if (!py && ch == '`') {
                template();
                continue;
            }
            operator();
        }
        if (py) {
            if (!out.isEmpty() && out.get(out.size() - 1).type != NEWLINE) {
                add(NEWLINE, "\n", null);
            }
            while (indents.size() > 1) {
                indents.remove(indents.size() - 1);
                add(DEDENT, "", null);
            }
        }
        add(EOF, "", null);
    }

    /// Measures a Python line's indentation; true when the line was blank or a comment.
    private boolean indentation() {
        int col = 0;
        int i = at;
        while (i < src.length()) {
            char ch = src.charAt(i);
            if (ch == ' ') {
                col++;
            } else if (ch == '\t') {
                col = (col / 8 + 1) * 8;
            } else if (ch != '\f') {
                break;
            }
            i++;
        }
        if (i >= src.length() || src.charAt(i) == '\n' || src.charAt(i) == '#'
                || src.charAt(i) == '\r') {
            while (i < src.length() && src.charAt(i) != '\n') {
                i++;
            }
            if (i < src.length()) {
                i++;
                line++;
            }
            at = i;
            return true;
        }
        at = i;
        int cur = indents.get(indents.size() - 1).intValue();
        if (col > cur) {
            indents.add(Integer.valueOf(col));
            add(INDENT, "", null);
        } else {
            while (col < indents.get(indents.size() - 1).intValue()) {
                indents.remove(indents.size() - 1);
                add(DEDENT, "", null);
            }
            if (col != indents.get(indents.size() - 1).intValue()) {
                throw error("unindent does not match any outer indentation level");
            }
        }
        return false;
    }

    private char peek(int n) {
        return at + n < src.length() ? src.charAt(at + n) : 0;
    }

    private static boolean isDigit(char ch) {
        return ch >= '0' && ch <= '9';
    }

    private static boolean isNameStart(char ch) {
        return ch >= 'a' && ch <= 'z' || ch >= 'A' && ch <= 'Z' || ch == '_' || ch == '$'
                || ch > 127 && (Character.isUpperCase(ch) || Character.isLowerCase(ch));
    }

    private static boolean isNamePart(char ch) {
        return isNameStart(ch) || isDigit(ch);
    }

    private static boolean isPrefix(String w) {
        String[] prefixes = {"r", "f", "b", "u", "rf", "fr", "rb", "br"};
        for (String p : prefixes) {
            if (p.equalsIgnoreCase(w)) {
                return true;
            }
        }
        return false;
    }

    /// Whether an exponent such as `e2` or `E-2` starts `ahead` characters on. `1.e2` is a
    /// number, and `1.e` a member.
    private boolean isExponent(int ahead) {
        char e = peek(ahead);
        char d = peek(ahead + 1);
        return (e == 'e' || e == 'E') && (isDigit(d) || (d == '-' || d == '+') && isDigit(peek(ahead + 2)));
    }

    private void number() {
        int start = at;
        if (src.charAt(at) == '0' && (peek(1) == 'x' || peek(1) == 'X' || peek(1) == 'b'
                || peek(1) == 'B' || peek(1) == 'o' || peek(1) == 'O')) {
            char kind = Character.toLowerCase(peek(1));
            at += 2;
            int s = at;
            while (at < src.length() && (Character.digit(src.charAt(at), 16) >= 0
                    || src.charAt(at) == '_')) {
                at++;
            }
            String digits = Builtins.replaceAll(src.substring(s, at), "_", "");
            long v;
            try {
                v = Long.parseLong(digits, kind == 'x' ? 16 : kind == 'b' ? 2 : 8);
            } catch (NumberFormatException e) {
                throw error("bad number " + src.substring(start, at)); //NOPMD PreserveStackTrace - script error replaces it
            }
            add(NUM, src.substring(start, at), py ? (Object) Long.valueOf(v)
                    : Double.valueOf(v));
            return;
        }
        boolean real = false;
        boolean exponent = false;
        while (at < src.length()) {
            char ch = src.charAt(at);
            if (isDigit(ch) || ch == '_') {
                at++;
            } else if (ch == '.' && !real && (isDigitOrEnd(peek(1)) || isExponent(1))) {
                real = true;
                at++;
            } else if (!exponent && isExponent(0)) {
                real = true;
                exponent = true;
                at += 2;
            } else {
                break;
            }
        }
        String text = Builtins.replaceAll(src.substring(start, at), "_", "");
        try {
            if (py && !real) {
                add(NUM, text, Long.valueOf(Long.parseLong(text)));
            } else {
                add(NUM, text, Double.valueOf(Double.parseDouble(text)));
            }
        } catch (NumberFormatException e) {
            // a Python integer too large for a long becomes a float; anything else is malformed
            double d;
            try {
                d = Double.parseDouble(text);
            } catch (NumberFormatException notANumber) {
                throw error("bad number " + text); //NOPMD PreserveStackTrace - a syntax error replaces it
            }
            add(NUM, text, Double.valueOf(d));
        }
    }

    private boolean isDigitOrEnd(char ch) {
        return isDigit(ch) || !isNameStart(ch) && ch != '.';
    }

    private char escape() {
        if (at >= src.length()) {
            throw error("unterminated string");
        }
        char e = src.charAt(at++);
        switch (e) {
            case 'n':
                return '\n';
            case 't':
                return '\t';
            case 'r':
                return '\r';
            case 'b':
                return '\b';
            case 'f':
                return '\f';
            case 'v':
                return 11;
            case '0':
            case '1':
            case '2':
            case '3':
            case '4':
            case '5':
            case '6':
            case '7':
                if (py) {
                    // up to three octal digits
                    int v = e - '0';
                    for (int i = 0; i < 2 && at < src.length() && src.charAt(at) >= '0'
                            && src.charAt(at) <= '7'; i++) {
                        v = v * 8 + src.charAt(at++) - '0';
                    }
                    return (char) v;
                }
                return e == '0' ? '\0' : e;
            case 'a':
                return py ? 7 : e;
            case 'x':
                at += 2;
                return (char) hex(at - 2, 2);
            case 'u':
                at += 4;
                return (char) hex(at - 4, 4);
            case '\n':
                line++;
                return 0;
            default:
                return e;
        }
    }

    private int hex(int from, int n) {
        if (from + n > src.length()) {
            throw error("bad escape");
        }
        try {
            return Integer.parseInt(src.substring(from, from + n), 16);
        } catch (NumberFormatException ex) {
            throw error("bad escape"); //NOPMD PreserveStackTrace - script error replaces it
        }
    }

    private String jsString(char q) {
        at++;
        StringBuilder sb = new StringBuilder();
        while (true) {
            if (at >= src.length() || src.charAt(at) == '\n') {
                throw error("unterminated string");
            }
            char ch = src.charAt(at++);
            if (ch == q) {
                return sb.toString();
            }
            if (ch == '\\') {
                char e = escape();
                if (e != 0 || src.charAt(at - 1) != '\n') {
                    sb.append(e);
                }
            } else {
                sb.append(ch);
            }
        }
    }

    private void pyString(String prefix) {
        boolean raw = prefix.indexOf('r') >= 0 || prefix.indexOf('R') >= 0;
        boolean f = prefix.indexOf('f') >= 0 || prefix.indexOf('F') >= 0;
        char q = src.charAt(at);
        boolean triple = peek(1) == q && peek(2) == q;
        at += triple ? 3 : 1;
        int startLine = line;
        int bodyStart = at;
        // for an f-string, the offset in src of each character of the body
        int[] from = new int[f ? 32 : 0];
        StringBuilder sb = new StringBuilder();
        while (true) {
            if (at >= src.length()) {
                throw error("unterminated string");
            }
            char ch = src.charAt(at);
            if (f) {
                if (sb.length() + 2 > from.length) {
                    int[] more = new int[from.length * 2];
                    System.arraycopy(from, 0, more, 0, from.length);
                    from = more;
                }
                from[sb.length()] = at;
                from[sb.length() + 1] = at + 1;
            }
            if (ch == q && (!triple || peek(1) == q && peek(2) == q)) {
                at += triple ? 3 : 1;
                break;
            }
            if (ch == '\n') {
                if (!triple) {
                    throw error("unterminated string");
                }
                line++;
            }
            at++;
            if (ch == '\\' && !raw && at < src.length()) {
                if ("ntrbfavxu01234567\\'\"\n".indexOf(src.charAt(at)) < 0) {
                    // Python keeps the backslash of an escape it does not know: "\\d"
                    sb.append(ch);
                    continue;
                }
                char e = escape();
                if (e != 0 || src.charAt(at - 1) != '\n') {
                    sb.append(e);
                }
            } else if (ch == '\\' && raw && at < src.length()) {
                sb.append(ch).append(src.charAt(at++));
            } else {
                sb.append(ch);
            }
        }
        if (!f) {
            Token last = out.isEmpty() ? null : out.get(out.size() - 1);
            if (last != null && last.type == STR && (!nl || depth > 0)) {
                // adjacent literals concatenate, across lines too inside brackets
                // gathered in a builder, made a string by `run`: copying what is there for
                // each one takes quadratic time
                StringBuilder all = last.value instanceof StringBuilder ? (StringBuilder) last.value
                        : new StringBuilder((String) last.value);
                all.append(sb);
                out.set(out.size() - 1, new Token(STR, last.text, all, last.line, last.nl,
                        last.pos, origin[2] + at, last.col));
                return;
            }
            out.add(token(STR, "", sb.toString(), startLine, nl));
            nl = false;
            return;
        }
        out.add(token(TEMPLATE, "", fParts(sb.toString(), from, bodyStart, startLine), startLine, nl));
        nl = false;
    }

    /// The parts of an f-string body.
    ///
    /// - `from`: the offset in `src` of each character of the body
    ///
    /// - `bodyStart`: the offset the body starts at, on line `startLine`
    private Parts fParts(String body, int[] from, int bodyStart, int startLine) {
        int codeLine = startLine;
        int counted = bodyStart;
        Parts parts = new Parts();
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < body.length(); i++) {
            char ch = body.charAt(i);
            if (ch == '{' && i + 1 < body.length() && body.charAt(i + 1) == '{') {
                text.append('{');
                i++;
            } else if (ch == '}' && i + 1 < body.length() && body.charAt(i + 1) == '}') {
                text.append('}');
                i++;
            } else if (ch == '{') {
                int d = 0;
                int j = i + 1;
                int colon = -1;
                char inQ = 0;
                for (; j < body.length(); j++) {
                    char c = body.charAt(j);
                    if (inQ != 0) {
                        if (c == inQ) {
                            inQ = 0;
                        }
                    } else if (c == '\'' || c == '"') {
                        inQ = c;
                    } else if (c == '(' || c == '[' || c == '{') {
                        d++;
                    } else if (c == ')' || c == ']') {
                        d--;
                    } else if (c == '}') {
                        if (d == 0) {
                            break;
                        }
                        d--;
                    } else if (c == ':' && d == 0 && colon < 0) {
                        colon = j;
                    } else if (c == '!' && d == 0 && colon < 0 && j + 1 < body.length()
                            && body.charAt(j + 1) != '=') {
                        colon = j;
                    }
                }
                if (j >= body.length()) {
                    throw error("f-string: expecting '}'");
                }
                parts.text.add(text.toString());
                text.setLength(0);
                String code = body.substring(i + 1, colon < 0 ? j : colon);
                String spec = colon < 0 ? null : body.substring(colon + 1, j);
                if (colon >= 0 && body.charAt(colon) == '!') {
                    spec = "!" + spec;
                }
                if (code.endsWith("=") && !code.endsWith("==")) {
                    text.append(code);
                    parts.text.set(parts.text.size() - 1, parts.text.get(parts.text.size() - 1)
                            + code);
                    text.setLength(0);
                    code = code.substring(0, code.length() - 1);
                }
                for (; counted < from[i + 1]; counted++) {
                    if (src.charAt(counted) == '\n') {
                        codeLine++;
                    }
                }
                addCode(parts, code, spec, from[i + 1], codeLine);
                i = j;
            } else {
                text.append(ch);
            }
        }
        parts.text.add(text.toString());
        return parts;
    }

    private void template() {
        at++;
        Parts parts = new Parts();
        StringBuilder text = new StringBuilder();
        int startLine = line;
        while (true) {
            if (at >= src.length()) {
                throw error("unterminated template literal");
            }
            char ch = src.charAt(at++);
            if (ch == '`') {
                break;
            }
            if (ch == '\\') {
                char e = escape();
                if (e != 0 || src.charAt(at - 1) != '\n') {
                    text.append(e);
                }
            } else if (ch == '$' && at < src.length() && src.charAt(at) == '{') {
                at++;
                int start = at;
                int codeLine = line;
                skipInterpolation();
                parts.text.add(text.toString());
                text.setLength(0);
                addCode(parts, src.substring(start, at), null, start, codeLine);
                at++;
            } else {
                if (ch == '\n') {
                    line++;
                }
                text.append(ch);
            }
        }
        parts.text.add(text.toString());
        out.add(token(TEMPLATE, "", parts, startLine, nl));
        nl = false;
    }

    /// Moves `at` to the brace that closes a template interpolation. Strings, nested
    /// templates and comments inside it are skipped whole, so a brace quoted in them does
    /// not end the interpolation.
    ///
    /// A `/` where an operand is expected starts a regular expression, which is skipped
    /// whole too, so a quote in `${/'/.test(s)}` does not open a string. Whether an
    /// operand is expected is read from the previous significant character alone, so a
    /// regular expression after a keyword (`return /x/`) is still read as a division. This
    /// lexer has no regular expression literals, so such code still fails, but with an error
    /// inside the interpolation rather than a template running to the end of the source.
    private void skipInterpolation() {
        // the parser's bound comes too late: this recursion runs before there is a parser
        if (interpolations >= Parser.MAX_NESTING) {
            throw error("the script is nested too deeply");
        }
        interpolations++;
        int d = 0;
        // the start of the interpolation expects an operand, as an opening brace does
        char prev = '{';
        while (at < src.length()) {
            char c = src.charAt(at);
            if (c == '}' && d == 0) {
                interpolations--;
                return;
            }
            char sig = c;
            if (c == '{') {
                d++;
            } else if (c == '}') {
                d--;
            } else if (c == '\n') {
                line++;
            } else if (c == '\'' || c == '"') {
                at++;
                while (at < src.length() && src.charAt(at) != c && src.charAt(at) != '\n') {
                    if (src.charAt(at) == '\\' && at + 1 < src.length() && src.charAt(at + 1) == '\n') {
                        line++;
                    }
                    at += src.charAt(at) == '\\' ? 2 : 1;
                }
                if (at < src.length() && src.charAt(at) == '\n') {
                    // an unterminated quote ends at the newline, which still starts a line
                    line++;
                }
                sig = 'a';
            } else if (c == '/' && at + 1 < src.length() && src.charAt(at + 1) != '/'
                    && src.charAt(at + 1) != '*' && "(,=:[!&|?{};+-*%<>~^".indexOf(prev) >= 0) {
                at++;
                boolean inClass = false;
                while (at < src.length() && src.charAt(at) != '\n') {
                    char r = src.charAt(at);
                    if (r == '\\') {
                        at++;
                    } else if (r == '[') {
                        inClass = true;
                    } else if (r == ']') {
                        inClass = false;
                    } else if (r == '/' && !inClass) {
                        break;
                    }
                    at++;
                }
                if (at < src.length() && src.charAt(at) == '\n') {
                    // unterminated: the newline is read again by the loop
                    at--;
                }
                sig = 'a';
            } else if (c == '`') {
                at++;
                while (at < src.length() && src.charAt(at) != '`') {
                    char t = src.charAt(at);
                    if (t == '\\') {
                        at++;
                        if (at < src.length() && src.charAt(at) == '\n') {
                            line++;
                        }
                    } else if (t == '$' && at + 1 < src.length() && src.charAt(at + 1) == '{') {
                        at += 2;
                        skipInterpolation();
                    } else if (t == '\n') {
                        line++;
                    }
                    at++;
                }
                sig = 'a';
            } else if (c == '/' && at + 1 < src.length() && src.charAt(at + 1) == '/') {
                while (at < src.length() && src.charAt(at) != '\n') {
                    at++;
                }
                continue;
            } else if (c == '/' && at + 1 < src.length() && src.charAt(at + 1) == '*') {
                int end = src.indexOf("*/", at + 2);
                int stop = end < 0 ? src.length() : end;
                for (int i = at + 2; i < stop; i++) {
                    if (src.charAt(i) == '\n') {
                        line++;
                    }
                }
                at = end < 0 ? src.length() : end + 1;
                sig = prev;
            }
            if (sig != ' ' && sig != '\t' && sig != '\n' && sig != '\r') {
                prev = sig;
            }
            at++;
        }
        throw error("unterminated template literal");
    }

    private void operator() {
        String[] ops = py ? PY_OPS : JS_OPS;
        for (String op : ops) {
            if (src.startsWith(op, at)) {
                if ("?.".equals(op) && isDigit(peek(2))) {
                    continue;
                }
                at += op.length();
                add(OP, op, null);
                return;
            }
        }
        char ch = src.charAt(at++);
        if ("([{".indexOf(ch) >= 0) {
            depth++;
        } else if (")]}".indexOf(ch) >= 0) {
            depth = Math.max(0, depth - 1);
        } else if ("+-*/%=<>!&|^~?:;,.@".indexOf(ch) < 0) {
            at--;
            throw error("unexpected character '" + ch + "'");
        }
        add(OP, String.valueOf(ch), null);
    }
}
