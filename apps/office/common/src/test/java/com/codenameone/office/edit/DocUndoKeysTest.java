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
package com.codenameone.office.edit;

import com.codename1.testing.junit.CodenameOneTest;
import com.codename1.ui.TextInputClient;
import com.codename1.wordprocessing.DocumentModel;
import com.codename1.wordprocessing.DocumentView;
import com.codename1.wordprocessing.Paragraph;
import com.codename1.wordprocessing.TextPosition;
import com.codenameone.office.model.PartKind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// Cmd+Z in a document goes to the host's history, as the Edit menu's Undo does. In a
/// shared document that is the person's own undo; the view's own undo restored the document
/// as it was before the last edit, which took back whatever a collaborator had typed since.
@CodenameOneTest
public class DocUndoKeysTest {
    @Test
    public void commandZInADocumentUndoesThroughTheHost() throws Throwable {
        DocCommandsTest.onEdt(() -> {
            PartEditors.DocEditor ed = (PartEditors.DocEditor) PartEditors.open(PartKind.DOCUMENT,
                    PartKind.DOCUMENT.empty());
            DocumentView view = ed.getView();
            DocumentModel m = view.getModel();
            Paragraph p = (Paragraph) m.getDocument().get(0);
            m.insertText(new TextPosition(p.id, 0), "alice", null);
            final int[] calls = new int[2];
            ed.setHistoryActions(() -> calls[0]++, () -> calls[1]++);
            view.onKeyCommand(TextInputClient.KEY_UNDO, TextInputClient.MOD_CTRL);
            view.onKeyCommand(TextInputClient.KEY_REDO, TextInputClient.MOD_CTRL);
            assertEquals(1, calls[0], "the host's undo ran");
            assertEquals(1, calls[1], "the host's redo ran");
            assertEquals("alice", ((Paragraph) m.getDocument().get(0)).plainText(), "and not the model's own");
        });
    }
}
