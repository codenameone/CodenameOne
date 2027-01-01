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
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.editor.SyntaxHighlightResult;
import com.codename1.ui.editor.SyntaxToken;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Deep coverage for {@link CodeEditor} including the asynchronous {@link CodeCompletionProvider} flow.
 * Tests drive the editor against the deterministic native editor backend of the test implementation so
 * the command/query channel and the completion request/response cycle (with JSON serialization) are
 * fully exercised without a real web view.
 */
class CodeEditorTest extends UITestBase {

    private void pump() {
        for (int i = 0; i < 6; i++) {
            flushSerialCalls();
        }
    }

    private CodeEditor showNativeEditor() {
        implementation.setEditorNativePeerSupported(true);
        CodeEditor editor = new CodeEditor();
        Form f = new Form("code", new BorderLayout());
        f.add(BorderLayout.CENTER, editor);
        f.show();
        pump();
        return editor;
    }

    private List<String> cmds() {
        return implementation.getEditorCommands();
    }

    @FormTest
    void testNativeBackendTypeIsCode() {
        CodeEditor editor = showNativeEditor();
        assertTrue(editor.isNativeEditor());
        assertTrue(editor.isEditorReady());
        assertEquals("code", implementation.getLastEditorType());
    }

    @FormTest
    void testLanguageThemeLineNumbersTabSize() {
        CodeEditor editor = showNativeEditor();
        editor.setLanguage("java");
        editor.setTheme("dark");
        editor.setShowLineNumbers(false);
        editor.setTabSize(2);
        assertEquals("java", editor.getLanguage());
        assertEquals("dark", editor.getTheme());
        assertFalse(editor.isShowLineNumbers());
        assertEquals(2, editor.getTabSize());
        List<String> c = cmds();
        assertTrue(c.contains("setLanguage:java"));
        assertTrue(c.contains("setTheme:dark"));
        assertTrue(c.contains("setLineNumbers:0"));
        assertTrue(c.contains("setTabSize:2"));
    }

    @FormTest
    void testThirdPartyHighlighterUsedByPureEditor() {
        // A registered third-party highlighter is consumed by the pure code view directly (it tokenizes
        // with it while painting); there is no browser highlight round-trip.
        CodeEditor.registerSyntaxHighlighter("properties", (line, state) ->
                new SyntaxHighlightResult(Arrays.asList(
                        new SyntaxToken(0, Math.max(0, line.indexOf('=')), SyntaxToken.PROPERTY,
                                0x112233, 0x445566)), 0));
        try {
            assertNotNull(CodeEditor.getRegisteredSyntaxHighlighter("properties"));
            implementation.setEditorNativePeerSupported(false);
            CodeEditor editor = new CodeEditor("properties", "accent=#0a66c2");
            Form f = new Form("code", new BorderLayout());
            f.add(BorderLayout.CENTER, editor);
            f.show();
            pump();
            assertFalse(editor.isNativeEditor());
            Component view = editor.getComponentAt(0);
            assertTrue(view instanceof com.codename1.ui.editor.CodeView,
                    "pure CodeView, got " + view.getClass().getName());
        } finally {
            CodeEditor.registerSyntaxHighlighter("properties", null);
        }
    }

    @FormTest
    void testLineHighlightsAndScrollToLineOnNativePeer() {
        CodeEditor editor = showNativeEditor();
        cmds().clear();
        editor.setLineHighlights(Arrays.asList(new CodeLineHighlight(3, 5, 0x00ff00),
                new CodeLineHighlight(9, 9, 0xff0000, 120)));
        editor.scrollToLine(7);
        pump();
        String all = String.join("\n", cmds());
        assertTrue(all.contains("setLineHighlights"), all);
        assertTrue(all.contains("\"l\":3") && all.contains("\"el\":5") && all.contains("\"a\":120"), all);
        assertTrue(all.contains("scrollToLine"), all);
    }

