/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 *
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
package com.codename1.python.transpiler.ast;

import java.util.ArrayList;
import java.util.List;

/// The Python abstract syntax tree, close to CPython's `ast` module.
///
/// Nodes are plain mutable holders; the parser builds them, the scope pass
/// annotates them, and the emitter walks them.
public abstract class Node {
    public int line;
    /// A construct a lowering found the build cannot compile in a closed
    /// world (a class made at run time, a parser whose destination is
    /// computed): the strict-mode message, reported against `line`.
    public String refusal;
    public int col;

    public <T extends Node> T at(int l, int c) {
        this.line = l;
        this.col = c;
        @SuppressWarnings("unchecked")
        T self = (T) this;
        return self;
    }

    /// Appends this node's children to `out`: every field holding a node or a
    /// list (of nodes, or of other lists), in declaration order, nulls left out.
    /// The analyses that walk the whole tree use this instead of reflection,
    /// because the transpiler also runs on a device (Codename One Instant),
    /// where ParparVM has no `getDeclaredFields`. `NodeChildrenTest` holds
    /// each override to the fields the JVM reports, so a new field cannot be
    /// silently skipped.
    public abstract void children(List<Object> out);

    /// Appends every field that decides what this node means -- the children,
    /// and the primitive, string and enum fields, nulls included, in
    /// declaration order -- but not its position (`line`, `col`). Two nodes
    /// with equal structures are the same code; `ConstArgSpecialize` keys on
    /// it. Generated beside `children`, and held to the JVM's fields by the
    /// same test.
    public abstract void structure(List<Object> out);

    /// The children of `o`, which may be a node, a list, or anything else
    /// (which has none).
    public static List<Object> childrenOf(Object o) {
        List<Object> out = new ArrayList<Object>();
        if (o instanceof Node) {
            ((Node) o).children(out);
        } else if (o instanceof List) {
            out.addAll((List<?>) o);
        }
        return out;
    }

    protected static void add(List<Object> out, Object child) {
        if (child != null) {
            out.add(child);
        }
    }

    // =====================================================================
    // Expressions
    // =====================================================================

    public abstract static class Expr extends Node { //NOPMD AbstractClassWithoutAnyMethod - a category of node, never instantiated itself
    }

    public static final class Name extends Expr {
        public final String id;

        public Name(String id) {
            this.id = id;
        }

        @Override
        public void children(List<Object> out) {
            // no child nodes
        }

        @Override
        public void structure(List<Object> out) {
            out.add(id);
            out.add(refusal);
        }
    }

    /// `None`, `True`, `False`, `...`, numbers, str and bytes.
    public static final class Constant extends Expr {
        public enum Kind { NONE, TRUE, FALSE, ELLIPSIS, INT, FLOAT, STR, BYTES }

        public final Kind kind;
        /// Source text for numbers, decoded text for strings.
        public final String text;

        public Constant(Kind kind, String text) {
            this.kind = kind;
            this.text = text;
        }

        @Override
        public void children(List<Object> out) {
            // no child nodes
        }

        @Override
        public void structure(List<Object> out) {
            out.add(kind);
            out.add(text);
            out.add(refusal);
        }
    }

    /// An f-string: literal pieces and replacement fields, in order.
    public static final class JoinedStr extends Expr {
        public final List<Expr> parts = new ArrayList<Expr>();

        @Override
        public void children(List<Object> out) {
            add(out, parts);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(parts);
            out.add(refusal);
        }
    }

    /// One `{value!conv:spec}` field of an f-string. `spec` is itself a
    /// JoinedStr (it may hold nested fields) or null.
    public static final class FormattedValue extends Expr {
        public final Expr value;
        public final char conversion;
        public final JoinedStr spec;

        public FormattedValue(Expr value, char conversion, JoinedStr spec) {
            this.value = value;
            this.conversion = conversion;
            this.spec = spec;
        }

        @Override
        public void children(List<Object> out) {
            add(out, value);
            add(out, spec);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(value);
            out.add(conversion);
            out.add(spec);
            out.add(refusal);
        }
    }

