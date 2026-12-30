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
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/// Parses the Python subset into `Node`s.
final class PyParser extends Parser {
    private static final String[] AUG = {"+=", "-=", "*=", "/=", "//=", "%=", "**=", "&=",
        "|=", "^=", "<<=", ">>="};

    /// The names the function being read binds, and those it declares `global` or `nonlocal`;
    /// null outside a function.
    private Set<String> bound;
    private Set<String> outer;

    PyParser(String src) {
        this(src, start());
    }

    private PyParser(String src, int[] origin) {
        super(src, true, origin);
    }

    @Override
    Parser sub(String src, int[] origin) {
        PyParser p = new PyParser(src, origin);
        // what an f-string's code assigns belongs to the function the string is in
        p.bound = bound;
        p.outer = outer;
        return p;
    }

    /// Notes what assigning to `target` makes a local variable of the function.
    private void binds(Node target) {
        if (bound == null) {
            return;
        }
        if (target instanceof Node.Name) {
            bound.add(((Node.Name) target).name);
        } else if (target instanceof Node.Spread) {
            binds(((Node.Spread) target).e);
        } else if (target instanceof Node.ArrayLit) {
            for (Node n : ((Node.ArrayLit) target).items) {
                binds(n);
            }
        }
    }

    private String binds(String name) {
        if (bound != null) {
            bound.add(name);
        }
        return name;
    }

    Node program() {
        List<Node> body = new ArrayList<Node>();
        while (peek().type != Lexer.EOF) {
            if (peek().type == Lexer.NEWLINE) {
                next();
                continue;
            }
            statement(body);
        }
        return new Node.Block(1, nodes(body), false);
    }

    private void newline() {
        Token t = peek();
        if (t.type == Lexer.NEWLINE) {
            next();
        } else if (t.type != Lexer.EOF && t.type != Lexer.DEDENT) {
            throw error("unexpected " + t);
        }
    }

    /// An indented block after `:`, or simple statements on the same line.
    private Node suite() {
        enter();
        try {
            return suite0();
        } finally {
            nesting--;
        }
    }

    private Node suite0() {
        int line = expect(":").line;
        List<Node> body = new ArrayList<Node>();
        if (peek().type != Lexer.NEWLINE) {
            simpleLine(body);
            return new Node.Block(line, nodes(body), false);
        }
        next();
        if (peek().type != Lexer.INDENT) {
            throw error("expected an indented block");
        }
        next();
        while (peek().type != Lexer.DEDENT && peek().type != Lexer.EOF) {
            if (peek().type == Lexer.NEWLINE) {
                next();
                continue;
            }
            statement(body);
        }
        if (peek().type == Lexer.DEDENT) {
            next();
        }
        return new Node.Block(line, nodes(body), false);
    }

    private void statement(List<Node> out) {
        Token t = peek();
        int line = t.line;
        if (t.type == Lexer.NAME) {
            String w = t.text;
            if ("if".equals(w)) {
                out.add(ifStatement());
                return;
            }
            if ("while".equals(w)) {
                next();
                Node test = expression();
                Node body = suite();
                Node orElse = acceptElse();
                out.add(new Node.Loop(line, null, test, null, body, false, orElse));
                return;
            }
            if ("for".equals(w)) {
                next();
                Node target = targetList();
                binds(target);
                expect("in");
                Node items = tupleOrExpr();
                Node body = suite();
                Node orElse = acceptElse();
                out.add(new Node.ForEach(line, target, null, items, body, false, orElse));
                return;
            }
            if ("def".equals(w)) {
                next();
                String n = binds(name());
                Node f = function(line, n);
                out.add(new Node.Decl(line, "def", new Node[] {new Node.Name(line, n)},
                        new Node[] {f}, false));
                return;
            }
            if ("try".equals(w)) {
                out.add(tryStatement());
                return;
            }
            if ("class".equals(w)) {
                throw error("classes are not supported; use dicts and functions");
            }
            if ("with".equals(w) || "async".equals(w) || "yield".equals(w)) {
                throw error("'" + w + "' is not supported");
            }
        }
        simpleLine(out);
    }

    private Node acceptElse() {
        if (is("else")) {
            next();
            return suite();
        }
        return null;
    }

    /// An `if` and its `elif`s, read in a loop: a long `elif` chain is ordinary code and
    /// must not cost the parser a frame per branch.
    private Node ifStatement() {
        List<Integer> lines = new ArrayList<Integer>();
        List<Node> tests = new ArrayList<Node>();
        List<Node> suites = new ArrayList<Node>();
        do {
            lines.add(Integer.valueOf(next().line));
            tests.add(namedExpression());
            suites.add(suite());
        } while (is("elif"));
        Node no = null;
        if (is("else")) {
            next();
            no = suite();
        }
        for (int i = tests.size() - 1; i >= 0; i--) {
            no = new Node.If(lines.get(i).intValue(), tests.get(i), suites.get(i), no);
        }
        return no;
    }

