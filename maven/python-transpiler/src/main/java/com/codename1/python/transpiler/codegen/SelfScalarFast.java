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
package com.codename1.python.transpiler.codegen;

import com.codename1.python.transpiler.ast.Node.Assign;
import com.codename1.python.transpiler.ast.Node.Attribute;
import com.codename1.python.transpiler.ast.Node.AugAssign;
import com.codename1.python.transpiler.ast.Node.BinOp;
import com.codename1.python.transpiler.ast.Node.BoolOp;
import com.codename1.python.transpiler.ast.Node.Call;
import com.codename1.python.transpiler.ast.Node.Compare;
import com.codename1.python.transpiler.ast.Node.Constant;
import com.codename1.python.transpiler.ast.Node.Expr;
import com.codename1.python.transpiler.ast.Node.ExprStmt;
import com.codename1.python.transpiler.ast.Node.If;
import com.codename1.python.transpiler.ast.Node.Name;
import com.codename1.python.transpiler.ast.Node.Pass;
import com.codename1.python.transpiler.ast.Node.Return;
import com.codename1.python.transpiler.ast.Node.Stmt;
import com.codename1.python.transpiler.ast.Node.UnaryOp;

import java.math.BigInteger;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// A fast twin of a typed method that only does int arithmetic on `self`'s
/// int fields and its own int and bool locals: Bounce's `Ball.bounce`.
///
/// The typed method holds each int field as a pair (`t_x`, `b_x`) and tests
/// the object half at every read and store, because any statement may have
/// left a big int there; those tests were most of Bounce's time. The twin
/// tests every object half once, on entry, copies the longs into Java
/// locals, computes on those and writes them back where it returns. Nothing
/// before that write-back has an effect, so whatever it cannot finish on
/// longs (an overflow, a field holding a big int, `abs` of the smallest
/// long, falling off the end of a bool method) answers -1 and the typed
/// method runs from the start, exactly as it would have. The body calls
/// nothing, so no Python code runs while the twin holds the fields.
final class SelfScalarFast {
    /// What the twin needs from the method's emitter.
    interface Ctx {
        /// Whether `attr` is an int field of self's class held as a plain
        /// typed pair: no guard, no frozen stores, never absent.
        boolean plainIntField(String attr);

        /// Whether `n` names the builtin, not a rebinding of it.
        boolean builtin(String n);

        /// The local's inferred kind: 'l' for an int, 'z' for a bool, 0 for
        /// anything else.
        char localKind(String n);
    }

    private final Ctx ctx;
    private final String self;
    private final String selfName;
    private final Map<String, String> fields = new LinkedHashMap<String, String>();
    private final Map<String, String> locals = new LinkedHashMap<String, String>();
    private final StringBuilder body = new StringBuilder(); //NOPMD AvoidStringBufferField - the generator's output
    private int tmp;

    /// The body is not of the twin's shape.
    private static final class Fail extends Exception {
        private static final long serialVersionUID = 1L;

        Fail() {
            super();
        }

        /// Control flow, not an error: no stack trace. A method rather than the
        /// four-argument constructor, which the device's class library lacks;
        /// on the JVM it overrides `Throwable.fillInStackTrace`, on a device
        /// it is never called.
        public Throwable fillInStackTrace() { //NOPMD MissingOverride - the device's Throwable has no such method to override
            return this;
        }
    }

    private SelfScalarFast(Ctx ctx, String selfName, String self) {
        this.ctx = ctx;
        this.selfName = selfName;
        this.self = self;
    }

    /// The twin's source, a static method `name(selfType self)` answering 1
    /// or 0 for a bool method (0 for one returning None) and -1 to run the
    /// typed method instead; or null when the body is not of that shape.
    static String emit(Ctx ctx, String name, String selfType, String selfName, String self, List<Stmt> stmts,
            boolean returnsBool) {
        SelfScalarFast s = new SelfScalarFast(ctx, selfName, self);
        try {
            boolean ends = s.block(stmts, 2, returnsBool);
            if (s.fields.isEmpty()) {
                // Nothing to hold in locals: the typed method is as fast.
                return null;
            }
            StringBuilder o = new StringBuilder();
            o.append("    static int ").append(name).append('(').append(selfType).append(' ').append(self)
                    .append(") {\n        if (");
            boolean first = true;
            for (String f : s.fields.keySet()) {
                o.append(first ? "" : " || ").append(self).append(".b_").append(f).append(" != null");
                first = false;
            }
            o.append(") {\n            return -1;\n        }\n");
            for (Map.Entry<String, String> f : s.fields.entrySet()) {
                o.append("        long ").append(f.getValue()).append(" = ").append(self).append(".t_")
                        .append(f.getKey()).append(";\n");
            }
            for (String l : s.locals.values()) {
                boolean isLong = l.startsWith("ql_");
                o.append("        ").append(isLong ? "long " : "boolean ").append(l)
                        .append(isLong ? " = 0L;\n" : " = false;\n");
            }
            o.append(s.body);
            if (!ends) {
                if (returnsBool) {
                    // Falls off the end: None, which the typed method answers.
                    o.append("        return -1;\n");
                } else {
                    s.writeBack(o, 2);
                    o.append("        return 0;\n");
                }
            }
            o.append("    }\n");
            return o.toString();
        } catch (Fail f) {
            return null;
        }
    }