    public static final class Attribute extends Expr {
        public final Expr value;
        /// Not final: codegen.ConstArgSpecialize points a call at a clone.
        public String attr;

        public Attribute(Expr value, String attr) {
            this.value = value;
            this.attr = attr;
        }

        @Override
        public void children(List<Object> out) {
            add(out, value);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(value);
            out.add(attr);
            out.add(refusal);
        }
    }

    public static final class Subscript extends Expr {
        public final Expr value;
        public final Expr index;

        public Subscript(Expr value, Expr index) {
            this.value = value;
            this.index = index;
        }

        @Override
        public void children(List<Object> out) {
            add(out, value);
            add(out, index);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(value);
            out.add(index);
            out.add(refusal);
        }
    }

    public static final class Slice extends Expr {
        public final Expr lower;
        public final Expr upper;
        public final Expr step;

        public Slice(Expr lower, Expr upper, Expr step) {
            this.lower = lower;
            this.upper = upper;
            this.step = step;
        }

        @Override
        public void children(List<Object> out) {
            add(out, lower);
            add(out, upper);
            add(out, step);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(lower);
            out.add(upper);
            out.add(step);
            out.add(refusal);
        }
    }

    public static final class Starred extends Expr {
        public final Expr value;

        public Starred(Expr value) {
            this.value = value;
        }

        @Override
        public void children(List<Object> out) {
            add(out, value);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(value);
            out.add(refusal);
        }
    }

    public static final class BinOp extends Expr {
        public final Expr left;
        public final String op;
        public final Expr right;

        public BinOp(Expr left, String op, Expr right) {
            this.left = left;
            this.op = op;
            this.right = right;
        }

        @Override
        public void children(List<Object> out) {
            add(out, left);
            add(out, right);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(left);
            out.add(op);
            out.add(right);
            out.add(refusal);
        }
    }

    public static final class UnaryOp extends Expr {
        public final String op;
        public final Expr operand;

        public UnaryOp(String op, Expr operand) {
            this.op = op;
            this.operand = operand;
        }

        @Override
        public void children(List<Object> out) {
            add(out, operand);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(op);
            out.add(operand);
            out.add(refusal);
        }
    }

    /// `a and b and c` / `a or b`.
    public static final class BoolOp extends Expr {
        public final boolean isAnd;
        public final List<Expr> values;

        public BoolOp(boolean isAnd, List<Expr> values) {
            this.isAnd = isAnd;
            this.values = values;
        }

        @Override
        public void children(List<Object> out) {
            add(out, values);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(isAnd);
            out.add(values);
            out.add(refusal);
        }
    }

    /// `a < b <= c`: `ops.size() == comparators.size()`.
    public static final class Compare extends Expr {
        public final Expr left;
        public final List<String> ops = new ArrayList<String>();
        public final List<Expr> comparators = new ArrayList<Expr>();

        public Compare(Expr left) {
            this.left = left;
        }

        @Override
        public void children(List<Object> out) {
            add(out, left);
            add(out, ops);
            add(out, comparators);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(left);
            out.add(ops);
            out.add(comparators);
            out.add(refusal);
        }
    }

    public static final class IfExp extends Expr {
        public final Expr test;
        public final Expr body;
        public final Expr orelse;

        public IfExp(Expr test, Expr body, Expr orelse) {
            this.test = test;
            this.body = body;
            this.orelse = orelse;
        }

        @Override
        public void children(List<Object> out) {
            add(out, test);
            add(out, body);
            add(out, orelse);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(test);
            out.add(body);
            out.add(orelse);
            out.add(refusal);
        }
    }

    /// `target := value`.
    public static final class NamedExpr extends Expr {
        public final Name target;
        public final Expr value;

        public NamedExpr(Name target, Expr value) {
            this.target = target;
            this.value = value;
        }

        @Override
        public void children(List<Object> out) {
            add(out, target);
            add(out, value);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(target);
            out.add(value);
            out.add(refusal);
        }
    }

    public static final class Keyword extends Node {
        /// null for `**mapping`.
        public final String arg;
        public final Expr value;

