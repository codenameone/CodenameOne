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
import com.codename1.ui.Form;
import com.codename1.ui.TextInputClient;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Home, End, Page Up and Down and the modified arrows moved one character or did nothing in a
/// document: only the plain arrows were handled. Each now moves by line, word, paragraph, page
/// or document, with the modifiers of the platform -- Command and Option on a Mac, Control
/// elsewhere -- and selects with Shift.
class DocumentViewNavigationKeysTest extends UITestBase {
    private static final int CTRL = TextInputClient.MOD_CTRL;
    private static final int ALT = TextInputClient.MOD_ALT;
    private static final int SHIFT = TextInputClient.MOD_SHIFT;

    private static DocumentView view() {
        DocumentView v = new DocumentView(DocumentEditingTest.doc(DocumentLayoutTest.para("p1", "one two three"),
                DocumentLayoutTest.para("p2", "four five"), DocumentLayoutTest.para("p3", "six")));
        Form f = new Form("t", new BorderLayout());
        f.add(BorderLayout.CENTER, v);
        f.show();
        f.setSize(new Dimension(1000, 800));
        f.revalidate();
        v.requestFocus();
        return v;
    }

    private static String at(DocumentView v) {
        TextPosition c = v.getCaret();
        return c == null ? "none" : c.paragraphId + ":" + c.offset;
    }

    private static String sel(DocumentView v) {
        TextPosition[] s = v.getSelection();
        return s[0].paragraphId + ":" + s[0].offset + "-" + s[1].paragraphId + ":" + s[1].offset;
    }

    private static String text(DocumentView v, String id) {
        return v.getModel().findParagraph(id).text.plainText();
    }

    @FormTest
    void windowsAndLinuxKeys() {
        implementation.setPlatformName("win");
        DocumentView v = view();
        v.setCaret(new TextPosition("p1", 5));
        v.onKeyCommand(TextInputClient.KEY_END, 0);
        assertEquals("p1:13", at(v), "End goes to the end of the line");
        v.onKeyCommand(TextInputClient.KEY_HOME, 0);
        assertEquals("p1:0", at(v), "Home to its start");
        v.onKeyCommand(TextInputClient.KEY_RIGHT, CTRL);
        assertEquals("p1:4", at(v), "Control+Right to the next word");
        v.onKeyCommand(TextInputClient.KEY_RIGHT, CTRL);
        assertEquals("p1:8", at(v));
        v.onKeyCommand(TextInputClient.KEY_LEFT, CTRL);
        assertEquals("p1:4", at(v), "Control+Left back a word");
        v.onKeyCommand(TextInputClient.KEY_END, SHIFT);
        assertEquals("p1:4-p1:13", sel(v), "Shift+End selects to the end of the line");
        v.setCaret(new TextPosition("p1", 5));
        v.onKeyCommand(TextInputClient.KEY_DOWN, CTRL);
        assertEquals("p2:0", at(v), "Control+Down to the next paragraph");
        v.onKeyCommand(TextInputClient.KEY_END, CTRL);
        assertEquals("p3:3", at(v), "Control+End to the end of the document");
        v.onKeyCommand(TextInputClient.KEY_HOME, CTRL);
        assertEquals("p1:0", at(v), "Control+Home to its start");
        v.onKeyCommand(TextInputClient.KEY_PAGE_DOWN, 0);
        assertTrue(!"p1:0".equals(at(v)), "Page Down moves down: " + at(v));
        v.setCaret(new TextPosition("p1", 7));
        v.onKeyCommand(TextInputClient.KEY_BACKSPACE, CTRL);
        assertEquals("one  three", text(v, "p1"), "Control+Backspace deletes the word");
    }

    // a line that wraps: the end of the first line is before the second line's start, so the
    // caret stays on the line it was on and a second End does not walk on to the next line
    @FormTest
    void endStaysOnAWrappedLine() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 60; i++) {
            sb.append("word").append(i).append(' ');
        }
        String text = sb.toString().trim();
        for (String platform : new String[]{"win", "mac"}) {
            implementation.setPlatformName(platform);
            DocumentView v = new DocumentView(DocumentEditingTest.doc(DocumentLayoutTest.para("w", text)));
            Form f = new Form("t", new BorderLayout());
            f.add(BorderLayout.CENTER, v);
            f.show();
            f.setSize(new Dimension(1000, 800));
            f.revalidate();
            v.requestFocus();
            v.setCaret(new TextPosition("w", 0));
            float y = v.getLayout().caretRect(v.getCaret())[2];
            int key = "mac".equals(platform) ? TextInputClient.KEY_RIGHT : TextInputClient.KEY_END;
            int mods = "mac".equals(platform) ? CTRL : 0;
            v.onKeyCommand(key, mods);
            int end = v.getCaret().offset;
            assertTrue(end > 0 && end < text.length(), platform + ": the end of the first line, not the paragraph: " + end);
            assertEquals(y, v.getLayout().caretRect(v.getCaret())[2], 0.01f, platform + ": still on the first line");
            v.onKeyCommand(key, mods);
            assertEquals(end, v.getCaret().offset, platform + ": a second press stays there");
            v.onKeyCommand(TextInputClient.KEY_DOWN, 0);
            v.onKeyCommand(key == TextInputClient.KEY_END ? TextInputClient.KEY_HOME : TextInputClient.KEY_LEFT, mods);
            int start = v.getCaret().offset;
            assertTrue(start > 0 && start <= end + 1, platform + ": the second line starts after the first: " + start);
        }
    }

    @FormTest
    void macKeys() {
        implementation.setPlatformName("mac");
        DocumentView v = view();
        v.setCaret(new TextPosition("p1", 5));
        v.onKeyCommand(TextInputClient.KEY_RIGHT, CTRL);
        assertEquals("p1:13", at(v), "Command+Right to the end of the line");
        v.onKeyCommand(TextInputClient.KEY_LEFT, CTRL);
        assertEquals("p1:0", at(v), "Command+Left to its start");
        v.onKeyCommand(TextInputClient.KEY_RIGHT, ALT);
        assertEquals("p1:3", at(v), "Option+Right to the end of the word");
        v.setCaret(new TextPosition("p1", 13));
        v.onKeyCommand(TextInputClient.KEY_LEFT, ALT | SHIFT);
        assertEquals("p1:8-p1:13", sel(v), "Option+Shift+Left selects the word, not a character");
        v.onKeyCommand(TextInputClient.KEY_DOWN, CTRL);
        assertEquals("p3:3", at(v), "Command+Down to the end of the document");
        v.onKeyCommand(TextInputClient.KEY_UP, CTRL);
        assertEquals("p1:0", at(v), "Command+Up to its start");
        v.setCaret(new TextPosition("p1", 13));
        v.onKeyCommand(TextInputClient.KEY_BACKSPACE, ALT);
        assertEquals("one two ", text(v, "p1"), "Option+Backspace deletes the word");
        v.onKeyCommand(TextInputClient.KEY_BACKSPACE, CTRL);
        assertEquals("", text(v, "p1"), "Command+Backspace deletes to the line's start");
    }
}
