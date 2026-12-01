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
package com.codename1.codevisualizer;

/// One stop of the drill-down: a view kind and what it shows. `kind` is one of
/// `overview`, `packages`, `package`, `type`, `method`, `flow`, `source`, `diff` and
/// `search`; `arg` is the module, package, type, method id, path or search text.
/// For `source`, `line` and `endLine` are the 1-based lines to bring into view.
final class Place {
    final String kind;
    final String arg;
    /// Shown in the trail; a screen may rename its place once it knows a better name.
    String title;
    final int line;
    final int endLine;

    Place(String kind, String arg, String title) {
        this(kind, arg, title, 0, 0);
    }

    Place(String kind, String arg, String title, int line, int endLine) {
        this.kind = kind;
        this.arg = arg == null ? "" : arg;
        this.title = title;
        this.line = line;
        this.endLine = endLine;
    }

    /// A stable textual form, `kind:arg[@line-endLine]`, used by the MCP state.
    String key() {
        return kind + ":" + arg + (line > 0 ? "@" + line + "-" + endLine : "");
    }
}
