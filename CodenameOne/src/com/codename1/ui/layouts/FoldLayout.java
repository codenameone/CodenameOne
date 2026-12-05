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
import com.codename1.ui.plaf.Style;

/// A two-pane layout that follows the fold of a foldable device.
///
/// Add one component with `#PRIMARY` and optionally one with `#SECONDARY`:
///
/// - **Vertical separating fold** (a book-style foldable, or a dual-screen device): the panes sit
///   side by side, each exactly on its own side of the hinge, and the hinge itself stays empty.
///   The primary pane is on the leading side (the right in RTL).
/// - **Horizontal separating fold** (a flip phone half opened, or a book foldable in table-top
///   posture): the primary pane is above the hinge and the secondary below it.
/// - **No separating fold**: the fallback chosen with `#setFallback(int)` applies -- the primary
///   pane alone (`#FALLBACK_PRIMARY_ONLY`, the default, the secondary pane collapses to zero width
///   at the trailing edge), the two stacked (`#FALLBACK_STACK`), or split side by side
///   (`#FALLBACK_SPLIT`, as on a large unfolded screen).
///
/// The layout's `#getFoldBehavior()` is `#FOLD_ANIMATE`, so the form animates the panes into place
/// whenever the device folds, unfolds or changes posture.
///
/// ```java
/// Form f = new Form("Mail", new FoldLayout());
/// f.add(FoldLayout.PRIMARY, new Label("Inbox"));
/// f.add(FoldLayout.SECONDARY, new Label("Message"));
/// f.show();
/// ```
public class FoldLayout extends Layout {
    /// Constraint of the primary pane, the one that is always visible.
    public static final String PRIMARY = "Primary";

    /// Constraint of the secondary pane, shown when there is room for it.
    public static final String SECONDARY = "Secondary";

    /// Without a separating fold, show only the primary pane.
    public static final int FALLBACK_PRIMARY_ONLY = 0;

    /// Without a separating fold, stack the primary pane above the secondary.
    public static final int FALLBACK_STACK = 1;

    /// Without a separating fold, place the panes side by side, split by `#setSplitRatio(float)`.
    public static final int FALLBACK_SPLIT = 2;

    private Component primary;
    private Component secondary;
    private int fallback;
    private float splitRatio = 0.5f;
    private int foldBehavior = FOLD_ANIMATE;
    private int foldAnimationDuration = 300;
    private Component collapsedByLayout;

    /// Creates a fold layout that shows only the primary pane when there is no separating fold.
    public FoldLayout() {
        this(FALLBACK_PRIMARY_ONLY);
    }

    /// Creates a fold layout.
    ///
    /// #### Parameters
    ///
    /// - `fallback`: `#FALLBACK_PRIMARY_ONLY`, `#FALLBACK_STACK` or `#FALLBACK_SPLIT`
    public FoldLayout(int fallback) {
        this.fallback = fallback;
    }

    /// The arrangement used when there is no separating fold.
    ///
    /// #### Returns
    ///
    /// `#FALLBACK_PRIMARY_ONLY`, `#FALLBACK_STACK` or `#FALLBACK_SPLIT`
    public int getFallback() {
        return fallback;
    }

    /// Sets the arrangement used when there is no separating fold.
    ///
    /// #### Parameters
    ///
    /// - `fallback`: `#FALLBACK_PRIMARY_ONLY`, `#FALLBACK_STACK` or `#FALLBACK_SPLIT`
    public void setFallback(int fallback) {
        this.fallback = fallback;
    }

    /// The share of the width the primary pane takes under `#FALLBACK_SPLIT`.
    ///
    /// #### Returns
    ///
    /// a value between 0 and 1, 0.5 by default
    public float getSplitRatio() {
        return splitRatio;
    }