    private Node tryStatement() {
        int line = next().line;
        Node body = suite();
        List<String[]> types = new ArrayList<String[]>();
        List<String> names = new ArrayList<String>();
        List<Node> handlers = new ArrayList<Node>();
        while (is("except")) {
            next();
            String[] ty = null;
            String n = null;
            if (!is(":")) {
                List<String> l = new ArrayList<String>();
                if (accept("(")) {
                    while (!is(")")) {
                        l.add(dotted());
                        if (!accept(",")) {
                            break;
                        }
                    }
                    expect(")");
                } else {
                    l.add(dotted());
                }
                ty = l.toArray(new String[l.size()]);
                if (accept("as")) {
                    n = binds(name());
                }
            }
            types.add(ty);
            names.add(n);
            handlers.add(suite());
        }
        Node orElse = acceptElse();
        Node fin = null;
        if (is("finally")) {
            next();
            fin = suite();
        }
        if (handlers.isEmpty() && fin == null) {
            throw error("try needs except or finally");
        }
        return new Node.Try(line, body, types.toArray(new String[types.size()][]),
                names.toArray(new String[names.size()]), nodes(handlers), orElse, fin);
    }

    private String dotted() {
        String n = name();
        while (accept(".")) {
            n = name();
        }
        return n;
    }

    private Node function(int line, String n) {
        expect("(");
        List<String> params = new ArrayList<String>();
        List<Node> defaults = new ArrayList<Node>();
        String rest = null;
        int positional = -1;
        while (!is(")")) {
            if (accept("*")) {
                // what follows `*rest`, or a bare `*`, is keyword-only
                positional = params.size();
                if (!is(",") && !is(")")) {
                    rest = name();
                }
            } else if (accept("**")) {
                throw error("**kwargs is not supported");
            } else {
                params.add(name());
                if (accept(":")) {
                    expression();
                }
                defaults.add(accept("=") ? expression() : null);
            }
            if (!accept(",")) {
                break;
            }
        }
        expect(")");
        if (accept("->")) {
            expression();
        }
        Set<String> wasBound = bound;
        Set<String> wasOuter = outer;
        bound = new HashSet<String>();
        outer = new HashSet<String>();
        Node body;
        Set<String> locals = bound;
        try {
            body = suite();
            locals.removeAll(outer);
        } finally {
            bound = wasBound;
            outer = wasOuter;
        }
        Node.FuncLit f = new Node.FuncLit(line, n, params.toArray(new String[params.size()]),
                nodes(defaults), rest, body, false, false);
        f.positional = positional;
        f.locals = locals;
        return f;
    }

    private void simpleLine(List<Node> out) {
        out.add(simple());
        while (accept(";")) {
            if (peek().type == Lexer.NEWLINE || peek().type == Lexer.EOF) {
                break;
            }
            out.add(simple());
        }
        newline();
    }

