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
package com.codename1.ui.editor;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Form;
import com.codename1.ui.TextInputClient;
import com.codename1.ui.TextInputConfig;
import com.codename1.ui.TextInputState;
import com.codename1.ui.layouts.BorderLayout;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// The line numbers of a code editor as a place to press, signature help following the caret,
/// and what the markup highlighters mark.
class CodeViewHelpersTest extends UITestBase {
    private final List<String> gutter = new ArrayList<String>();
    private int signature;
    private int hovers;
    private int hover;

    private final class Host implements EditorHost {
        public boolean isTextInputSupported() {
            return false;
        }

        public Object startTextInput(TextInputClient client, TextInputConfig config) {
            return null;
        }

        public void updateTextInputState(Object handle, TextInputState state) {
        }

        public void stopTextInput(Object handle) {
        }

        public void editorChanged() {
        }

        public void fireEditorEvent(String type, String value) {
            if ("gutter".equals(type)) {
                gutter.add(value);
            } else if ("hover".equals(type)) {
                hovers++;
                hover = Integer.parseInt(value.substring(0, value.indexOf(':')));
            } else if ("signature".equals(type)) {
                signature = Integer.parseInt(value.substring(0, value.indexOf(':')));
            }
        }
    }

    private static int scrollX(CodeView v) {
        try {
            java.lang.reflect.Field f = EditorView.class.getDeclaredField("scrollX");
            f.setAccessible(true);
            return f.getInt(v);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private CodeView show(String text) {
        // the tests of a class share its instance
        gutter.clear();
        hovers = 0;
        CodeView v = new CodeView(new Host());
        Form f = new Form("Code", new BorderLayout());
        f.add(BorderLayout.CENTER, v);
        f.show();
        flushSerialCalls();
        v.setShowLineNumbers(true);
        v.setText(text);
        return v;
    }

    @FormTest
    void aPressOnALineNumberActsWhenLetGoAndKeepsTheSelection() {
        CodeView v = show("one\ntwo\nthree\n");
        v.setSelectionRange(1, 3);
        int x = v.getAbsoluteX() + v.getStyle().getPaddingLeftNoRTL() + 1;
        int y = v.getAbsoluteY() + v.getStyle().getPaddingTop() + 2;
        v.pointerPressed(x, y);
        assertTrue(gutter.isEmpty(), "nothing yet: it may be the start of a scroll");
        v.pointerReleased(x, y);
        assertEquals("[1]", gutter.toString());
        assertEquals(1, v.getSelectionStart());
        assertEquals(3, v.getSelectionEnd());
        v.pointerPressed(x, y);
        v.pointerDragged(x, y + 200);
        v.pointerReleased(x, y + 200);
        assertEquals("[1]", gutter.toString(), "a drag that starts on the numbers is not a press on one");
    }

    @FormTest
    void signatureHelpGoesWithTheCaret() {
        CodeView v = show("");
        v.setSignatureHelpEnabled(true);
        for (char c : "foo(".toCharArray()) {
            v.commitText(String.valueOf(c));
        }
        flushSerialCalls();
        v.showSignature(signature, "foo(a, b)");
        assertEquals("foo(a, b)", v.getSignatureText());
        v.moveCaret(1, false);
        flushSerialCalls();
        assertNull(v.getSignatureText(), "the caret has left the call");
        v.moveCaret(4, false);
        v.commitText("a");
        v.commitText(",");
        flushSerialCalls();
        int asked = signature;
        v.moveCaret(0, false);
        flushSerialCalls();
        v.showSignature(asked, "foo(a, b)");
        assertNull(v.getSignatureText(), "an answer that comes after the caret left is dropped");
    }

    @FormTest
    void aGroupingParenthesisIsNoCall() {
        assertEquals(-1, CodeView.callArgumentIndex("(a + ", 5));
        assertEquals(1, CodeView.callArgumentIndex("foo(a, (b + ", 12), "the call around the grouping");
        assertEquals(0, CodeView.callArgumentIndex("foo (", 5));
        assertEquals(0, CodeView.callArgumentIndex("a[0](", 5));
        String generic = "new HashMap<String, Integer>(16, ";
        assertEquals(1, CodeView.callArgumentIndex(generic, generic.length()));
        assertEquals(-1, CodeView.callArgumentIndex("a > (b", 6));
        assertEquals(0, CodeView.callArgumentIndex("caf\u00e9(", 5));
    }

    private static void inOrder(String line, SyntaxHighlightResult r) {
        int end = 0;
        for (SyntaxToken t : r.tokens) {
            assertTrue(t.start >= end, line + ": a token at " + t.start + " after one ending at " + end);
            end = t.start + t.length;
        }
    }

    @FormTest
    void markdownTokensAreInOrder() {
        MarkupSyntax.register();
        SyntaxHighlighter h = com.codename1.ui.CodeEditor.getRegisteredSyntaxHighlighter(MarkupSyntax.MARKDOWN);
        String[] lines = {"| `a|b` | **b** |", "* item with *stress*", "- [x](y) | z"};
        for (String line : lines) {
            inOrder(line, h.tokenize(line, 0));
        }
        assertEquals(3, h.tokenize("| a | b |", 0).tokens.size(), "the bars of a table row");
    }

    @FormTest
    void latexCommentsAndCode() {
        LatexSyntax.register();
        SyntaxHighlighter h = com.codename1.ui.CodeEditor.getRegisteredSyntaxHighlighter(LatexSyntax.LATEX);
        List<SyntaxToken> t = h.tokenize("a \\\\% note", 0).tokens;
        assertEquals(SyntaxToken.COMMENT, t.get(t.size() - 1).kind, "a line break, then a comment");
        for (SyntaxToken k : h.tokenize("5\\% off", 0).tokens) {
            assertTrue(k.kind != SyntaxToken.COMMENT, "an escaped percent sign");
        }
        int state = h.tokenize("\\begin{verbatim}", 0).endState;
        SyntaxHighlightResult code = h.tokenize("echo $HOME % {", state);
        assertEquals(0, code.tokens.size(), "code is shown as written");
        SyntaxHighlightResult end = h.tokenize("\\end{verbatim} $x$", code.endState);
        assertEquals(0, end.endState, "and the text after it is text");
        assertEquals(SyntaxToken.STRING, end.tokens.get(end.tokens.size() - 1).kind);
        assertEquals(0, h.tokenize("\\begin{verbatim}$\\end{verbatim}", 0).endState);
        assertEquals(0, LatexSyntax.validate("\\begin{verbatim}\nif (a) {\n\\end{verbatim}\n", null).size());
        assertEquals(1, LatexSyntax.validate("\\begin{verbatim}\n{\n\\end{verbatim}\n}", null).size());
    }

    @FormTest
    void anAnswerAboutTheTextBeforeAnEditIsDropped() {
        CodeView v = show("foo()");
        v.setSignatureHelpEnabled(true);
        v.setSelectionRange(4, 4);
        v.requestSignatureHelp();
        int asked = signature;
        v.replaceRange(0, 4, "bar(");
        v.showSignature(asked, "foo(x)");
        assertNull(v.getSignatureText());
        v.showSignature(signature, "bar(y)");
        assertEquals("bar(y)", v.getSignatureText(), "it was asked again");
        v.setSelectionRange(0, 0);
        assertNull(v.getSignatureText(), "the platform moved the caret out of the call");
    }

    @FormTest
    void escapeDropsHelpThatIsStillOnItsWay() {
        CodeView v = show("foo()");
        v.setSignatureHelpEnabled(true);
        v.setSelectionRange(4, 4);
        v.requestSignatureHelp();
        int asked = signature;
        v.keyReleased(27);
        v.showSignature(asked, "foo(x)");
        assertNull(v.getSignatureText());
        v.requestSignatureHelp();
        v.showSignature(signature, "foo(x)");
        v.keyReleased(27);
        assertNull(v.getSignatureText(), "and what is shown");
    }

    @FormTest
    void typeArgumentsAreOneArgument() {
        String s = "f(new HashMap<String, Integer>(), ";
        assertEquals(1, CodeView.callArgumentIndex(s, s.length()));
        s = "f(new HashMap<String, List<Integer>>(), ";
        assertEquals(1, CodeView.callArgumentIndex(s, s.length()));
        s = "f(a < b, c > d, ";
        assertEquals(2, CodeView.callArgumentIndex(s, s.length()));
        s = "f(a<b, c>(d), ";
        assertEquals(2, CodeView.callArgumentIndex(s, s.length()));
    }

    @FormTest
    void revealingTheEndOfALongLineScrollsToIt() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 400; i++) {
            b.append("word ");
        }
        CodeView v = show(b.toString());
        v.setSelectionRange(0, 0);
        assertEquals(0, scrollX(v));
        v.revealOffset(b.length());
        int x = scrollX(v);
        assertTrue(x > 0);
        assertEquals(0, v.getSelectionEnd());
        v.revealOffset(b.length());
        assertEquals(x, scrollX(v), "in view already");
    }

