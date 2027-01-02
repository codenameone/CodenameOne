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

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/// Variables of one function body, block or the global scope.
final class Scope {
    final Scope parent;
    final boolean function;
    /// The name of the function expression this scope was made for. Assigning to it does
    /// nothing, as in JavaScript outside strict mode.
    String self;
    final Map<String, Object> vars = new HashMap<String, Object>();
    /// The names a Python function binds anywhere in its body. They are its own from the
    /// start, so reading one before it has a value is an error, not a look further out.
    Set<String> locals;
    private Set<String> consts;
    private Set<String> outer;
    private Set<String> globals;

    Scope(Scope parent, boolean function) {
        this.parent = parent;
        this.function = function;
    }

    Scope global() {
        Scope s = this;
        while (s.parent != null) {
            s = s.parent;
        }
        return s;
    }

    Scope functionScope() {
        Scope s = this;
        while (!s.function && s.parent != null) {
            s = s.parent;
        }
        return s;
    }

    Scope find(String name) {
        // cn1-rule: NotCharged - scopes nest as deep as the functions in the source, which a run cannot add to
        for (Scope s = this; s != null; s = s.parent) {
            if (s.vars.containsKey(name) || s.locals != null && s.locals.contains(name)) {
                return s;
            }
            if (s.globals != null && s.globals.contains(name)) {
                // Python's `global` passes over every function in between
                Scope g = global();
                return g.vars.containsKey(name) ? g : null;
            }
        }
        return null;
    }

    boolean has(String name) {
        return find(name) != null;
    }

    Object get(String name) {
        Scope s = find(name);
        return s == null ? null : s.vars.get(name);
    }

    void declare(String name, Object value, boolean constant) {
        vars.put(name, value);
        if (constant) {
            if (consts == null) {
                consts = new HashSet<String>();
            }
            consts.add(name);
        } else if (consts != null) {
            consts.remove(name);
        }
    }

    boolean isConst(String name) {
        return consts != null && consts.contains(name);
    }

    /// A copy of this scope for the next turn of a `for (let ...)` loop, so a function made in
    /// one turn keeps that turn's variables.
    Scope nextTurn() {
        Scope n = new Scope(parent, function);
        n.vars.putAll(vars);
        return n;
    }

    /// Marks a Python `global` name: it is the module's, whatever functions lie between.
    void markGlobal(String name) {
        if (globals == null) {
            globals = new HashSet<String>();
        }
        globals.add(name);
    }

    /// Marks a Python `nonlocal` name: assignments go to the enclosing scope that has it.
    void markOuter(String name) {
        if (outer == null) {
            outer = new HashSet<String>();
        }
        outer.add(name);
    }

    /// Assigns a variable the way the dialect does: JavaScript updates the nearest scope
    /// that has it, else the global one; Python binds a local of the current function
    /// unless the name was marked `global` or `nonlocal`.
    void assign(String name, Object value, boolean py, int line) {
        Scope target;
        if (py) {
            Scope fn = functionScope();
            if (fn.globals != null && fn.globals.contains(name)) {
                target = global();
            } else if (fn.outer != null && fn.outer.contains(name)) {
                Scope s = fn.parent == null ? null : fn.parent.find(name);
                target = s == null ? global() : s;
            } else {
                target = fn;
            }
        } else {
            Scope s = find(name);
            target = s == null ? global() : s;
        }
        if (target.consts != null && target.consts.contains(name)) {
            throw new ScriptException("Assignment to constant " + name, line,
                    new ScriptError("TypeError", "Assignment to constant " + name));
        }
        if (name.equals(target.self)) {
            return;
        }
        target.vars.put(name, value);
    }
}
