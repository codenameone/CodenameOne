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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// A right-to-left title in a floating text box, anchored to a paragraph that holds only
/// the box: one caret while its text is edited, clicks that land where they were made, and
/// the platform's text input editing the box rather than the anchor paragraph.
class ShapeTextCaretAndInputTest extends UITestBase {
    // a placeholder Hebrew title, one line in a wide box
    private static final String TITLE = "\u05d0\u05d1\u05d2 \u05d3\u05d4\u05d5 \u05d6\u05d7";

    private static Form show(DocumentView v) {
        Form f = new Form("t", new BorderLayout());
        f.add(BorderLayout.CENTER, v);
        f.show();
        f.setSize(new Dimension(1400, 1000));
        f.revalidate();
        v.requestFocus();
        return f;
    }

    private static DocumentView titleView() {
        Picture box = Picture.shape("tb", DrawingShape.textBox(TITLE), 400, 40)
                .withWrap(Picture.IN_FRONT, Picture.LEFT, 20, 20);
        Paragraph anchor = new Paragraph("p", RichText.of(box, TextStyle.DEFAULT)).withRtl(true);
        DocumentView v = new DocumentView(DocumentEditingTest.doc(anchor,
                DocumentLayoutTest.para("q", "\u05d8\u05d9").withRtl(true)));
        v.setMeasurer(new PdfMeasurer());
        v.setZoom(2);
        return v;
    }

    private static int[] boxBounds(DocumentView v) {
        for (LayoutItem it : v.getLayout().getPage(0).getItems()) {
            if (it.picture != null && "tb".equals(it.picture.id)) {
                return v.itemBounds(0, it);
            }
        }
        return null;
    }

    private static String boxText(DocumentView v) {
        Inline o = v.getModel().findParagraph("p").text.objectAt(0);
        return o instanceof Picture ? ((Picture) o).shape.text : null;
    }

    @FormTest
    void oneCaretAfterFocusAndAfterATapOnTheTitle() {
        DocumentView v = titleView();
        Form f = show(v);
        assertTrue(v.hasFocus());
        int afterFocus = v.paintedCaretCount();
        assertTrue(afterFocus <= 1, "carets after focus " + afterFocus);
        int[] b = boxBounds(v);
        assertNotNull(b);
        int x = v.getAbsoluteX() + b[0] + b[2] / 2;
        int y = v.getAbsoluteY() + b[1] + b[3] / 2;
        f.pointerPressed(x, y);
        f.pointerReleased(x, y);
        assertEquals("tb", v.getEditedShapeId());
        assertEquals(1, v.paintedCaretCount(), "exactly one caret while the title is edited");
    }

    @FormTest
    void rightToLeftShapeCaretRunsRightToLeftAndTapsMapBack() {
        DocumentView v = titleView();
        show(v);
        assertTrue(v.editShapeText("tb"));
        v.setShapeTextCaret(0);
        float[] start = v.getShapeCaretLine();
        v.setShapeTextCaret(TITLE.length());
        float[] end = v.getShapeCaretLine();
        assertTrue(end[0] < start[0] - 5, "offset 0 is at the right of a Hebrew line: " + start[0] + " vs " + end[0]);
        for (int k = 0; k <= TITLE.length(); k++) {
            v.setShapeTextCaret(k);
            float[] c = v.getShapeCaretLine();
            assertEquals(k, v.shapeTextOffsetAt(Math.round(c[0]), Math.round((c[1] + c[3]) / 2)), "offset " + k);
        }
    }