    @FormTest
    void testScrollToLineMovesPureEditorCaret() {
        implementation.setEditorNativePeerSupported(false);
        CodeEditor editor = new CodeEditor("java", "a\nbb\nccc\ndddd\n");
        Form f = new Form("code", new BorderLayout());
        f.add(BorderLayout.CENTER, editor);
        f.show();
        pump();
        com.codename1.ui.editor.CodeView view = (com.codename1.ui.editor.CodeView) editor.getComponentAt(0);
        editor.setLineHighlights(Arrays.asList(new CodeLineHighlight(2, 3, 0x00ff00)));
        editor.scrollToLine(3);
        pump();
        assertEquals(5, view.getCaretOffset(), "start of line 3");
        editor.scrollToLine(99);
        pump();
        assertTrue(view.getCaretOffset() >= 12, "past the end goes to the last line");
        editor.setLineHighlights(null);
        pump();
    }

    @FormTest
    void testGutterTapFiresBreakpointToggleForThatLine() {
        implementation.setEditorNativePeerSupported(false);
        CodeEditor editor = new CodeEditor("java", "a\nbb\nccc\ndddd\n");
        Form f = new Form("code", new BorderLayout());
        f.add(BorderLayout.CENTER, editor);
        f.show();
        pump();
        com.codename1.ui.editor.CodeView view = (com.codename1.ui.editor.CodeView) editor.getComponentAt(0);
        final java.util.List<Integer> lines = new java.util.ArrayList<Integer>();
        editor.addBreakpointListener(new com.codename1.ui.events.ActionListener() {
            @Override
            public void actionPerformed(com.codename1.ui.events.ActionEvent evt) {
                lines.add(Integer.valueOf(evt.getKeyEvent()));
            }
        });
        int gx = view.getAbsoluteX() + view.getStyle().getPaddingLeftNoRTL() + 1;
        // walking down the gutter visits every line in order, starting with the first
        int last = 0;
        for (int y = view.getAbsoluteY() + view.getStyle().getPaddingTop() + 1;
                y < view.getAbsoluteY() + 2000 && last < 3; y++) {
            int before = lines.size();
            view.pointerPressed(gx, y);
            view.pointerReleased(gx, y);
            pump();
            assertEquals(before + 1, lines.size(), "every gutter tap toggles");
            int line = lines.get(lines.size() - 1).intValue();
            assertTrue(line == last || line == last + 1, "lines in order, got " + line + " after " + last);
            last = line;
        }
        assertEquals(1, lines.get(0).intValue());
        assertEquals(3, last);
        // a tap in the text places the caret and toggles nothing
        int count = lines.size();
        int tx = view.getAbsoluteX() + 300;
        view.pointerPressed(tx, view.getAbsoluteY() + 2);
        view.pointerReleased(tx, view.getAbsoluteY() + 2);
        pump();
        assertEquals(count, lines.size());
        // hiding the gutter turns the gesture off
        editor.setShowLineNumbers(false);
        pump();
        view.pointerPressed(gx, view.getAbsoluteY() + 2);
        view.pointerReleased(gx, view.getAbsoluteY() + 2);
        pump();
        assertEquals(count, lines.size());
    }

    @FormTest
    void testReadOnlyMapsToEditable() {
        CodeEditor editor = showNativeEditor();
        editor.setReadOnly(true);
        assertTrue(editor.isReadOnly());
        assertFalse(editor.isEditable());
        assertTrue(cmds().contains("setEditable:0"));
        editor.setReadOnly(false);
        assertFalse(editor.isReadOnly());
        assertTrue(cmds().contains("setEditable:1"));
    }

    @FormTest
    void testSetTextAndInsert() {
        CodeEditor editor = showNativeEditor();
        editor.setText("public class A {}");
        editor.insertAtCursor("// note");
        assertTrue(cmds().contains("setText:public class A {}"));
        assertTrue(cmds().contains("insertText:// note"));
    }

