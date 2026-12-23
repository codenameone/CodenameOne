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
package com.codename1.tools.uimodel;

import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Tells whether a component that kept its size shows the same thing as before, wherever it
/// went. A row added above it moves it, so every pixel of its old and its new place differs and
/// the row accounts for them: a picture that was also swapped has to be found by laying the
/// component over itself.
///
/// What is not the component's own is left out: what lies over it, what a container cuts off,
/// and a new background colour that shows through it. Of a container, that leaves what it
/// paints itself: what it holds lies over it.
final class Shown {
    /// Classes whose content the model has in full: words, icon, value and style.
    private static final List<String> MODELLED = Arrays.asList("com.codename1.ui.Label", "com.codename1.ui.Button",
            "com.codename1.ui.CheckBox", "com.codename1.ui.RadioButton", "com.codename1.ui.TextField",
            "com.codename1.ui.TextArea", "com.codename1.ui.Slider", "com.codename1.components.Switch",
            "com.codename1.components.ImageViewer", "com.codename1.components.ScaleImageLabel",
            "com.codename1.components.ScaleImageButton", "com.codename1.components.FloatingActionButton",
            "com.codename1.ui.spinner.Picker");
    /// These draw their style, and a container what it holds.
    private static final List<String> BARE = Arrays.asList("com.codename1.ui.Component", "com.codename1.ui.Container");
    /// Smoothed edges and shadows reach this far outside a component.
    private static final int EDGE = 2;
    /// How far off a mix of two colours may be from rounding, for each channel.
    private static final int MIX = 6;
    /// A colour a container shows on this part of itself, or more, is one it paints.
    private static final double MAIN = 0.05;
    /// The least of it the other side has to have to be said to paint it too.
    private static final double SOME = 0.005;
    /// A scroll bar is no wider than this, or this part of the list, whichever is more.
    private static final int BAR = 24;
    private static final int BAR_PART = 16;

    private final FormModel model;
    private final BufferedImage picture;
    private final Node node;
    /// The same component on the other side.
    private final Node twin;
    private final FormDiff pairs;
    /// Components known to draw, whatever the model says about them.
    private final Set<Node> drawn;
    /// What the component is drawn on: a colour, or -1 when it is more than one.
    private final int behind;

    private Shown(FormModel model, BufferedImage picture, Node node, Node twin, FormDiff pairs, Set<Node> drawn) {
        this.model = model;
        this.picture = picture;
        this.node = node;
        this.twin = twin;
        this.pairs = pairs;
        this.drawn = drawn;
        behind = behind();
    }

    /// Whether what `n` draws is all in the model, so its picture says nothing new.
    static boolean isModelled(Node n) {
        String by = n.by == null ? n.cls : n.by;
        return MODELLED.contains(by) || n.children.isEmpty() && BARE.contains(by);
    }

    /// Where `was` and `is`, the same component of one size, show something different that is
    /// their own: the box around it in their own coordinates, or null when nothing is. Where
    /// that cannot be told, such as over a gradient it moved across, a container and a component
    /// whose content is in the model are taken not to.
    ///
    /// @param pairs which component is which on the two sides
    /// @param drawn components of either side that are known to draw
    /// @param skip  a box to leave out, or null
    static Rectangle difference(FormDiff pairs, BufferedImage old, BufferedImage now, Node is, Set<Node> drawn,
            Rectangle skip) {
        Node was = pairs.was(is);
        Shown b = new Shown(pairs.before, old, was, is, pairs, drawn);
        Shown a = new Shown(pairs.after, now, is, was, pairs, drawn);
        boolean plain = b.behind >= 0 && a.behind >= 0;
        if (!plain && (isModelled(is) && isModelled(was) || !is.children.isEmpty()) && !b.isOnTheSame(a)) {
            return null;
        }
        int[] box = b.visible(a.visible(new int[]{0, 0, is.w, is.h}));
        List<int[]> over = b.over();
        over.addAll(a.over());
        if (skip != null) {
            over.add(new int[]{skip.x, skip.y, skip.width, skip.height});
        }
        b.bars(over);
        a.bars(over);
        int from = plain ? b.behind : 0;
        int to = plain ? a.behind : 0;
        int x0 = Integer.MAX_VALUE;
        int y0 = Integer.MAX_VALUE;
        int x1 = -1;
        int y1 = -1;
        for (int y = box[1]; y < box[1] + box[3]; y++) {
            for (int x = box[0]; x < box[0] + box[2]; x++) {
                int p = old.getRGB(was.x + x, was.y + y);
                int q = now.getRGB(is.x + x, is.y + y);
                if (PixelDiff.differs(p, q) && !PixelDiff.isIn(over, x, y) && !isThrough(p, q, from, to)) {
                    x0 = Math.min(x0, x);
                    y0 = Math.min(y0, y);
                    x1 = Math.max(x1, x);
                    y1 = y;
                }
            }
        }
        return x1 < 0 ? null : new Rectangle(x0, y0, x1 - x0 + 1, y1 - y0 + 1);
    }

