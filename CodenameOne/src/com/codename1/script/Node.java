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
import java.util.Map;
import java.util.Set;

/// The tree both parsers build and the interpreter walks. Statements leave their outcome
/// in `Ctx.flow`; expressions return their value.
abstract class Node {
    final int line;

    Node(int line) {
        this.line = line;
    }

    abstract Object eval(Ctx c, Scope s);

    // ------------------------------------------------------------------ expressions

    static final class Lit extends Node {
        final Object value;

        Lit(int line, Object value) {
            super(line);
            this.value = value;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            return value;
        }
    }

    static final class Name extends Node {
        final String name;

        Name(int line, String name) {
            super(line);
            this.name = name;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            Scope f = s.find(name);
            if (f == null) {
                Object b = c.engine.builtin(name);
                if (b != null || "undefined".equals(name) && !c.py) {
                    return b;
                }
                throw c.py ? c.error("NameError", "name '" + name + "' is not defined", line)
                        : c.error("ReferenceError", name + " is not defined", line);
            }
            Object v = f.vars.get(name);
            if (v == null && f.locals != null && !f.vars.containsKey(name)) {
                throw unbound(c, f, s, name, line);
            }
            return v;
        }

        /// The error for a variable of a function that has no value yet, or no more. Only the
        /// function's own is an `UnboundLocalError`; one of a function around it is a name error.
        static ScriptException unbound(Ctx c, Scope owner, Scope s, String name, int line) {
            return owner == s.functionScope() //NOPMD CompareObjectsWithEquals - the same scope
                    ? c.error("UnboundLocalError", "local variable '" + name + "' has no value here", line)
                    : c.error("NameError", "variable '" + name + "' of an enclosing function has no value yet", line);
        }
    }

    static final class Member extends Node {
        final Node target;
        final String name;

        Member(int line, Node target, String name) {
            super(line);
            this.target = target;
            this.name = name;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            Object o = target.eval(c, s);
            if (c.shorted) {
                return null;
            }
            return Builtins.member(o, name, c, line);
        }
    }

    /// The value before a `?.`: when it is null or undefined the chain it belongs to stops,
    /// so no later property is read, index evaluated or function called.
    static final class Opt extends Node {
        final Node target;

        Opt(int line, Node target) {
            super(line);
            this.target = target;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            Object v = target.eval(c, s);
            if (v == null) {
                c.shorted = true;
            }
            return v;
        }
    }

    /// A member, index and call chain with a `?.` in it: undefined when the chain stopped.
    static final class Chain extends Node {
        final Node e;

        Chain(int line, Node e) {
            super(line);
            this.e = e;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            boolean outer = c.shorted;
            c.shorted = false;
            try {
                Object v = e.eval(c, s);
                return c.shorted ? null : v;
            } finally {
                c.shorted = outer;
            }
        }
    }

    static final class Index extends Node {
        final Node target;
        final Node index;

        Index(int line, Node target, Node index) {
            super(line);
            this.target = target;
            this.index = index;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            Object o = target.eval(c, s);
            if (c.shorted) {
                return null;
            }
            return Ops.getIndex(o, index.eval(c, s), c, line);
        }
    }

    static final class Slice extends Node {
        final Node target;
        final Node lo;
        final Node hi;
        final Node step;

        Slice(int line, Node target, Node lo, Node hi, Node step) {
            super(line);
            this.target = target;
            this.lo = lo;
            this.hi = hi;
            this.step = step;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            Object o = target.eval(c, s);
            Object a = lo == null ? null : lo.eval(c, s);
            Object b = hi == null ? null : hi.eval(c, s);
            Object st = step == null ? null : step.eval(c, s);
            return Builtins.slice(o, a, b, st, c, line);
        }
    }

    static final class Binary extends Node {
        final String op;
        final Node left;
        final Node right;

        Binary(int line, String op, Node left, Node right) {
            super(line);
            this.op = op;
            this.left = left;
            this.right = right;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            if (!(left instanceof Binary)) {
                return apply(op, left.eval(c, s), right.eval(c, s), c, line);
            }
            // `a + b + c + ...` nests to the left: walked in a loop, so that a long sum
            // written on one line needs no stack
            List<Binary> chain = new ArrayList<Binary>();
            Node n = this;
            while (n instanceof Binary) {
                Binary b = (Binary) n;
                chain.add(b);
                n = b.left;
            }
            Object v = n.eval(c, s);
            for (int i = chain.size() - 1; i >= 0; i--) {
                Binary b = chain.get(i);
                v = apply(b.op, v, b.right.eval(c, s), c, b.line);
            }
            return v;
        }

