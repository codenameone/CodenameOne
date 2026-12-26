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

import com.codename1.junit.UITestBase;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VersionPieceRestoreTest extends UITestBase {
    private static Document doc(String... idText) {
        List<Block> b = new ArrayList<Block>();
        for (int i = 0; i < idText.length; i += 2) {
            b.add(new Paragraph(idText[i], RichText.of(idText[i + 1])));
        }
        return new Document(b, null, null, 10);
    }

    @Test
    void changedBlocksNamesAddedAndEditedOnly() {
        Document v1 = doc("p1", "One", "p2", "Two", "p3", "Three");
        Document v2 = doc("p1", "One", "p2", "Two edited", "p4", "Four");
        List<String> changed = DocumentCompare.changedBlocks(v1, v2);
        assertEquals(2, changed.size());
        assertEquals("p2", changed.get(0));
        assertEquals("p4", changed.get(1));
    }

    @Test
    void restoreOneParagraphLeavesTheRestAndUndoes() {
        Document v1 = doc("p1", "One", "p2", "Two", "p3", "Three");
        DocumentModel m = new DocumentModel(doc("p1", "One new", "p2", "Two edited", "p3", "Three"));
        assertTrue(DocumentCompare.restoreBlock(m, v1, "p2"));
        assertEquals("One new", ((Paragraph) m.getDocument().blocks.get(0)).text.plainText());
        assertEquals("Two", ((Paragraph) m.getDocument().blocks.get(1)).text.plainText());
        assertTrue(m.canUndo());
        m.undo();
        assertEquals("Two edited", ((Paragraph) m.getDocument().blocks.get(1)).text.plainText());
    }

    @Test
    void restoreDeletedParagraphGoesBackAfterItsPredecessor() {
        Document v1 = doc("p1", "One", "p2", "Two", "p3", "Three");
        DocumentModel m = new DocumentModel(doc("p1", "One", "p3", "Three"));
        assertTrue(DocumentCompare.restoreBlock(m, v1, "p2"));
        assertEquals(3, m.getDocument().blocks.size());
        assertEquals("p2", m.getDocument().blocks.get(1).id());
        assertFalse(DocumentCompare.restoreBlock(m, v1, "nope"));
    }
}
