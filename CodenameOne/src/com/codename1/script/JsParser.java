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
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/// Parses the JavaScript subset into `Node`s.
final class JsParser extends Parser {
    private static final String[] ASSIGN = {"=", "+=", "-=", "*=", "/=", "%=", "**=", "<<=",
        ">>=", ">>>=", "&=", "|=", "^=", "&&=", "||=", "??="};

    /// The names the function being read declares with `var`, which exist from its start.
    private List<String> vars = new ArrayList<String>();

    JsParser(String src) {
        this(src, start());
    }

    private JsParser(String src, int[] origin) {
        super(src, false, origin);
    }

    @Override
    Parser sub(String src, int[] origin) {
        return new JsParser(src, origin);
    }

    /// Where each declared name is written, by its node.
    private final Map<Node, Token> places = new IdentityHashMap<Node, Token>();

    /// Refuses a name declared twice in one block when `let` or `const` is one of the two.
    /// JavaScript finds this before anything runs. It is checked for each script, so
    /// evaluating a script again on the same engine declares its constants anew.
    private void checkDeclarations(List<Node> body) {
        Map<String, Boolean> lexical = new HashMap<String, Boolean>();
        for (Node n : body) {
            if (n instanceof Node.Decl) {
                Node.Decl d = (Node.Decl) n;
                for (Node t : d.targets) {
                    declared(t, !"var".equals(d.kind), lexical);
                }
            }
        }
    }

    private void declared(Node target, boolean lex, Map<String, Boolean> lexical) {
        if (target instanceof Node.ArrayLit) {
            for (Node t : ((Node.ArrayLit) target).items) {
                declared(t, lex, lexical);
            }
        } else if (target instanceof Node.Name) {
            String n = ((Node.Name) target).name;
            Boolean before = lexical.put(n, Boolean.valueOf(lex));
            if (before != null && (lex || before.booleanValue())) {
                String m = "Identifier '" + n + "' has already been declared";
                throw error(m, places.get(target));
            }
        }
    }

    Node program() {
        List<Node> body = new ArrayList<Node>();
        while (peek().type != Lexer.EOF) {
            body.add(statement());
        }
        checkDeclarations(body);
        Node.Block all = new Node.Block(1, nodes(body), false);
        all.vars = vars.toArray(new String[vars.size()]);
        return all;
    }

    private void end() {
        if (accept(";")) {
            return;
        }
        Token t = peek();
        if (t.type == Lexer.EOF || t.is("}") || t.nl) {
            return;
        }
        throw error("unexpected " + t);
    }

    /// The block of a function, with the variables it declares.
    private Node body() {
        List<String> outer = vars;
        vars = new ArrayList<String>();
        try {
            Node.Block b = block();
            b.vars = vars.toArray(new String[vars.size()]);
            return b;
        } finally {
            vars = outer;
        }
    }

    private void hoist(String kind, Node target) {
        if (!"var".equals(kind)) {
            return;
        }
        if (target instanceof Node.Name) {
            vars.add(((Node.Name) target).name);
        } else if (target instanceof Node.ArrayLit) {
            for (Node n : ((Node.ArrayLit) target).items) {
                hoist(kind, n);
            }
        }
    }

    private Node.Block block() {
        int line = expect("{").line;
        List<Node> body = new ArrayList<Node>();
        while (!is("}")) {
            if (peek().type == Lexer.EOF) {
                throw error("missing '}'");
            }
            body.add(statement());
        }
        next();
        checkDeclarations(body);
        return new Node.Block(line, nodes(body), true);
    }

    private Node statement() {
        enter();
        try {
            return statement0();
        } finally {
            nesting--;
        }
    }

