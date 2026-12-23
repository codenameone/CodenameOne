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
package com.codename1.tools.uimodel;

/// A line the branch changed that explains one or more differences: a stylesheet rule, or
/// a line of source or of a resource bundle.
final class Cause {
    static final String CSS = "css";
    static final String SOURCE = "source";

    final String type;
    /// Relative to the project root, with forward slashes.
    final String file;
    /// The line now, or where the line was when `removed`.
    final int line;
    final boolean removed;
    /// The rule's selector and the properties changed in it, or the line's text.
    final String what;

    Cause(String type, String file, int line, boolean removed, String what) {
        this.type = type;
        this.file = file;
        this.line = line;
        this.removed = removed;
        this.what = what;
    }

    String id() {
        return Hash.shortHash(type + "|" + file + "|" + line + "|" + removed + "|" + what);
    }

    String describe() {
        return file + ":" + line + (removed ? " (removed)" : "") + "  " + what;
    }
}
