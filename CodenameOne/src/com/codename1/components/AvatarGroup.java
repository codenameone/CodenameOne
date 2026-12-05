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
package com.codename1.components;

import com.codename1.ui.Component;
import com.codename1.ui.Container;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.Layout;
import com.codename1.ui.plaf.Style;

import java.util.ArrayList;
import java.util.List;

/// A row of overlapping avatars -- the people in a chat, the members of a team --
/// showing at most a few and a "+N" for the rest.
///
/// ```java
/// AvatarGroup group = new AvatarGroup(4);
/// for (String name : new String[] {"Ada Lovelace", "Grace Hopper", "Alan Turing"}) {
///     group.addAvatar(new Avatar(name, null));
/// }
/// ```
///
/// Each avatar gets a ring in the background colour so the overlap reads clearly.
/// The UIID is `AvatarGroup`.
public class AvatarGroup extends Container {
    private final List<Avatar> avatars = new ArrayList<Avatar>();
    private int maxVisible;
    private float overlap = 0.3f;

    /// A group showing at most four avatars.
    public AvatarGroup() {
        this(4);
    }

    /// A group.
    ///
    /// #### Parameters
    ///
    /// - `maxVisible`: how many avatars to show before "+N"
    public AvatarGroup(int maxVisible) {
        this.maxVisible = Math.max(1, maxVisible);
        setUIID(Palette.uiid(this, "AvatarGroup", "Container"));
        setLayout(new OverlapLayout());
    }

    /// Adds an avatar.
    ///
    /// #### Parameters
    ///
    /// - `a`: the avatar
    public void addAvatar(Avatar a) {
        avatars.add(a);
        rebuild();
    }

    /// Removes every avatar.
    public void clearAvatars() {
        avatars.clear();
        rebuild();
    }

    /// The number of avatars, shown or not.
    ///
    /// #### Returns
    ///
    /// the count
    public int getAvatarCount() {
        return avatars.size();
    }

    /// Sets how many avatars are shown before "+N".
    ///
    /// #### Parameters
    ///
    /// - `maxVisible`: at least one
    public void setMaxVisible(int maxVisible) {
        this.maxVisible = Math.max(1, maxVisible);
        rebuild();
    }

    /// Sets how much each avatar covers the one before it.
    ///
    /// #### Parameters
    ///
    /// - `fraction`: of the avatar width, 0 to 0.9
    public void setOverlap(float fraction) {
        overlap = Math.max(0f, Math.min(0.9f, fraction));
        setShouldCalcPreferredSize(true);
    }

    private void rebuild() {
        removeAll();
        int ring = Avatar.RING_BEHIND;
        int n = avatars.size();
        int shown = n > maxVisible ? maxVisible - 1 : n;
        for (int i = 0; i < shown; i++) {
            Avatar a = avatars.get(i);
            a.setRingColor(ring);
            add(a);
        }
        if (n > shown) {
            Avatar more = new Avatar((n - shown) + " more", null);
            more.setInitials("+" + (n - shown));
            more.setRingColor(ring);
            add(more);
        }
        setShouldCalcPreferredSize(true);
        revalidateLater();
    }

    // The overlap is a fraction of the visible circle; the component's padding is
    // not part of it, or padded avatars overlap more than the fraction says.
    private static int circle(Component c, Dimension p) {
        Style cs = c.getStyle();
        return Math.max(0, Math.min(p.getWidth() - cs.getHorizontalPadding(), p.getHeight() - cs.getVerticalPadding()));
    }

    private final class OverlapLayout extends Layout {
        @Override
        public void layoutContainer(Container parent) {
            Style s = parent.getStyle();
            int x = s.getPaddingLeftNoRTL();
            int y = s.getPaddingTop();
            int h = parent.getHeight() - s.getVerticalPadding();
            int count = parent.getComponentCount();
            int right = parent.getWidth() - s.getPaddingRightNoRTL();
            boolean rtl = parent.isRTL();
            for (int i = 0; i < count; i++) {
                Component c = parent.getComponentAt(i);
                Dimension p = c.getPreferredSize();
                int w = p.getWidth();
                c.setWidth(w);
                c.setHeight(Math.min(h, p.getHeight()));
                c.setY(y);
                c.setX(rtl ? right - x - w + s.getPaddingLeftNoRTL() : x);
                x += w - Math.round(circle(c, p) * overlap);
            }
        }

        @Override
        public Dimension getPreferredSize(Container parent) {
            Style s = parent.getStyle();
            int count = parent.getComponentCount();
            int w = 0;
            int h = 0;
            for (int i = 0; i < count; i++) {
                Dimension p = parent.getComponentAt(i).getPreferredSize();
                Component c = parent.getComponentAt(i);
                w += i == count - 1 ? p.getWidth() : p.getWidth() - Math.round(circle(c, p) * overlap);
                h = Math.max(h, p.getHeight());
            }
            return new Dimension(w + s.getHorizontalPadding(), h + s.getVerticalPadding());
        }
    }
}