    private Node simple() {
        Token t = peek();
        int line = t.line;
        if (t.type == Lexer.NAME) {
            String w = t.text;
            if ("pass".equals(w)) {
                next();
                return new Node.Block(line, new Node[0], false);
            }
            if ("break".equals(w) || "continue".equals(w)) {
                next();
                return new Node.Jump(line, "break".equals(w) ? Ctx.BREAK : Ctx.CONTINUE, null);
            }
            if ("return".equals(w)) {
                next();
                Node v = atEnd() ? null : tupleOrExpr();
                return new Node.Jump(line, Ctx.RETURN, v);
            }
            if ("raise".equals(w)) {
                next();
                Node v = atEnd() ? null : expression();
                if (accept("from")) {
                    expression();
                }
                return new Node.Throw(line, v);
            }
            if ("global".equals(w) || "nonlocal".equals(w)) {
                next();
                List<String> names = new ArrayList<String>();
                do {
                    names.add(name());
                } while (accept(","));
                if (outer != null) {
                    outer.addAll(names);
                }
                return new Node.Outer(line, "global".equals(w), names.toArray(new String[names.size()]));
            }
            if ("import".equals(w)) {
                next();
                List<Node> l = new ArrayList<Node>();
                do {
                    String m = name();
                    String as = accept("as") ? name() : null;
                    binds(as == null ? m : as);
                    l.add(new Node.Import(line, m, as, null, null));
                } while (accept(","));
                return new Node.Block(line, nodes(l), false);
            }
            if ("from".equals(w)) {
                next();
                String m = name();
                expect("import");
                List<String> names = new ArrayList<String>();
                List<String> aliases = new ArrayList<String>();
                boolean paren = accept("(");
                do {
                    if (paren && is(")")) {
                        break;
                    }
                    String from = name();
                    String as = accept("as") ? name() : null;
                    binds(as == null ? from : as);
                    names.add(from);
                    aliases.add(as);
                } while (accept(","));
                if (paren) {
                    expect(")");
                }
                return new Node.Import(line, m, null, names.toArray(new String[names.size()]),
                        aliases.toArray(new String[aliases.size()]));
            }
            if ("del".equals(w)) {
                next();
                List<Node> l = new ArrayList<Node>();
                do {
                    Node what = expression();
                    if (!(what instanceof Node.Name || what instanceof Node.Index
                            || what instanceof Node.Slice || what instanceof Node.Member)) {
                        throw error("cannot delete expression");
                    }
                    binds(what);
                    l.add(new Node.Delete(line, what));
                } while (accept(","));
                return new Node.Block(line, nodes(l), false);
            }
            if ("assert".equals(w)) {
                next();
                Node test = expression();
                Node msg = accept(",") ? expression() : new Node.Lit(line, "");
                Node fail = new Node.Throw(line, new Node.Call(line,
                        new Node.Name(line, "AssertionError"), new Node[] {msg}, null, null));
                return new Node.If(line, new Node.Unary(line, "!", test), fail, null);
            }
        }
        Node first = tupleOrExpr();
        if (is("=")) {
            List<Node> targets = new ArrayList<Node>();
            targets.add(first);
            Node value = null;
            while (accept("=")) {
                value = tupleOrExpr();
                targets.add(value);
            }
            targets.remove(targets.size() - 1);
            for (Node target : targets) {
                if (!isTarget(target)) {
                    throw error("cannot assign to expression");
                }
                binds(target);
            }
            return new Node.ExprStmt(line, new Node.AssignAll(line, nodes(targets), value));
        }
        if (accept(":")) {
            // an annotated assignment: x: int = 3
            binds(first);
            expression();
            if (accept("=")) {
                return new Node.ExprStmt(line, new Node.Assign(line, first, null,
                        tupleOrExpr()));
            }
            return new Node.Block(line, new Node[0], false);
        }
        Token op = peek();
        for (String a : AUG) {
            if (op.is(a)) {
                if (!isTarget(first)) {
                    throw error("illegal expression for augmented assignment");
                }
                next();
                binds(first);
                return new Node.ExprStmt(line, new Node.Assign(line, first,
                        a.substring(0, a.length() - 1), tupleOrExpr()));
            }
        }
        return new Node.ExprStmt(line, first);
    }

    private boolean atEnd() {
        Token t = peek();
        return t.type == Lexer.NEWLINE || t.type == Lexer.EOF || t.is(";")
                || t.type == Lexer.DEDENT;
    }

    /// `a, b` as a tuple, or one expression.
    private Node tupleOrExpr() {
        int line = line();
        Node first = starOr();
        if (!is(",")) {
            return first;
        }
        List<Node> items = new ArrayList<Node>();
        items.add(first);
        while (accept(",")) {
            if (atEnd() || is("=") || is(")") || is(":")) {
                break;
            }
            items.add(starOr());
        }
        return new Node.ArrayLit(line, nodes(items));
    }

    private Node starOr() {
        if (is("*")) {
            int line = next().line;
            return new Node.Spread(line, expression());
        }
        return expression();
    }

    /// A `for` target: names, possibly a tuple, without consuming `in`.
    private Node targetList() {
        int line = line();
        List<Node> items = new ArrayList<Node>();
        do {
            if (is("(")) {
                next();
                enter();
                try {
                    items.add(targetList());
                } finally {
                    nesting--;
                }
                expect(")");
            } else {
                items.add(postfixNoIn());
            }
        } while (accept(","));
        return items.size() == 1 ? items.get(0) : new Node.ArrayLit(line, nodes(items));
    }

    private Node postfixNoIn() {
        return postfix(atom());
    }

    private Node namedExpression() {
        if (peek().type == Lexer.NAME && peek(1).is(":=")) {
            Token n = next();
            next();
            return new Node.Assign(n.line, new Node.Name(n.line, binds(n.text)), null, expression());
        }
        return expression();
    }

