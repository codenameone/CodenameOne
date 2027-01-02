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

/// A function written in the script, with the scope it was created in.
final class Closure extends Callable {
    final String name;
    final String[] params;
    /// How many leading `params` take positional arguments; the rest are keyword-only.
    final int positional;
    final Node[] defaults;
    /// Python's default values, evaluated when the function was defined; null in
    /// JavaScript, which evaluates `defaults` at each call.
    final Object[] fixedDefaults;
    final String rest;
    final Node body;
    final boolean expressionBody;
    final boolean arrow;
    final Scope scope;
    final Ctx ctx;
    final Object boundThis;
    /// The names a Python function binds, see [Scope#locals].
    java.util.Set<String> locals;

    Closure(String name, String[] params, int positional, Node[] defaults, Object[] fixedDefaults, String rest,
            Node body, boolean expressionBody, boolean arrow, Scope scope, Ctx ctx,
            Object boundThis) {
        this.name = name;
        this.params = params;
        this.positional = positional;
        this.defaults = defaults;
        this.fixedDefaults = fixedDefaults;
        this.rest = rest;
        this.body = body;
        this.expressionBody = expressionBody;
        this.arrow = arrow;
        this.scope = scope;
        this.ctx = ctx;
        this.boundThis = boundThis;
    }

    @Override
    Ctx home() {
        return ctx;
    }

    @Override
    Object invoke(Ctx c, Object self, Object[] args, String[] kwNames, Object[] kwValues,
            int line) {
        c.step(line);
        // refused before the depth or the debugger's frames change, so a script that
        // catches the error carries on with both as they were
        if (c.depth >= c.maxDepth) {
            throw c.error(c.py ? "RecursionError" : "RangeError",
                    "Maximum call depth " + c.maxDepth + " exceeded", line);
        }
        if (c.py && kwNames != null) {
            checkKeywords(c, args, kwNames, line);
        }
        c.depth++;
        ScriptDebugger dbg = c.debugger;
        if (dbg != null) {
            dbg.enter(name, line);
        }
        try {
            Scope s = new Scope(scope, true);
            s.locals = locals;
            if (!c.py) {
                s.declare("this", arrow ? boundThis : self, false);
            }
            for (int i = 0; i < params.length; i++) {
                Object v;
                Object kv = Callable.kw(kwNames, kwValues, params[i]);
                if (i < positional && i < args.length) {
                    v = args[i];
                } else if (kv != null || kwNames != null && has(kwNames, params[i])) {
                    v = kv;
                } else if (defaults[i] != null) {
                    v = fixedDefaults != null ? fixedDefaults[i] : defaults[i].eval(c, s);
                } else if (c.py) {
                    throw c.error("TypeError", (name == null ? "<lambda>" : name)
                            + "() missing argument '" + params[i] + "'", line);
                } else {
                    v = null;
                }
                s.declare(params[i], v, false);
            }
            if (rest != null) {
                java.util.List<Object> r = new java.util.ArrayList<Object>();
                for (int i = positional; i < args.length; i++) {
                    r.add(args[i]);
                }
                s.declare(rest, r, false);
            } else if (c.py && args.length > positional) {
                throw c.error("TypeError", (name == null ? "<lambda>" : name) + "() takes "
                        + positional + " positional arguments but " + args.length + " were given",
                        line);
            }
            if (expressionBody) {
                return body.eval(c, s);
            }
            body.eval(c, s);
            Object r = null;
            if (c.flow == Ctx.RETURN) {
                r = c.ret;
            }
            c.flow = Ctx.NORMAL;
            c.ret = null;
            return r;
        } finally {
            c.depth--;
            if (dbg != null) {
                dbg.exit();
            }
        }
    }

    /// Python's checks on keyword arguments: each names a parameter, once, that no
    /// positional argument has already filled.
    private void checkKeywords(Ctx c, Object[] args, String[] kwNames, int line) {
        String fn = (name == null ? "<lambda>" : name) + "()";
        for (int k = 0; k < kwNames.length; k++) {
            String kw = kwNames[k];
            int p = -1;
            for (int i = 0; i < params.length; i++) {
                if (params[i].equals(kw)) {
                    p = i;
                }
            }
            if (p < 0) {
                throw c.error("TypeError", fn + " got an unexpected keyword argument '" + kw + "'", line);
            }
            // only a parameter a positional argument can fill collides with one
            if (p < positional && p < args.length) {
                throw c.error("TypeError", fn + " got multiple values for argument '" + kw + "'", line);
            }
            // cn1-rule: NotCharged - a name given twice is refused, so there are never more of them than
            // parameters
            for (int j = 0; j < k; j++) {
                if (kw.equals(kwNames[j])) {
                    throw c.error("TypeError", fn + " got multiple values for keyword argument '"
                            + kw + "'", line);
                }
            }
        }
    }

    private static boolean has(String[] a, String n) {
        for (String s : a) {
            if (n.equals(s)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public String toString() {
        return "function " + (name == null ? "" : name);
    }
}
