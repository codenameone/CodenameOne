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

import com.codename1.script.Lexer.Token;

import java.util.ArrayList;
import java.util.List;

/// Shared parser plumbing: the token cursor and template parts.
abstract class Parser {
    final List<Token> tokens;
    int at;

    /// How many functions were parsed so far: a loop without one inside it cannot have its
    /// variables captured.
    int functions;

    /// - `origin`: the line, column and offset in the script that `src` starts at
    Parser(String src, boolean py, int[] origin) {
        this.tokens = Lexer.tokenize(src, py, origin);
    }

    /// The origin of a whole script.
    static int[] start() {
        return new int[] {1, 1, 0};
    }

    Token peek() {
        return tokens.get(at);
    }

    Token peek(int n) {
        int i = Math.min(tokens.size() - 1, at + n);
        return tokens.get(i);
    }

    Token next() {
        Token t = tokens.get(at);
        if (at < tokens.size() - 1) {
            at++;
        }
        return t;
    }

    boolean is(String op) {
        return peek().is(op);
    }

    boolean accept(String op) {
        if (peek().is(op)) {
            next();
            return true;
        }
        return false;
    }

    Token expect(String op) {
        if (!peek().is(op)) {
            throw error("expected '" + op + "' but found " + peek());
        }
        return next();
    }

    String name() {
        Token t = peek();
        if (t.type != Lexer.NAME) {
            throw error("expected a name but found " + t);
        }
        next();
        return t.text;
    }

    ScriptException error(String m) {
        return error(m, peek());
    }

    static ScriptException error(String m, Token t) {
        return new ScriptException("SyntaxError: " + m, t.line, t.col, t.pos, Math.max(t.end, t.pos + 1),
                new ScriptError("SyntaxError", m, t.line, t.col));
    }

    int line() {
        return peek().line;
    }

    /// How deeply expressions and statements may nest. Both parsers are recursive
    /// descent and the tree they build is evaluated by recursion, so the nesting of
    /// the source is the depth of the stack twice over. A stack that runs out is not
    /// an error a translated application can catch, it is a crash, and a script is
    /// somebody else's text: thousands of nested brackets must be a `SyntaxError`.
    /// A bracket costs two levels and one `else if` costs one, so this allows well
    /// over a hundred of either, which no hand-written program comes near.
    static final int MAX_NESTING = 300;

    /// How deep the parse is now, counted by [#enter].
    int nesting;

    /// Counts one more level of nesting; the caller takes it off again in a `finally`.
    void enter() {
        nesting++;
        if (nesting > MAX_NESTING) {
            throw error("the script is nested too deeply");
        }
    }

    final Node expression() {
        enter();
        try {
            return expression0();
        } finally {
            nesting--;
        }
    }

    abstract Node expression0();

    /// A template literal or f-string: literal parts and parsed embedded expressions.
    Node template(Token t) {
        Lexer.Parts p = (Lexer.Parts) t.value;
        List<Node> parts = new ArrayList<Node>();
        List<String> specs = new ArrayList<String>();
        List<Node> computed = new ArrayList<Node>();
        for (int i = 0; i < p.code.size(); i++) {
            if (p.text.get(i).length() > 0) {
                parts.add(new Node.Lit(t.line, p.text.get(i)));
                specs.add(null);
                computed.add(null);
            }
            Parser sub = sub(p.code.get(i), p.starts.get(i));
            // a template inside a template inside a template is nesting too
            sub.nesting = nesting;
            Node e = sub.expression();
            if (sub.peek().type != Lexer.EOF && sub.peek().type != Lexer.NEWLINE) {
                throw sub.error("bad expression in template: " + p.code.get(i));
            }
            functions += sub.functions;
            parts.add(e);
            String spec = p.specs.get(i);
            specs.add(spec);
            computed.add(spec == null || spec.indexOf('{') < 0 ? null
                    : spec(t.line, spec, p.starts.get(i)));
        }
        String last = p.text.get(p.text.size() - 1);
        if (last.length() > 0 || parts.isEmpty()) {
            parts.add(new Node.Lit(t.line, last));
            specs.add(null);
            computed.add(null);
        }
        return new Node.Template(t.line, nodes(parts), specs.toArray(new String[specs.size()]),
                nodes(computed));
    }

    /// A format spec with fields in it, such as `>{width}`, as a template of its own. Errors
    /// in a field name the place of the value it formats.
    private Node spec(int line, String text, int[] origin) {
        List<Node> parts = new ArrayList<Node>();
        int at = 0;
        for (int open = text.indexOf('{'); open >= 0; open = text.indexOf('{', at)) {
            int close = text.indexOf('}', open);
            if (close < 0) {
                throw error("f-string: expecting '}'");
            }
            parts.add(new Node.Lit(line, text.substring(at, open)));
            Parser sub = sub(text.substring(open + 1, close), origin);
            sub.nesting = nesting;
            Node e = sub.expression();
            if (sub.peek().type != Lexer.EOF && sub.peek().type != Lexer.NEWLINE) {
                throw sub.error("bad expression in format: " + text);
            }
            functions += sub.functions;
            parts.add(e);
            at = close + 1;
        }
        parts.add(new Node.Lit(line, text.substring(at)));
        return new Node.Template(line, nodes(parts), null, null);
    }

    /// A parser of the same language for code at `origin` of the script.
    abstract Parser sub(String src, int[] origin);

    static Node[] nodes(List<Node> l) {
        return l.toArray(new Node[l.size()]);
    }

    static boolean isTarget(Node n) {
        return n instanceof Node.Name || n instanceof Node.Member || n instanceof Node.Index
                || n instanceof Node.ArrayLit;
    }
}
