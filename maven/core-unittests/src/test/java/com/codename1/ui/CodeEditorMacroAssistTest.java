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

package com.codename1.ui;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.editor.CodeView;
import com.codename1.ui.editor.LanguageDef;
import com.codename1.ui.editor.SyntaxToken;
import com.codename1.ui.editor.Tokenizer;
import com.codename1.ui.layouts.BorderLayout;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/// The macro editing aids of the code editor: the selection, hover documentation, signature
/// help and the Basic highlighter.
class CodeEditorMacroAssistTest extends UITestBase {

    private void pump() {
        for (int i = 0; i < 6; i++) {
            flushSerialCalls();
        }
    }

    private CodeView showPure(CodeEditor editor) {
        implementation.setEditorNativePeerSupported(false);
        Form f = new Form("code", new BorderLayout());
        f.add(BorderLayout.CENTER, editor);
        f.show();
        pump();
        return (CodeView) editor.getComponentAt(0);
    }

    @FormTest
    void selectionReportsOffsetsAndText() {
        implementation.setEditorNativePeerSupported(false);
        CodeEditor editor = new CodeEditor("javascript", "var total = 1;");
        CodeView view = showPure(editor);
        view.setSelectionRange(4, 9);
        final AtomicReference<CodeSelection> got = new AtomicReference<CodeSelection>();
        editor.getSelection(got::set);
        pump();
        assertEquals(4, got.get().getStart());
        assertEquals(9, got.get().getEnd());
        assertEquals("total", got.get().getText());
        assertFalse(got.get().isEmpty());
        view.setSelectionRange(3, 3);
        editor.getSelection(got::set);
        pump();
        assertTrue(got.get().isEmpty());
        assertEquals("", got.get().getText());
    }

    @FormTest
    void aNativePeerThatCannotReportASelectionGivesAnEmptyOne() {
        implementation.setEditorNativePeerSupported(true);
        implementation.setEditorQueryResponder(q -> "");
        CodeEditor editor = new CodeEditor();
        Form f = new Form("code", new BorderLayout());
        f.add(BorderLayout.CENTER, editor);
        f.show();
        editor.fireEditorEvent("ready", null);
        pump();
        final AtomicReference<CodeSelection> got = new AtomicReference<CodeSelection>();
        editor.getSelection(got::set);
        pump();
        assertNotNull(got.get());
        assertTrue(got.get().isEmpty());
    }

    /// A provider that asks a server answers on the thread the reply came in on.
    @FormTest
    void anAnswerFromAnotherThreadReachesTheEditorOnTheEdt() throws Exception {
        CodeEditor editor = new CodeEditor("javascript", "office.setCell(1)");
        CodeView view = showPure(editor);
        final AtomicReference<com.codename1.util.SuccessCallback<String>> pending =
                new AtomicReference<com.codename1.util.SuccessCallback<String>>();
        editor.setHoverProvider((ed, code, offset, result) -> pending.set(result));
        pump();
        view.requestHover(2, 0, 0);
        pump();
        final Thread server = new Thread(() -> pending.get().onSucess("later"));
        server.start();
        server.join();
        assertNull(view.getHoverText(), "the answering thread must not touch the editor");
        pump();
        assertEquals("later", view.getHoverText());
    }

    @FormTest
    void hoverShowsTheProvidersDocumentation() {
        implementation.setEditorNativePeerSupported(false);
        CodeEditor editor = new CodeEditor("javascript", "office.setCell(1)");
        CodeView view = showPure(editor);
        final AtomicInteger seen = new AtomicInteger(-1);
        editor.setHoverProvider((ed, code, offset, result) -> {
            seen.set(offset);
            result.onSucess(offset < 6 ? "office\nthe document API" : "");
        });
        pump();
        view.requestHover(2, 0, 0);
        pump();
        assertEquals(2, seen.get());
        assertEquals("office\nthe document API", view.getHoverText());
        view.requestHover(9, 0, 0);
        pump();
        assertNull(view.getHoverText(), "an empty answer shows nothing");
        editor.setHoverProvider(null);
        pump();
        seen.set(-1);
        view.requestHover(2, 0, 0);
        pump();
        assertEquals(-1, seen.get(), "no provider, no request");
    }

    @FormTest
    void signatureHelpAnswersInsideACall() {
        implementation.setEditorNativePeerSupported(false);
        CodeEditor editor = new CodeEditor("javascript", "office.setCell(1, ");
        CodeView view = showPure(editor);
        final AtomicInteger arg = new AtomicInteger(-1);
        editor.setSignatureHelpProvider((ed, code, offset, argumentIndex, result) -> {
            arg.set(argumentIndex);
            result.onSucess("setCell(cell, value)");
        });
        editor.setCursorPosition(18);
        pump();
        view.requestSignatureHelp();
        pump();
        assertEquals(1, arg.get(), "the caret is in the second argument");
        assertEquals("setCell(cell, value)", view.getSignatureText());
    }

    @FormTest
    void callArgumentIndexFindsTheEnclosingCall() {
        assertEquals(0, CodeView.callArgumentIndex("f(", 2));
        assertEquals(2, CodeView.callArgumentIndex("f(a, g(b, c), ", 14));
        assertEquals(-1, CodeView.callArgumentIndex("f(a)", 4));
        assertEquals(0, CodeView.callArgumentIndex("f(\"a, (b\"", 9), "strings are skipped");
        assertEquals(-1, CodeView.callArgumentIndex("f(a,\nb", 6), "a call on an earlier line is not followed");
        assertEquals(-1, CodeView.callArgumentIndex("x = [1, ", 8), "a list is not a call");
    }

    @FormTest
    void basicHighlightingIsCaseInsensitive() {
        LanguageDef vb = LanguageDef.forName("vb");
        assertTrue(vb.isBasic());
        assertTrue(vb.isKeyword("Dim") && vb.isKeyword("DIM") && vb.isKeyword("dim"));
        assertFalse(vb.isKeyword("Dimension"));
        Tokenizer t = new Tokenizer(vb);
        List<SyntaxToken> a = t.tokenize("Dim s As String ' note", 0).tokens;
        assertEquals(SyntaxToken.KEYWORD, a.get(0).kind);
        assertEquals(SyntaxToken.COMMENT, a.get(a.size() - 1).kind);
        assertEquals(16, a.get(a.size() - 1).start);
        List<SyntaxToken> b = t.tokenize("s = \"it's \"\"x\"\"\" + 42 REM tail", 0).tokens;
        assertEquals(SyntaxToken.STRING, b.get(0).kind);
        assertEquals(4, b.get(0).start);
        assertEquals(12, b.get(0).length, "a doubled quote stays inside the string, an apostrophe too");
        assertEquals(SyntaxToken.NUMBER, b.get(1).kind);
        assertEquals(SyntaxToken.COMMENT, b.get(2).kind);
        List<SyntaxToken> c = t.tokenize("Remove = 1", 0).tokens;
        assertEquals(SyntaxToken.NUMBER, c.get(0).kind, "Remove is a name, not a comment");
    }
}
