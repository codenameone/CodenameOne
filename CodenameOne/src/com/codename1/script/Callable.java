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

/// A function the interpreter calls with the receiver and keyword arguments, which plain
/// `ScriptFunction`s do not get.
abstract class Callable implements ScriptFunction {
    /// Calls with everything.
    ///
    /// - `self`: the receiver of a method call, or null
    ///
    /// - `kwNames`: keyword argument names, or null
    ///
    /// - `kwValues`: their values
    abstract Object invoke(Ctx c, Object self, Object[] args, String[] kwNames,
            Object[] kwValues, int line);

    /// The engine context that runs calls coming from Java.
    abstract Ctx home();

    /// A call from Java goes through the engine's run boundary: on its own it gets a fresh
    /// budget, and from inside a run (a host function calling back) it keeps that run's.
    @Override
    public Object call(Object[] args) {
        ScriptEngine engine = home().engine;
        Object[] a = new Object[args == null ? 0 : args.length];
        for (int i = 0; i < a.length; i++) {
            a[i] = engine.fromHost(args[i]);
        }
        return engine.run(null, this, a, null);
    }

    static Object kw(String[] names, Object[] values, String name) {
        if (names != null) {
            for (int i = 0; i < names.length; i++) {
                if (name.equals(names[i])) {
                    return values[i];
                }
            }
        }
        return null;
    }
}
