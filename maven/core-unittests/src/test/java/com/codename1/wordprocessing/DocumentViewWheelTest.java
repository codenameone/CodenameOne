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
import com.codename1.ui.Display;
import com.codename1.ui.Form;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;

import static org.junit.jupiter.api.Assertions.assertTrue;

/// A wheel over a document scrolls the way it scrolls any other container. The document
/// viewer applied the delta with the opposite sign to Display's, and the Mac port negated
/// the delta too; the two cancelled in a document, so the home screen's list was the one
/// that scrolled against the trackpad.
class DocumentViewWheelTest extends UITestBase {

    @FormTest
    void aWheelScrollsADocumentLikeAnyContainer() {
        Block[] blocks = new Block[400];
        for (int i = 0; i < blocks.length; i++) {
            blocks[i] = DocumentEditingTest.para("p" + i, "line " + i);
        }
        DocumentView v = new DocumentView(DocumentEditingTest.doc(blocks));
        Form f = new Form("t", new BorderLayout());
        f.add(BorderLayout.CENTER, v);
        f.show();
        f.setSize(new Dimension(800, 600));
        f.revalidate();
        int before = v.getOffsetY();
        // negative is a drag upward, which reveals what is below, as in ScrollWheelGestureTest
        Display.getInstance().fireMouseWheelEvent(v.getAbsoluteX() + 100, v.getAbsoluteY() + 100,
                0, -120, true, 0);
        com.codename1.ui.DisplayTest.flushEdt();
        assertTrue(v.getOffsetY() > before, "the document moves down, as a container does");
    }
}
