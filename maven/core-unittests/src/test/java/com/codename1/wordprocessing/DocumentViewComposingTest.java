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
import com.codename1.ui.TextInputState;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// A keyboard that spells a word before committing it (Android's, for one) composes it:
/// each letter replaces the word so far. The document showed nothing until the word was
/// committed, and a word the keyboard finished rather than committed was lost.
class DocumentViewComposingTest extends UITestBase {
    private static DocumentView view(String text, int caret) {
        DocumentView v = new DocumentView(DocumentEditingTest.doc(DocumentLayoutTest.para("p", text)));
        Form f = new Form("t", new BorderLayout());
        f.add(BorderLayout.CENTER, v);
        f.show();
        f.setSize(new Dimension(1000, 800));
        f.revalidate();
        v.requestFocus();
        v.setCaret(new TextPosition("p", caret));
        return v;
    }

    private static String text(DocumentView v) {
        return v.getModel().findParagraph("p").text.plainText();
    }

    @FormTest
    void aWordShowsAsItIsSpelledAndIsCommittedOnce() {
        DocumentView v = view("Hi ", 3);
        v.setComposingText("w", 1);
        assertEquals("Hi w", text(v), "the first letter shows at once");
        v.setComposingText("wo", 1);
        v.setComposingText("wor", 1);
        assertEquals("Hi wor", text(v));
        TextInputState st = v.getEditingState();
        assertEquals(6, st.getSelectionStart());
        assertEquals(3, st.getComposingStart(), "the platform is told which text it is composing");
        assertEquals(6, st.getComposingEnd());
        // the keyboard's correction replaces the word it composed
        v.commitText("word");
        assertEquals("Hi word", text(v));
        assertEquals(-1, v.getEditingState().getComposingStart(), "nothing is composing once committed");
        v.commitText(" ");
        assertEquals("Hi word ", text(v));
    }

    @FormTest
    void aFinishedWordStaysAndBackspacingWhileSpellingRemovesLetters() {
        DocumentView v = view("", 0);
        v.setComposingText("ok", 1);
        v.finishComposing();
        v.commitText("!");
        assertEquals("ok!", text(v), "a word the keyboard finishes stays as spelled");
        v.setComposingText("ab", 1);
        v.setComposingText("a", 1);
        assertEquals("ok!a", text(v));
        v.setComposingText("", 1);
        assertEquals("ok!", text(v), "an emptied composition leaves nothing behind");
    }

    @FormTest
    void aCaretMovedAwayLeavesTheWordWhereItWas() {
        DocumentView v = view("abc", 3);
        v.setComposingText("x", 1);
        v.setCaret(new TextPosition("p", 0));
        v.setComposingText("y", 1);
        assertEquals("yabcx", text(v), "a tap elsewhere ends the old word rather than replacing it");
    }
}