    private Node statement0() {
        Token t = peek();
        int line = t.line;
        if (t.is("{") ) {
            return block();
        }
        if (t.is(";")) {
            next();
            return new Node.Block(line, new Node[0], false);
        }
        if (t.type == Lexer.NAME) {
            String w = t.text;
            if ("var".equals(w) || "let".equals(w) || "const".equals(w)) {
                Node d = declaration();
                end();
                return d;
            }
            if ("function".equals(w) && peek(1).type == Lexer.NAME) {
                next();
                Node declared = declaredName();
                Node f = function(line, ((Node.Name) declared).name);
                return new Node.Decl(line, "var", new Node[] {declared},
                        new Node[] {f}, true);
            }
            if ("if".equals(w)) {
                next();
                expect("(");
                Node test = expression();
                expect(")");
                Node yes = statement();
                Node no = accept("else") ? statement() : null;
                return new Node.If(line, test, yes, no);
            }
            if ("while".equals(w)) {
                next();
                expect("(");
                Node test = expression();
                expect(")");
                return new Node.Loop(line, null, test, null, statement(), false, null);
            }
            if ("do".equals(w)) {
                next();
                Node body = statement();
                expect("while");
                expect("(");
                Node test = expression();
                expect(")");
                accept(";");
                return new Node.Loop(line, null, test, null, body, true, null);
            }
            if ("for".equals(w)) {
                return forStatement();
            }
            if ("return".equals(w)) {
                next();
                Node v = null;
                Token n = peek();
                if (!n.is(";") && !n.is("}") && n.type != Lexer.EOF && !n.nl) {
                    v = expression();
                }
                end();
                return new Node.Jump(line, Ctx.RETURN, v);
            }
            if ("break".equals(w) || "continue".equals(w)) {
                next();
                end();
                return new Node.Jump(line, "break".equals(w) ? Ctx.BREAK : Ctx.CONTINUE, null);
            }
            if ("throw".equals(w)) {
                next();
                Node v = expression();
                end();
                return new Node.Throw(line, v);
            }
            if ("try".equals(w)) {
                return tryStatement();
            }
            if ("switch".equals(w)) {
                return switchStatement();
            }
            if ("class".equals(w)) {
                throw error("classes are not supported; use objects and functions");
            }
        }
        Node e = expression();
        end();
        return new Node.ExprStmt(line, e);
    }

    private Node declaration() {
        Token kw = next();
        List<Node> targets = new ArrayList<Node>();
        List<Node> values = new ArrayList<Node>();
        do {
            Node target;
            if (is("[")) {
                target = pattern();
            } else {
                target = declaredName();
            }
            targets.add(target);
            hoist(kw.text, target);
            values.add(accept("=") ? assignment() : null);
        } while (accept(","));
        return new Node.Decl(kw.line, kw.text, nodes(targets), nodes(values), false);
    }

    /// A name being declared, whose place is kept for the error that declares it twice.
    private Node declaredName() {
        Token t = peek();
        Node n = new Node.Name(t.line, name());
        places.put(n, t);
        return n;
    }

    /// `[a, b]` destructuring.
    private Node pattern() {
        int line = expect("[").line;
        List<Node> items = new ArrayList<Node>();
        while (!is("]")) {
            items.add(declaredName());
            if (!accept(",")) {
                break;
            }
        }
        expect("]");
        return new Node.ArrayLit(line, nodes(items));
    }

    private Node forStatement() {
        int before = functions;
        int line = next().line;
        expect("(");
        if (is("var") || is("let") || is("const")) {
            if ((peek(1).type == Lexer.NAME || peek(1).is("[")) && (peek(2).is("of")
                    || peek(2).is("in") || peek(1).is("["))) {
                int save = at;
                String kind = next().text;
                Node target = is("[") ? pattern() : new Node.Name(line(), name());
                if (is("of") || is("in")) {
                    boolean keys = next().is("in");
                    hoist(kind, target);
                    Node items = expression();
                    expect(")");
                    return new Node.ForEach(line, target, kind, items, statement(), keys, null);
                }
                at = save;
            }
        } else if (peek().type == Lexer.NAME && (peek(1).is("of") || peek(1).is("in"))) {
            Node target = new Node.Name(line(), name());
            boolean keys = next().is("in");
            Node items = expression();
            expect(")");
            return new Node.ForEach(line, target, null, items, statement(), keys, null);
        }
        Node init = null;
        boolean let = is("let");
        if (!is(";")) {
            init = is("var") || is("let") || is("const") ? declaration()
                    : new Node.ExprStmt(line, expression());
        }
        expect(";");
        Node test = is(";") ? null : expression();
        expect(";");
        Node update = is(")") ? null : expression();
        expect(")");
        Node.Loop loop = new Node.Loop(line, init == null ? new Node.Block(line, new Node[0], false)
                : init, test, update, statement(), false, null);
        // only a function can tell one turn's variable from the next one's
        loop.freshTurns = let && functions > before;
        return loop;
    }