    @FormTest
    void hoverHelpIsAskedForOncePerWordAndGoesWithThePointer() {
        CodeView v = show("identifier");
        v.setHoverEnabled(true);
        int x = v.getAbsoluteX() + v.getContentLeftInset() + 2;
        int y = v.getAbsoluteY() + v.getStyle().getPaddingTop() + 2;
        v.setHovered(true);
        v.pointerHover(new int[] {x}, new int[] {y});
        assertEquals(1, hovers);
        v.showHover(hover, null);
        v.pointerHover(new int[] {x + 3}, new int[] {y});
        assertEquals(1, hovers, "nothing is known about it: not asked again for every move");
        v.setHovered(false);
        v.setHovered(true);
        v.pointerHover(new int[] {x}, new int[] {y});
        assertEquals(2, hovers);
        int late = hover;
        v.setHovered(false);
        v.showHover(late, "help");
        assertNull(v.getHoverText(), "the pointer is gone");
        v.setHovered(true);
        v.pointerHover(new int[] {x}, new int[] {y});
        v.showHover(hover, "help");
        assertEquals("help", v.getHoverText());
        v.setHovered(false);
        assertNull(v.getHoverText());
    }

    @FormTest
    void theNumberOfALineWithADiagnosticIsStillPressed() {
        CodeView v = show("one\ntwo\nthree\n");
        v.setDiagnostics(java.util.Collections.singletonList(
                new com.codename1.ui.CodeDiagnostic(1, 1, 1, 3, "bad")));
        int y = v.getAbsoluteY() + v.getStyle().getPaddingTop() + 2;
        int icon = v.getAbsoluteX() + v.getEditorFont().charWidth('0') / 2 + 2;
        v.pointerPressed(icon, y);
        v.pointerReleased(icon, y);
        assertTrue(gutter.isEmpty(), "the icon shows its message");
        int number = v.getAbsoluteX() + v.getContentLeftInset() - 2;
        v.pointerPressed(number, y);
        v.pointerReleased(number, y);
        assertEquals("[1]", gutter.toString());
    }