        public Keyword(String arg, Expr value) {
            this.arg = arg;
            this.value = value;
        }

        @Override
        public void children(List<Object> out) {
            add(out, value);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(arg);
            out.add(value);
            out.add(refusal);
        }
    }

    public static final class Call extends Expr {
        public final Expr func;
        /// May contain Starred for `*seq`.
        public final List<Expr> args = new ArrayList<Expr>();
        public final List<Keyword> keywords = new ArrayList<Keyword>();

        public Call(Expr func) {
            this.func = func;
        }

        @Override
        public void children(List<Object> out) {
            add(out, func);
            add(out, args);
            add(out, keywords);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(func);
            out.add(args);
            out.add(keywords);
            out.add(refusal);
        }
    }

    public static final class ListExpr extends Expr {
        public final List<Expr> elts;

        public ListExpr(List<Expr> elts) {
            this.elts = elts;
        }

        @Override
        public void children(List<Object> out) {
            add(out, elts);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(elts);
            out.add(refusal);
        }
    }

    public static final class TupleExpr extends Expr {
        public final List<Expr> elts;

        public TupleExpr(List<Expr> elts) {
            this.elts = elts;
        }

        @Override
        public void children(List<Object> out) {
            add(out, elts);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(elts);
            out.add(refusal);
        }
    }

    public static final class SetExpr extends Expr {
        public final List<Expr> elts;
        /// The right side of `in` with only constants in it: CPython folds it
        /// to a frozenset constant, and so does the emitter (one per module,
        /// never a set per test).
        public boolean frozenConstant;

        public SetExpr(List<Expr> elts) {
            this.elts = elts;
        }

        @Override
        public void children(List<Object> out) {
            add(out, elts);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(elts);
            out.add(frozenConstant);
            out.add(refusal);
        }
    }

    /// `{k: v, **m}`: a null key marks `**value`.
    public static final class DictExpr extends Expr {
        public final List<Expr> keys = new ArrayList<Expr>();
        public final List<Expr> values = new ArrayList<Expr>();

        @Override
        public void children(List<Object> out) {
            add(out, keys);
            add(out, values);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(keys);
            out.add(values);
            out.add(refusal);
        }
    }

    public static final class Comprehension extends Node {
        public final Expr target;
        public final Expr iter;
        public final List<Expr> ifs = new ArrayList<Expr>();
        public final boolean isAsync;

        public Comprehension(Expr target, Expr iter, boolean isAsync) {
            this.target = target;
            this.iter = iter;
            this.isAsync = isAsync;
        }

        @Override
        public void children(List<Object> out) {
            add(out, target);
            add(out, iter);
            add(out, ifs);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(target);
            out.add(iter);
            out.add(ifs);
            out.add(isAsync);
            out.add(refusal);
        }
    }

    /// List, set and dict comprehensions and generator expressions.
    public static final class Comp extends Expr {
        public enum Kind { LIST, SET, DICT, GENERATOR }

        public final Kind kind;
        public final Expr elt;
        /// The value for dict comprehensions.
        public final Expr value;
        public final List<Comprehension> generators = new ArrayList<Comprehension>();
        public Scope scope;

        public Comp(Kind kind, Expr elt, Expr value) {
            this.kind = kind;
            this.elt = elt;
            this.value = value;
        }

        @Override
        public void children(List<Object> out) {
            add(out, elt);
            add(out, value);
            add(out, generators);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(kind);
            out.add(elt);
            out.add(value);
            out.add(generators);
            out.add(refusal);
        }
    }

    public static final class Lambda extends Expr {
        public final Arguments args;
        public final Expr body;
        public Scope scope;

        public Lambda(Arguments args, Expr body) {
            this.args = args;
            this.body = body;
        }

        @Override
        public void children(List<Object> out) {
            add(out, args);
            add(out, body);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(args);
            out.add(body);
            out.add(refusal);
        }
    }

    public static final class Await extends Expr {
        public final Expr value;

        public Await(Expr value) {
            this.value = value;
        }

        @Override
        public void children(List<Object> out) {
            add(out, value);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(value);
            out.add(refusal);
        }
    }