    private Node tryStatement() {
        int line = next().line;
        Node body = block();
        List<String> names = new ArrayList<String>();
        List<Node> handlers = new ArrayList<Node>();
        if (accept("catch")) {
            String n = null;
            if (accept("(")) {
                n = name();
                expect(")");
            }
            names.add(n);
            handlers.add(block());
        }
        Node fin = accept("finally") ? block() : null;
        if (handlers.isEmpty() && fin == null) {
            throw error("try needs catch or finally");
        }
        String[][] types = new String[handlers.size()][];
        return new Node.Try(line, body, types, names.toArray(new String[names.size()]),
                nodes(handlers), null, fin);
    }

    private Node switchStatement() {
        int line = next().line;
        expect("(");
        Node subject = expression();
        expect(")");
        expect("{");
        List<Node> cases = new ArrayList<Node>();
        List<Node[]> bodies = new ArrayList<Node[]>();
        while (!accept("}")) {
            Node c;
            if (accept("default")) {
                c = null;
            } else {
                expect("case");
                c = expression();
            }
            expect(":");
            List<Node> body = new ArrayList<Node>();
            while (!is("case") && !is("default") && !is("}")) {
                if (peek().type == Lexer.EOF) {
                    throw error("missing '}'");
                }
                body.add(statement());
            }
            cases.add(c);
            bodies.add(nodes(body));
        }
        return new Node.Switch(line, subject, nodes(cases),
                bodies.toArray(new Node[bodies.size()][]));
    }

    /// Parameters and body after the name of a function.
    private Node.FuncLit function(int line, String n) {
        functions++;
        expect("(");
        List<String> params = new ArrayList<String>();
        List<Node> defaults = new ArrayList<Node>();
        String rest = null;
        while (!is(")")) {
            if (accept("...")) {
                rest = name();
                break;
            }
            params.add(name());
            defaults.add(accept("=") ? assignment() : null);
            if (!accept(",")) {
                break;
            }
        }
        expect(")");
        Node body = body();
        return new Node.FuncLit(line, n, params.toArray(new String[params.size()]),
                nodes(defaults), rest, body, false, false);
    }

    @Override
    Node expression0() {
        return assignment();
    }

    private boolean arrowAhead() {
        if (peek().type == Lexer.NAME && peek(1).is("=>")) {
            return true;
        }
        if (!is("(")) {
            return false;
        }
        int d = 0;
        for (int i = at; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (t.is("(")) {
                d++;
            } else if (t.is(")")) {
                d--;
                if (d == 0) {
                    return i + 1 < tokens.size() && tokens.get(i + 1).is("=>");
                }
            } else if (t.type == Lexer.EOF) {
                return false;
            }
        }
        return false;
    }

    private Node arrow() {
        functions++;
        int line = line();
        List<String> params = new ArrayList<String>();
        List<Node> defaults = new ArrayList<Node>();
        String rest = null;
        if (peek().type == Lexer.NAME) {
            params.add(name());
            defaults.add(null);
        } else {
            expect("(");
            while (!is(")")) {
                if (accept("...")) {
                    rest = name();
                    break;
                }
                params.add(name());
                defaults.add(accept("=") ? assignment() : null);
                if (!accept(",")) {
                    break;
                }
            }
            expect(")");
        }
        expect("=>");
        boolean expr = !is("{");
        Node body = expr ? nested() : body();
        return new Node.FuncLit(line, null, params.toArray(new String[params.size()]),
                nodes(defaults), rest, body, expr, true);
    }

    /// An assignment expression one level deeper: the right side of `=`, an arrow's body,
    /// a branch of `?:`. Each recurses without passing a bracket, so each counts.
    private Node nested() {
        enter();
        try {
            return assignment();
        } finally {
            nesting--;
        }
    }