    @FormTest
    void testConstructorWithLanguageAndText() {
        implementation.setEditorNativePeerSupported(true);
        CodeEditor editor = new CodeEditor("kotlin", "fun main() {}");
        Form f = new Form("code", new BorderLayout());
        f.add(BorderLayout.CENTER, editor);
        f.show();
        pump();
        assertEquals("kotlin", editor.getLanguage());
        assertTrue(cmds().contains("setLanguage:kotlin"));
        assertTrue(cmds().contains("setText:fun main() {}"));
    }

    @FormTest
    void testGetTextQueryRoundTrip() {
        implementation.setEditorNativePeerSupported(true);
        implementation.setEditorQueryResponder(q -> q.equals("getText:") ? "the code" : null);
        CodeEditor editor = showNativeEditor();
        AtomicReference<String> result = new AtomicReference<>();
        editor.getText(result::set);
        assertEquals("the code", result.get());
    }

    @FormTest
    void testGetCursorPositionParsesInteger() {
        implementation.setEditorNativePeerSupported(true);
        implementation.setEditorQueryResponder(q -> q.equals("getCursor:") ? "42" : null);
        CodeEditor editor = showNativeEditor();
        AtomicReference<Integer> result = new AtomicReference<>();
        editor.getCursorPosition(result::set);
        assertEquals(Integer.valueOf(42), result.get());
    }

    @FormTest
    void testCursorPositionDefaultsToZeroOnGarbage() {
        implementation.setEditorNativePeerSupported(true);
        implementation.setEditorQueryResponder(q -> "not-a-number");
        CodeEditor editor = showNativeEditor();
        AtomicReference<Integer> result = new AtomicReference<>();
        editor.getCursorPosition(result::set);
        assertEquals(Integer.valueOf(0), result.get());
    }

    @FormTest
    void testCompletionProviderEnableDisable() {
        CodeEditor editor = showNativeEditor();
        assertNull(editor.getCompletionProvider());
        CodeCompletionProvider p = (ed, code, cursor, results) -> results.onSucess(new ArrayList<>());
        editor.setCompletionProvider(p);
        assertSame(p, editor.getCompletionProvider());
        assertTrue(cmds().contains("setCompletionEnabled:1"));
        editor.setCompletionProvider(null);
        assertTrue(cmds().contains("setCompletionEnabled:0"));
    }

    @FormTest
    void testCompletionRequestFlowProducesJson() {
        implementation.setEditorNativePeerSupported(true);
        implementation.setEditorQueryResponder(q -> q.equals("getText:") ? "Sys" : null);
        CodeEditor editor = showNativeEditor();

        AtomicReference<String> seenCode = new AtomicReference<>();
        AtomicInteger seenCursor = new AtomicInteger(-1);
        editor.setCompletionProvider((ed, code, cursor, results) -> {
            seenCode.set(code);
            seenCursor.set(cursor);
            List<CodeCompletion> list = new ArrayList<>();
            list.add(new CodeCompletion("System", "System").setType("class").setDetail("java.lang"));
            list.add(new CodeCompletion("System.out", "System.out"));
            results.onSucess(list);
        });

        // the native peer would post this when the user triggers completion: reqId 7, cursor 3
        editor.fireEditorEvent("complete", "7:3");

        assertEquals("Sys", seenCode.get());
        assertEquals(3, seenCursor.get());

        String last = implementation.getLastEditorCommand();
        assertNotNull(last);
        assertTrue(last.startsWith("showCompletions:7:["), "got: " + last);
        assertTrue(last.contains("\"d\":\"System\""));
        assertTrue(last.contains("\"i\":\"System\""));
        assertTrue(last.contains("\"t\":\"class\""));
        assertTrue(last.contains("\"x\":\"java.lang\""));
        assertTrue(last.contains("\"d\":\"System.out\""));
    }

