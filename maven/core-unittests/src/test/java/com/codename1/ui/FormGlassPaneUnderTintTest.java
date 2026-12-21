/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.ui;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.geom.Rectangle;

import static org.junit.jupiter.api.Assertions.assertEquals;

/// A form under a dialog is painted as that dialog's background through `Form.paint`, and
/// its glass pane has to be painted with it: an editor recolouring its page in a glass pane
/// showed the page unrecoloured for as long as any dialog was up.
class FormGlassPaneUnderTintTest extends UITestBase {

    @FormTest
    void aTintedFormPaintsItsGlassPaneOnceBeforeTheTint() {
        Form f = new Form("Under a dialog");
        final int[] calls = new int[1];
        f.setGlassPane(new Painter() {
            @Override
            public void paint(Graphics g, Rectangle rect) {
                calls[0]++;
            }
        });
        f.setTintColor(0x80000000);
        f.show();
        f.tint = true;
        Image img = Image.createImage(f.getWidth(), f.getHeight(), 0xffffffff);
        f.paintComponent(img.getGraphics(), true);
        assertEquals(1, calls[0], "the glass pane of a form under a dialog must be painted exactly once");

        calls[0] = 0;
        f.paint(img.getGraphics());
        assertEquals(1, calls[0], "a dialog paints the form under it with paint(); its glass pane was left out");
        f.tint = false;
    }
}