    @Override
    Node expression0() {
        if (is("lambda")) {
            int line = next().line;
            List<String> params = new ArrayList<String>();
            List<Node> defaults = new ArrayList<Node>();
            while (!is(":")) {
                params.add(name());
                defaults.add(accept("=") ? expression() : null);
                if (!accept(",")) {
                    break;
                }
            }
            expect(":");
            // `:=` in the body names a variable of the lambda, not of the function around it
            Set<String> wasBound = bound;
            Set<String> wasOuter = outer;
            bound = new HashSet<String>();
            outer = null;
            Set<String> locals = bound;
            Node body;
            try {
                body = expression();
            } finally {
                bound = wasBound;
                outer = wasOuter;
            }
            Node.FuncLit f = new Node.FuncLit(line, null, params.toArray(new String[params.size()]),
                    nodes(defaults), null, body, true, false);
            f.locals = locals;
            return f;
        }
        Node e = or();
        if (is("if")) {
            int line = next().line;
            Node test = or();
            expect("else");
            Node no = expression();
            return new Node.Cond(line, test, e, no);
        }
        return e;
    }

    private Node or() {
        Node l = and();
        while (is("or")) {
            int line = next().line;
            l = new Node.Logical(line, "||", l, and());
        }
        return l;
    }

    private Node and() {
        Node l = not();
        while (is("and")) {
            int line = next().line;
            l = new Node.Logical(line, "&&", l, not());
        }
        return l;
    }

    private Node not() {
        enter();
        try {
            return not0();
        } finally {
            nesting--;
        }
    }

    private Node not0() {
        if (is("not")) {
            int line = next().line;
            return new Node.Unary(line, "!", not());
        }
        return comparison();
    }

    private String compareOp() {
        Token t = peek();
        if (t.is("<") || t.is(">") || t.is("==") || t.is(">=") || t.is("<=") || t.is("!=")
                || t.is("in")) {
            next();
            return t.text;
        }
        if (t.is("not") && peek(1).is("in")) {
            next();
            next();
            return "not in";
        }
        if (t.is("is")) {
            next();
            return accept("not") ? "is not" : "is";
        }
        return null;
    }

    private boolean compareAhead() {
        int here = at;
        boolean found = compareOp() != null;
        at = here;
        return found;
    }

    private Node comparison() {
        Node left = bitOr();
        String op = compareOp();
        if (op == null) {
            return left;
        }
        int line = line();
        Node right = bitOr();
        if (!compareAhead()) {
            return new Node.Binary(line, op, left, right);
        }
        List<Node> operands = new ArrayList<Node>();
        List<String> ops = new ArrayList<String>();
        operands.add(left);
        while (op != null) {
            operands.add(right);
            ops.add(op);
            op = compareOp();
            right = op == null ? null : bitOr();
        }
        return new Node.Compare(line, nodes(operands), ops.toArray(new String[ops.size()]));
    }

    private static final String[][] LEVELS = {
        {"|"}, {"^"}, {"&"}, {"<<", ">>"}, {"+", "-"}, {"*", "/", "//", "%"}};

    private Node bitOr() {
        return binary(0);
    }

    /// The arithmetic and bitwise operators that bind at least as tightly as `minLevel`,
    /// by precedence climbing: one frame per operand rather than one per level of
    /// [#LEVELS], so a bracket costs a few frames and not sixteen.
    private Node binary(int minLevel) {
        Node l = factor();
        while (true) {
            Token t = peek();
            int level = LEVELS.length - 1;
            boolean found = false;
            for (; level >= minLevel && !found; level--) {
                for (String o : LEVELS[level]) {
                    if (t.is(o)) {
                        found = true;
                    }
                }
            }
            if (!found) {
                return l;
            }
            // the loop stepped one past the level it matched
            level++;
            next();
            l = new Node.Binary(t.line, t.text, l, binary(level + 1));
        }
    }

    private Node factor() {
        enter();
        try {
            return factor0();
        } finally {
            nesting--;
        }
    }

    private Node factor0() {
        Token t = peek();
        if (t.is("-") || t.is("+") || t.is("~")) {
            next();
            return new Node.Unary(t.line, t.text, factor());
        }
        return power();
    }

    private Node power() {
        Node base = postfix(atom());
        if (is("**")) {
            int line = next().line;
            return new Node.Binary(line, "**", base, factor());
        }
        return base;
    }

    private Node postfix(Node e) {
        while (true) {
            Token t = peek();
            if (t.is(".")) {
                next();
                e = new Node.Member(t.line, e, name());
            } else if (t.is("(")) {
                e = call(e);
            } else if (t.is("[")) {
                next();
                e = subscript(t.line, e);
            } else {
                return e;
            }
        }
    }