    public static final class Yield extends Expr {
        public final Expr value;
        public final boolean from;

        public Yield(Expr value, boolean from) {
            this.value = value;
            this.from = from;
        }

        @Override
        public void children(List<Object> out) {
            add(out, value);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(value);
            out.add(from);
            out.add(refusal);
        }
    }

    // =====================================================================
    // Function signatures
    // =====================================================================

    public static final class Arg extends Node {
        public final String name;
        public final Expr annotation;

        public Arg(String name, Expr annotation) {
            this.name = name;
            this.annotation = annotation;
        }

        @Override
        public void children(List<Object> out) {
            add(out, annotation);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(name);
            out.add(annotation);
            out.add(refusal);
        }
    }

    public static final class Arguments extends Node {
        /// Positional-only followed by positional-or-keyword.
        public final List<Arg> positional = new ArrayList<Arg>();
        public int positionalOnly;
        /// Defaults for the last `defaults.size()` positional parameters.
        public final List<Expr> defaults = new ArrayList<Expr>();
        public Arg vararg;
        public final List<Arg> kwonly = new ArrayList<Arg>();
        /// Parallel to kwonly; null where required.
        public final List<Expr> kwDefaults = new ArrayList<Expr>();
        public Arg kwarg;

        /// Every parameter name in binding order.
        public List<String> names() {
            List<String> r = new ArrayList<String>();
            for (Arg a : positional) {
                r.add(a.name);
            }
            if (vararg != null) {
                r.add(vararg.name);
            }
            for (Arg a : kwonly) {
                r.add(a.name);
            }
            if (kwarg != null) {
                r.add(kwarg.name);
            }
            return r;
        }

        @Override
        public void children(List<Object> out) {
            add(out, positional);
            add(out, defaults);
            add(out, vararg);
            add(out, kwonly);
            add(out, kwDefaults);
            add(out, kwarg);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(positional);
            out.add(positionalOnly);
            out.add(defaults);
            out.add(vararg);
            out.add(kwonly);
            out.add(kwDefaults);
            out.add(kwarg);
            out.add(refusal);
        }
    }

    // =====================================================================
    // Statements
    // =====================================================================

    public abstract static class Stmt extends Node { //NOPMD AbstractClassWithoutAnyMethod - a category of node, never instantiated itself
    }

    public static final class ExprStmt extends Stmt {
        public final Expr value;

        public ExprStmt(Expr value) {
            this.value = value;
        }

        @Override
        public void children(List<Object> out) {
            add(out, value);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(value);
            out.add(refusal);
        }
    }

    /// `a = b = value`.
    public static final class Assign extends Stmt {
        public final List<Expr> targets;
        public final Expr value;

        public Assign(List<Expr> targets, Expr value) {
            this.targets = targets;
            this.value = value;
        }

        @Override
        public void children(List<Object> out) {
            add(out, targets);
            add(out, value);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(targets);
            out.add(value);
            out.add(refusal);
        }
    }

    public static final class AugAssign extends Stmt {
        public final Expr target;
        public final String op;
        public final Expr value;

        public AugAssign(Expr target, String op, Expr value) {
            this.target = target;
            this.op = op;
            this.value = value;
        }

        @Override
        public void children(List<Object> out) {
            add(out, target);
            add(out, value);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(target);
            out.add(op);
            out.add(value);
            out.add(refusal);
        }
    }

    public static final class AnnAssign extends Stmt {
        public final Expr target;
        public final Expr annotation;
        public final Expr value;

        public AnnAssign(Expr target, Expr annotation, Expr value) {
            this.target = target;
            this.annotation = annotation;
            this.value = value;
        }

        @Override
        public void children(List<Object> out) {
            add(out, target);
            add(out, annotation);
            add(out, value);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(target);
            out.add(annotation);
            out.add(value);
            out.add(refusal);
        }
    }

    public static final class Return extends Stmt {
        public final Expr value;

        public Return(Expr value) {
            this.value = value;
        }

        @Override
        public void children(List<Object> out) {
            add(out, value);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(value);
            out.add(refusal);
        }
    }

