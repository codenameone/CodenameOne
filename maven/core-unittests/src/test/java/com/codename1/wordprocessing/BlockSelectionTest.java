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
import com.codename1.ui.Display;
import com.codename1.ui.ClipboardContent;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Block (column) selection: a rectangle across lines copies the same columns of each line.
class BlockSelectionTest extends UITestBase {
    @Test
    void rectangleCopiesColumnsOfEachLine() {
        DocumentView v = new DocumentView(DocumentEditingTest.doc(
                DocumentEditingTest.para("a", "0123456"), DocumentEditingTest.para("b", "7890123"),
                DocumentEditingTest.para("c", "4567890")));
        v.setMeasurer(new PdfMeasurer());
        v.setZoom(4);
        v.setWidth(4000);
        v.setHeight(4000);
        int[] from = v.rectForPosition(new TextPosition("a", 2));
        int[] to = v.rectForPosition(new TextPosition("c", 4));
        int ox = v.getAbsoluteX();
        int oy = v.getAbsoluteY();
        v.setBlockSelection(from[0] - ox, from[1] - oy + from[3] / 2,
                to[0] - ox, to[1] - oy + to[3] / 2);
        assertTrue(v.hasBlockSelection());
        assertEquals("23\n90\n67", v.getBlockSelectionText(), java.util.Arrays.toString(from) + java.util.Arrays.toString(to));
        v.copySelection();
        ClipboardContent c = Display.getInstance().getClipboardContent();
        assertEquals("23\n90\n67", c.getText(ClipboardContent.MIME_TEXT));
        v.setCaret(new TextPosition("a", 0));
        assertFalse(v.hasBlockSelection());
    }
}