        static Object apply(String op, Object a, Object b, Ctx c, int line) {
            if ("==".equals(op)) {
                return Boolean.valueOf(Ops.equal(a, b, c.py, c, line));
            }
            if ("!=".equals(op)) {
                return Boolean.valueOf(!Ops.equal(a, b, c.py, c, line));
            }
            if ("===".equals(op)) {
                return Boolean.valueOf(Ops.equal(a, b, true, c, line));
            }
            if ("!==".equals(op)) {
                return Boolean.valueOf(!Ops.equal(a, b, true, c, line));
            }
            if ("is".equals(op)) {
                return Boolean.valueOf(same(a, b));
            }
            if ("is not".equals(op)) {
                return Boolean.valueOf(!same(a, b));
            }
            if ("<".equals(op) || ">".equals(op) || "<=".equals(op) || ">=".equals(op)) {
                int r = Ops.compare(a, b, c, line);
                if (r == Integer.MIN_VALUE) {
                    return Boolean.FALSE;
                }
                boolean v = "<".equals(op) ? r < 0 : ">".equals(op) ? r > 0
                        : "<=".equals(op) ? r <= 0 : r >= 0;
                return Boolean.valueOf(v);
            }
            if ("in".equals(op)) {
                return Boolean.valueOf(Ops.contains(b, a, c, line));
            }
            if ("not in".equals(op)) {
                return Boolean.valueOf(!Ops.contains(b, a, c, line));
            }
            return Ops.arith(op, a, b, c, line);
        }

        private static boolean same(Object a, Object b) {
            if (a == null || b == null) {
                return a == b; //NOPMD CompareObjectsWithEquals - null identity
            }
            if (a instanceof Boolean || a instanceof Long || a instanceof String
                    || Builtins.isType(a)) {
                return a.equals(b);
            }
            return a == b; //NOPMD CompareObjectsWithEquals - Python 'is' is identity
        }
    }

    /// Python's `a < b < c`: each operand is evaluated once, and none after a false answer.
    static final class Compare extends Node {
        final Node[] operands;
        final String[] ops;

        Compare(int line, Node[] operands, String[] ops) {
            super(line);
            this.operands = operands;
            this.ops = ops;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            Object a = operands[0].eval(c, s);
            Object r = Boolean.TRUE;
            for (int i = 0; i < ops.length && Ops.truthy(r, c.py); i++) {
                Object b = operands[i + 1].eval(c, s);
                r = Binary.apply(ops[i], a, b, c, line);
                a = b;
            }
            return r;
        }
    }

    static final class Logical extends Node {
        final String op;
        final Node left;
        final Node right;

        Logical(int line, String op, Node left, Node right) {
            super(line);
            this.op = op;
            this.left = left;
            this.right = right;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            // in a loop down the left side, as Binary
            List<Logical> chain = new ArrayList<Logical>();
            Node n = this;
            while (n instanceof Logical) {
                Logical l = (Logical) n;
                chain.add(l);
                n = l.left;
            }
            Object v = n.eval(c, s);
            for (int i = chain.size() - 1; i >= 0; i--) {
                Logical l = chain.get(i);
                boolean done = "??".equals(l.op) ? v != null
                        : "&&".equals(l.op) != Ops.truthy(v, c.py);
                if (!done) {
                    v = l.right.eval(c, s);
                }
            }
            return v;
        }
    }

    static final class Unary extends Node {
        final String op;
        final Node e;

        Unary(int line, String op, Node e) {
            super(line);
            this.op = op;
            this.e = e;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            if ("typeof".equals(op)) {
                if (e instanceof Name && !s.has(((Name) e).name)
                        && c.engine.builtin(((Name) e).name) == null) {
                    return "undefined";
                }
                Object v = e.eval(c, s);
                return v instanceof List || v instanceof Map || v instanceof ScriptObject
                        && !(v instanceof ScriptFunction) ? "object" : Ops.typeName(v, false);
            }
            Object v = e.eval(c, s);
            if ("!".equals(op)) {
                return Boolean.valueOf(!Ops.truthy(v, c.py));
            }
            if ("-".equals(op)) {
                if (c.py && Ops.isPyInt(v)) {
                    return Long.valueOf(-Ops.toLong(v));
                }
                return Ops.num(-Ops.toDouble(v, c, line));
            }
            if ("+".equals(op)) {
                if (c.py && Ops.isPyInt(v)) {
                    return Long.valueOf(Ops.toLong(v));
                }
                return Ops.num(Ops.toDouble(v, c, line));
            }
            if ("~".equals(op)) {
                if (c.py) {
                    if (!Ops.isPyInt(v)) {
                        throw c.error("TypeError", "bad operand type for unary ~: '"
                                + Ops.typeName(v, true) + "'", line);
                    }
                    return Long.valueOf(~Ops.toLong(v));
                }
                return Ops.num(~Ops.toInt32(Ops.toDouble(v, c, line)));
            }
            if ("void".equals(op)) {
                return null;
            }
            throw c.error("SyntaxError", "unknown operator " + op, line);
        }
    }

    static final class Cond extends Node {
        final Node test;
        final Node yes;
        final Node no;

        Cond(int line, Node test, Node yes, Node no) {
            super(line);
            this.test = test;
            this.yes = yes;
            this.no = no;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            return Ops.truthy(test.eval(c, s), c.py) ? yes.eval(c, s) : no.eval(c, s);
        }
    }

    static final class ArrayLit extends Node {
        final Node[] items;

        ArrayLit(int line, Node[] items) {
            super(line);
            this.items = items;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            c.made(56 + 8L * items.length, line);
            List<Object> l = new ArrayList<Object>(items.length);
            for (Node n : items) {
                if (n instanceof Spread) {
                    l.addAll(Ops.iterate(((Spread) n).e.eval(c, s), c, line, false));
                } else {
                    l.add(n.eval(c, s));
                }
            }
            return l;
        }
    }

    /// `...x` in an array literal or call.
    static final class Spread extends Node {
        final Node e;

