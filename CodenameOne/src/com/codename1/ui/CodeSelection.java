/*
 * Copyright (c) 2008, 2010, Oracle and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Oracle designates this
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
 * Please contact Oracle, 500 Oracle Parkway, Redwood Shores
 * CA 94065 USA or visit www.oracle.com if you need additional information or
 * have any questions.
 */
package com.codename1.ui;

/// The selection of a `CodeEditor`, as `CodeEditor#getSelection(com.codename1.util.SuccessCallback)`
/// reports it: two character offsets and the text between them. With nothing selected both
/// offsets are the caret's and the text is empty.
public final class CodeSelection {
    private final int start;
    private final int end;
    private final String text;

    /// A selection.
    ///
    /// #### Parameters
    ///
    /// - `start`: the offset the selection starts at
    ///
    /// - `end`: the offset just past the selection
    ///
    /// - `text`: the selected text
    public CodeSelection(int start, int end, String text) {
        this.start = start;
        this.end = end;
        this.text = text == null ? "" : text;
    }

    /// Reads the `start:end:text` form an editor backend answers with; anything else is an
    /// empty selection at the start, which is what a backend that cannot report one gives.
    static CodeSelection parse(String value) {
        if (value != null) {
            int a = value.indexOf(':');
            int b = a < 0 ? -1 : value.indexOf(':', a + 1);
            if (b > 0) {
                try {
                    int s = Integer.parseInt(value.substring(0, a).trim());
                    int e = Integer.parseInt(value.substring(a + 1, b).trim());
                    return new CodeSelection(s, Math.max(s, e), value.substring(b + 1));
                } catch (NumberFormatException err) {
                    return new CodeSelection(0, 0, "");
                }
            }
        }
        return new CodeSelection(0, 0, "");
    }

    /// The offset the selection starts at.
    ///
    /// #### Returns
    ///
    /// the start offset
    public int getStart() {
        return start;
    }

    /// The offset just past the selection.
    ///
    /// #### Returns
    ///
    /// the end offset
    public int getEnd() {
        return end;
    }

    /// The selected text, empty when nothing is selected.
    ///
    /// #### Returns
    ///
    /// the text
    public String getText() {
        return text;
    }

    /// True when nothing is selected.
    ///
    /// #### Returns
    ///
    /// whether the selection is empty
    public boolean isEmpty() {
        return start == end;
    }
}
