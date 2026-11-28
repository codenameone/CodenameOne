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

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DocumentReconcilerTest {
    private static Document md(String s) throws Exception {
        return Document.fromString(s, Document.Format.MARKDOWN);
    }

    @Test
    void editedSourceKeepsTheIdsOfEveryBlockItTouches() throws Exception {
        DocumentModel model = new DocumentModel(md("# Title\n\nFirst.\n\nSecond.\n\nThird.\n"));
        List<Block> before = model.getDocument().blocks;
        DocumentReconciler r = new DocumentReconciler(Document.Format.MARKDOWN);
        assertTrue(r.apply(model, md("# Title\n\nFirst.\n\nSecond, **edited**.\n\nNew.\n\nThird.\n")));
        List<Block> after = model.getDocument().blocks;
        assertEquals(before.size() + 1, after.size());
        for (int i = 0; i < 3; i++) {
            assertEquals(before.get(i).id(), after.get(i).id(), "block " + i);
        }
        assertEquals(before.get(3).id(), after.get(4).id());
        assertFalse(before.get(3).id().equals(after.get(3).id()) || before.get(2).id().equals(after.get(3).id()));
        assertTrue(((Paragraph) after.get(2)).text.plainText().startsWith("Second, edited"));
    }

    @Test
    void unchangedSourceChangesNothing() throws Exception {
        String src = "First.\n\nSecond.\n";
        DocumentModel model = new DocumentModel(md(src));
        Document doc = model.getDocument();
        assertFalse(new DocumentReconciler(Document.Format.MARKDOWN).apply(model, md(src)));
        assertSame(doc, model.getDocument());
    }

    @Test
    void deletionsAreUndoneInOneStep() throws Exception {
        DocumentModel model = new DocumentModel(md("A.\n\nB.\n\nC.\n"));
        String ids = model.getDocument().blocks.get(0).id();
        new DocumentReconciler(Document.Format.MARKDOWN).apply(model, md("A.\n"));
        assertEquals(1, model.getDocument().blocks.size());
        assertEquals(ids, model.getDocument().blocks.get(0).id());
        model.undo();
        assertEquals(3, model.getDocument().blocks.size());
    }
}
