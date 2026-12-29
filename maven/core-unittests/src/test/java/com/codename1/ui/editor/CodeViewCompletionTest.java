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
import com.codename1.ui.CodeCompletion;
import com.codename1.ui.Form;
import com.codename1.ui.Image;
import com.codename1.ui.TextInputClient;
import com.codename1.ui.TextInputConfig;
import com.codename1.ui.TextInputState;
import com.codename1.ui.layouts.BorderLayout;
import java.util.Collections;
import static org.junit.jupiter.api.Assertions.*;

/// The list of proposals is there while a word is typed and gone once the caret is somewhere else.
/// Enter tells the two apart: it accepts a proposal, or it starts a line.
class CodeViewCompletionTest extends UITestBase {
    private int request;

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
            if ("complete".equals(type)) {
                request = Integer.parseInt(value.substring(0, value.indexOf(':')));
            }
        }
    }

    private CodeView typed() {
        CodeView v = new CodeView(new Host());
        Form f = new Form("Code", new BorderLayout());
        f.add(BorderLayout.CENTER, v);
        f.show();
        flushSerialCalls();
        v.setCompletionEnabled(true);
        v.setText("one two\n");
        v.moveCaret(v.getTextLength(), false);
        v.commitText("L");
        return v;
    }

    private void answer(CodeView v) {
        v.showCompletions(request, Collections.singletonList(new CodeCompletion("Label")));
    }

    private static boolean offers(CodeView v) {
        String before = v.getText();
        v.commitText("\n");
        return v.getText().equals(before + "abel");
    }

    @FormTest
    void typingKeepsTheProposals() {
        CodeView v = typed();
        answer(v);
        v.commitText("a");
        answer(v);
        // What a platform's text input reports after each character.
        v.setSelectionRange(v.getCaretOffset(), v.getCaretOffset());
        v.commitText("\n");
        assertEquals("one two\nLabel", v.getText());
    }

    @FormTest
    void deletingInTheWordKeepsThem() {
        CodeView v = typed();
        v.commitText("a");
        answer(v);
        // How the browser's text input deletes a character.
        int end = v.getCaretOffset();
        v.setSelectionRange(end - 1, end);
        v.commitText("");
        v.commitText("\n");
        assertEquals("one two\nLabel", v.getText());
    }

    @FormTest
    void aClickElsewhereDismissesThem() {
        CodeView v = typed();
        assertTrue(offers(answered(v)), "precondition: Enter accepts the proposal");
        v = answered(typed());
        v.pointerPressed(v.getAbsoluteX() + v.getWidth() - 2, v.getAbsoluteY() + v.getHeight() - 2);
        v.pointerReleased(v.getAbsoluteX() + v.getWidth() - 2, v.getAbsoluteY() + v.getHeight() - 2);
        assertFalse(offers(v));
    }

    @FormTest
    void aClickOnAProposalLeavesTheCaretAfterIt() {
        CodeView v = typed();
        v.setText("one two\nx \nline three\nline four\nline five\n");
        v.moveCaret(10, false);
        v.commitText("L");
        answer(v);
        // The place of the list is known once it is painted; it opens under the caret.
        v.paint(Image.createImage(v.getAbsoluteX() + v.getWidth(), v.getAbsoluteY() + v.getHeight()).getGraphics());
        int[] caret = v.getCaretRect();
        int x = caret[0] + 4;
        int y = caret[1] + caret[3] + caret[3] / 2;
        v.pointerPressed(x, y);
        v.pointerDragged(x + 1, y);
        v.pointerReleased(x + 1, y);
        v.commitText("!");
        assertEquals("one two\nx Label!\nline three\nline four\nline five\n", v.getText());
    }

    @FormTest
    void movingTheCaretDismissesThem() {
        CodeView v = answered(typed());
        v.onKeyCommand(TextInputClient.KEY_LEFT, 0);
        v.onKeyCommand(TextInputClient.KEY_RIGHT, 0);
        assertFalse(offers(v));

        v = answered(typed());
        int end = v.getCaretOffset();
        v.setSelectionRange(0, 0);
        v.setSelectionRange(end, end);
        assertFalse(offers(v));
    }

    @FormTest
    void aLateAnswerIsNotShownElsewhere() {
        CodeView v = typed();
        v.onKeyCommand(TextInputClient.KEY_LEFT, 0);
        v.onKeyCommand(TextInputClient.KEY_RIGHT, 0);
        answer(v);
        assertFalse(offers(v));
    }

    @FormTest
    void leavingTheEditorDismissesThem() {
        CodeView v = answered(typed());
        v.focusLost();
        assertFalse(offers(v));
    }

    private CodeView answered(CodeView v) {
        answer(v);
        return v;
    }

    @FormTest
    void theProposalsStayInsideTheEditorAtTheEndOfALongLine() {
        CodeView v = typed();
        StringBuilder line = new StringBuilder();
        while (v.getEditorFont().stringWidth(line.toString()) < v.getWidth() * 2) {
            line.append("word ");
        }
        v.setText(line + "\n\n\n");
        v.moveCaret(line.length(), false);
        v.commitText("L");
        v.showCompletions(request, Collections.singletonList(new CodeCompletion("LabelWithAnUnusuallyLongName")));
        v.paint(Image.createImage(v.getWidth(), v.getHeight(), 0).getGraphics());
        int half = v.getEditorFont().stringWidth("LabelWithAnUnusuallyLongName") / 2;
        int x = v.getAbsoluteX() + v.getWidth() - half;
        int y = v.getAbsoluteY() + v.getLineHeight() * 3 / 2;
        v.pointerPressed(x, y);
        v.pointerReleased(x, y);
        assertTrue(v.getText().contains("LabelWithAnUnusuallyLongName"), "the tap falls on the proposal");
    }
}