    @FormTest
    void textInputSessionTypesIntoTheBoxAtTheTappedOffset() {
        DocumentView v = titleView();
        Form f = show(v);
        assertTrue(v.editShapeText("tb"));
        // tap where the caret after the second letter is drawn
        v.setShapeTextCaret(2);
        float[] c = v.getShapeCaretLine();
        v.setShapeTextCaret(TITLE.length());
        int x = v.getAbsoluteX() + Math.round(c[0]);
        int y = v.getAbsoluteY() + Math.round((c[1] + c[3]) / 2);
        f.pointerPressed(x, y);
        f.pointerReleased(x, y);
        assertEquals(2, v.getShapeTextCaret());
        // the platform edits what the editing state reports, with the ranges it reports
        TextInputState st = v.getEditingState();
        assertEquals(TITLE, st.getText());
        assertEquals(2, st.getSelectionStart());
        int[] r = v.getCaretRect();
        assertTrue(Math.abs(r[0] - x) <= 2, "the native caret is the box's: " + r[0] + " vs " + x);
        v.replaceRange(st.getSelectionStart(), st.getSelectionEnd(), "Q");
        assertEquals(TITLE.substring(0, 2) + "Q" + TITLE.substring(2), boxText(v));
        assertEquals(1, v.getModel().findParagraph("p").text.length(), "the anchor paragraph is untouched");
        v.deleteSurroundingText(1, 0);
        assertEquals(TITLE, boxText(v));
        // a session that replays the state it was pushed changes nothing; replayed against
        // the anchor paragraph it deleted the text box
        TextInputState echo = v.getEditingState();
        v.replaceRange(0, echo.getText().length(), echo.getText());
        assertEquals(TITLE, boxText(v));
        assertEquals("tb", v.getEditedShapeId());
    }

    @FormTest
    void clickInACenteredRightToLeftParagraphTypesAtTheClick() {
        Paragraph p = DocumentLayoutTest.para("p", "\u05d0\u05d1\u05d2 \u05d3\u05d4\u05d5 \u05d6\u05d7")
                .withRtl(true).withAlign(Paragraph.CENTER);
        DocumentView v = new DocumentView(DocumentEditingTest.doc(p));
        v.setMeasurer(new PdfMeasurer());
        v.setZoom(2);
        Form f = show(v);
        int[] r = v.rectForPosition(new TextPosition("p", 3));
        assertNotNull(r);
        f.pointerPressed(r[0], r[1] + r[3] / 2);
        f.pointerReleased(r[0], r[1] + r[3] / 2);
        assertEquals(new TextPosition("p", 3), v.getCaret());
        TextInputState st = v.getEditingState();
        v.replaceRange(st.getSelectionStart(), st.getSelectionEnd(), "Q");
        assertEquals(3, v.getModel().findParagraph("p").text.plainText().indexOf('Q'));
    }

    @FormTest
    void textOverflowingATinyBoxIsStillReachable() {
        // a long title in a box too short for even the smallest fitted size: the text wraps
        // and its later lines are painted below the box
        String text = TITLE + " " + TITLE + " " + TITLE;
        Picture box = Picture.shape("tb", DrawingShape.textBox(text), 60, 4)
                .withWrap(Picture.IN_FRONT, Picture.LEFT, 20, 20);
        DocumentView v = new DocumentView(DocumentEditingTest.doc(
                new Paragraph("p", RichText.of(box, TextStyle.DEFAULT)).withRtl(true)));
        v.setMeasurer(new PdfMeasurer());
        show(v);
        assertTrue(v.editShapeText("tb"));
        for (int k = 0; k <= text.length(); k++) {
            v.setShapeTextCaret(k);
            float[] c = v.getShapeCaretLine();
            int at = v.shapeTextOffsetAt(Math.round(c[0]), Math.round((c[1] + c[3]) / 2));
            v.setShapeTextCaret(at);
            float[] back = v.getShapeCaretLine();
            assertTrue(at >= 0 && Math.abs(back[0] - c[0]) <= 1 && Math.abs(back[1] - c[1]) <= 1,
                    "offset " + k + " came back as " + at);
        }
    }

    @FormTest
    void aNumberInsideRightToLeftTextKeepsItsOwnOrder() {
        com.codename1.ui.Font f = com.codename1.ui.Font.getDefaultFont();
        // two Hebrew letters, a space, 123, a space, a Hebrew letter
        String line = "\u05d0\u05d1 123 \u05d2";
        float after1 = LayoutPainter.caretX(f, line, 0, 4);
        float after2 = LayoutPainter.caretX(f, line, 0, 5);
        float after3 = LayoutPainter.caretX(f, line, 0, 6);
        // the digits read left to right inside the right-to-left line
        assertTrue(after1 < after2 && after2 < after3, after1 + " " + after2 + " " + after3);
        // and the number's right end is where the Hebrew before it ends
        assertEquals(LayoutPainter.caretX(f, line, 0, 3), after3, 0.5f);
        // the Hebrew after it goes on to the left of the number
        assertTrue(LayoutPainter.caretX(f, line, 0, 7) < after1);
    }
}