    /// Whether a component that has another size shows something else as well, as far as a
    /// picture of another size can tell. A component whose content is in the model does not; any
    /// other is taken to unless its picture is the old one with more or less around it. A
    /// container does when it is painted in other colours, and so does one that is of another
    /// size by chance: a chart beside a clock is redrawn for every digit.
    ///
    /// @param pairs which component is which on the two sides
    /// @param drawn components of either side that are known to draw
    /// @param swaying whether it is of another size by chance
    static boolean isAnother(FormDiff pairs, BufferedImage old, BufferedImage now, Node is, Set<Node> drawn,
            boolean swaying) {
        Node was = pairs.was(is);
        boolean leaf = is.children.isEmpty() && was.children.isEmpty();
        if (leaf && isModelled(is) && isModelled(was)) {
            return false;
        }
        Shown b = new Shown(pairs.before, old, was, is, pairs, drawn);
        Shown a = new Shown(pairs.after, now, is, was, pairs, drawn);
        int[] whole = b.visible(new int[]{0, 0, was.w, was.h});
        int[] wholeNow = a.visible(new int[]{0, 0, is.w, is.h});
        if (whole[2] <= 0 || whole[3] <= 0 || wholeNow[2] <= 0 || wholeNow[3] <= 0) {
            return false;
        }
        boolean plain = b.behind >= 0 && a.behind >= 0;
        if (leaf && !swaying) {
            return !plain || !b.isSameInside(whole, a, wholeNow);
        }
        if (!plain) {
            return false;
        }
        Map<Integer, Double> before = b.colours(whole);
        Map<Integer, Double> after = a.colours(wholeNow);
        // Of one that is covered whole nothing is known, and it says nothing about the other.
        return before != null && after != null && (!isAmong(before, after) || !isAmong(after, before));
    }

    /// Whether the smaller of the two is the larger without what is around it: at one of its
    /// corners, in the middle of an edge, or in its middle, as a component aligns what it shows.
    private boolean isSameInside(int[] box, Shown other, int[] otherBox) {
        int wide = other.node.w - node.w;
        int high = other.node.h - node.h;
        for (int dx : new int[]{0, wide / 2, wide - wide / 2, wide}) {
            for (int dy : new int[]{0, high / 2, high - high / 2, high}) {
                if (isWithin(box, other, otherBox, dx, dy) && other.isWithin(otherBox, this, box, -dx, -dy)) {
                    return true;
                }
            }
        }
        return false;
    }

    /// Whether every pixel of this one is that of `other` so far to the right and down, or only
    /// background where that one has none.
    private boolean isWithin(int[] box, Shown other, int[] otherBox, int dx, int dy) {
        int own = node.over(behind);
        int theirs = other.node.over(other.behind);
        for (int y = box[1]; y < box[1] + box[3]; y++) {
            for (int x = box[0]; x < box[0] + box[2]; x++) {
                int p = picture.getRGB(node.x + x, node.y + y) & 0xffffff;
                boolean there = x + dx >= otherBox[0] && x + dx < otherBox[0] + otherBox[2] && y + dy >= otherBox[1]
                        && y + dy < otherBox[1] + otherBox[3];
                int q = there ? other.picture.getRGB(other.node.x + x + dx, other.node.y + y + dy) & 0xffffff
                        : theirs;
                if (PixelDiff.differs(p, q) && !isThrough(p, q, own, theirs)) {
                    return false;
                }
            }
        }
        return true;
    }

