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
package com.codenameone.developerguide.editor;

import com.codename1.ui.CodeEditor;
import com.codename1.ui.CodeLineHighlight;
import com.codename1.ui.editor.MarkupSyntax;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/// The code editor samples that need more than one line of set up.
public final class CodeEditorSnippets {
    private CodeEditorSnippets() {
    }

    /// The program the figures show.
    public static final String PROGRAM = "def total(prices, tax):\n    result = 0\n    for p in prices:\n"
            + "        result += p\n    return round(result * (1 + tax), 2)\n\nprint(total([12.5, 30, 7.25], 0.17))\n";

    /// An editor whose gutter toggles breakpoints.
    public static CodeEditor breakpoints() {
        // tag::code-editor-breakpoints[]
        CodeEditor editor = new CodeEditor("python", PROGRAM);
        TreeSet<Integer> breakpoints = new TreeSet<>();
        editor.addBreakpointListener(e -> toggle(editor, breakpoints, e.getKeyEvent()));
        // end::code-editor-breakpoints[]
        toggle(editor, breakpoints, 4);
        return editor;
    }

    // tag::code-editor-toggle[]
    static void toggle(CodeEditor editor, TreeSet<Integer> breakpoints, int line) {
        if (!breakpoints.remove(line)) {
            breakpoints.add(line);
        }
        List<CodeLineHighlight> marks = new ArrayList<>();
        for (int at : breakpoints) {
            marks.add(new CodeLineHighlight(at, at, 0xe53935));
        }
        editor.setLineHighlights(marks);
    }
    // end::code-editor-toggle[]

    static void help(CodeEditor editor) {
        // tag::code-editor-help[]
        editor.setHoverProvider((ed, code, offset, result) -> {
            int from = offset;
            while (from > 0 && (Character.isLetterOrDigit(code.charAt(from - 1))
                    || code.charAt(from - 1) == '_')) {
                from--;
            }
            int to = offset;
            while (to < code.length() && (Character.isLetterOrDigit(code.charAt(to)) || code.charAt(to) == '_')) {
                to++;
            }
            boolean onRound = "round".equals(code.substring(from, to));
            result.onSucess(onRound ? "round(number, digits)\nRounds to a number of decimals." : null);
        });
        editor.setSignatureHelpProvider((ed, code, offset, argument, result) -> {
            // The names before the parentheses still open at the caret, "" for one that only groups.
            List<String> calls = new ArrayList<>();
            boolean quoted = false;
            for (int i = code.lastIndexOf('\n', offset - 1) + 1; i < offset; i++) {
                char c = code.charAt(i);
                quoted ^= c == '"';
                if (!quoted && c == '(') {
                    int to = i;
                    while (to > 0 && code.charAt(to - 1) == ' ') {
                        to--;
                    }
                    int from = to;
                    while (from > 0 && (Character.isLetterOrDigit(code.charAt(from - 1))
                            || code.charAt(from - 1) == '_')) {
                        from--;
                    }
                    calls.add(code.substring(from, to));
                } else if (!quoted && c == ')' && !calls.isEmpty()) {
                    calls.remove(calls.size() - 1);
                }
            }
            while (!calls.isEmpty() && calls.get(calls.size() - 1).isEmpty()) {
                calls.remove(calls.size() - 1);
            }
            boolean inRound = !calls.isEmpty() && "round".equals(calls.get(calls.size() - 1));
            result.onSucess(!inRound ? null : argument == 0 ? "round(NUMBER, digits)" : "round(number, DIGITS)");
        });
        // end::code-editor-help[]
    }

    /// An AsciiDoc source with two mistakes in it.
    public static CodeEditor markup() {
        // tag::code-editor-markup[]
        String source = "= Release notes\n\nThe *grid* freezes rows.\n\n"
                + "[source,java]\n----\ngrid.setFrozenRows(2);\n";
        MarkupSyntax.register();
        CodeEditor editor = new CodeEditor(MarkupSyntax.ASCIIDOC, source);
        editor.setDiagnostics(MarkupSyntax.validate(source, MarkupSyntax.ASCIIDOC));
        // end::code-editor-markup[]
        return editor;
    }
}