    private Node subscript(int line, Node target) {
        Node lo = null;
        if (!is(":")) {
            lo = tupleOrExpr();
            if (accept("]")) {
                return new Node.Index(line, target, lo);
            }
        }
        expect(":");
        Node hi = is(":") || is("]") ? null : expression();
        Node step = null;
        if (accept(":")) {
            step = is("]") ? null : expression();
        }
        expect("]");
        return new Node.Slice(line, target, lo, hi, step);
    }

    private Node call(Node fn) {
        int line = expect("(").line;
        List<Node> args = new ArrayList<Node>();
        List<String> kn = new ArrayList<String>();
        List<Node> kv = new ArrayList<Node>();
        while (!is(")")) {
            if (peek().type == Lexer.NAME && peek(1).is("=")) {
                kn.add(next().text);
                next();
                kv.add(expression());
            } else if (accept("*")) {
                args.add(new Node.Spread(line(), expression()));
            } else {
                Node a = expression();
                if (is("for")) {
                    a = comprehension(line, null, a);
                }
                args.add(a);
            }
            if (!accept(",")) {
                break;
            }
        }
        expect(")");
        return new Node.Call(line, fn, nodes(args), kn.isEmpty() ? null
                : kn.toArray(new String[kn.size()]), nodes(kv));
    }

    private Node comprehension(int line, Node key, Node value) {
        expect("for");
        Node target = targetList();
        expect("in");
        Node items = or();
        List<Node> tests = new ArrayList<Node>();
        while (is("if")) {
            next();
            tests.add(or());
        }
        if (is("for")) {
            throw error("nested comprehensions are not supported");
        }
        return new Node.Comprehension(line, key, value, target, items, nodes(tests));
    }

    private Node atom() {
        int from = at;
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
            if ("True".equals(w)) {
                return new Node.Lit(line, Boolean.TRUE);
            }
            if ("False".equals(w)) {
                return new Node.Lit(line, Boolean.FALSE);
            }
            if ("None".equals(w)) {
                return new Node.Lit(line, null);
            }
            return new Node.Name(line, w);
        }
        if (t.is("(")) {
            if (accept(")")) {
                return new Node.ArrayLit(line, new Node[0]);
            }
            Node e = namedExpression();
            if (is("for")) {
                Node c = comprehension(line, null, e);
                expect(")");
                return c;
            }
            if (!is(",")) {
                expect(")");
                return e;
            }
            List<Node> items = new ArrayList<Node>();
            items.add(e);
            while (accept(",")) {
                if (is(")")) {
                    break;
                }
                items.add(starOr());
            }
            expect(")");
            return new Node.ArrayLit(line, nodes(items));
        }
        if (t.is("[")) {
            List<Node> items = new ArrayList<Node>();
            if (!is("]")) {
                Node first = starOr();
                if (is("for")) {
                    Node c = comprehension(line, null, first);
                    expect("]");
                    return c;
                }
                items.add(first);
                while (accept(",")) {
                    if (is("]")) {
                        break;
                    }
                    items.add(starOr());
                }
            }
            expect("]");
            return new Node.ArrayLit(line, nodes(items));
        }
        if (t.is("{")) {
            List<Node> keys = new ArrayList<Node>();
            List<Node> values = new ArrayList<Node>();
            if (!is("}")) {
                if (accept("**")) {
                    keys.add(null);
                    values.add(expression());
                } else {
                    Node k = expression();
                    if (!accept(":")) {
                        // a set literal, kept as a list without duplicates
                        List<Node> items = new ArrayList<Node>();
                        items.add(k);
                        while (accept(",")) {
                            if (is("}")) {
                                break;
                            }
                            items.add(expression());
                        }
                        expect("}");
                        return new Node.Call(line, new Node.Name(line, "set"),
                                new Node[] {new Node.ArrayLit(line, nodes(items))}, null, null);
                    }
                    Node v = expression();
                    if (is("for")) {
                        Node c = comprehension(line, k, v);
                        expect("}");
                        return c;
                    }
                    keys.add(k);
                    values.add(v);
                }
                while (accept(",")) {
                    if (is("}")) {
                        break;
                    }
                    if (accept("**")) {
                        keys.add(null);
                        values.add(expression());
                        continue;
                    }
                    keys.add(expression());
                    expect(":");
                    values.add(expression());
                }
            }
            expect("}");
            return new Node.MapLit(line, nodes(keys), nodes(values));
        }
        // back to the token by its place: at the end of input next() did not move
        at = from;
        throw error("unexpected " + t);
    }
}
