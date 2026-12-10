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
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FoldLayout;
import com.codename1.ui.layouts.Layout;

/// A media screen moving into table-top posture: flat, the player and its controls sit side by
/// side; half folded along a horizontal hinge, the player moves above the crease and the controls
/// below it, like a laptop.
public class FoldTableTopScreenshotTest extends AbstractFoldAnimationScreenshotTest {
    @Override
    protected Layout createFoldLayout() {
        return new FoldLayout(FoldLayout.FALLBACK_SPLIT);
    }

    @Override
    protected void populate(Container c) {
        Container player = new Container(new BorderLayout());
        player.add(BorderLayout.CENTER, tile("Player", PALETTE[3]));
        Container controls = new Container(BoxLayout.y());
        controls.add(tile("Play", PALETTE[2]));
        controls.add(tile("Seek", PALETTE[1]));
        c.add(FoldLayout.PRIMARY, player);
        c.add(FoldLayout.SECONDARY, controls);
    }

    @Override
    protected boolean isVerticalHinge() {
        return false;
    }
}