    @FormTest
    void aListOrAnObjectBelongsToTheCallAroundIt() {
        assertEquals(0, CodeView.callArgumentIndex("f([1, 2", 7));
        assertEquals(1, CodeView.callArgumentIndex("f(a, {b: 1, c", 13));
        assertEquals(-1, CodeView.callArgumentIndex("x = {a, [b, ", 12));
    }

    @FormTest
    void aWordThatChangedUnderThePointerIsAskedAboutAgain() {
        CodeView v = show("foo");
        v.setHoverEnabled(true);
        int x = v.getAbsoluteX() + v.getContentLeftInset() + 2;
        int y = v.getAbsoluteY() + v.getStyle().getPaddingTop() + 2;
        v.setHovered(true);
        v.pointerHover(new int[] {x}, new int[] {y});
        v.showHover(hover, null);
        v.setText("round");
        v.pointerHover(new int[] {x}, new int[] {y});
        assertEquals(2, hovers);
    }

    @FormTest
    void aCaretJustPastTheRightEdgeIsRevealed() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 400; i++) {
            b.append("w");
        }
        CodeView v = show(b.toString());
        v.setShowLineNumbers(false);
        com.codename1.ui.Font f = v.getEditorFont();
        int w = f.charWidth('w');
        // as wide as 20 letters, so the caret after them starts where the view ends
        v.setWidth(v.getWidth() - v.contentWidth() + w * 20);
        assertEquals(w * 20, v.contentWidth());
        v.setSelectionRange(0, 0);
        v.revealOffset(19);
        assertEquals(0, scrollX(v), "in view");
        v.revealOffset(20);
        assertTrue(scrollX(v) > 0, "nothing of the caret showed");
    }

    @FormTest
    void theHelpOfOneCallIsNotShownAtAnother() {
        CodeView v = show("foo(x) bar(y, z)");
        v.setSignatureHelpEnabled(true);
        v.setSelectionRange(4, 4);
        v.requestSignatureHelp();
        v.showSignature(signature, "foo(a)");
        v.setSelectionRange(5, 5);
        flushSerialCalls();
        assertEquals("foo(a)", v.getSignatureText(), "the same call: it stays until the answer comes");
        v.showSignature(signature, "foo(a)");
        v.setSelectionRange(11, 11);
        flushSerialCalls();
        assertNull(v.getSignatureText());
        v.showSignature(signature, "bar(b, c)");
        v.setSelectionRange(14, 14);
        flushSerialCalls();
        assertEquals("bar(b, c)", v.getSignatureText());
    }

    @FormTest
    void theHelpGoesWhileADragLeavesItsCall() {
        CodeView v = show("foo(x)\nplain\n");
        v.setSignatureHelpEnabled(true);
        v.setSelectionRange(4, 4);
        v.requestSignatureHelp();
        v.showSignature(signature, "foo(a)");
        int x = v.getAbsoluteX() + v.getContentLeftInset() + v.getEditorFont().charWidth('w') * 5;
        int y = v.getAbsoluteY() + v.getStyle().getPaddingTop() + 2;
        implementation.setDesktop(true);
        try {
            v.pointerPressed(x, y);
            assertEquals(5, v.getCaretOffset());
            v.showSignature(signature, "foo(a)");
            v.pointerDragged(x, y + v.getEditorFont().getHeight() * 2);
            assertTrue(v.getCaretOffset() > 6);
            assertNull(v.getSignatureText(), "before the button is let go");
            v.pointerReleased(x, y + v.getEditorFont().getHeight() * 2);
        } finally {
            implementation.setDesktop(false);
        }
    }

    @FormTest
    void escapeInAOneLineEditorDropsTheHelpToo() {
        CodeView v = show("foo()");
        v.setSingleLine(true);
        v.setSignatureHelpEnabled(true);
        v.setSelectionRange(4, 4);
        v.requestSignatureHelp();
        v.showSignature(signature, "foo(x)");
        assertEquals("foo(x)", v.getSignatureText());
        v.keyReleased(27);
        assertNull(v.getSignatureText());
        v.requestSignatureHelp();
        int asked = signature;
        v.onKeyCommand(CodeView.KEY_ESCAPE, 0);
        v.showSignature(asked, "foo(x)");
        assertNull(v.getSignatureText(), "nor one still on its way");
    }
}