    /// What a container is painted in where nothing it holds lies over it, each colour with its
    /// part of that; what only shows through it is not among them. Null when it is covered whole.
    private Map<Integer, Double> colours(int[] box) {
        List<int[]> over = over();
        bars(over);
        Map<Integer, int[]> counts = new HashMap<Integer, int[]>();
        boolean solid = node.isPlain() && node.isSolid();
        int all = 0;
        int last = -1;
        int[] count = null;
        for (int y = box[1]; y < box[1] + box[3]; y++) {
            for (int x = box[0]; x < box[0] + box[2]; x++) {
                if (PixelDiff.isIn(over, x, y)) {
                    continue;
                }
                all++;
                int rgb = picture.getRGB(node.x + x, node.y + y) & 0xffffff;
                if (rgb != last || count == null) {
                    last = rgb;
                    count = counts.get(Integer.valueOf(rgb));
                    if (count == null) {
                        count = new int[1];
                        counts.put(Integer.valueOf(rgb), count);
                    }
                }
                count[0]++;
            }
        }
        if (all == 0) {
            return null;
        }
        Map<Integer, Double> out = new HashMap<Integer, Double>();
        for (Map.Entry<Integer, int[]> e : counts.entrySet()) {
            if (solid || PixelDiff.differs(e.getKey().intValue(), behind)) {
                out.put(e.getKey(), Double.valueOf((double) e.getValue()[0] / all));
            }
        }
        return out;
    }

    /// Whether every colour that makes up much of the one is in the other too.
    private static boolean isAmong(Map<Integer, Double> of, Map<Integer, Double> in) {
        for (Map.Entry<Integer, Double> e : of.entrySet()) {
            if (e.getValue().doubleValue() < MAIN) {
                continue;
            }
            double part = 0;
            for (Map.Entry<Integer, Double> f : in.entrySet()) {
                if (!PixelDiff.differs(e.getKey().intValue(), f.getKey().intValue())) {
                    part += f.getValue().doubleValue();
                }
            }
            if (part < SOME) {
                return false;
            }
        }
        return true;
    }

    /// Where on the screen the scroll bars of a list are that is `n` now, on both sides.
    static List<int[]> bars(FormDiff pairs, Node n) {
        List<int[]> out = new ArrayList<int[]>();
        Node was = pairs.was(n);
        if (was != null && n.scroll.length() + was.scroll.length() > 0) {
            new Shown(pairs.before, null, was, n, pairs, null).placeBars(out);
            new Shown(pairs.after, null, n, was, pairs, null).placeBars(out);
        }
        return out;
    }

    private void placeBars(List<int[]> out) {
        List<int[]> own = new ArrayList<int[]>();
        bars(own);
        for (int[] b : own) {
            out.add(new int[]{node.x + b[0], node.y + b[1], b[2], b[3]});
        }
    }

    /// Adds the strip a list has its scroll bar in, beside or under all it holds. The bar is
    /// shorter once there is more in the list, which nobody painted.
    private void bars(List<int[]> over) {
        if (node.scroll.length() == 0 && twin.scroll.length() == 0) {
            return;
        }
        int right = 0;
        int bottom = 0;
        boolean moved = node.children.size() != twin.children.size();
        for (Node n : node.children) {
            right = Math.max(right, n.x - node.x + n.w);
            bottom = Math.max(bottom, n.y - node.y + n.h);
            moved |= isElsewhere(n);
        }
        if (moved && node.scroll.indexOf('y') + twin.scroll.indexOf('y') > -2) {
            int from = Math.max(right, node.w - Math.max(BAR, node.w / BAR_PART));
            over.add(new int[]{from, 0, node.w - from, node.h});
        }
        if (moved && node.scroll.indexOf('x') + twin.scroll.indexOf('x') > -2) {
            int from = Math.max(bottom, node.h - Math.max(BAR, node.h / BAR_PART));
            over.add(new int[]{0, from, node.w, node.h - from});
        }
    }

