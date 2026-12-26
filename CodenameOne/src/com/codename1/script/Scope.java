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
    final Map<String, Object> vars = new HashMap<String, Object>();
    private Set<String> consts;
    private Set<String> outer;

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
        for (Scope s = this; s != null; s = s.parent) {
            if (s.vars.containsKey(name)) {
                return s;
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

    /// Marks a Python `global` or `nonlocal` name: assignments go to the scope that has it.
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
            if (fn.outer != null && fn.outer.contains(name)) {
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
        target.vars.put(name, value);
    }
}
