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
/// `overview`, `packages`, `package`, `type`, `method`, `flow`, `source`, `diff`,
/// `screens` and `search`; `arg` is the module, package, type, method id, path, screen or
/// search text.
/// For `source`, `line` and `endLine` are the 1-based lines to bring into view.
final class Place {
    final String kind;
    final String arg;
    /// Shown in the trail; a screen may rename its place once it knows a better name.
    String title;
    final int line;
    final int endLine;
    /// For a `file`, the commit to show its changes since, or null for the base of the code.
    final String since;
    /// Whether `line` is of the file as it was then, and is not in it now.
    final boolean removed;

    Place(String kind, String arg, String title) {
        this(kind, arg, title, 0, 0);
    }

    Place(String kind, String arg, String title, int line, int endLine) {
        this(kind, arg, title, line, endLine, null, false);
    }

    /// The line of a file behind a change on a screen, which was compared with the commit `since`.
    static Place cause(String path, int line, boolean removed, String since) {
        return new Place("file", path, Data.fileName(path), line, line, since, removed);
    }

    private Place(String kind, String arg, String title, int line, int endLine, String since, boolean removed) {
        this.since = since;
        this.removed = removed;
        this.kind = kind;
        this.arg = arg == null ? "" : arg;
        this.title = title;
        this.line = line;
        this.endLine = endLine;
    }

    /// Whether this is where `o` is, whatever either is called.
    boolean isSame(Place o) {
        return o != null && kind.equals(o.kind) && arg.equals(o.arg) && line == o.line && removed == o.removed
                && (since == null ? o.since == null : since.equals(o.since));
    }

    /// What to ask the model for the changes to a file, since a commit or, for null, the base.
    static String fileDiff(String path, String since) {
        return since == null ? "filediff " + path : "filediffsince " + since + " " + path;
    }

    /// A stable textual form, `kind:arg[@line-endLine]`, used by the MCP state.
    String key() {
        return kind + ":" + arg + (line > 0 ? "@" + line + "-" + endLine : "");
    }
}
