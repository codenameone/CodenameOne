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

/// An error value: what `new Error("x")`, `ValueError("x")` and the runtime's own errors
/// create. Scripts read `name` and `message`; Python's `str(e)` is the message.
final class ScriptError implements ScriptObject {
    final String type;
    final String message;
    final int line;
    final int column;

    ScriptError(String type, String message) {
        this(type, message, 0, 0);
    }

    ScriptError(String type, String message, int line, int column) {
        this.type = type;
        this.message = message == null ? "" : message;
        this.line = line;
        this.column = column;
    }

    @Override
    public Object getMember(String n) {
        if ("name".equals(n)) {
            return type;
        }
        if ("message".equals(n)) {
            return message;
        }
        if (line > 0 && ("lineno".equals(n) || "lineNumber".equals(n))) {
            return Long.valueOf(line);
        }
        if (column > 0 && ("offset".equals(n) || "columnNumber".equals(n))) {
            return Long.valueOf(column);
        }
        if ("args".equals(n)) {
            java.util.List<Object> l = new java.util.ArrayList<Object>();
            l.add(message);
            return l;
        }
        return null;
    }

    @Override
    public boolean setMember(String n, Object v) {
        return false;
    }

    /// True when a Python `except` naming `t` catches this error.
    boolean isA(String t) {
        if ("Exception".equals(t) || "BaseException".equals(t) || "Error".equals(t)
                || t.equals(type)) {
            return true;
        }
        if ("LookupError".equals(t)) {
            return "KeyError".equals(type) || "IndexError".equals(type);
        }
        if ("ArithmeticError".equals(t)) {
            return "ZeroDivisionError".equals(type) || "OverflowError".equals(type);
        }
        if ("RuntimeError".equals(t)) {
            return "RecursionError".equals(type) || "NotImplementedError".equals(type);
        }
        return "NameError".equals(t) && "UnboundLocalError".equals(type);
    }

    @Override
    public String toString() {
        return message.length() == 0 ? type : type + ": " + message;
    }
}