    /// Whether `p` became `q` only because the background went from one colour to another: a
    /// pixel that covers its background in part changes by that part of the difference.
    private static boolean isThrough(int p, int q, int from, int to) {
        if (from == to) {
            return false;
        }
        double along = 0;
        double length = 0;
        for (int shift = 0; shift < 24; shift += 8) {
            int d = channel(to, shift) - channel(from, shift);
            along += d * (channel(q, shift) - channel(p, shift));
            length += d * d;
        }
        double part = Math.max(0, Math.min(1, along / length));
        for (int shift = 0; shift < 24; shift += 8) {
            int d = channel(to, shift) - channel(from, shift);
            if (Math.abs(channel(q, shift) - channel(p, shift) - part * d) > MIX) {
                return false;
            }
        }
        return true;
    }

    private static int channel(int rgb, int shift) {
        return rgb >>> shift & 0xff;
    }

    /// The part of `box`, in the component's own coordinates, no container and no edge of the
    /// screen cuts off.
    private int[] visible(int[] box) {
        int[] v = clip(box, -node.x, -node.y, picture.getWidth(), picture.getHeight());
        for (Node p = node.parent; p != null; p = p.parent) {
            v = clip(v, p.x - node.x, p.y - node.y, p.w, p.h);
        }
        return v;
    }

    private static int[] clip(int[] box, int x, int y, int w, int h) {
        int x0 = Math.max(box[0], x);
        int y0 = Math.max(box[1], y);
        return new int[]{x0, y0, Math.min(box[0] + box[2], x + w) - x0, Math.min(box[1] + box[3], y + h) - y0};
    }

    /// What is drawn after the component and over it, in its own coordinates.
    private List<int[]> over() {
        List<int[]> out = new ArrayList<int[]>();
        for (Node n : model.nodes.subList(model.nodes.indexOf(node) + 1, model.nodes.size())) {
            if (meets(n) && (n.draws() || drawn.contains(n) || isElsewhere(n))) {
                out.add(new int[]{n.x - node.x - EDGE, n.y - node.y - EDGE, n.w + 2 * EDGE, n.h + 2 * EDGE});
            }
        }
        return out;
    }

    /// Whether something in the component is not where it was in it. It can have a painter the
    /// model does not know of, and what that drew is not the component's.
    private boolean isElsewhere(Node n) {
        if (!node.contains(n)) {
            return false;
        }
        Node other = pairs.other(n);
        return other == null || n.x - node.x != other.x - twin.x || n.y - node.y != other.y - twin.y || n.w != other.w
                || n.h != other.h;
    }

    private boolean meets(Node n) {
        return n.x < node.x + node.w && node.x < n.x + n.w && n.y < node.y + node.h && node.y < n.y + n.h;
    }

    /// The one colour behind the component, or -1.
    private int behind() {
        if (node.isPlain() && node.isSolid()) {
            // Nothing shows through it.
            return 0;
        }
        int rgb = 0xffffff;
        boolean one = true;
        for (Node n : model.nodes) {
            if (n == node) { // NOPMD CompareObjectsWithEquals - this component and not one like it
                break;
            }
            boolean holds = n.contains(node);
            if (!n.draws() || !meets(n)) {
                continue;
            }
            if (holds && n.isPlain()) {
                rgb = n.over(rgb);
                one |= n.isSolid();
            } else {
                one = false;
            }
        }
        return one ? rgb : -1;
    }

    /// Whether everything behind the two is the same and in the same place to them.
    private boolean isOnTheSame(Shown other) {
        List<String> mine = under();
        return mine != null && mine.equals(other.under());
    }

    /// The containers the component is drawn on, or null when something else is under it too.
    private List<String> under() {
        List<String> out = new ArrayList<String>();
        for (Node n : model.nodes) {
            if (n == node) { // NOPMD CompareObjectsWithEquals - this component and not one like it
                break;
            }
            if (!n.draws() || !meets(n)) {
                continue;
            }
            if (!n.contains(node)) {
                return null; // NOPMD ReturnEmptyCollectionRatherThanNull - an empty list is nothing under it
            }
            out.add(n.bg + "|" + n.border + "|" + n.drawing + "|" + n.image + "|" + n.opacity + "|" + n.w + "x" + n.h
                    + "|" + (node.x - n.x) + "," + (node.y - n.y));
        }
        return out;
    }
}
