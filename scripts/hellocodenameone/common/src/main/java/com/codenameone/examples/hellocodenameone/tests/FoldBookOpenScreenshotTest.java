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
package com.codenameone.examples.hellocodenameone.tests;

import com.codename1.ui.Container;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FoldLayout;
import com.codename1.ui.layouts.Layout;

/// A list/detail screen on a book-style foldable: closed, only the list shows; opened, the list
/// stays on the left of the vertical hinge and the detail pane slides in on the right.
public class FoldBookOpenScreenshotTest extends AbstractFoldAnimationScreenshotTest {
    @Override
    protected Layout createFoldLayout() {
        return new FoldLayout(FoldLayout.FALLBACK_PRIMARY_ONLY);
    }

    @Override
    protected void populate(Container c) {
        Container list = new Container(BoxLayout.y());
        for (int i = 0; i < 4; i++) {
            list.add(tile("Item " + (i + 1), PALETTE[i]));
        }
        Container detail = new Container(BoxLayout.y());
        detail.add(tile("Detail", PALETTE[5]));
        detail.add(tile("Body", PALETTE[4]));
        c.add(FoldLayout.PRIMARY, list);
        c.add(FoldLayout.SECONDARY, detail);
    }

    @Override
    protected boolean isVerticalHinge() {
        return true;
    }
}
