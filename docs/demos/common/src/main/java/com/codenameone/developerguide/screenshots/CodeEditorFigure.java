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
package com.codenameone.developerguide.screenshots;

import com.codename1.ui.CodeEditor;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;
import com.codenameone.developerguide.editor.CodeEditorSnippets;

/// The code editor with a breakpoint, or with the problems of a markup source.
public final class CodeEditorFigure implements GuideFigure {
    private final boolean markup;

    /// Creates the figure.
    ///
    /// - `markup`: true for the markup source, false for the program
    public CodeEditorFigure(boolean markup) {
        this.markup = markup;
    }

    @Override
    public String id() {
        return markup ? "code-editor-markup" : "code-editor-breakpoint";
    }

    @Override
    public Form build() {
        CodeEditor editor = markup ? CodeEditorSnippets.markup() : CodeEditorSnippets.breakpoints();
        // a sized editor draws in the bundled face, not one of the machine that renders
        editor.setFontSizeDips(3);
        Form f = new Form(markup ? "notes.adoc" : "total.py", new BorderLayout());
        f.add(BorderLayout.CENTER, editor);
        return f;
    }

    @Override
    public void afterShow(Form form) {
        // the editor's backend comes up on the EDT after it is shown
        DataGridFigures.settle();
    }

    @Override
    public boolean fillsViewport() {
        return true;
    }
}
