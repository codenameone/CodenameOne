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
import com.codename1.ui.Image;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Selecting text by pointer, as a person does it: long presses, drags from the touch
/// handles, cut and paste, with the page painted between gestures the way the screen
/// paints it.
class DocumentViewTouchSelectionTest extends UITestBase {

    private DocumentView show(boolean mouse) {
        Block[] blocks = new Block[30];
        for (int i = 0; i < blocks.length; i++) {
            blocks[i] = DocumentEditingTest.para("p" + i,
                    i % 3 == 0 ? "" : "the quick brown fox " + i + " jumps over the lazy dog");
        }
        DocumentView v = new DocumentView(DocumentEditingTest.doc(blocks));
        v.setEditable(true);
        v.setDragEdits(mouse);
        Form f = new Form("t", new BorderLayout());
        f.add(BorderLayout.CENTER, v);
        f.show();
        f.setSize(new Dimension(800, 600));
        f.revalidate();
        paint(v);
        return v;
    }

    // one canvas for every paint: a new 800x600 image for each of the 800 rounds was most of
    // what the test allocated, and under a loaded machine the collector it kept busy pushed a
    // 1.5 second run past the EDT's five second limit, caught each time inside that allocation
    private Image canvas;

    private void paint(DocumentView v) {
        if (canvas == null) {
            canvas = Image.createImage(800, 600);
        }
        v.getComponentForm().paintComponent(canvas.getGraphics(), true);
    }

    // the middle of the caret at a position, on the screen (rectForPosition answers in
    // screen coordinates already)
    private static int[] at(DocumentView v, String id, int k) {
        int[] r = v.rectForPosition(new TextPosition(id, k));
        return new int[] {r[0], r[1] + r[3] / 2};
    }

    @FormTest
    void holdingTheMouseButtonIsADragNotATouchSelection() {
        DocumentView v = show(true);
        Form f = v.getComponentForm();
        int[] p = at(v, "p1", 6);
        f.pointerPressed(p[0], p[1]);
        f.longPointerPress(p[0], p[1]);
        f.pointerReleased(p[0], p[1]);
        // a finger's long press selects the word and shows the handles; a mouse held still
        // only places the caret, as it would on any desktop
        assertNull(v.getSelection(), "no word selected under a held mouse button");
    }

    private static String selected(DocumentView v) {
        TextPosition[] sel = v.getSelection();
        if (sel == null) {
            return null;
        }
        String t = v.getModel().findParagraph(sel[0].paragraphId).text.plainText();
        return sel[0].paragraphId.equals(sel[1].paragraphId) ? t.substring(sel[0].offset, sel[1].offset)
                : sel[0] + ".." + sel[1];
    }

    /// A long press selected from the start of the word to the finger: the surface hands the
    /// press point straight back as a move, and every move re-selected from the word's start,
    /// so a press in the middle of "quick" selected "qu" on every device.
    @FormTest
    void aLongPressSelectsTheWholeWordAndADragExtendsItByWords() {
        DocumentView v = show(false);
        Form f = v.getComponentForm();
        // "the quick brown fox 1 jumps over the lazy dog": the press lands inside "quick"
        int[] p = at(v, "p1", 6);
        f.pointerPressed(p[0], p[1]);
        f.longPointerPress(p[0], p[1]);
        assertEquals("quick", selected(v), "the press selects the word it lands in");
        int[] jitter = at(v, "p1", 7);
        f.pointerDragged(new int[] {jitter[0]}, new int[] {jitter[1]});
        assertEquals("quick", selected(v), "a finger moving inside the word keeps all of it");
        int[] later = at(v, "p1", 17);
        f.pointerDragged(new int[] {later[0]}, new int[] {later[1]});
        assertEquals("quick brown fox", selected(v), "a drag past the word extends to whole words");
        int[] earlier = at(v, "p1", 1);
        f.pointerDragged(new int[] {earlier[0]}, new int[] {earlier[1]});
        assertEquals("the quick", selected(v), "a drag back past its start keeps the word and takes the earlier one");
        f.pointerReleased(earlier[0], earlier[1]);
        assertEquals("the quick", selected(v));
    }

    @FormTest
    void handlesCutAndPasteNeverIndexOutsideTheText() {
        DocumentView v = show(false);
        Form f = v.getComponentForm();
        Random r = new Random(7);
        int handleDrags = 0;
        for (int round = 0; round < 800; round++) {
            String id = "p" + (1 + r.nextInt(28));
            if (v.getModel().findParagraph(id) == null) {
                continue;
            }
            int len = v.getModel().findParagraph(id).text.plainText().length();
            int[] p = at(v, id, len == 0 ? 0 : r.nextInt(len + 1));
            int op = r.nextInt(7);
            switch (op) {
                case 0:
                case 1:
                    f.pointerPressed(p[0], p[1]);
                    f.longPointerPress(p[0], p[1]);
                    f.pointerReleased(p[0], p[1]);
                    break;
                case 2:
                case 3: {
                    // a drag from one of the handles, which sit at the selection's ends
                    TextPosition[] sel = v.getSelection();
                    if (sel == null) {
                        break;
                    }
                    int[] h = v.rectForPosition(sel[r.nextBoolean() ? 0 : 1]);
                    int hx = v.getAbsoluteX() + h[0];
                    int hy = v.getAbsoluteY() + (r.nextBoolean() ? h[1] - 6 : h[1] + h[3] + 6);
                    handleDrags++;
                    f.pointerPressed(hx, hy);
                    f.pointerDragged(new int[] {(hx + p[0]) / 2}, new int[] {(hy + p[1]) / 2});
                    f.pointerDragged(new int[] {p[0]}, new int[] {p[1]});
                    f.pointerReleased(p[0], p[1]);
                    break;
                }
                case 4:
                    v.cutSelection();
                    break;
                case 5:
                    v.pasteClipboard();
                    break;
                default:
                    v.getModel().undo();
                    break;
            }
            paint(v);
            check(v, round, op);
        }
        // the long presses really selected, so the drags really started on handles
        assertTrue(handleDrags > 20, "handle drags " + handleDrags);
    }

    private static void check(DocumentView v, int round, int op) {
        TextPosition c = v.getCaret();
        TextPosition[] sel = v.getSelection();
        TextPosition[] all = sel == null ? new TextPosition[] {c} : new TextPosition[] {c, sel[0], sel[1]};
        for (TextPosition t : all) {
            if (t == null) {
                continue;
            }
            Paragraph p = v.getModel().findParagraph(t.paragraphId);
            if (p == null || t.offset < 0 || t.offset > p.text.length()) {
                throw new AssertionError("round " + round + " op " + op + " left " + t
                        + " in " + (p == null ? "no paragraph" : p.text.length() + " chars"));
            }
        }
    }
}