    public static final class Delete extends Stmt {
        public final List<Expr> targets;

        public Delete(List<Expr> targets) {
            this.targets = targets;
        }

        @Override
        public void children(List<Object> out) {
            add(out, targets);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(targets);
            out.add(refusal);
        }
    }

    public static final class Pass extends Stmt {

        @Override
        public void children(List<Object> out) {
            // no child nodes
        }

        @Override
        public void structure(List<Object> out) {
            out.add(refusal);
        }
    }

    public static final class Break extends Stmt {

        @Override
        public void children(List<Object> out) {
            // no child nodes
        }

        @Override
        public void structure(List<Object> out) {
            out.add(refusal);
        }
    }

    public static final class Continue extends Stmt {

        @Override
        public void children(List<Object> out) {
            // no child nodes
        }

        @Override
        public void structure(List<Object> out) {
            out.add(refusal);
        }
    }

    public static final class Raise extends Stmt {
        public final Expr exc;
        public final Expr cause;

        public Raise(Expr exc, Expr cause) {
            this.exc = exc;
            this.cause = cause;
        }

        @Override
        public void children(List<Object> out) {
            add(out, exc);
            add(out, cause);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(exc);
            out.add(cause);
            out.add(refusal);
        }
    }

    public static final class Global extends Stmt {
        public final List<String> names;
        public final boolean nonlocal;

        public Global(List<String> names, boolean nonlocal) {
            this.names = names;
            this.nonlocal = nonlocal;
        }

        @Override
        public void children(List<Object> out) {
            add(out, names);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(names);
            out.add(nonlocal);
            out.add(refusal);
        }
    }

    public static final class Assert extends Stmt {
        public final Expr test;
        public final Expr msg;

        public Assert(Expr test, Expr msg) {
            this.test = test;
            this.msg = msg;
        }

        @Override
        public void children(List<Object> out) {
            add(out, test);
            add(out, msg);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(test);
            out.add(msg);
            out.add(refusal);
        }
    }

    public static final class Alias extends Node {
        public final String name;
        public final String asname;

        public Alias(String name, String asname) {
            this.name = name;
            this.asname = asname;
        }

        @Override
        public void children(List<Object> out) {
            // no child nodes
        }

        @Override
        public void structure(List<Object> out) {
            out.add(name);
            out.add(asname);
            out.add(refusal);
        }
    }

    public static final class Import extends Stmt {
        public final List<Alias> names;

        public Import(List<Alias> names) {
            this.names = names;
        }

        @Override
        public void children(List<Object> out) {
            add(out, names);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(names);
            out.add(refusal);
        }
    }

    public static final class ImportFrom extends Stmt {
        public final String module;
        public final int level;
        /// A single "*" alias for `from m import *`.
        public final List<Alias> names;

        public ImportFrom(String module, int level, List<Alias> names) {
            this.module = module;
            this.level = level;
            this.names = names;
        }

        @Override
        public void children(List<Object> out) {
            add(out, names);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(module);
            out.add(level);
            out.add(names);
            out.add(refusal);
        }
    }

    public static final class If extends Stmt {
        public final Expr test;
        public final List<Stmt> body;
        public final List<Stmt> orelse;

        public If(Expr test, List<Stmt> body, List<Stmt> orelse) {
            this.test = test;
            this.body = body;
            this.orelse = orelse;
        }

        @Override
        public void children(List<Object> out) {
            add(out, test);
            add(out, body);
            add(out, orelse);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(test);
            out.add(body);
            out.add(orelse);
            out.add(refusal);
        }
    }

    public static final class While extends Stmt {
        public final Expr test;
        public final List<Stmt> body;
        public final List<Stmt> orelse;

        public While(Expr test, List<Stmt> body, List<Stmt> orelse) {
            this.test = test;
            this.body = body;
            this.orelse = orelse;
        }

        @Override
        public void children(List<Object> out) {
            add(out, test);
            add(out, body);
            add(out, orelse);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(test);
            out.add(body);
            out.add(orelse);
            out.add(refusal);
        }
    }

