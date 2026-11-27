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

/// A script failed: a syntax error, a runtime error, an uncaught `throw` or `raise`, or a
/// limit on steps or call depth.
public class ScriptException extends RuntimeException {
    private final int line;
    private final transient Object value;

    /// An error.
    ///
    /// #### Parameters
    ///
    /// - `message`: what went wrong
    ///
    /// - `line`: the 1-based source line, or 0 when unknown
    ///
    /// - `value`: the value the script threw, or null
    public ScriptException(String message, int line, Object value) {
        super(line > 0 ? message + " (line " + line + ")" : message);
        this.line = line;
        this.value = value;
    }

    /// The 1-based source line, or 0 when unknown.
    ///
    /// #### Returns
    ///
    /// the line
    public int getLine() {
        return line;
    }

    /// The value the script threw: an error object for errors the runtime raises, or
    /// whatever a `throw` statement threw.
    ///
    /// #### Returns
    ///
    /// the value, or null
    public Object getValue() {
        return value;
    }
}