    private Node assignment() {
        if (arrowAhead()) {
            return arrow();
        }
        Node left = conditional();
        Token t = peek();
        if (t.type == Lexer.OP) {
            for (String op : ASSIGN) {
                if (t.text.equals(op)) {
                    if (!isTarget(left)) {
                        throw error("invalid assignment target");
                    }
                    next();
                    Node right = nested();
                    String bin = "=".equals(op) ? null : op.substring(0, op.length() - 1);
                    return new Node.Assign(t.line, left, bin, right);
                }
            }
        }
        return left;
    }

    private Node conditional() {
        Node test = binary(0);
        if (is("?")) {
            int line = next().line;
            Node yes = nested();
            expect(":");
            Node no = nested();
            return new Node.Cond(line, test, yes, no);
        }
        return test;
    }

    private static final String[][] LEVELS = {
        {"??"}, {"||"}, {"&&"}, {"|"}, {"^"}, {"&"}, {"==", "!=", "===", "!=="},
        {"<", ">", "<=", ">=", "in", "instanceof"}, {"<<", ">>", ">>>"}, {"+", "-"},
        {"*", "/", "%"}};

    /// The binary operators that bind at least as tightly as `minLevel`, by precedence
    /// climbing: one frame per operand rather than one per level of [#LEVELS]. A frame per
    /// level made every bracket cost twenty, and a JDK 17 thread ran out of stack on
    /// brackets nested well inside [Parser#MAX_NESTING].
    private Node binary(int minLevel) {
        Node left = exponent();
        while (true) {
            Token t = peek();
            String op = null;
            int level = LEVELS.length - 1;
            for (; level >= minLevel && op == null; level--) {
                for (String o : LEVELS[level]) {
                    if (t.is(o)) {
                        op = o;
                    }
                }
            }
            if (op == null) {
                return left;
            }
            // the loop stepped one past the level it matched
            level++;
            next();
            Node right = binary(level + 1);
            if ("&&".equals(op) || "||".equals(op) || "??".equals(op)) {
                left = new Node.Logical(t.line, op, left, right);
            } else if ("instanceof".equals(op)) {
                throw error("instanceof is not supported");
            } else {
                left = new Node.Binary(t.line, op, left, right);
            }
        }
    }

    private Node exponent() {
        Node base = unary();
        if (is("**")) {
            int line = next().line;
            enter();
            try {
                return new Node.Binary(line, "**", base, exponent());
            } finally {
                nesting--;
            }
        }
        return base;
    }

    private Node unary() {
        enter();
        try {
            return unary0();
        } finally {
            nesting--;
        }
    }

    private Node unary0() {
        Token t = peek();
        if (t.is("!") || t.is("-") || t.is("+") || t.is("~") || t.is("typeof")
                || t.is("void")) {
            next();
            return new Node.Unary(t.line, t.text, unary());
        }
        if (t.is("++") || t.is("--")) {
            next();
            Node target = unary();
            if (!isTarget(target)) {
                throw error("invalid update target");
            }
            return new Node.Update(t.line, target, t.is("++"), true);
        }
        if (t.is("delete")) {
            next();
            return new Node.Delete(t.line, unary());
        }
        Node e = postfix();
        Token p = peek();
        if ((p.is("++") || p.is("--")) && !p.nl && isTarget(e)) {
            next();
            return new Node.Update(p.line, e, p.is("++"), false);
        }
        return e;
    }