    private static final java.util.regex.Pattern TWIN_LOCAL = java.util.regex.Pattern.compile("\\b(q[fltz]\\w*)");
    private static final java.util.regex.Pattern TWIN_RETURN = java.util.regex.Pattern.compile("return ([^;]+);");

    /// A twin [#emit] wrote, as statements of a caller: the body in a block
    /// labelled `label` over `recv` (a plain local) for `self`, every local
    /// renamed with `suffix`, and each `return v` an assignment of `v` to
    /// `res` (an int the caller declares) that leaves the block. The twin
    /// calls nothing and stores only where it returns, so it means the same
    /// in place as in its own frame.
    static String inlineAt(String twin, String self, String recv, String res, String label, String suffix) {
        int open = twin.indexOf("{\n");
        int close = twin.lastIndexOf("    }\n");
        String b = twin.substring(open + 2, close);
        b = TWIN_LOCAL.matcher(b).replaceAll("$1" + java.util.regex.Matcher.quoteReplacement(suffix));
        b = b.replaceAll("\\b" + java.util.regex.Pattern.quote(self) + "\\b",
                java.util.regex.Matcher.quoteReplacement(recv));
        b = TWIN_RETURN.matcher(b).replaceAll(java.util.regex.Matcher.quoteReplacement("{ " + res + " = ")
                + "$1" + java.util.regex.Matcher.quoteReplacement("; break " + label + "; }"));
        return label + ": {\n" + b + "}\n";
    }

    private static void indent(StringBuilder b, int ind) {
        for (int i = 0; i < ind; i++) {
            b.append("    ");
        }
    }

    private void writeBack(StringBuilder b, int ind) {
        for (Map.Entry<String, String> f : fields.entrySet()) {
            indent(b, ind);
            b.append(self).append(".t_").append(f.getKey()).append(" = ").append(f.getValue()).append(";\n");
        }
    }

    /// Emits `stmts`; true when every path through them returns.
    private boolean block(List<Stmt> stmts, int ind, boolean returnsBool) throws Fail {
        for (Stmt s : stmts) {
            if (stmt(s, ind, returnsBool)) {
                // Python allows code after a return; javac does not.
                return true;
            }
        }
        return false;
    }

    private boolean stmt(Stmt s, int ind, boolean returnsBool) throws Fail {
        if (s instanceof Pass) {
            return false;
        }
        if (s instanceof ExprStmt) {
            Expr v = ((ExprStmt) s).value;
            if (v instanceof Constant && ((Constant) v).kind == Constant.Kind.STR) {
                return false;
            }
            throw new Fail();
        }
        if (s instanceof Assign) {
            Assign a = (Assign) s;
            if (a.targets.size() != 1) {
                throw new Fail();
            }
            Expr t = a.targets.get(0);
            char k = t instanceof Name ? ctx.localKind(((Name) t).id) : 'l';
            String v = expr(a.value, k, ind);
            String target = target(t);
            indent(body, ind);
            body.append(target).append(" = ").append(v).append(";\n");
            return false;
        }
        if (s instanceof AugAssign) {
            AugAssign a = (AugAssign) s;
            if (a.target instanceof Name && ctx.localKind(((Name) a.target).id) != 'l') {
                throw new Fail();
            }
            String target = target(a.target);
            String v = arith(a.op, target, expr(a.value, 'l', ind), ind);
            indent(body, ind);
            body.append(target).append(" = ").append(v).append(";\n");
            return false;
        }
        if (s instanceof If) {
            If f = (If) s;
            String c = expr(f.test, 'z', ind);
            indent(body, ind);
            body.append("if (").append(c).append(") {\n");
            boolean a = block(f.body, ind + 1, returnsBool);
            indent(body, ind);
            if (f.orelse.isEmpty()) {
                body.append("}\n");
                return false;
            }
            body.append("} else {\n");
            boolean b = block(f.orelse, ind + 1, returnsBool);
            indent(body, ind);
            body.append("}\n");
            return a && b;
        }
        if (s instanceof Return) {
            return ret(((Return) s).value, ind, returnsBool);
        }
        throw new Fail();
    }