    /// Sets the share of the width the primary pane takes under `#FALLBACK_SPLIT`.
    ///
    /// #### Parameters
    ///
    /// - `splitRatio`: a value between 0 and 1
    public void setSplitRatio(float splitRatio) {
        this.splitRatio = Math.max(0f, Math.min(1f, splitRatio));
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
    public void addLayoutComponent(Object value, Component comp, Container c) {
        // Never removes a component from here: Container.setLayout re-adds every child while it
        // iterates them, and a removal inside that loop would skip the next child. A pane added
        // over an existing one takes its place in the layout; the one it displaced stays a child
        // and is laid out at zero size until removed. A constraint that is neither PRIMARY nor
        // SECONDARY (another layout's, when a container switches to this one) fills the primary
        // slot, then the secondary.
        if (SECONDARY.equals(value)) {
            secondary = comp;
        } else if (PRIMARY.equals(value) || primary == null) {
            primary = comp;
        } else if (secondary == null) {
            secondary = comp;
        }
    }

    @Override
    public void removeLayoutComponent(Component comp) {
        if (comp == collapsedByLayout) { //NOPMD CompareObjectsWithEquals
            comp.setVisible(true);
            collapsedByLayout = null;
        }
        if (comp == primary) { //NOPMD CompareObjectsWithEquals
            primary = null;
        } else if (comp == secondary) { //NOPMD CompareObjectsWithEquals
            secondary = null;
        }
    }

    @Override
    public Object getComponentConstraint(Component comp) {
        if (comp == primary) { //NOPMD CompareObjectsWithEquals
            return PRIMARY;
        }
        if (comp == secondary) { //NOPMD CompareObjectsWithEquals
            return SECONDARY;
        }
        return null;
    }

    @Override
    public boolean isConstraintTracking() {
        return true;
    }

    /// The primary pane.
    ///
    /// #### Returns
    ///
    /// the primary component or null
    public Component getPrimary() {
        return primary;
    }

    /// The secondary pane.
    ///
    /// #### Returns
    ///
    /// the secondary component or null
    public Component getSecondary() {
        return secondary;
    }

    @Override
    public void layoutContainer(Container parent) {
        int count = parent.getComponentCount();
        for (int i = 0; i < count; i++) {
            Component c = parent.getComponentAt(i);
            if (c != primary && c != secondary) { //NOPMD CompareObjectsWithEquals
                c.setWidth(0);
                c.setHeight(0);
            }
        }
        Style s = parent.getStyle();
        boolean rtl = parent.isRTL();
        int top = s.getPaddingTop();
        int bottom = parent.getLayoutHeight() - parent.getBottomGap() - s.getPaddingBottom();
        int left = s.getPaddingLeft(rtl);
        int right = parent.getLayoutWidth() - parent.getSideGap() - s.getPaddingRight(rtl);
        FoldState fold = getFoldState(parent);
        setCollapsed(secondary, false);
        if (fold.isVerticalSeparation()) {
            int fs = clamp(fold.getFoldStart(), left, right);
            int fe = clamp(fold.getFoldEnd(), fs, right);
            placeSideBySide(left, fs, fe, right, top, bottom, rtl);
        } else if (fold.isHorizontalSeparation()) {
            int fs = clamp(fold.getFoldStart(), top, bottom);
            int fe = clamp(fold.getFoldEnd(), fs, bottom);
            place(primary, left, top, right, fs);
            place(secondary, left, fe, right, bottom);
        } else if (secondary == null || fallback == FALLBACK_PRIMARY_ONLY) {
            place(primary, left, top, right, bottom);
            if (secondary != null) {
                // Collapsed at the trailing edge, so an unfold animates it in from that side.
                int edge = rtl ? left : right;
                place(secondary, edge, top, edge, bottom);
            }
            setCollapsed(secondary, true);
            return;
        } else if (fallback == FALLBACK_STACK) {
            int ph = primary == null ? 0 : primary.getPreferredH()
                    + primary.getStyle().getVerticalMargins();
            int split = clamp(top + ph, top, bottom);
            place(primary, left, top, right, split);
            place(secondary, left, split, right, bottom);
        } else {
            int split = left + (int) ((right - left) * splitRatio);
            placeSideBySide(left, split, split, right, top, bottom, rtl);
        }
    }

    /// A collapsed pane must not take focus or traversal: it is still a child, at zero width.
    private void setCollapsed(Component c, boolean collapsed) {
        if (c == null) {
            return;
        }
        if (collapsed) {
            if (c.isVisible()) {
                c.setVisible(false);
                collapsedByLayout = c;
            }
        } else if (c == collapsedByLayout) { //NOPMD CompareObjectsWithEquals
            c.setVisible(true);
            collapsedByLayout = null;
        }
    }

    private void placeSideBySide(int left, int foldStart, int foldEnd, int right, int top, int bottom,
                                 boolean rtl) {
        if (rtl) {
            place(secondary, left, top, foldStart, bottom);
            place(primary, foldEnd, top, right, bottom);
        } else {
            place(primary, left, top, foldStart, bottom);
            place(secondary, foldEnd, top, right, bottom);
        }
    }

    private static int clamp(int v, int min, int max) {
        if (v < min) {
            return min;
        }
        return v > max ? max : v;
    }

    private static void place(Component c, int x1, int y1, int x2, int y2) {
        if (c == null) {
            return;
        }
        Style st = c.getStyle();
        int ml = st.getMarginLeftNoRTL();
        int mr = st.getMarginRightNoRTL();
        int mt = st.getMarginTop();
        int mb = st.getMarginBottom();
        int w = x2 - x1;
        int h = y2 - y1;
        if (w <= ml + mr) {
            c.setX(x1);
            c.setWidth(0);
        } else {
            c.setX(x1 + ml);
            c.setWidth(w - ml - mr);
        }
        if (h <= mt + mb) {
            c.setY(y1);
            c.setHeight(0);
        } else {
            c.setY(y1 + mt);
            c.setHeight(h - mt - mb);
        }
    }

    @Override
    public Dimension getPreferredSize(Container parent) {
        int pw = 0;
        int ph = 0;
        int sw = 0;
        int sh = 0;
        if (primary != null) {
            pw = primary.getPreferredW() + primary.getStyle().getHorizontalMargins();
            ph = primary.getPreferredH() + primary.getStyle().getVerticalMargins();
        }
        if (secondary != null) {
            sw = secondary.getPreferredW() + secondary.getStyle().getHorizontalMargins();
            sh = secondary.getPreferredH() + secondary.getStyle().getVerticalMargins();
        }
        FoldState fold = getFoldState(parent);
        int w;
        int h;
        if (fold.isVerticalSeparation()) {
            w = pw + sw + Math.max(0, fold.getFoldEnd() - fold.getFoldStart());
            h = Math.max(ph, sh);
        } else if (fold.isHorizontalSeparation()) {
            w = Math.max(pw, sw);
            h = ph + sh + Math.max(0, fold.getFoldEnd() - fold.getFoldStart());
        } else if (secondary == null || fallback == FALLBACK_PRIMARY_ONLY) {
            w = pw;
            h = ph;
        } else if (fallback == FALLBACK_STACK) {
            w = Math.max(pw, sw);
            h = ph + sh;
        } else {
            w = pw + sw;
            h = Math.max(ph, sh);
        }
        Style s = parent.getStyle();
        return new Dimension(w + s.getHorizontalPadding(), h + s.getVerticalPadding());
    }

    @Override
    public boolean equals(Object o) {
        if (!super.equals(o)) {
            return false;
        }
        FoldLayout f = (FoldLayout) o;
        return fallback == f.fallback && Float.floatToIntBits(splitRatio) == Float.floatToIntBits(f.splitRatio)
                && foldBehavior == f.foldBehavior && foldAnimationDuration == f.foldAnimationDuration;
    }

    @Override
    public int hashCode() {
        return (super.hashCode() * 31 + fallback) * 31 + foldBehavior;
    }

    @Override
    public String toString() {
        return "FoldLayout";
    }
}
