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
package com.codename1.ui.layouts;

import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.FoldState;
import com.codename1.ui.geom.Dimension;

/// Wraps any layout so that its children stay off the hinge of a foldable device.
///
/// The wrapped layout arranges the container as usual. When there is a separating fold, the
/// container's axis across the hinge is then divided at its middle and each half is mapped onto
/// the screen area on its own side of the hinge: a child wholly on one side is scaled into that
/// side, and a child straddling the middle goes to the side holding its center and stops at the
/// hinge. Content whose columns (or rows) divide evenly at the middle, such as a
/// `GridLayout` with an even number of columns, therefore splits cleanly into the two halves of a
/// book foldable or a half-opened flip phone, with nothing drawn under the crease.
///
/// Its `#getFoldBehavior()` is `#FOLD_ANIMATE`, so the form animates the content into place when
/// the device folds or unfolds.
///
/// ```java
/// Container gallery = new Container(new FoldAvoidingLayout(new GridLayout(3, 2)));
/// ```
public class FoldAvoidingLayout extends Layout {
    private final Layout delegate;
    private int foldBehavior = FOLD_ANIMATE;
    private int foldAnimationDuration = 300;

    /// Wraps a layout.
    ///
    /// #### Parameters
    ///
    /// - `delegate`: the layout that arranges the children
    public FoldAvoidingLayout(Layout delegate) {
        this.delegate = delegate;
    }

    /// The wrapped layout.
    ///
    /// #### Returns
    ///
    /// the layout that arranges the children
    public Layout getDelegate() {
        return delegate;
    }

    /// Sets how the form responds to a fold change, see `Layout#getFoldBehavior()`.
    ///
    /// #### Parameters
    ///
    /// - `foldBehavior`: `#FOLD_IGNORE`, `#FOLD_REVALIDATE` or `#FOLD_ANIMATE`
    public void setFoldBehavior(int foldBehavior) {
        this.foldBehavior = foldBehavior;
    }

    @Override
    public int getFoldBehavior() {
        return foldBehavior;
    }

    /// Sets the duration of the fold animation.
    ///
    /// #### Parameters
    ///
    /// - `foldAnimationDuration`: the duration in milliseconds
    public void setFoldAnimationDuration(int foldAnimationDuration) {
        this.foldAnimationDuration = foldAnimationDuration;
    }

    @Override
    public int getFoldAnimationDuration() {
        return foldAnimationDuration;
    }

    @Override
    public void layoutContainer(Container parent) {
        delegate.layoutContainer(parent);
        FoldState fold = getFoldState(parent);
        boolean vertical = fold.isVerticalSeparation();
        if (!vertical && !fold.isHorizontalSeparation()) {
            return;
        }
        // Map over the padded inner range, so asymmetric padding does not move the split.
        com.codename1.ui.plaf.Style st = parent.getStyle();
        boolean rtl = parent.isRTL();
        int lo = vertical ? st.getPaddingLeft(rtl) : st.getPaddingTop();
        int hi = vertical ? parent.getLayoutWidth() - parent.getSideGap() - st.getPaddingRight(rtl)
                : parent.getLayoutHeight() - parent.getBottomGap() - st.getPaddingBottom();
        if (hi - lo <= 1) {
            return;
        }
        int fs = Math.max(lo, Math.min(hi, fold.getFoldStart()));
        int fe = Math.max(fs, Math.min(hi, fold.getFoldEnd()));
        int mid = lo + (hi - lo) / 2;
        int count = parent.getComponentCount();
        for (int i = 0; i < count; i++) {
            Component c = parent.getComponentAt(i);
            int start = vertical ? c.getX() : c.getY();
            int end = start + (vertical ? c.getWidth() : c.getHeight());
            int newStart;
            int newEnd;
            if (start + end <= 2 * mid) {
                newStart = mapLow(start, lo, mid, fs);
                newEnd = Math.min(mapLow(end, lo, mid, fs), fs);
            } else {
                newStart = Math.max(mapHigh(start, mid, fe, hi), fe);
                newEnd = mapHigh(end, mid, fe, hi);
            }
            int len = Math.max(0, newEnd - newStart);
            if (vertical) {
                c.setX(newStart);
                c.setWidth(len);
            } else {
                c.setY(newStart);
                c.setHeight(len);
            }
        }
    }

    private static int mapLow(int v, int lo, int mid, int foldStart) {
        if (v >= mid) {
            return foldStart;
        }
        if (v <= lo) {
            return v;
        }
        return lo + (int) ((long) (v - lo) * (foldStart - lo) / (mid - lo));
    }

    private static int mapHigh(int v, int mid, int foldEnd, int hi) {
        if (v <= mid) {
            return foldEnd;
        }
        if (v >= hi) {
            return v;
        }
        return foldEnd + (int) ((long) (v - mid) * (hi - foldEnd) / (hi - mid));
    }

    @Override
    public Dimension getPreferredSize(Container parent) {
        Dimension d = delegate.getPreferredSize(parent);
        FoldState fold = getFoldState(parent);
        int hinge = Math.max(0, fold.getFoldEnd() - fold.getFoldStart());
        if (fold.isVerticalSeparation()) {
            return new Dimension(d.getWidth() + hinge, d.getHeight());
        }
        if (fold.isHorizontalSeparation()) {
            return new Dimension(d.getWidth(), d.getHeight() + hinge);
        }
        return d;
    }

    @Override
    public void addLayoutComponent(Object value, Component comp, Container c) {
        delegate.addLayoutComponent(value, comp, c);
    }

    @Override
    public void removeLayoutComponent(Component comp) {
        delegate.removeLayoutComponent(comp);
    }

    @Override
    public Object getComponentConstraint(Component comp) {
        return delegate.getComponentConstraint(comp);
    }

    @Override
    public Object cloneConstraint(Object constraint) {
        return delegate.cloneConstraint(constraint);
    }

    @Override
    public boolean isConstraintTracking() {
        return delegate.isConstraintTracking();
    }

    @Override
    public boolean isOverlapSupported() {
        return delegate.isOverlapSupported();
    }

    @Override
    public boolean obscuresPotential(Container parent) {
        return delegate.obscuresPotential(parent);
    }

    @Override
    public boolean equals(Object o) {
        return super.equals(o) && delegate.equals(((FoldAvoidingLayout) o).delegate)
                && foldBehavior == ((FoldAvoidingLayout) o).foldBehavior
                && foldAnimationDuration == ((FoldAvoidingLayout) o).foldAnimationDuration;
    }

    @Override
    public int hashCode() {
        return delegate.hashCode() * 31 + foldBehavior;
    }

    @Override
    public String toString() {
        return "FoldAvoidingLayout(" + delegate + ")";
    }
}
