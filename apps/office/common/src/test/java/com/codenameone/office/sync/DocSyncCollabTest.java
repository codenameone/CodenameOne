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
package com.codenameone.office.sync;

import com.codename1.collab.CollabDocument;
import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.wordprocessing.Document;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.TextPosition;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// Two people in one document, through the shared objects.
@CodenameOneTest
public class DocSyncCollabTest {
    private CollabDocument a;
    private CollabDocument b;
    private DocumentModel ma;
    private DocumentModel mb;
    private DocSync sb;
    // Bob's caret, as his view holds it
    private final TextPosition[] bobAt = new TextPosition[2];

    private void open(String text) throws java.io.IOException {
        a = new CollabDocument("a");
        ma = new DocumentModel(Document.fromString(text, Document.Format.TEXT));
        new DocSync(ma, a, "root/").seed();
        b = CollabDocument.fromSnapshot("b", a.snapshot());
        mb = new DocumentModel(new Document());
        sb = new DocSync(mb, b, "root/");
        sb.load();
        sb.setCaret(new DocSync.Caret() {
            @Override
            public TextPosition anchor() {
                return bobAt[0];
            }

            @Override
            public TextPosition caret() {
                return bobAt[1];
            }

            @Override
            public void select(TextPosition anchor, TextPosition caret) {
                bobAt[0] = anchor;
                bobAt[1] = caret;
            }
        });
    }

    private void exchange() {
        b.receiveAll(a.opsSince(b.getVersion()));
        a.receiveAll(b.opsSince(a.getVersion()));
    }

    private static String text(DocumentModel m) {
        return ((Paragraph) m.getDocument().get(0)).plainText();
    }

    private static TextPosition at(DocumentModel m, int offset) {
        return new TextPosition(((Paragraph) m.getDocument().get(0)).id, offset);
    }

    // Alice typed, Bob typed after her, and Alice's undo took Bob's word away for both.
    @Test
    public void undoRevertsOnlyYourOwnTyping() throws Exception {
        open("x");
        ma.insertText(at(ma, 1), "alice", null);
        exchange();
        mb.insertText(at(mb, text(mb).length()), "bob", null);
        exchange();
        assertEquals("xalicebob", text(ma));
        a.undo();
        exchange();
        assertEquals("xbob", text(ma), "Alice's undo removed her own word");
        assertEquals("xbob", text(mb), "and Bob sees the same");
    }

    private void bobTypes(String s) {
        TextPosition at = mb.insertText(bobAt[1], s, null);
        bobAt[0] = at;
        bobAt[1] = at;
    }

    // Bob's caret at the end of "hello world1", Alice typed at the start, and Bob's next
    // key landed inside "world": his caret stayed at its old offset.
    @Test
    public void yourCaretMovesWithTextInsertedBeforeIt() throws Exception {
        open("hello world1");
        bobAt[0] = at(mb, 12);
        bobAt[1] = at(mb, 12);
        ma.insertText(at(ma, 0), "PRE ", null);
        exchange();
        bobTypes("2");
        exchange();
        assertEquals("PRE hello world12", text(mb));
        assertEquals("PRE hello world12", text(ma));
        // and a deletion before it pulls it back
        ma.delete(at(ma, 0), at(ma, 4));
        exchange();
        bobTypes("3");
        exchange();
        assertEquals("hello world123", text(ma));
    }

    // Bob at the end of "one two", Alice pressed Enter after "one", and what Bob typed next
    // went to the end of "one": the caret stayed in the first paragraph.
    @Test
    public void yourCaretGoesWithItsTextWhenSomeoneSplitsTheParagraph() throws Exception {
        open("one two");
        bobAt[0] = at(mb, 7);
        bobAt[1] = at(mb, 7);
        ma.splitParagraph(at(ma, 3));
        exchange();
        assertEquals(2, mb.getDocument().size());
        bobTypes("ZZ");
        exchange();
        assertEquals("one", ((Paragraph) ma.getDocument().get(0)).plainText());
        assertEquals(" twoZZ", ((Paragraph) ma.getDocument().get(1)).plainText(), "Bob's text followed his caret");
        assertEquals(" twoZZ", ((Paragraph) mb.getDocument().get(1)).plainText());
    }
}