    private boolean ret(Expr v, int ind, boolean returnsBool) throws Fail {
        if (returnsBool) {
            if (v == null) {
                throw new Fail();
            }
            String r = expr(v, 'z', ind);
            String t = "qt" + (tmp++);
            indent(body, ind);
            body.append("boolean ").append(t).append(" = ").append(r).append(";\n");
            writeBack(body, ind);
            indent(body, ind);
            body.append("return ").append(t).append(" ? 1 : 0;\n");
            return true;
        }
        if (v != null && !(v instanceof Constant && ((Constant) v).kind == Constant.Kind.NONE)) {
            throw new Fail();
        }
        writeBack(body, ind);
        indent(body, ind);
        body.append("return 0;\n");
        return true;
    }

    /// The Java name a store to `t` writes.
    private String target(Expr t) throws Fail {
        if (t instanceof Name) {
            return local(((Name) t).id);
        }
        return field(t);
    }

    private String local(String n) throws Fail {
        if (n.equals(selfName)) {
            throw new Fail();
        }
        String j = locals.get(n);
        if (j != null) {
            return j;
        }
        char k = ctx.localKind(n);
        if (k != 'l' && k != 'z') {
            throw new Fail();
        }
        j = (k == 'l' ? "ql_" : "qz_") + Emitter.mangle(n);
        locals.put(n, j);
        return j;
    }

    private String field(Expr t) throws Fail {
        if (!(t instanceof Attribute) || !(((Attribute) t).value instanceof Name)
                || !selfName.equals(((Name) ((Attribute) t).value).id)) {
            throw new Fail();
        }
        String attr = ((Attribute) t).attr;
        if (!ctx.plainIntField(attr)) {
            throw new Fail();
        }
        String m = Emitter.mangle(attr);
        String j = fields.get(m);
        if (j == null) {
            j = "qf" + fields.size();
            fields.put(m, j);
        }
        return j;
    }

    /// A fresh long holding `v`.
    private String hold(String v, int ind) {
        String t = "qt" + (tmp++);
        indent(body, ind);
        body.append("long ").append(t).append(" = ").append(v).append(";\n");
        return t;
    }

    private String arith(String op, String a, String b, int ind) throws Fail {
        String x = hold(a, ind);
        String y = hold(b, ind);
        String r;
        switch (op) {
            case "+":
                r = hold(x + " + " + y, ind);
                indent(body, ind);
                body.append("if (((").append(x).append(" ^ ").append(r).append(") & (").append(y).append(" ^ ")
                        .append(r).append(")) < 0) {\n");
                break;
            case "-":
                r = hold(x + " - " + y, ind);
                indent(body, ind);
                body.append("if (((").append(x).append(" ^ ").append(y).append(") & (").append(x).append(" ^ ")
                        .append(r).append(")) < 0) {\n");
                break;
            case "*":
                r = hold(x + " * " + y, ind);
                indent(body, ind);
                // -1 is tested before dividing: MIN_VALUE / -1 traps (SIGFPE)
                // on x86-64, where ParparVM's division is C's.
                body.append("if (").append(x).append(" == -1L ? ").append(y).append(" == Long.MIN_VALUE : ")
                        .append(x).append(" != 0L && ").append(r).append(" / ").append(x).append(" != ")
                        .append(y).append(") {\n");
                break;
            default:
                throw new Fail();
        }
        bail(ind);
        return r;
    }

    private void bail(int ind) {
        indent(body, ind + 1);
        body.append("return -1;\n");
        indent(body, ind);
        body.append("}\n");
    }