        Spread(int line, Node e) {
            super(line);
            this.e = e;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            return e.eval(c, s);
        }
    }

    static final class MapLit extends Node {
        final Node[] keys;
        final Node[] values;

        MapLit(int line, Node[] keys, Node[] values) {
            super(line);
            this.keys = keys;
            this.values = values;
        }

        @Override
        @SuppressWarnings("unchecked")
        Object eval(Ctx c, Scope s) {
            c.made(120 + 72L * keys.length, line);
            Map<Object, Object> m = Ops.newMap();
            for (int i = 0; i < keys.length; i++) {
                if (keys[i] == null) {
                    Object src = values[i].eval(c, s);
                    if (src instanceof Map) {
                        Ops.chargeList(c, line, ((Map<?, ?>) src).size() * 9L);
                        m.putAll((Map<Object, Object>) src);
                    }
                    continue;
                }
                Object k = Ops.key(keys[i].eval(c, s), c.py, c);
                m.put(k, values[i].eval(c, s));
            }
            return m;
        }
    }

    static final class Template extends Node {
        final Node[] parts;
        final String[] specs;
        /// For a format spec with fields of its own, `{x:{width}}`: the spec as a template.
        final Node[] computed;

        Template(int line, Node[] parts, String[] specs, Node[] computed) {
            super(line);
            this.parts = parts;
            this.specs = specs;
            this.computed = computed;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < parts.length; i++) {
                Object v = parts[i].eval(c, s);
                String spec = computed != null && computed[i] != null
                        ? Ops.toStr(computed[i].eval(c, s), c.py, c) : specs == null ? null : specs[i];
                if (spec != null && spec.startsWith("!")) {
                    v = spec.length() > 1 && spec.charAt(1) == 'r' ? Ops.repr(v, c)
                            : Ops.toStr(v, c.py, c);
                    spec = spec.length() > 3 && spec.charAt(2) == ':' ? spec.substring(3) : null;
                }
                if (spec != null) {
                    Ops.append(c, line, sb, Builtins.formatSpec(v, spec, c, line));
                } else {
                    Ops.append(c, line, sb, Ops.toStr(v, c.py, c));
                }
            }
            return sb.toString();
        }
    }

    static final class FuncLit extends Node {
        final String name;
        final String[] params;
        final Node[] defaults;
        final String rest;
        /// How many of `params` a positional argument can fill: Python's parameters written
        /// after `*rest` (or a bare `*`) are keyword-only. -1 means all of them.
        int positional = -1;
        final Node body;
        final boolean expressionBody;
        final boolean arrow;
        /// A function expression with a name, which the function itself can use.
        boolean named;
        /// The names a Python function binds, see [Scope#locals].
        Set<String> locals;

        FuncLit(int line, String name, String[] params, Node[] defaults, String rest,
                Node body, boolean expressionBody, boolean arrow) {
            super(line);
            this.name = name;
            this.params = params;
            this.defaults = defaults;
            this.rest = rest;
            this.body = body;
            this.expressionBody = expressionBody;
            this.arrow = arrow;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            Object self = arrow && !c.py ? s.get("this") : null;
            Object[] fixed = null;
            if (c.py) {
                // Python evaluates defaults once, here, where the function is defined
                fixed = new Object[defaults.length];
                for (int i = 0; i < defaults.length; i++) {
                    fixed[i] = defaults[i] == null ? null : defaults[i].eval(c, s);
                }
            }
            // the function and the variables it keeps
            c.made(300, line);
            Scope where = named ? new Scope(s, false) : s;
            Closure f = new Closure(name, params, positional < 0 ? params.length : positional,
                    defaults, fixed, rest, body, expressionBody, arrow, where, c, self);
            f.locals = locals;
            if (named) {
                where.declare(name, f, false);
                where.self = name;
            }
            return f;
        }
    }

    static final class Call extends Node {
        final Node fn;
        final Node[] args;
        final String[] kwNames;
        final Node[] kwValues;

        Call(int line, Node fn, Node[] args, String[] kwNames, Node[] kwValues) {
            super(line);
            this.fn = fn;
            this.args = args;
            this.kwNames = kwNames;
            this.kwValues = kwValues;
            // `new F(...)` calls F like a plain call: there are no classes or
            // prototypes, so a constructor is a function that returns its object.
        }

        @Override
        Object eval(Ctx c, Scope s) {
            Object self = null;
            Object f;
            // `o.f?.()`: the method still gets its receiver
            Node callee = fn instanceof Opt ? ((Opt) fn).target : fn;
            Member m = callee instanceof Member ? (Member) callee : null;
            Index ix = callee instanceof Index ? (Index) callee : null;
            if (m != null) {
                self = m.target.eval(c, s);
                if (c.shorted) {
                    return null;
                }
                f = Builtins.member(self, m.name, c, line);
                if (f == null && fn instanceof Opt) {
                    c.shorted = true;
                }
            } else if (ix != null) {
                // `o["f"]()` is a method call as `o.f()` is
                self = ix.target.eval(c, s);
                if (c.shorted) {
                    return null;
                }
                f = Ops.getIndex(self, ix.index.eval(c, s), c, line);
                if (f == null && fn instanceof Opt) {
                    c.shorted = true;
                }
            } else {
                f = fn.eval(c, s);
            }
            if (c.shorted) {
                return null;
            }
            List<Object> a = new ArrayList<Object>(args.length);
            for (Node n : args) {
                if (n instanceof Spread) {
                    a.addAll(Ops.iterate(((Spread) n).e.eval(c, s), c, line, false));
                } else {
                    a.add(n.eval(c, s));
                }
            }
            Object[] kv = null;
            if (kwNames != null) {
                kv = new Object[kwValues.length];
                for (int i = 0; i < kv.length; i++) {
                    kv[i] = kwValues[i].eval(c, s);
                }
            }
            return invoke(c, f, self, a.toArray(), kwNames, kv, line, describe());
        }

        private String describe() {
            if (fn instanceof Name) {
                return ((Name) fn).name;
            }
            if (fn instanceof Member) {
                return ((Member) fn).name;
            }
            return "expression";
        }

        static Object invoke(Ctx c, Object f, Object self, Object[] args, String[] kn,
                Object[] kv, int line, String what) {
            if (f instanceof Callable) {
                return ((Callable) f).invoke(c, self, args, kn, kv, line);
            }
            if (f instanceof ScriptFunction) {
                c.step(line);
                for (int i = 0; i < args.length; i++) {
                    args[i] = c.engine.toHost(args[i]);
                }
                try {
                    return c.engine.fromHost(((ScriptFunction) f).call(args));
                } catch (ScriptException e) {
                    throw e;
                } catch (RuntimeException e) {
                    String m = e.getMessage();
                    throw c.error(c.py ? "RuntimeError" : "Error", m == null ? e.toString() : m, //NOPMD PreserveStackTrace - script error replaces it
                            line);
                }
            }
            throw c.py ? c.error("TypeError", "'" + Ops.typeName(f, true)
                    + "' object is not callable", line)
                    : c.error("TypeError", what + " is not a function", line);
        }
    }

    /// `[expr for x in items if test]` and the dict and generator forms.
    static final class Comprehension extends Node {
        final Node key;
        final Node value;
        final Node target;
        final Node items;
        final Node[] tests;

        Comprehension(int line, Node key, Node value, Node target, Node items, Node[] tests) {
            super(line);
            this.key = key;
            this.value = value;
            this.target = target;
            this.items = items;
            this.tests = tests;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            Scope inner = new Scope(s, false);
            List<Object> out = new ArrayList<Object>();
            Map<Object, Object> m = key == null ? null : Ops.newMap();
            for (Object o : Ops.iterate(items.eval(c, inner), c, line, false)) {
                c.step(line);
                Assign.bind(target, o, c, inner, true);
                boolean ok = true;
                for (Node t : tests) {
                    if (!Ops.truthy(t.eval(c, inner), true)) {
                        ok = false;
                        break;
                    }
                }
                if (ok) {
                    if (m != null) {
                        Object k = Ops.key(key.eval(c, inner), true, c);
                        Ops.put(c, line, m, k, value.eval(c, inner));
                    } else {
                        out.add(value.eval(c, inner));
                    }
                }
            }
            return m != null ? (Object) m : out;
        }
    }

    /// Python's `a = b = value`: the value once, then the targets from left to right.
    static final class AssignAll extends Node {
        final Node[] targets;
        final Node value;

        AssignAll(int line, Node[] targets, Node value) {
            super(line);
            this.targets = targets;
            this.value = value;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            Object v = value.eval(c, s);
            for (Node t : targets) {
                Assign.bind(t, v, c, s, false);
            }
            return v;
        }
    }

    static final class Assign extends Node {
        final Node target;
        final String op;
        final Node value;

        Assign(int line, Node target, String op, Node value) {
            super(line);
            this.target = target;
            this.op = op;
            this.value = value;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            if (op == null && (c.py || !(target instanceof Member || target instanceof Index))) {
                // Python evaluates the value before the target
                Object v = value.eval(c, s);
                bind(target, v, c, s, false);
                return v;
            }
            // the target's receiver and key are evaluated once, before the value, and the
            // read and the write go through them
            Object o = null;
            Object k = null;
            Object cur = null;
            if (target instanceof Member) {
                o = ((Member) target).target.eval(c, s);
                if (op != null) {
                    cur = Builtins.member(o, ((Member) target).name, c, line);
                }
            } else if (target instanceof Index) {
                o = ((Index) target).target.eval(c, s);
                k = ((Index) target).index.eval(c, s);
                if (op != null) {
                    cur = Ops.getIndex(o, k, c, line);
                }
            } else {
                cur = target.eval(c, s);
            }
            Object v;
            if (op == null) {
                v = value.eval(c, s);
            } else if ("&&".equals(op) || "||".equals(op) || "??".equals(op)) {
                boolean keep = "??".equals(op) ? cur != null : "&&".equals(op) != Ops.truthy(cur, c.py);
                if (keep) {
                    return cur;
                }
                v = value.eval(c, s);
            } else {
                Object rhs = value.eval(c, s);
                if (c.py && "+".equals(op) && cur instanceof List && rhs instanceof List) {
                    // a list extends in place, so every other reference to it sees the items;
                    // as Python's __iadd__ the result is then still stored, since a host
                    // member read as a copy (a Java array) only changes through the store
                    @SuppressWarnings("unchecked")
                    List<Object> l = (List<Object>) cur;
                    c.limitSize(l.size() + (long) ((List<?>) rhs).size(), line);
                    Ops.chargeList(c, line, ((List<?>) rhs).size());
                    l.addAll((List<?>) rhs);
                    v = l;
                } else if (c.py && "*".equals(op) && cur instanceof List && Ops.isPyInt(rhs)) {
                    @SuppressWarnings("unchecked")
                    List<Object> l = (List<Object>) cur;
                    Ops.repeatInPlace(c, line, l, Ops.toLong(rhs));
                    v = l;
                } else {
                    v = Binary.apply(op, cur, rhs, c, line);
                }
            }
            store(target, o, k, v, c, s);
            return v;
        }

        /// Writes through a target whose receiver `o` and key `k` were already evaluated.
        static void store(Node target, Object o, Object k, Object v, Ctx c, Scope s) {
            if (target instanceof Member) {
                Builtins.setMember(o, ((Member) target).name, v, c, target.line);
            } else if (target instanceof Index) {
                Ops.setIndex(o, k, v, c, target.line);
            } else {
                bind(target, v, c, s, false);
            }
        }

        /// Makes every name a declaration pattern just bound in `s` a constant.
        static void constant(Node target, Scope s) {
            if (target instanceof Name) {
                String n = ((Name) target).name;
                s.declare(n, s.vars.get(n), true);
            } else if (target instanceof ArrayLit) {
                for (Node t : ((ArrayLit) target).items) {
                    constant(t, s);
                }
            }
        }

        static void bind(Node target, Object v, Ctx c, Scope s, boolean local) {
            if (target instanceof Name) {
                String n = ((Name) target).name;
                if (local) {
                    s.declare(n, v, false);
                } else {
                    s.assign(n, v, c.py, target.line);
                }
            } else if (target instanceof Member) {
                Member m = (Member) target;
                Builtins.setMember(m.target.eval(c, s), m.name, v, c, target.line);
            } else if (target instanceof Index) {
                Index ix = (Index) target;
                Ops.setIndex(ix.target.eval(c, s), ix.index.eval(c, s), v, c, target.line);
            } else if (target instanceof ArrayLit) {
                Node[] ts = ((ArrayLit) target).items;
                List<Object> vals = Ops.iterate(v, c, target.line, false);
                int star = -1;
                for (int i = 0; c.py && i < ts.length; i++) {
                    star = ts[i] instanceof Spread ? i : star;
                }
                int after = ts.length - 1 - star;
                if (star >= 0 && vals.size() >= ts.length - 1) {
                    // `a, *b = v`: the starred name takes what the others leave
                    int end = vals.size() - after;
                    List<Object> middle = new ArrayList<Object>(vals.subList(star, end));
                    List<Object> rest = new ArrayList<Object>(vals.subList(0, star));
                    rest.add(middle);
                    rest.addAll(vals.subList(end, vals.size()));
                    vals = rest;
                }
                if (c.py && vals.size() != ts.length) {
                    throw c.error("ValueError", "expected " + ts.length + " values to unpack, got "
                            + vals.size(), target.line);
                }
                for (int i = 0; i < ts.length; i++) {
                    bind(ts[i] instanceof Spread ? ((Spread) ts[i]).e : ts[i], i < vals.size() ? vals.get(i) : null, c, s, local);
                }
            } else {
                throw c.error("SyntaxError", "cannot assign to this expression", target.line);
            }
        }
    }

    static final class Update extends Node {
        final Node target;
        final boolean increment;
        final boolean prefix;

        Update(int line, Node target, boolean increment, boolean prefix) {
            super(line);
            this.target = target;
            this.increment = increment;
            this.prefix = prefix;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            // the receiver and key are evaluated once, for the read and the write
            Object o = null;
            Object k = null;
            Object cur;
            if (target instanceof Member) {
                o = ((Member) target).target.eval(c, s);
                cur = Builtins.member(o, ((Member) target).name, c, line);
            } else if (target instanceof Index) {
                o = ((Index) target).target.eval(c, s);
                k = ((Index) target).index.eval(c, s);
                cur = Ops.getIndex(o, k, c, line);
            } else {
                cur = target.eval(c, s);
            }
            double old = Ops.toDouble(cur, c, line);
            Object nv = Ops.num(increment ? old + 1 : old - 1);
            Assign.store(target, o, k, nv, c, s);
            return prefix ? nv : Ops.num(old);
        }
    }

    // ------------------------------------------------------------------ statements

    static final class ExprStmt extends Node {
        final Node e;

        ExprStmt(int line, Node e) {
            super(line);
            this.e = e;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            return e.eval(c, s);
        }
    }

    /// Tells the debugger that a loop is on its second turn or a later one.
    static void nextTurn(Ctx c, boolean again) {
        if (again && c.debugger != null) {
            c.debugger.turn();
        }
    }

    /// Runs a statement that is not in a block (an unbraced `if` or loop body, a `case`),
    /// stopping in the debugger first as a block's statements do. A block stops at each of
    /// its own statements instead.
    static Object exec(Ctx c, Node n, Scope s) {
        if (c.debugger != null && !(n instanceof Block)) {
            c.debugger.statement(c, n, s);
        }
        return n.eval(c, s);
    }

    static final class Block extends Node {
        final Node[] body;
        final boolean scoped;
        /// For the body of a JavaScript function: the names it declares with `var` anywhere,
        /// which are its own, and undefined, before the declaration runs.
        String[] vars;

        Block(int line, Node[] body, boolean scoped) {
            super(line);
            this.body = body;
            this.scoped = scoped;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            Scope inner = scoped ? new Scope(s, false) : s;
            if (vars != null) {
                Scope fn = s.functionScope();
                for (String v : vars) {
                    // `var console = console || {}` still finds the built-in one
                    if (!fn.vars.containsKey(v) && (fn.parent != null || c.engine.builtin(v) == null)) {
                        fn.declare(v, null, false);
                    }
                }
            }
            for (Node n : body) {
                if (n instanceof Decl && ((Decl) n).hoist) {
                    n.eval(c, inner);
                }
            }
            Object last = null;
            for (Node n : body) {
                if (n instanceof Decl && ((Decl) n).hoist) {
                    continue;
                }
                if (c.debugger != null) {
                    c.debugger.statement(c, n, inner);
                }
                last = n.eval(c, inner);
                if (c.flow != Ctx.NORMAL) {
                    break;
                }
            }
            return last;
        }
    }

    /// `var`, `let`, `const`, a JavaScript function declaration (hoisted) or a Python `def`.
    static final class Decl extends Node {
        final String kind;
        final Node[] targets;
        final Node[] values;
        final boolean hoist;

        Decl(int line, String kind, Node[] targets, Node[] values, boolean hoist) {
            super(line);
            this.kind = kind;
            this.targets = targets;
            this.values = values;
            this.hoist = hoist;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            Scope where = "var".equals(kind) ? s.functionScope() : s;
            for (int i = 0; i < targets.length; i++) {
                Object v = values[i] == null ? null : values[i].eval(c, s);
                if (targets[i] instanceof Name) {
                    String n = ((Name) targets[i]).name;
                    if (c.py) {
                        s.assign(n, v, true, line);
                    } else if ("var".equals(kind) && where.isConst(n)) {
                        // from another block, which the parser's check does not see
                        throw c.error("SyntaxError", "Identifier '" + n
                                + "' has already been declared", line);
                    } else if (values[i] != null || !where.vars.containsKey(n)) {
                        where.declare(n, v, "const".equals(kind));
                    }
                } else {
                    Assign.bind(targets[i], v, c, where, true);
                    if ("const".equals(kind)) {
                        Assign.constant(targets[i], where);
                    }
                }
            }
            return null;
        }
    }

    static final class If extends Node {
        final Node test;
        final Node yes;
        final Node no;

        If(int line, Node test, Node yes, Node no) {
            super(line);
            this.test = test;
            this.yes = yes;
            this.no = no;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            if (Ops.truthy(test.eval(c, s), c.py)) {
                exec(c, yes, s);
            } else if (no != null) {
                exec(c, no, s);
            }
            return null;
        }
    }

    /// `while`, `do while` and the classic `for`.
    static final class Loop extends Node {
        final Node init;
        final Node test;
        final Node update;
        final Node body;
        final boolean testAfter;
        final Node orElse;
        /// Each turn gets its own copy of the variables `let` declares in the loop's head.
        boolean freshTurns;

        Loop(int line, Node init, Node test, Node update, Node body, boolean testAfter,
                Node orElse) {
            super(line);
            this.init = init;
            this.test = test;
            this.update = update;
            this.body = body;
            this.testAfter = testAfter;
            this.orElse = orElse;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            Scope inner = init == null || c.py ? s : new Scope(s, false);
            if (init != null) {
                init.eval(c, inner);
            }
            boolean first = testAfter;
            for (boolean again = false;; again = true) {
                c.step(line);
                if (!first && test != null && !Ops.truthy(test.eval(c, inner), c.py)) {
                    break;
                }
                first = false;
                nextTurn(c, again);
                exec(c, body, inner);
                if (c.flow == Ctx.BREAK) {
                    c.flow = Ctx.NORMAL;
                    return null;
                }
                if (c.flow == Ctx.RETURN) {
                    return null;
                }
                c.flow = Ctx.NORMAL;
                if (freshTurns) {
                    inner = inner.nextTurn();
                }
                if (update != null) {
                    update.eval(c, inner);
                }
            }
            if (orElse != null) {
                orElse.eval(c, s);
            }
            return null;
        }
    }

    /// `for (x of items)`, `for (k in object)` and Python's `for x in items`.
    static final class ForEach extends Node {
        final Node target;
        /// `var`, `let` or `const`, or null when the loop assigns an existing variable.
        final String kind;
        final Node items;
        final Node body;
        final boolean keys;
        final Node orElse;

        ForEach(int line, Node target, String kind, Node items, Node body, boolean keys,
                Node orElse) {
            super(line);
            this.target = target;
            this.kind = kind;
            this.items = items;
            this.body = body;
            this.keys = keys;
            this.orElse = orElse;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            Object src = items.eval(c, s);
            if (src instanceof Range) {
                Range r = (Range) src;
                long n = r.size();
                for (long i = 0; i < n; i++) {
                    if (once(c, s, Long.valueOf(r.get(i)), i > 0)) {
                        return null;
                    }
                }
            } else if (src instanceof List && !keys) {
                // read as the loop goes, because the body may change the list
                List<?> l = (List<?>) src;
                for (int i = 0; i < l.size(); i++) { // NOPMD ForLoopCanBeForeach - an iterator fails when the body changes the list
                    if (once(c, s, l.get(i), i > 0)) {
                        return null;
                    }
                }
            } else {
                boolean again = false;
                for (Object o : Ops.iterate(src, c, line, keys)) {
                    if (once(c, s, o, again)) {
                        return null;
                    }
                    again = true;
                }
            }
            if (orElse != null) {
                orElse.eval(c, s);
            }
            return null;
        }

        /// One iteration; true when the loop ends early.
        private boolean once(Ctx c, Scope s, Object o, boolean again) {
            c.step(line);
            Scope inner = c.py ? s : new Scope(s, false);
            if (kind == null) {
                Assign.bind(target, o, c, inner, false);
            } else if ("var".equals(kind)) {
                // a var outlives the loop, in the enclosing function
                Assign.bind(target, o, c, s.functionScope(), true);
            } else {
                Assign.bind(target, o, c, inner, true);
                if ("const".equals(kind)) {
                    Assign.constant(target, inner);
                }
            }
            nextTurn(c, again);
            exec(c, body, inner);
            if (c.flow == Ctx.BREAK) {
                c.flow = Ctx.NORMAL;
                return true;
            }
            if (c.flow == Ctx.RETURN) {
                return true;
            }
            c.flow = Ctx.NORMAL;
            return false;
        }
    }

    static final class Jump extends Node {
        final int flow;
        final Node value;

        Jump(int line, int flow, Node value) {
            super(line);
            this.flow = flow;
            this.value = value;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            c.ret = value == null ? null : value.eval(c, s);
            c.flow = flow;
            return null;
        }
    }

    static final class Throw extends Node {
        final Node value;

        Throw(int line, Node value) {
            super(line);
            this.value = value;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            Object v = value == null ? s.find("$caught") == null ? null : s.get("$caught")
                    : value.eval(c, s);
            if (value == null && v == null) {
                throw c.error("RuntimeError", "No active exception to reraise", line);
            }
            if (c.py && v instanceof Builtins.ErrorType) {
                v = new ScriptError(((Builtins.ErrorType) v).name, "");
            }
            String m = v instanceof ScriptError ? v.toString() : "Uncaught " + Ops.toStr(v, c.py, c);
            throw new ScriptException(m, line, v);
        }
    }

    static final class Try extends Node {
        final Node body;
        final String[][] types;
        final String[] names;
        final Node[] handlers;
        final Node orElse;
        final Node fin;

        Try(int line, Node body, String[][] types, String[] names, Node[] handlers,
                Node orElse, Node fin) {
            super(line);
            this.body = body;
            this.types = types;
            this.names = names;
            this.handlers = handlers;
            this.orElse = orElse;
            this.fin = fin;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            if (fin == null) {
                guarded(c, s);
                return null;
            }
            // held rather than left to a Java finally, which would throw it again after a
            // script's `finally` that returns, breaks or continues, and so replaces it
            RuntimeException pending = null;
            try {
                guarded(c, s);
            } catch (RuntimeException e) {
                pending = e;
            }
            int flow = c.flow;
            Object ret = c.ret;
            c.flow = Ctx.NORMAL;
            try {
                fin.eval(c, s);
            } catch (RuntimeException e) {
                if (stopped(pending)) {
                    throw pending; //NOPMD PreserveStackTrace - what the finally threw does not undo the stop
                }
                throw e;
            }
            if (c.flow != Ctx.NORMAL && !stopped(pending) && (pending == null || c.steps <= c.maxSteps)) {
                return null;
            }
            c.flow = flow;
            c.ret = ret;
            if (pending != null) {
                throw pending;
            }
            return null;
        }

        /// Whether the debugger ended the script, which no `finally` can take back.
        private static boolean stopped(RuntimeException e) {
            return e instanceof ScriptException && ((ScriptException) e).isStop();
        }

        /// The body with its handlers and `else`, without the `finally`.
        private void guarded(Ctx c, Scope s) {
            int depth = c.depth;
            try {
                body.eval(c, s);
            } catch (ScriptException e) {
                if (e.isStop()) {
                    throw e;
                }
                c.depth = depth;
                // an error is dear to make: Java fills in a stack trace
                c.charge(50, line);
                Object v = e.getValue() == null ? new ScriptError("Error", e.getMessage())
                        : e.getValue();
                for (int i = 0; i < handlers.length; i++) {
                    if (matches(types[i], v)) {
                        Scope h = c.py ? s : new Scope(s, false);
                        if (names[i] != null) {
                            if (c.py) {
                                s.assign(names[i], v, true, line);
                            } else {
                                h.declare(names[i], v, false);
                            }
                        }
                        // put back afterwards: in Python the handler shares its function's
                        // variables, and a `raise` after a nested `except` means this error
                        Object before = h.vars.get("$caught");
                        h.declare("$caught", v, false);
                        try {
                            handlers[i].eval(c, h);
                        } finally {
                            h.declare("$caught", before, false);
                            Scope owner = c.py && names[i] != null ? s.find(names[i]) : null;
                            if (owner != null) {
                                // Python's name for the error ends with the handler
                                owner.vars.remove(names[i]);
                            }
                        }
                        return;
                    }
                }
                throw e;
            }
            if (orElse != null && c.flow == Ctx.NORMAL) {
                orElse.eval(c, s);
            }
        }

        private static boolean matches(String[] t, Object v) {
            if (t == null) {
                return true;
            }
            for (String n : t) {
                if (v instanceof ScriptError ? ((ScriptError) v).isA(n)
                        : "Exception".equals(n) || "BaseException".equals(n)) {
                    return true;
                }
            }
            return false;
        }
    }

    static final class Switch extends Node {
        final Node subject;
        final Node[] cases;
        final Node[][] bodies;

        Switch(int line, Node subject, Node[] cases, Node[][] bodies) {
            super(line);
            this.subject = subject;
            this.cases = cases;
            this.bodies = bodies;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            Object v = subject.eval(c, s);
            Scope inner = new Scope(s, false);
            int start = -1;
            for (int i = 0; i < cases.length && start < 0; i++) {
                if (cases[i] != null && Ops.equal(v, cases[i].eval(c, inner), true, c, line)) {
                    start = i;
                }
            }
            for (int i = 0; i < cases.length && start < 0; i++) {
                if (cases[i] == null) {
                    start = i;
                }
            }
            if (start < 0) {
                return null;
            }
            for (int i = start; i < bodies.length; i++) {
                for (Node n : bodies[i]) {
                    exec(c, n, inner);
                    if (c.flow != Ctx.NORMAL) {
                        if (c.flow == Ctx.BREAK) {
                            c.flow = Ctx.NORMAL;
                        }
                        return null;
                    }
                }
            }
            return null;
        }
    }

    /// Python's `global` and `nonlocal`.
    static final class Outer extends Node {
        final boolean global;
        final String[] names;

        Outer(int line, boolean global, String[] names) {
            super(line);
            this.global = global;
            this.names = names;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            for (String n : names) {
                if (global) {
                    s.functionScope().markGlobal(n);
                } else {
                    s.functionScope().markOuter(n);
                }
            }
            return null;
        }
    }

    /// Python's `import math` / `from math import sqrt`.
    static final class Import extends Node {
        final String module;
        final String alias;
        final String[] names;
        final String[] aliases;

        Import(int line, String module, String alias, String[] names, String[] aliases) {
            super(line);
            this.module = module;
            this.alias = alias;
            this.names = names;
            this.aliases = aliases;
        }

        @Override
        Object eval(Ctx c, Scope s) {
            Object m = c.engine.module(module);
            if (m == null) {
                throw c.error("ModuleNotFoundError", "No module named '" + module + "'", line);
            }
            if (names == null) {
                s.assign(alias == null ? module : alias, m, true, line);
                return null;
            }
            for (int i = 0; i < names.length; i++) {
                Object v = Builtins.member(m, names[i], c, line);
                s.assign(aliases[i] == null ? names[i] : aliases[i], v, true, line);
            }
            return null;
        }
    }

    static final class Delete extends Node {
        final Node target;

        Delete(int line, Node target) {
            super(line);
            this.target = target;
        }

        @Override
        @SuppressWarnings("unchecked")
        Object eval(Ctx c, Scope s) {
            if (target instanceof Slice) {
                Slice p = (Slice) target;
                Builtins.deleteSlice(p.target.eval(c, s), p.lo == null ? null : p.lo.eval(c, s),
                        p.hi == null ? null : p.hi.eval(c, s),
                        p.step == null ? null : p.step.eval(c, s), c, line);
            } else if (target instanceof Index) {
                Index ix = (Index) target;
                Object o = ix.target.eval(c, s);
                Object k = ix.index.eval(c, s);
                if (o instanceof Map) {
                    Object key = Ops.key(k, c.py, c);
                    if (c.py && !((Map<?, ?>) o).containsKey(key)) {
                        throw c.error("KeyError", Ops.repr(k, c), line);
                    }
                    ((Map<?, ?>) o).remove(key);
                } else if (o instanceof List) {
                    List<Object> l = (List<Object>) o;
                    int i = Ops.index(k, l.size(), c, line, c.py);
                    if (!c.py) {
                        // JavaScript leaves a hole, which reads as undefined; the array
                        // keeps its length
                        if (i >= 0 && i < l.size()) {
                            l.set(i, null);
                        }
                        return Boolean.TRUE;
                    }
                    if (i < 0 || i >= l.size()) {
                        throw c.error("IndexError", "list index out of range", line);
                    }
                    c.scan(l.size(), line);
                    l.remove(i);
                } else if (c.py) {
                    throw c.error("TypeError", "'" + Ops.typeName(o, true)
                            + "' object doesn't support item deletion", line);
                }
            } else if (target instanceof Member) {
                Member m = (Member) target;
                Object o = m.target.eval(c, s);
                if (o instanceof Map) {
                    ((Map<?, ?>) o).remove(m.name);
                }
            } else if (target instanceof Name) {
                String n = ((Name) target).name;
                Scope f = s.find(n);
                if (!c.py) {
                    // JavaScript deletes properties; a variable stays
                    return Boolean.valueOf(f == null);
                }
                if (f != null && !f.vars.containsKey(n)) {
                    throw Name.unbound(c, f, s, n, line);
                }
                if (f == null) {
                    throw c.error("NameError", "name '" + n + "' is not defined", line);
                }
                f.vars.remove(n);
            }
            return Boolean.TRUE;
        }
    }
}
