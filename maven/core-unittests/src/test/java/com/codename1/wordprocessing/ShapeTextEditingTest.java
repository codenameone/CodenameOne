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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Text in a floating text box is edited in place, with a caret turned with vertical text.
class ShapeTextEditingTest extends UITestBase {
    private static DocumentView view(DrawingShape shape) {
        Picture box = Picture.shape("i1", shape, 60, 200).withWrap(Picture.SQUARE, Picture.LEFT, 0, 9);
        DocumentView v = new DocumentView(DocumentEditingTest.doc(
                new Paragraph("a", RichText.of(box, TextStyle.DEFAULT).append(RichText.of("Body")))));
        v.setMeasurer(new PdfMeasurer());
        v.setZoom(2);
        v.setWidth(3000);
        v.setHeight(3000);
        return v;
    }

    private static String text(DocumentView v) {
        Inline o = v.getModel().findParagraph("a").text.objectAt(0);
        return o instanceof Picture ? ((Picture) o).shape.text : null;
    }

    @Test
    void typingAndDeletingEditTheBoxText() {
        DocumentView v = view(DrawingShape.textBox("abc"));
        assertTrue(v.editShapeText("i1"));
        assertEquals(3, v.getShapeTextCaret());
        v.typeText("d");
        assertEquals("abcd", text(v));
        v.setShapeTextCaret(0);
        v.deleteForward();
        v.typeText("X");
        assertEquals("Xbcd", text(v));
        v.deleteBackward();
        assertEquals("bcd", text(v));
        assertEquals("Body", v.getModel().findParagraph("a").text.plainText().substring(1),
                "the body text is untouched");
        assertTrue(v.getModel().undo());
        assertEquals("Xbcd", text(v));
        v.closeShapeText();
        assertNull(v.getEditedShapeId());
    }

    @Test
    void upwardCaretRunsUpTheBoxAndHitTestingMapsBack() {
        DocumentView v = view(DrawingShape.textBox("abcdef").withUpwardText());
        assertTrue(v.editShapeText("i1"));
        v.setShapeTextCaret(0);
        float[] start = v.getShapeCaretLine();
        v.setShapeTextCaret(6);
        float[] end = v.getShapeCaretLine();
        // upward text: the caret is a horizontal line, and moves up as the text grows
        assertEquals(start[1], start[3], 0.5f);
        assertTrue(Math.abs(start[2] - start[0]) > 2, "the caret is turned across the box");
        assertTrue(end[1] < start[1] - 2, "later text is higher up");
        assertEquals(start[0], end[0], 0.5f);
        for (int k = 0; k <= 6; k += 3) {
            v.setShapeTextCaret(k);
            float[] c = v.getShapeCaretLine();
            int x = Math.round((c[0] + c[2]) / 2);
            int y = Math.round((c[1] + c[3]) / 2);
            assertEquals(k, v.shapeTextOffsetAt(x, y), "a tap on the caret's place finds offset " + k);
        }
        v.typeText("!");
        assertEquals("abcdef!", text(v));
    }

    @Test
    void aSingleTapInATextBoxStartsEditingIt() {
        DocumentView v = view(DrawingShape.textBox("abc"));
        int[] b = null;
        for (LayoutItem it : v.getLayout().getPage(0).getItems()) {
            if (it.picture != null && "i1".equals(it.picture.id)) {
                b = v.itemBounds(0, it);
            }
        }
        assertTrue(b != null);
        assertTrue(v.shapeTap(b[0] + b[2] / 2, b[1] + 4, false));
        assertEquals("i1", v.getEditedShapeId());
        v.typeText("Z");
        assertTrue(text(v).indexOf('Z') >= 0, text(v));
    }

    @Test
    void notADrawingIsNotEdited() {
        DocumentView v = view(DrawingShape.textBox("abc"));
        assertFalse(v.editShapeText("nope"));
        assertNull(v.getShapeCaretLine());
    }
}