    private Node postfix() {
        boolean construct = false;
        if (is("new")) {
            next();
            construct = true;
        }
        Node e = primary();
        boolean optional = false;
        while (true) {
            Token t = peek();
            if (t.is(".")) {
                next();
                e = new Node.Member(t.line, e, memberName());
            } else if (t.is("?.")) {
                next();
                optional = true;
                e = new Node.Opt(t.line, e);
                if (is("(")) {
                    e = call(e);
                } else if (accept("[")) {
                    Node ix = expression();
                    expect("]");
                    e = new Node.Index(t.line, e, ix);
                } else {
                    e = new Node.Member(t.line, e, memberName());
                }
            } else if (t.is("[")) {
                next();
                Node ix = expression();
                expect("]");
                e = new Node.Index(t.line, e, ix);
            } else if (t.is("(")) {
                e = call(e);
                construct = false;
            } else if (t.type == Lexer.TEMPLATE && !t.nl) {
                throw error("tagged templates are not supported");
            } else {
                if (construct) {
                    e = new Node.Call(t.line, e, new Node[0], null, null);
                }
                return optional ? new Node.Chain(t.line, e) : e;
            }
        }
    }

    private String memberName() {
        Token t = next();
        if (t.type != Lexer.NAME) {
            throw error("expected a property name");
        }
        return t.text;
    }

    private Node call(Node fn) {
        int line = expect("(").line;
        List<Node> args = new ArrayList<Node>();
        while (!is(")")) {
            if (accept("...")) {
                args.add(new Node.Spread(line(), assignment()));
            } else {
                args.add(assignment());
            }
            if (!accept(",")) {
                break;
            }
        }
        expect(")");
        return new Node.Call(line, fn, nodes(args), null, null);
    }

    private Node primary() {
        int first = at;
        Token t = next();
        int line = t.line;
        if (t.type == Lexer.NUM || t.type == Lexer.STR) {
            return new Node.Lit(line, t.value);
        }
        if (t.type == Lexer.TEMPLATE) {
            return template(t);
        }
        if (t.type == Lexer.NAME) {
            String w = t.text;
            if ("true".equals(w)) {
                return new Node.Lit(line, Boolean.TRUE);
            }
            if ("false".equals(w)) {
                return new Node.Lit(line, Boolean.FALSE);
            }
            if ("null".equals(w) || "undefined".equals(w)) {
                return new Node.Lit(line, null);
            }
            if ("NaN".equals(w)) {
                return new Node.Lit(line, Double.valueOf(Double.NaN));
            }
            if ("Infinity".equals(w)) {
                return new Node.Lit(line, Double.valueOf(Double.POSITIVE_INFINITY));
            }
            if ("function".equals(w)) {
                String n = peek().type == Lexer.NAME ? name() : null;
                Node.FuncLit f = function(line, n);
                f.named = n != null;
                return f;
            }
            return new Node.Name(line, w);
        }
        if (t.is("(")) {
            Node e = expression();
            expect(")");
            return e;
        }
        if (t.is("[")) {
            List<Node> items = new ArrayList<Node>();
            while (!is("]")) {
                if (accept("...")) {
                    items.add(new Node.Spread(line(), assignment()));
                } else {
                    items.add(assignment());
                }
                if (!accept(",")) {
                    break;
                }
            }
            expect("]");
            return new Node.ArrayLit(line, nodes(items));
        }
        if (t.is("{")) {
            List<Node> keys = new ArrayList<Node>();
            List<Node> values = new ArrayList<Node>();
            while (!is("}")) {
                if (accept("...")) {
                    keys.add(null);
                    values.add(assignment());
                } else {
                    Token k = next();
                    Node key;
                    if (k.is("[")) {
                        key = expression();
                        expect("]");
                    } else if (k.type == Lexer.NAME || k.type == Lexer.STR
                            || k.type == Lexer.NUM) {
                        key = new Node.Lit(k.line, k.type == Lexer.NAME ? k.text
                                : Ops.toStr(k.value, false));
                    } else {
                        throw error("bad object key " + k);
                    }
                    keys.add(key);
                    if (accept(":")) {
                        values.add(assignment());
                    } else if (is("(")) {
                        values.add(function(k.line, k.text));
                    } else if (k.type == Lexer.NAME) {
                        values.add(new Node.Name(k.line, k.text));
                    } else {
                        throw error("expected ':'");
                    }
                }
                if (!accept(",")) {
                    break;
                }
            }
            expect("}");
            return new Node.MapLit(line, nodes(keys), nodes(values));
        }
        // back to the token by its place: at the end of input next() did not move
        at = first;
        throw error("unexpected " + t);
    }
}
