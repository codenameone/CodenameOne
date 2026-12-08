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

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Pages arranged across rows, and formatting marks.
class PageArrangementTest extends UITestBase {
    private DocumentView view(int paragraphs) {
        List<Block> blocks = new ArrayList<Block>();
        for (int i = 0; i < paragraphs; i++) {
            blocks.add(DocumentLayoutTest.para("p" + i, "Line\tnumber " + i + " of the text"));
        }
        DocumentView v = new DocumentView(new DocumentModel(new Document(blocks, null, null, 10)));
        Form f = new Form();
        f.add(v);
        f.show();
        flushSerialCalls();
        v.setWidth(2000);
        v.setHeight(1500);
        return v;
    }

    private static int[] first(DocumentView v, int page) {
        LayoutItem it = null;
        for (LayoutItem i : v.getLayout().getPage(page).getItems()) {
            if (i.kind == LayoutItem.TEXT && i.paragraphId != null) {
                it = i;
                break;
            }
        }
        int[] b = v.itemBounds(page, it);
        return new int[] {b[0], b[1], b[2], b[3], Integer.parseInt(it.paragraphId.substring(1))};
    }

    @FormTest
    void pagesSitSideBySideAndHitTestByColumn() {
        DocumentView v = view(600);
        assertTrue(v.getLayout().getPageCount() >= 3, "pages " + v.getLayout().getPageCount());
        int[] a = first(v, 0);
        int[] b = first(v, 1);
        assertTrue(b[1] > a[1], "stacked pages go down");
        v.setPagesAcross(2);
        assertEquals(2, v.getPagesAcross());
        a = first(v, 0);
        b = first(v, 1);
        int[] c = first(v, 2);
        assertEquals(a[1], b[1], "the second page shares the first one's row");
        assertTrue(b[0] > a[0] + a[2], "and sits to its right");
        assertTrue(c[1] > a[1], "the third starts the next row");
        TextPosition hit = v.positionAt(b[0] + 1, b[1] + b[3] / 2);
        assertEquals("p" + b[4], hit.paragraphId);
        v.setPagesAcross(0);
        int[] last = first(v, v.getLayout().getPageCount() - 1);
        assertEquals(a[1], last[1], "one row holds every page");
    }

    /// The scrollable height reaches the bottom of a last row that is not full. It stopped at
    /// that row's top, so with two pages across and an odd count the last page could not be
    /// scrolled to.
    @FormTest
    void aPartLastRowCanBeScrolledTo() {
        DocumentView v = view(600);
        v.setPagesAcross(2);
        int n = v.getLayout().getPageCount();
        if (n % 2 == 0) {
            v = view(450);
            v.setPagesAcross(2);
            n = v.getLayout().getPageCount();
        }
        assertTrue(n % 2 == 1, "an odd page count: " + n);
        int[] last = first(v, n - 1);
        int bottom = last[1] + v.getOffsetY() - v.getAbsoluteY();
        assertTrue(v.getContentHeight() > bottom, "content height " + v.getContentHeight() + " reaches "
                + bottom);
    }

    @FormTest
    void marksPaintOnlyWhenShown() {
        DocumentView v = view(3);
        Image img = Image.createImage(600, 300);
        v.paintComponent(img.getGraphics());
        assertEquals(0, v.marksPainted);
        v.setShowMarks(true);
        assertTrue(v.isShowMarks());
        v.paintComponent(img.getGraphics());
        // each paragraph has four spaces, a tab and its pilcrow
        assertEquals(18, v.marksPainted);
    }
}
