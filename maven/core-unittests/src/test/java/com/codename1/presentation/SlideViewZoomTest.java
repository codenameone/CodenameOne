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
package com.codename1.presentation;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.Form;
import com.codename1.ui.layouts.BorderLayout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlideViewZoomTest extends UITestBase {

    @FormTest
    void zoomScalesTheSlideAndClamps() {
        PresentationModel model = new PresentationModel(Decks.everything());
        SlideView v = new SlideView(model);
        Form f = new Form("z", new BorderLayout());
        f.add(BorderLayout.CENTER, v);
        f.setWidth(1000);
        f.setHeight(800);
        f.revalidate();
        float fit = v.slideArea()[2];
        v.setZoom(2);
        assertEquals(fit * 2, v.slideArea()[2], fit * 0.01f);
        v.setZoom(100);
        assertEquals(4f, v.getZoom(), 0.001f);
        v.setZoom(0);
        assertEquals(0.25f, v.getZoom(), 0.001f);
        v.setGrid(18);
        assertEquals(18f, v.getGrid(), 0.001f);
        v.setGuides(true);
        assertTrue(v.isGuides());
        v.setSorterShown(true);
        assertTrue(v.isSorterShown());
        f.revalidate();
        v.setSorterShown(false);
        assertTrue(!v.isSorterShown());
    }
}
