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
package com.codename1.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.codename1.junit.FormTest;
import com.codename1.junit.UITestBase;
import com.codename1.ui.layouts.BoxLayout;
import java.util.ArrayList;
import java.util.List;

/// What `cn1:ui-diff` learns from the framework about a layout in the middle of an animation.
class LayoutTraceTest extends UITestBase {
    @FormTest
    void tellsOfEveryContainerAlsoOneThatOverridesLaidOut() {
        Form f = new Form("Trace", BoxLayout.y());
        Container own = new Container(BoxLayout.y()) {
            @Override
            protected void laidOut() {
                // Without super, as components of applications have it.
            }
        };
        own.add(new Label("in it"));
        f.add(own);
        f.show();
        final List<Container> told = new ArrayList<Container>();
        Container.setLayoutTrace(told::add);
        try {
            own.add(new Label("more"));
            own.setShouldCalcPreferredSize(true);
            f.revalidate();
        } finally {
            Container.setLayoutTrace(null);
        }
        assertTrue(told.contains(own), "was not told of " + own);
        int before = told.size();
        f.revalidate();
        assertEquals(before, told.size(), "still told after it was taken off");
    }
}