    public static final class For extends Stmt {
        public final Expr target;
        public final Expr iter;
        public final List<Stmt> body;
        public final List<Stmt> orelse;
        public final boolean isAsync;

        public For(Expr target, Expr iter, List<Stmt> body, List<Stmt> orelse, boolean isAsync) {
            this.target = target;
            this.iter = iter;
            this.body = body;
            this.orelse = orelse;
            this.isAsync = isAsync;
        }

        @Override
        public void children(List<Object> out) {
            add(out, target);
            add(out, iter);
            add(out, body);
            add(out, orelse);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(target);
            out.add(iter);
            out.add(body);
            out.add(orelse);
            out.add(isAsync);
            out.add(refusal);
        }
    }

    public static final class WithItem extends Node {
        public final Expr context;
        public final Expr vars;

        public WithItem(Expr context, Expr vars) {
            this.context = context;
            this.vars = vars;
        }

        @Override
        public void children(List<Object> out) {
            add(out, context);
            add(out, vars);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(context);
            out.add(vars);
            out.add(refusal);
        }
    }

    public static final class With extends Stmt {
        public final List<WithItem> items;
        public final List<Stmt> body;
        public final boolean isAsync;

        public With(List<WithItem> items, List<Stmt> body, boolean isAsync) {
            this.items = items;
            this.body = body;
            this.isAsync = isAsync;
        }

        @Override
        public void children(List<Object> out) {
            add(out, items);
            add(out, body);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(items);
            out.add(body);
            out.add(isAsync);
            out.add(refusal);
        }
    }

    public static final class ExceptHandler extends Node {
        public final Expr type;
        public final String name;
        public final List<Stmt> body;

        public ExceptHandler(Expr type, String name, List<Stmt> body) {
            this.type = type;
            this.name = name;
            this.body = body;
        }

        @Override
        public void children(List<Object> out) {
            add(out, type);
            add(out, body);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(type);
            out.add(name);
            out.add(body);
            out.add(refusal);
        }
    }

    public static final class Try extends Stmt {
        public final List<Stmt> body;
        public final List<ExceptHandler> handlers;
        public final List<Stmt> orelse;
        public final List<Stmt> finalbody;
        public final boolean star;

        public Try(List<Stmt> body, List<ExceptHandler> handlers, List<Stmt> orelse, List<Stmt> finalbody,
                boolean star) {
            this.body = body;
            this.handlers = handlers;
            this.orelse = orelse;
            this.finalbody = finalbody;
            this.star = star;
        }

        @Override
        public void children(List<Object> out) {
            add(out, body);
            add(out, handlers);
            add(out, orelse);
            add(out, finalbody);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(body);
            out.add(handlers);
            out.add(orelse);
            out.add(finalbody);
            out.add(star);
            out.add(refusal);
        }
    }

    public static final class FunctionDef extends Stmt {
        public final String name;
        public final Arguments args;
        public final List<Stmt> body;
        public final List<Expr> decorators;
        public final Expr returns;
        public final boolean isAsync;
        public Scope scope;
        /// The `__init__` codegen.DataclassInit wrote: its stores are the
        /// constructor's, not a store a frozen class must refuse.
        public boolean dataclassInit;

        public FunctionDef(String name, Arguments args, List<Stmt> body, List<Expr> decorators, Expr returns,
                boolean isAsync) {
            this.name = name;
            this.args = args;
            this.body = body;
            this.decorators = decorators;
            this.returns = returns;
            this.isAsync = isAsync;
        }

        @Override
        public void children(List<Object> out) {
            add(out, args);
            add(out, body);
            add(out, decorators);
            add(out, returns);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(name);
            out.add(args);
            out.add(body);
            out.add(decorators);
            out.add(returns);
            out.add(isAsync);
            out.add(dataclassInit);
            out.add(refusal);
        }
    }