    @FormTest
    void testCompletionJsonEscaping() {
        implementation.setEditorNativePeerSupported(true);
        implementation.setEditorQueryResponder(q -> "");
        CodeEditor editor = showNativeEditor();
        editor.setCompletionProvider((ed, code, cursor, results) -> {
            List<CodeCompletion> list = new ArrayList<>();
            list.add(new CodeCompletion("a\"b", "x\ny\\z"));
            results.onSucess(list);
        });
        editor.fireEditorEvent("complete", "1:0");
        String last = implementation.getLastEditorCommand();
        assertNotNull(last);
        assertTrue(last.contains("a\\\"b"), "display quote should be escaped: " + last);
        assertTrue(last.contains("x\\ny\\\\z"), "insert newline/backslash should be escaped: " + last);
    }

    @FormTest
    void testCompletionWithoutProviderIsNoOp() {
        CodeEditor editor = showNativeEditor();
        int before = cmds().size();
        editor.fireEditorEvent("complete", "1:0");
        // no provider -> no showCompletions command emitted
        for (String c : cmds()) {
            assertFalse(c.startsWith("showCompletions:"));
        }
        // and it must not throw / emit anything new
        assertEquals(before, cmds().size());
    }

    @FormTest
    void testChangeEventStillDispatchesThroughOverride() {
        CodeEditor editor = showNativeEditor();
        AtomicInteger count = new AtomicInteger();
        ActionListener l = e -> count.incrementAndGet();
        editor.addChangeListener(l);
        editor.fireEditorEvent("change", null);
        assertEquals(1, count.get());
    }

    @FormTest
    void testPureBackendUsedWhenNoNativePeer() {
        // no native peer -> pure Codename One code engine
        CodeEditor editor = new CodeEditor("java", "class A {}");
        Form f = new Form("code", new BorderLayout());
        f.add(BorderLayout.CENTER, editor);
        f.show();
        pump();
        assertFalse(editor.isNativeEditor());
        assertTrue(editor.isEditorReady());
        final java.util.concurrent.atomic.AtomicReference<String> text =
                new java.util.concurrent.atomic.AtomicReference<String>();
        editor.getText(new com.codename1.util.SuccessCallback<String>() {
            public void onSucess(String v) {
                text.set(v);
            }
        });
        pump();
        assertEquals("class A {}", text.get());
    }

    @FormTest
    void testPureEditorUsedWithoutLowLevelTextInput() {
        // With no low-level text input the editor still uses the pure engine (raw keyboard path);
        // there is no browser fallback.
        implementation.setTextInputSupported(false);
        CodeEditor editor = new CodeEditor("java", "class A {}");
        Form f = new Form("code", new BorderLayout());
        f.add(BorderLayout.CENTER, editor);
        f.show();
        pump();
        assertFalse(editor.isNativeEditor());
        assertTrue(editor.isEditorReady());
        assertTrue(editor.getComponentAt(0) instanceof com.codename1.ui.editor.EditorView);
    }

    @FormTest
    void testPureEditorProtectsGeneratedRegionsButAllowsUserRegions() {
        implementation.setEditorNativePeerSupported(false);
        String source = "class Form {\n"
                + "// <gui-builder-generated>\n"
                + "void generated() {}\n"
                + "// </gui-builder-generated>\n"
                + "void userCode() {}\n"
                + "}";
        CodeEditor editor = new CodeEditor("java", source);
        Form form = new Form("code", new BorderLayout());
        form.add(BorderLayout.CENTER, editor);
        form.show();
        pump();

        editor.setProtectedRegionMarkers(
                "// <gui-builder-generated>", "// </gui-builder-generated>");
        com.codename1.ui.editor.EditorView view =
                (com.codename1.ui.editor.EditorView) editor.getComponentAt(0);
        int generatedOffset = source.indexOf("generated()");
        view.moveCaret(generatedOffset, false);
        view.insertText("blocked");
        assertEquals(source, view.getText(), "generated source must remain locked");

        int userOffset = source.indexOf("userCode");
        view.moveCaret(userOffset, false);
        view.insertText("custom");
        assertTrue(view.getText().contains("void customuserCode() {}"),
                "the companion user-code region must remain editable");
    }

