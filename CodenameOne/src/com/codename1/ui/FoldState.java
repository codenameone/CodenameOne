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

import com.codename1.ui.geom.Rectangle;

/// An immutable snapshot of a foldable device's fold, expressed relative to one container.
///
/// Fold-aware layouts such as `com.codename1.ui.layouts.FoldLayout` read the hinge through this
/// class rather than through `DevicePosture` directly, so the same layout can be driven by the live
/// device (`#current(Component)`) or by an explicit state: a preview, a large tablet that wants a
/// "virtual hinge", or a test that runs on a device that does not fold at all.
///
/// ```java
/// FoldState book = new FoldState(DevicePosture.POSTURE_HALF_OPENED,
///         DevicePosture.FOLD_ORIENTATION_VERTICAL, true, new Rectangle(500, 0, 20, 1200));
/// if (book.isVerticalSeparation()) {
///     // two panes side by side, one on each side of the hinge
/// }
/// ```
public final class FoldState {
    /// The state of a device with no fold, or a fold that does not separate the screen.
    public static final FoldState NONE = new FoldState(DevicePosture.POSTURE_UNKNOWN,
            DevicePosture.FOLD_ORIENTATION_NONE, false, null);

    private final int posture;
    private final int orientation;
    private final boolean separating;
    private final int foldX;
    private final int foldY;
    private final int foldWidth;
    private final int foldHeight;
    private final boolean hasBounds;

    /// Creates a fold state.
    ///
    /// #### Parameters
    ///
    /// - `posture`: one of the `DevicePosture` `POSTURE_*` constants
    ///
    /// - `orientation`: one of the `DevicePosture` `FOLD_ORIENTATION_*` constants
    ///
    /// - `separating`: true when the fold splits the screen into two logical areas
    ///
    /// - `foldBounds`: the hinge bounds relative to the container being laid out, or null. A
    ///   zero-width (or zero-height) rectangle is a seamless fold line with no occluded area.
    public FoldState(int posture, int orientation, boolean separating, Rectangle foldBounds) {
        this.posture = posture;
        this.orientation = orientation;
        this.separating = separating;
        if (foldBounds != null) {
            hasBounds = true;
            foldX = foldBounds.getX();
            foldY = foldBounds.getY();
            foldWidth = foldBounds.getWidth();
            foldHeight = foldBounds.getHeight();
        } else {
            hasBounds = false;
            foldX = 0;
            foldY = 0;
            foldWidth = 0;
            foldHeight = 0;
        }
    }

    /// The live fold state of this device, with the hinge translated into the coordinate space of
    /// the given component.
    ///
    /// #### Parameters
    ///
    /// - `relativeTo`: the component whose coordinate space the hinge bounds use, or null for
    ///   display coordinates
    ///
    /// #### Returns
    ///
    /// the current fold state, `#NONE` on a device that does not fold
    public static FoldState current(Component relativeTo) {
        DevicePosture dp = DevicePosture.getInstance();
        if (!dp.isFoldable()) {
            return NONE;
        }
        Rectangle r = dp.getFoldBounds(null);
        if (r != null && relativeTo != null) {
            // getAbsoluteX/Y subtract the component's own scroll; a layout works in unscrolled
            // child coordinates, so add it back or the hinge would move as the container scrolls.
            int ax = relativeTo.getAbsoluteX() + relativeTo.getScrollX();
            int ay = relativeTo.getAbsoluteY() + relativeTo.getScrollY();
            r = new Rectangle(r.getX() - ax, r.getY() - ay,
                    r.getWidth(), r.getHeight());
        }
        return new FoldState(dp.getPosture(), dp.getFoldOrientation(), dp.isSeparating(), r);
    }

    /// The posture, one of the `DevicePosture` `POSTURE_*` constants.
    ///
    /// #### Returns
    ///
    /// the posture
    public int getPosture() {
        return posture;
    }

    /// The fold orientation, one of the `DevicePosture` `FOLD_ORIENTATION_*` constants.
    /// `FOLD_ORIENTATION_VERTICAL` is a book or dual-screen fold, `FOLD_ORIENTATION_HORIZONTAL` a
    /// flip or table-top fold.
    ///
    /// #### Returns
    ///
    /// the orientation
    public int getOrientation() {
        return orientation;
    }

    /// True when the fold splits the screen into two logical areas.
    ///
    /// #### Returns
    ///
    /// true for a separating fold
    public boolean isSeparating() {
        return separating;
    }

    /// True for a separating fold with known bounds and a vertical hinge: content belongs on the
    /// left and the right of it.
    ///
    /// #### Returns
    ///
    /// true for a vertical separating fold
    public boolean isVerticalSeparation() {
        return separating && hasBounds && orientation == DevicePosture.FOLD_ORIENTATION_VERTICAL;
    }

    /// True for a separating fold with known bounds and a horizontal hinge: content belongs above
    /// and below it.
    ///
    /// #### Returns
    ///
    /// true for a horizontal separating fold
    public boolean isHorizontalSeparation() {
        return separating && hasBounds && orientation == DevicePosture.FOLD_ORIENTATION_HORIZONTAL;
    }

    /// The hinge bounds in the coordinate space this state was created for.
    ///
    /// #### Returns
    ///
    /// a new rectangle, or null when the bounds are unknown
    public Rectangle getFoldBounds() {
        if (!hasBounds) {
            return null;
        }
        return new Rectangle(foldX, foldY, foldWidth, foldHeight);
    }

    /// The left (or top, for a horizontal fold) edge of the hinge.
    ///
    /// #### Returns
    ///
    /// the leading coordinate of the hinge along the axis it divides
    public int getFoldStart() {
        return orientation == DevicePosture.FOLD_ORIENTATION_HORIZONTAL ? foldY : foldX;
    }

    /// The right (or bottom, for a horizontal fold) edge of the hinge.
    ///
    /// #### Returns
    ///
    /// the trailing coordinate of the hinge along the axis it divides
    public int getFoldEnd() {
        return orientation == DevicePosture.FOLD_ORIENTATION_HORIZONTAL ? foldY + foldHeight : foldX + foldWidth;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof FoldState)) {
            return false;
        }
        FoldState f = (FoldState) o;
        return posture == f.posture && orientation == f.orientation && separating == f.separating
                && hasBounds == f.hasBounds && foldX == f.foldX && foldY == f.foldY
                && foldWidth == f.foldWidth && foldHeight == f.foldHeight;
    }

    @Override
    public int hashCode() {
        int h = posture;
        h = 31 * h + orientation;
        h = 31 * h + (separating ? 1 : 0);
        h = 31 * h + foldX;
        h = 31 * h + foldY;
        h = 31 * h + foldWidth;
        return 31 * h + foldHeight;
    }
}