    public static final class ClassDef extends Stmt {
        public final String name;
        public final List<Expr> bases;
        public final List<Keyword> keywords;
        public final List<Stmt> body;
        public final List<Expr> decorators;
        public Scope scope;
        /// Its one decorator is `@dataclass`, whose `__init__` the class
        /// now defines (codegen.DataclassInit): the decorator hands back
        /// the class itself, with methods added.
        public boolean dataclass;
        /// A frozen one of those: its stores go through the `__setattr__`
        /// the decorator adds.
        public boolean dataclassFrozen;
        /// Its field names, in order.
        public final List<String> dataclassFields = new ArrayList<String>();

        public ClassDef(String name, List<Expr> bases, List<Keyword> keywords, List<Stmt> body,
                List<Expr> decorators) {
            this.name = name;
            this.bases = bases;
            this.keywords = keywords;
            this.body = body;
            this.decorators = decorators;
        }

        @Override
        public void children(List<Object> out) {
            add(out, bases);
            add(out, keywords);
            add(out, body);
            add(out, decorators);
            add(out, dataclassFields);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(name);
            out.add(bases);
            out.add(keywords);
            out.add(body);
            out.add(decorators);
            out.add(dataclass);
            out.add(dataclassFrozen);
            out.add(dataclassFields);
            out.add(refusal);
        }
    }

    /// `match subject:` with its cases.
    public static final class Match extends Stmt {
        public final Expr subject;
        public final List<MatchCase> cases;

        public Match(Expr subject, List<MatchCase> cases) {
            this.subject = subject;
            this.cases = cases;
        }

        @Override
        public void children(List<Object> out) {
            add(out, subject);
            add(out, cases);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(subject);
            out.add(cases);
            out.add(refusal);
        }
    }

    public static final class MatchCase extends Node {
        public final Pattern pattern;
        public final Expr guard;
        public final List<Stmt> body;

        public MatchCase(Pattern pattern, Expr guard, List<Stmt> body) {
            this.pattern = pattern;
            this.guard = guard;
            this.body = body;
        }

        @Override
        public void children(List<Object> out) {
            add(out, pattern);
            add(out, guard);
            add(out, body);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(pattern);
            out.add(guard);
            out.add(body);
            out.add(refusal);
        }
    }

    /// A `match` pattern.
    public static final class Pattern extends Node {
        public enum Kind { VALUE, SINGLETON, CAPTURE, WILDCARD, SEQUENCE, STAR, MAPPING, CLASS, OR, AS }

        public final Kind kind;
        /// VALUE/SINGLETON: the value; CLASS: the class expression.
        public Expr value;
        /// CAPTURE/STAR/AS/MAPPING-rest: the bound name (null for `_`).
        public String name;
        /// SEQUENCE/OR/CLASS-positional/MAPPING-values/AS-inner.
        public final List<Pattern> patterns = new ArrayList<Pattern>();
        /// MAPPING keys.
        public final List<Expr> keys = new ArrayList<Expr>();
        /// CLASS keyword attribute names, parallel to `kwdPatterns`.
        public final List<String> kwdAttrs = new ArrayList<String>();
        public final List<Pattern> kwdPatterns = new ArrayList<Pattern>();

        public Pattern(Kind kind) {
            this.kind = kind;
        }

        @Override
        public void children(List<Object> out) {
            add(out, value);
            add(out, patterns);
            add(out, keys);
            add(out, kwdAttrs);
            add(out, kwdPatterns);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(kind);
            out.add(value);
            out.add(name);
            out.add(patterns);
            out.add(keys);
            out.add(kwdAttrs);
            out.add(kwdPatterns);
            out.add(refusal);
        }
    }

    /// `type Name[T] = value`.
    public static final class TypeAlias extends Stmt {
        public final String name;
        public final Expr value;

        public TypeAlias(String name, Expr value) {
            this.name = name;
            this.value = value;
        }

        @Override
        public void children(List<Object> out) {
            add(out, value);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(name);
            out.add(value);
            out.add(refusal);
        }
    }

    public static final class Module extends Node {
        public final List<Stmt> body;

        public Module(List<Stmt> body) {
            this.body = body;
        }

        @Override
        public void children(List<Object> out) {
            add(out, body);
        }

        @Override
        public void structure(List<Object> out) {
            out.add(body);
            out.add(refusal);
        }
    }
}
