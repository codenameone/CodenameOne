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
package com.codename1.wordprocessing;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Button;
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;

/// Arrow keys belong to an editable document. Down on the last line once moved focus to the
/// next button, and the Enter that followed pressed it: in an editor whose next button closed
/// the file, that closed the file.
class DocumentFocusTest extends UITestBase {
    @FormTest
    void downOnTheLastLineKeepsTheFocusInTheDocument() {
        DocumentView view = new DocumentView();
        final boolean[] pressed = {false};
        Button close = new Button("Close");
        close.addActionListener(e -> pressed[0] = true);
        Form form = new Form("doc", new BorderLayout());
        form.add(BorderLayout.CENTER, view);
        form.add(BorderLayout.SOUTH, close);
        form.show();
        flushSerialCalls();
        form.setFocused(view);
        Paragraph first = (Paragraph) view.getModel().getBlock(0);
        view.setCaret(new TextPosition(first.id, 0));

        int down = Display.getInstance().getKeyCode(Display.GAME_DOWN);
        form.keyPressed(down);
        form.keyReleased(down);
        flushSerialCalls();

        assertSame(view, form.getFocused(), "Down on the last line must leave the focus where typing goes");
        form.keyPressed('\n');
        form.keyReleased('\n');
        flushSerialCalls();
        assertFalse(pressed[0], "Enter must not press the next control");
        assertEquals(2, view.getModel().size(), "Enter starts a paragraph");
    }

    @FormTest
    void aHeldArrowKeepsMovingTheCaret() {
        DocumentView view = new DocumentView();
        Form form = new Form("doc", new BorderLayout());
        form.add(BorderLayout.CENTER, view);
        form.show();
        flushSerialCalls();
        form.setFocused(view);
        Paragraph first = (Paragraph) view.getModel().getBlock(0);
        view.setCaret(view.getModel().insertText(new TextPosition(first.id, 0), "abcdef", null));

        int left = Display.getInstance().getKeyCode(Display.GAME_LEFT);
        form.keyPressed(left);
        form.keyRepeated(left);
        form.keyRepeated(left);
        form.keyReleased(left);
        flushSerialCalls();
        assertEquals(3, view.getCaret().offset, "a press and two repeats move three characters");

        form.keyPressed(8);
        form.keyRepeated(8);
        form.keyReleased(8);
        flushSerialCalls();
        assertEquals("adef", ((Paragraph) view.getModel().getBlock(0)).text.plainText(),
                "a held Backspace keeps deleting");
    }
}
