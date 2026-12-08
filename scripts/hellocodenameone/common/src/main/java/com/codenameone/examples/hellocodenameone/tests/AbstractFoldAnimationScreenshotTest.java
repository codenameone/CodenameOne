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
import com.codename1.ui.DevicePosture;
import com.codename1.ui.FoldState;
import com.codename1.ui.Graphics;
import com.codename1.ui.Label;
import com.codename1.ui.animations.ComponentAnimation;
import com.codename1.ui.geom.Rectangle;
import com.codename1.ui.layouts.Layout;
import com.codename1.ui.plaf.Style;

/// Films a fold-aware layout adapting as a foldable device opens or folds.
///
/// The container starts laid out with no separating fold; the layout is then handed the fold
/// (a vertical hinge for a book or dual-screen device, a horizontal one for a flip phone or table
/// top posture) and animated into place with `createAnimateLayout` -- exactly what a `Form` does
/// when `Display.postureChanged()` reports the fold, see `Form.onFoldChanged`. Driving the
/// layout with an explicit `FoldState` keeps the film identical on every port, none of which
/// runs on a foldable device in CI.
///
/// The hinge is drawn over each frame as a dark band that fades in with the animation, so the
/// strip reads as the screen creasing while the content moves off the crease.
public abstract class AbstractFoldAnimationScreenshotTest extends AbstractContainerAnimationScreenshotTest {
    protected static final int[] PALETTE = {0xef476f, 0xffd166, 0x06d6a0, 0x118ab2, 0x073b4c, 0x8338ec};

    private Container foldContainer;
    private Rectangle hinge;

    /// The fold-aware layout under test.
    protected abstract Layout createFoldLayout();

    /// Adds the content to the container that uses `createFoldLayout()`.
    protected abstract void populate(Container c);

    /// True to fold along a vertical hinge (book / dual screen), false for a horizontal one
    /// (flip phone / table top).
    protected abstract boolean isVerticalHinge();

    @Override
    protected Container buildContainer(int frameWidth, int frameHeight) {
        Layout l = createFoldLayout();
        l.setFoldState(FoldState.NONE);
        Container c = new Container(l);
        Style cs = c.getAllStyles();
        cs.setBgColor(0xfafafa);
        cs.setBgTransparency(255);
        cs.setPaddingUnit(Style.UNIT_TYPE_PIXELS);
        cs.setPadding(0, 0, 0, 0);
        cs.setMarginUnit(Style.UNIT_TYPE_PIXELS);
        cs.setMargin(0, 0, 0, 0);
        populate(c);
        foldContainer = c;
        return c;
    }

    @Override
    protected ComponentAnimation startAnimation(Container container, int duration) {
        int w = container.getWidth();
        int h = container.getHeight();
        if (isVerticalHinge()) {
            int hw = Math.max(4, w / 24);
            hinge = new Rectangle(w / 2 - hw / 2, 0, hw, h);
        } else {
            int hh = Math.max(4, h / 24);
            hinge = new Rectangle(0, h / 2 - hh / 2, w, hh);
        }
        container.getLayout().setFoldState(new FoldState(DevicePosture.POSTURE_HALF_OPENED,
                isVerticalHinge() ? DevicePosture.FOLD_ORIENTATION_VERTICAL
                        : DevicePosture.FOLD_ORIENTATION_HORIZONTAL,
                true, hinge));
        return container.createAnimateLayout(duration);
    }

    @Override
    protected void renderFrame(Graphics g, int width, int height, double progress, int frameIndex) {
        super.renderFrame(g, width, height, progress, frameIndex);
        if (hinge == null || foldContainer == null) {
            return;
        }
        int alpha = g.getAlpha();
        g.setAlpha((int) (40 + 180 * progress));
        g.setColor(0x202020);
        g.fillRect(foldContainer.getAbsoluteX() + hinge.getX(), foldContainer.getAbsoluteY() + hinge.getY(),
                hinge.getWidth(), hinge.getHeight());
        g.setAlpha(alpha);
    }

    @Override
    protected void finishCapture() {
        foldContainer = null;
        hinge = null;
        super.finishCapture();
    }

    @Override
    protected String getHostTitle() {
        return "Fold";
    }

    /// A solid, pixel-styled tile, so the scene renders the same on every port whatever unit the
    /// theme declares its paddings in (see `AnimateLayoutScreenshotTest`).
    protected static Label tile(String text, int color) {
        Label tile = new Label(text);
        Style ts = tile.getAllStyles();
        ts.setBgColor(color);
        ts.setFgColor(0xffffff);
        ts.setBgTransparency(255);
        ts.setMarginUnit(Style.UNIT_TYPE_PIXELS);
        ts.setPaddingUnit(Style.UNIT_TYPE_PIXELS);
        ts.setMargin(4, 4, 4, 4);
        ts.setPadding(12, 12, 12, 12);
        return tile;
    }
}