    @FormTest
    void testSetCursorPositionMovesPureEditorCaret() {
        implementation.setEditorNativePeerSupported(false);
        CodeEditor editor = new CodeEditor("java", "0123456789");
        Form form = new Form("code", new BorderLayout());
        form.add(BorderLayout.CENTER, editor);
        form.show();
        pump();

        editor.setCursorPosition(7);
        AtomicReference<Integer> cursor = new AtomicReference<Integer>();
        editor.getCursorPosition(cursor::set);
        assertEquals(Integer.valueOf(7), cursor.get());
    }

    /// Dictating over the text is the user's edit: a locked region stays, and it can be undone.
    @FormTest
    void aScreenReaderSetsTheTextAsTheUserWould() {
        implementation.setEditorNativePeerSupported(false);
        String source = "// <lock>\ngenerated();\n// </lock>\nmine();\n";
        CodeEditor editor = new CodeEditor("java", source);
        Form form = new Form("code", new BorderLayout());
        form.add(BorderLayout.CENTER, editor);
        form.show();
        pump();
        editor.setProtectedRegionMarkers("// <lock>", "// </lock>");
        com.codename1.ui.editor.EditorView view =
                (com.codename1.ui.editor.EditorView) editor.getComponentAt(0);
        com.codename1.ui.accessibility.AccessibilityAction set = setText(form, view);
        assertFalse(set.perform(view, source.replace("generated", "changed")));
        assertEquals(source, view.getText(), "the locked region stays");
        String edited = source.replace("mine", "yours");
        assertTrue(set.perform(view, edited));
        assertEquals(edited, view.getText());
        view.performUndo();
        assertEquals(source, view.getText(), "undone like typing");
        view.setEditableState(false);
        assertFalse(set.perform(view, edited), "read-only since it was offered");
        assertNull(setText(form, view), "and no longer offered");
        assertEquals(source, view.getText());
        view.setEditableState(true);
        assertNotNull(setText(form, view));
    }

    /// A line added or removed right above a locked region leaves the region as it was.
    @FormTest
    void aScreenReaderEditsTheLineAboveALockedRegion() {
        implementation.setEditorNativePeerSupported(false);
        String locked = "// <lock>\ngenerated();\n// </lock>\n";
        CodeEditor editor = new CodeEditor("java", "a();\n" + locked);
        Form form = new Form("code", new BorderLayout());
        form.add(BorderLayout.CENTER, editor);
        form.show();
        pump();
        editor.setProtectedRegionMarkers("// <lock>", "// </lock>");
        com.codename1.ui.editor.EditorView view =
                (com.codename1.ui.editor.EditorView) editor.getComponentAt(0);
        com.codename1.ui.accessibility.AccessibilityAction set = setText(form, view);
        assertTrue(set.perform(view, "a();\nb();\n" + locked));
        assertEquals("a();\nb();\n" + locked, view.getText());
        assertTrue(set.perform(view, "a();\n" + locked));
        assertEquals("a();\n" + locked, view.getText());
        assertFalse(set.perform(view, "a();\n"), "the region itself cannot go");
    }

    private static com.codename1.ui.accessibility.AccessibilityAction setText(Form form, Component view) {
        for (com.codename1.ui.accessibility.AccessibilityNodeSnapshot n
                : com.codename1.ui.accessibility.AccessibilityInspector.snapshot(form).getNodes().values()) {
            if (n.getComponent() == view) {
                return n.getAction(com.codename1.ui.accessibility.AccessibilityAction.SET_TEXT);
            }
        }
        fail("the editor has no node");
        return null;
    }
}