    /// `e` as Java of kind `k` ('l' long, 'z' boolean); checks that may
    /// leave go into the body first. Every operand is free of effects, so
    /// hoisting the check of one Python would not evaluate only hands the
    /// call to the typed method, which then decides as Python does.
    private String expr(Expr e, char k, int ind) throws Fail {
        if (kind(e) != k) {
            throw new Fail();
        }
        if (e instanceof Constant) {
            Constant c = (Constant) e;
            if (c.kind == Constant.Kind.TRUE || c.kind == Constant.Kind.FALSE) {
                return c.kind == Constant.Kind.TRUE ? "true" : "false";
            }
            String l = lit(c.text);
            return l.startsWith("Long") ? l : l + "L";
        }
        if (e instanceof Name) {
            return local(((Name) e).id);
        }
        if (e instanceof Attribute) {
            return field(e);
        }
        if (e instanceof BinOp) {
            BinOp b = (BinOp) e;
            String l = expr(b.left, 'l', ind);
            return arith(b.op, l, expr(b.right, 'l', ind), ind);
        }
        if (e instanceof UnaryOp) {
            UnaryOp u = (UnaryOp) e;
            if ("not".equals(u.op)) {
                return "!(" + expr(u.operand, 'z', ind) + ")";
            }
            String x = hold(expr(u.operand, 'l', ind), ind);
            if ("+".equals(u.op)) {
                return x;
            }
            // `0L - x`, not `-x`: ParparVM lowers LNEG to operand-stack code
            // (a load, then `SP[-1].data.l *= -1`) where LSUB stays a register
            // expression.
            return negated(x, "(0L - " + x + ")", ind);
        }
        if (e instanceof Call) {
            String x = hold(expr(((Call) e).args.get(0), 'l', ind), ind);
            return negated(x, "Math.abs(" + x + ")", ind);
        }
        if (e instanceof Compare) {
            Compare c = (Compare) e;
            String l = expr(c.left, 'l', ind);
            return "(" + l + " " + c.ops.get(0) + " " + expr(c.comparators.get(0), 'l', ind) + ")";
        }
        BoolOp b = (BoolOp) e;
        StringBuilder r = new StringBuilder("(");
        for (int i = 0; i < b.values.size(); i++) {
            r.append(i == 0 ? "" : b.isAnd ? " && " : " || ").append(expr(b.values.get(i), 'z', ind));
        }
        return r.append(')').toString();
    }

    /// `v`, which negates `x`: the smallest long has no negation in a long.
    private String negated(String x, String v, int ind) {
        indent(body, ind);
        body.append("if (").append(x).append(" == Long.MIN_VALUE) {\n");
        bail(ind);
        return v;
    }

    /// The kind of `e` ('l', 'z'); a Fail for anything else.
    private char kind(Expr e) throws Fail {
        if (e instanceof Constant) {
            Constant c = (Constant) e;
            if (c.kind == Constant.Kind.TRUE || c.kind == Constant.Kind.FALSE) {
                return 'z';
            }
            if (c.kind == Constant.Kind.INT) {
                lit(c.text);
                return 'l';
            }
            throw new Fail();
        }
        if (e instanceof Name) {
            String n = ((Name) e).id;
            char k = n.equals(selfName) ? 0 : ctx.localKind(n);
            if (k != 'l' && k != 'z') {
                throw new Fail();
            }
            return k;
        }
        if (e instanceof Attribute) {
            field(e);
            return 'l';
        }
        if (e instanceof BinOp) {
            String op = ((BinOp) e).op;
            if (!"+".equals(op) && !"-".equals(op) && !"*".equals(op)) {
                throw new Fail();
            }
            return 'l';
        }
        if (e instanceof UnaryOp) {
            String op = ((UnaryOp) e).op;
            if ("not".equals(op)) {
                return 'z';
            }
            if ("-".equals(op) || "+".equals(op)) {
                return 'l';
            }
            throw new Fail();
        }
        if (e instanceof Call) {
            Call c = (Call) e;
            if (c.func instanceof Name && "abs".equals(((Name) c.func).id) && c.args.size() == 1
                    && c.keywords.isEmpty() && ctx.builtin("abs")) {
                return 'l';
            }
            throw new Fail();
        }
        if (e instanceof Compare) {
            Compare c = (Compare) e;
            String op = c.ops.size() == 1 ? c.ops.get(0) : "";
            if ("<".equals(op) || "<=".equals(op) || ">".equals(op) || ">=".equals(op) || "==".equals(op)
                    || "!=".equals(op)) {
                return 'z';
            }
            throw new Fail();
        }
        if (e instanceof BoolOp) {
            return 'z';
        }
        throw new Fail();
    }

    /// An int literal as Java source, when it fits a long.
    private static String lit(String text) throws Fail {
        String t = text.replace("_", "");
        int radix = 10;
        if (t.length() > 2 && t.charAt(0) == '0') {
            char p = t.charAt(1);
            if (p == 'x' || p == 'X') {
                radix = 16;
            } else if (p == 'o' || p == 'O') {
                radix = 8;
            } else if (p == 'b' || p == 'B') {
                radix = 2;
            }
            if (radix != 10) {
                t = t.substring(2);
            }
        }
        BigInteger v;
        try {
            v = new BigInteger(t, radix);
        } catch (NumberFormatException ex) {
            throw new Fail(); //NOPMD PreserveStackTrace - a literal javac cannot hold is only "not this shape"
        }
        if (v.bitLength() > 63) {
            throw new Fail();
        }
        return Long.toString(v.longValue());
    }
}
