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

/// A function scripts can call: a host function the application registers, or a script
/// function handed back to Java.
///
/// Arguments and results are script values: `null`, `Boolean`, `Double` (JavaScript
/// numbers and Python floats), `Long` (Python integers), `String`, `java.util.List`,
/// `java.util.Map`, `ScriptFunction` and `ScriptObject`.
public interface ScriptFunction {
    /// Calls the function.
    ///
    /// #### Parameters
    ///
    /// - `args`: the arguments, never null
    ///
    /// #### Returns
    ///
    /// the result, or null
    Object call(Object[] args);
}
