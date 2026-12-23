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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Tells which moves and resizes only follow from another change on the screen, and from which.
///
/// A row that is added pushes everything below it down, and nobody wants to read forty moves.
/// But whatever is filed under another change is not listed by itself, so a move or a resize
/// only follows when what is known to have changed around it adds up to it: its neighbours and
/// what it holds have grown by that much, or its container has and hands its size on. A button
/// made sixty taller beside a label that got one letter longer is a change of its own.
///
/// This is worked out twice. What the noise on the screen accounts for by itself is noise; what
/// is left is held against every change. Either way two captures of the same code say what does
/// not hang together: a bar that is as high beside a tip of one line as beside one of three was
/// not made higher by the tip.
final class Layout {
    private static final int UNLIMITED = 1 << 24;
    /// In pixels, of a font a capture does not give the size of.
    private static final int UNKNOWN_FONT = 32;
    /// Rounding, of each measure.
    private static final int SLOP = 1;
    /// A scroll bar is at most this part of the list it belongs to.
    private static final int BAR = 8;
    /// What a component can be given that changes the size it asks for.
    private static final String[] SIZING = {"uiid", "font", "padding", "margin", "border", "layout", "scroll", "icon",
            "align"};
    /// How far the width of a text can be off from what `Wording` says: of what two texts differ
    /// by, and of the longer of them.
    private static final double OFF = 1.3;
    private static final double OFF_ALL = 0.12;
    /// The width of a letter in a font whose letters all have the same, in parts of its size.
    private static final double EVEN = 0.62;
    /// The height of a line, in parts of the size of its font.
    private static final double LINE = 1.6;
    private static final int BOTH = 3;

    private final FormDiff diff;
    private final String variant;
    private final Noise noise;
    /// By the component as it is now.
    private final Map<Node, Change> resized = new IdentityHashMap<Node, Change>();
    private final Map<Node, List<Change>> own = new IdentityHashMap<Node, List<Change>>();
    /// Moves and resizes that are accounted for, or are known to be changes of their own.
    private final Set<Change> settled = identitySet();
    /// Resizes whose new width, or new height, is accounted for by itself. A text that is wrapped
    /// elsewhere is higher because it is narrower, and what holds it is higher because of that.
    private final List<Set<Change>> settledOn = Arrays.asList(identitySet(), identitySet());
    /// Lists that only scroll now for what is in them, or no longer do, as far as that is known.
    private final Set<Change> overflows = identitySet();
    /// The changes the others may follow from.
    private Set<Change> roots = identitySet();

    private Layout(FormDiff diff, String variant, Noise noise) {
        this.diff = diff;
        this.variant = variant;
        this.noise = noise;
        for (Change c : diff.changes) {
            if (Change.RESIZED.equals(c.kind)) {
                resized.put(c.afterNode, c);
            } else if (c.afterNode != null) {
                List<Change> l = own.get(c.afterNode);
                if (l == null) {
                    l = new ArrayList<Change>();
                    own.put(c.afterNode, l);
                }
                l.add(c);
            }
        }
    }

    private static Set<Change> identitySet() {
        return Collections.newSetFromMap(new IdentityHashMap<Change, Boolean>());
    }

    /// Sets `follows` on the changes of `diff` that only follow, and marks what noise accounts
    /// for. Each change says already whether it is noise by itself.
    ///
    /// @param noise of the current side of `diff`
    static void link(FormDiff diff, String variant, Noise noise) {
        Layout l = new Layout(diff, variant, noise);
        l.noise();
        l.changes();
    }

    /// The most of `values`, all different and none negative, that already are in ascending order,
    /// and of several such the one with the most of `rather` in it.
    static Set<Integer> longestRise(List<Integer> values, Set<Integer> rather) {
        int size = values.size();
        int most = 0;
        for (Integer v : values) {
            most = Math.max(most, v.intValue());
        }
        // Which of those up to a value ends the best row so far, by the lowest bits of the value.
        int[] best = new int[most + 2];
        Arrays.fill(best, -1);
        long[] sum = new long[size];
        int[] previous = new int[size];
        int last = -1;
        for (int i = 0; i < size; i++) {
            int v = values.get(i).intValue();
            int before = -1;
            for (int k = v; k > 0; k -= k & -k) {
                before = best[k] >= 0 && (before < 0 || sum[best[k]] > sum[before]) ? best[k] : before;
            }
            previous[i] = before;
            sum[i] = size + 1L + (rather.contains(values.get(i)) ? 1 : 0) + (before < 0 ? 0 : sum[before]);
            for (int k = v + 1; k < best.length; k += k & -k) {
                best[k] = best[k] < 0 || sum[i] >= sum[best[k]] ? i : best[k];
            }
            last = last < 0 || sum[i] >= sum[last] ? i : last;
        }
        Set<Integer> out = new HashSet<Integer>();
        for (int i = last; i >= 0; i = previous[i]) {
            out.add(values.get(i));
        }
        return out;
    }

    private boolean isUnstable(Change c) {
        return c.sightings.get(variant).unstable;
    }

    private static boolean isOwn(Change c) {
        return !c.isGeometry() && !isOverflow(c) || c.reordered || c.hasProperty("parent");
    }

    /// Whether a list only scrolls now because there is more in it than fits, or no longer does.
    private static boolean isOverflow(Change c) {
        if (!Change.RESTYLED.equals(c.kind) || c.beforeNode.scroll.equals(c.afterNode.scroll)) {
            return false;
        }
        for (Change.Sighting s : c.sightings.values()) {
            if (s.values.size() != 1) {
                return false;
            }
        }
        return isScrollingNow(c.beforeNode, c.afterNode);
    }

    private static boolean isScrollingNow(Node b, Node a) {
        return !b.scroll.equals(a.scroll) && (overflows(b, 0) != overflows(a, 0) || overflows(b, 1) != overflows(a, 1));
    }

    private static boolean overflows(Node p, int axis) {
        for (Node n : p.children) {
            if (place(n, axis) + size(n, axis) > size(p, axis)) {
                return true;
            }
        }
        return false;
    }

    private void noise() {
        for (Change c : diff.changes) {
            if (isUnstable(c)) {
                roots.add(c);
                settled.add(c);
            }
        }
        List<Change> only = new ArrayList<Change>();
        for (Change c : diff.changes) {
            if (isOverflow(c) && !isUnstable(c) && closest(c, roots) != null) {
                overflows.add(c);
                only.add(c);
            }
        }
        only.addAll(spread());
        for (Change c : only) {
            c.sightings.get(variant).unstable = true;
            Change of = closest(c, roots);
            // It may follow from a component the flow leaves out, which has no change to name.
            c.follows = of == null ? null : of.identity();
        }
    }

    private void changes() {
        Set<Change> stable = identitySet();
        for (Change c : diff.changes) {
            if (isOwn(c)) {
                roots.add(c);
                settled.add(c);
                if (!isUnstable(c)) {
                    stable.add(c);
                }
            } else if (isOverflow(c)) {
                overflows.add(c);
            }
        }
        while (true) {
            for (Change c : spread()) {
                Change of = closest(c, stable);
                if (of == null) {
                    stable.add(c);
                    roots.add(c);
                } else {
                    c.follows = of.identity();
                }
            }
            // A button the code made taller has nothing to follow from, and is itself what moved
            // everything under it and grew what holds it.
            List<Change> next = innermost();
            if (next.isEmpty()) {
                break;
            }
            roots.addAll(next);
            stable.addAll(next);
            settled.addAll(next);
        }
        for (Change c : diff.changes) {
            Change of = isOverflow(c) && !isUnstable(c) ? closest(c, stable) : null;
            c.follows = of == null ? c.follows : of.identity();
        }
    }

    /// The resizes nothing accounts for yet that hold no other such. One whose container hands it
    /// its size is passed over while there is another: the middle of a screen is lower because
    /// the bar under it is higher, and says nothing about who made the bar so.
    private List<Change> innermost() {
        List<Change> left = new ArrayList<Change>();
        List<Change> asked = new ArrayList<Change>();
        for (Change c : resized.values()) {
            if (!settled.contains(c)) {
                left.add(c);
                if (!isHandedDown(c)) {
                    asked.add(c);
                }
            }
        }
        left = asked.isEmpty() ? left : asked;
        List<Change> out = new ArrayList<Change>();
        for (Change c : left) {
            boolean holds = false;
            for (Change d : left) {
                holds |= d != c && c.afterNode.contains(d.afterNode); // NOPMD CompareObjectsWithEquals - the same
            }
            if (!holds) {
                out.add(c);
            }
        }
        return out;
    }

    private boolean isHandedDown(Change c) {
        for (int axis = 0; axis < 2; axis++) {
            if (Math.abs(size(c.afterNode, axis) - size(c.beforeNode, axis)) > SLOP
                    && !settledOn.get(axis).contains(c)
                    && (c.afterNode.parent == null || !stretches(c.afterNode.parent, axis)
                    || isKnownBar(c.afterNode, axis))) {
                return false;
            }
        }
        return true;
    }

    /// Settles every move and resize that what is settled adds up to, and returns them.
    private List<Change> spread() {
        List<Change> out = new ArrayList<Change>();
        boolean more = true;
        while (more) {
            more = false;
            for (Change c : diff.changes) {
                if (!c.isGeometry() || settled.contains(c)) {
                    continue;
                }
                boolean explained = !Change.RESIZED.equals(c.kind) && isMoveExplained(c);
                if (Change.RESIZED.equals(c.kind)) {
                    explained = true;
                    for (int axis = 0; axis < 2; axis++) {
                        if (!settledOn.get(axis).contains(c) && isResizeExplained(c, axis)) {
                            settledOn.get(axis).add(c);
                            more = true;
                        }
                        explained &= settledOn.get(axis).contains(c);
                    }
                }
                if (explained) {
                    settled.add(c);
                    out.add(c);
                    more = true;
                }
            }
        }
        return out;
    }

    private static int size(Node n, int axis) {
        return axis == 0 ? n.w : n.h;
    }

    private static int place(Node n, int axis) {
        return axis == 0 ? n.relX() : n.relY();
    }

    /// The first and second value beside (axis 0) or above and below (axis 1) a component, of a
    /// padding or a margin.
    static int sides(String insets, int axis) {
        String[] f = insets.split(",");
        return f.length < 4 ? 0 : FormModel.number(f[1 - axis]) + FormModel.number(f[3 - axis]);
    }

    /// How far a padding or a margin beside (axis 0) or above and below (axis 1) went.
    private static int insetChange(String b, String a, int axis) {
        String[] f = b.split(",");
        String[] g = a.split(",");
        int sum = 0;
        for (int i = 1 - axis; i < Math.min(f.length, g.length); i += 2) {
            sum += Math.abs(FormModel.number(f[i]) - FormModel.number(g[i]));
        }
        return sum;
    }

    /// How much wider or taller a component is, as far as that is accounted for.
    private int grown(Node a, int axis) {
        Node b = diff.was(a);
        if (b == null) {
            return 0;
        }
        Change c = resized.get(a);
        boolean known = c == null ? a.ignored : settled.contains(c) || settledOn.get(axis).contains(c);
        return known ? size(a, axis) - size(b, axis) : 0;
    }

    private boolean isRestyled(Node a, String... properties) {
        List<Change> l = own.get(a);
        for (int i = 0; l != null && i < l.size(); i++) {
            Change c = l.get(i);
            if (Change.RESTYLED.equals(c.kind) && roots.contains(c) && c.hasProperty(properties)) {
                return true;
            }
        }
        return false;
    }

    /// Whether a component is only there now, or somewhere else among its neighbours.
    private boolean isArrived(Node a) {
        List<Change> l = own.get(a);
        for (int i = 0; l != null && i < l.size(); i++) {
            Change c = l.get(i);
            // One that is a few pixels further every time was there all along.
            if (roots.contains(c) && (Change.ADDED.equals(c.kind) || Change.MOVED.equals(c.kind) && isOwn(c))) {
                return true;
            }
        }
        return a.ignored && diff.was(a) == null;
    }

    private static int extent(Node n, int axis) {
        return size(n, axis) + sides(n.margin, axis);
    }

    /// Whether the size of `cause` is known to have nothing to do with the size of `of`, or with
    /// where it is: with the same code one of them is another every time, and the other is not.
    private boolean isApart(Node of, Node cause, int axis, boolean place) {
        return noise.isOther(cause, axis) && isFixed(of, axis, place);
    }

    /// Whether two captures of the same code have `of` in the same size or place, and not only
    /// because there is no more room.
    private boolean isFixed(Node of, int axis, boolean place) {
        if (of.parent != null && isFlow(of.parent) || isFlow(of)) {
            return false;
        }
        return place ? !noise.isElsewhere(of, axis) : !noise.isOther(of, axis) && !isCut(of, axis);
    }

    /// What the components in `p`, other than `of`, have grown and shrunk by, and the most any
    /// one of them has: `{more, less, most}`.
    ///
    /// @param of    whose size, or `place`, that is to account for: `p` or something in it
    private int[] among(Node p, Node of, int axis, boolean place) {
        int[] by = new int[3];
        boolean bar = !place && of != p // NOPMD CompareObjectsWithEquals - the container itself
                && isKnownBar(of, axis);
        for (Node n : p.children) {
            boolean itself = n == of; // NOPMD CompareObjectsWithEquals - this component and not one like it
            if (itself || bar || isApart(of, n, axis, place)) {
                continue;
            }
            if (isArrived(n)) {
                by[0] += extent(n, axis);
                by[1] += diff.was(n) == null ? 0 : extent(n, axis);
                by[2] = Math.max(by[2], extent(n, axis));
                continue;
            }
            int d = grown(n, axis);
            if (diff.was(n) != null && isRestyled(n, "margin")) {
                d += sides(n.margin, axis) - sides(diff.was(n).margin, axis);
            }
            by[d > 0 ? 0 : 1] += Math.abs(d);
            by[2] = Math.max(by[2], Math.abs(d));
        }
        Node old = bar || noise.isOfAnyNumber(p) && isFixed(of, axis, place) ? null : diff.was(p);
        for (Change c : roots) {
            if (isGoneFrom(c, old)) {
                by[1] += extent(c.beforeNode, axis);
                by[2] = Math.max(by[2], extent(c.beforeNode, axis));
            }
        }
        for (int i = 0; old != null && i < old.children.size(); i++) {
            Node n = old.children.get(i);
            if (n.ignored && diff.is(n) == null) {
                by[1] += extent(n, axis);
                by[2] = Math.max(by[2], extent(n, axis));
            }
        }
        return by;
    }

    private static boolean isText(Node n) {
        return n.type.startsWith("Text");
    }

    private static boolean isFlow(Node p) {
        return p.layout.startsWith("Flow");
    }

    /// Without its axis, which every capture gives, nothing can be said about one.
    private static boolean isBox(Node p) {
        return p.layout.startsWith("BoxLayout-");
    }

    /// Whether what a container holds lies over one another, so that nothing in it pushes.
    static boolean isLayered(Node p) {
        return p.layout.startsWith("Layered");
    }

    /// Whether a container puts what it holds one after the other, in the order it holds it.
    static boolean isInOrder(Node p) {
        return isBox(p) || isFlow(p) || p.layout.startsWith("Grid");
    }

    /// Whether a component can be given the width or height that others beside it leave, as the
    /// middle of a border layout is and any cell of a table can be. Of a text beside one other that
    /// is taken to be so: a size of its own would follow from its words.
    static boolean isGivenTheRest(Node n, Node p, int axis) {
        return !isInOrder(p) && !isLayered(p) && (!isBar(n, axis) || isOfWords(n) && beside(n, p, axis).size() == 1);
    }

    /// Whether there is nothing but texts in a component.
    private static boolean isOfWords(Node n) {
        boolean words = !n.children.isEmpty() || Shown.isModelled(n) && n.text.length() > 0;
        for (Node c : n.children) {
            words &= isOfWords(c);
        }
        return words;
    }

    /// Which edges of its container `p` a component is at: 1 for the left or upper one, 2 for the
    /// other, `BOTH` for the two.
    static int edges(Node n, Node p, int axis) {
        int slop = sides(p.padding, axis) + sides(n.margin, axis) + SLOP;
        return (place(n, axis) <= slop ? 1 : 0) + (place(n, axis) + size(n, axis) >= size(p, axis) - slop ? 2 : 0);
    }

    /// Whether something in a container that is wider (axis 0) or higher moves what is after it.
    static boolean pushes(Node p, int axis) {
        return !isLayered(p) && !(isBox(p) && stretches(p, axis));
    }

    /// Whether a container is as wide or as high as the largest thing in it, and not as all of
    /// them together.
    private static boolean isAsTheLargest(Node p, int axis) {
        return isLayered(p) || isBox(p) && stretches(p, axis);
    }

    /// Whether `n` is at an edge of a border layout and has the width or height it asks for: only
    /// what is in the middle is given what the others leave. A capture does not say which is
    /// which, and of two the middle is taken to be the larger.
    private static boolean isBar(Node n, int axis) {
        Node p = n.parent;
        if (p == null || !p.layout.startsWith("Border")) {
            return false;
        }
        int before = 0;
        int after = 0;
        boolean larger = false;
        for (Node o : beside(n, p, axis)) {
            before += place(o, axis) < place(n, axis) ? 1 : 0;
            after += place(o, axis) > place(n, axis) ? 1 : 0;
            larger |= size(o, axis) > size(n, axis);
        }
        return Math.min(before, after) == 0 && (before + after > 1 || larger);
    }

    /// As `isBar`, by what the change says as well. Beside a longer date, which has other words today
    /// and is as wide as they are, a title is in the middle.
    private boolean isKnownBar(Node n, int axis) {
        if (!isBar(n, axis)) {
            return false;
        }
        List<Node> others = beside(n, n.parent, axis);
        Node o = others.get(0);
        return others.size() > 1 || !isOfWords(n) || !isAnother(o) || !isAsLargeAsAsked(o, axis);
    }

    /// Whether anything about a component or in it is not as it was, but for sizes and places.
    private boolean isAnother(Node a) {
        Node b = diff.was(a);
        boolean another = b == null || b.children.size() != a.children.size();
        List<Change> l = own.get(a);
        for (int i = 0; l != null && i < l.size(); i++) {
            another |= isOwn(l.get(i));
        }
        for (Node n : a.children) {
            another |= isAnother(n);
        }
        return another;
    }

    /// Whether a text is not larger than its words, a column than the longest text in it and a row
    /// than what it holds together.
    private static boolean isAsLargeAsAsked(Node n, int axis) {
        if (n == null || n.children.isEmpty()) {
            return n != null && n.text.length() > 0 && isAsLargeAsItsWords(n, axis);
        }
        boolean as = false;
        for (Node c : n.children) {
            as |= stretches(n, axis) ? isAsLargeAsAsked(c, axis) : (edges(c, n, axis) & 2) != 0;
        }
        return as;
    }

    /// What is in the same row (axis 0) or column of the container `p` as `n`.
    private static List<Node> beside(Node n, Node p, int axis) {
        List<Node> out = new ArrayList<Node>();
        for (Node o : p.children) {
            if (o != n // NOPMD CompareObjectsWithEquals - this component and not one like it
                    && place(o, 1 - axis) < place(n, 1 - axis) + size(n, 1 - axis)
                    && place(n, 1 - axis) < place(o, 1 - axis) + size(o, 1 - axis)) {
                out.add(o);
            }
        }
        return out;
    }

    /// Whether a container hands its own width or height on to what it holds.
    static boolean stretches(Node p, int axis) {
        if (isBox(p)) {
            return p.layout.endsWith("-X") == (axis == 1);
        }
        return !isFlow(p);
    }

    private boolean isResizeExplained(Change c, int axis) {
        Node b = c.beforeNode;
        Node a = c.afterNode;
        int d = size(a, axis) - size(b, axis);
        return isWithin(d, d == 0 ? 0 : (long) ofItself(c, axis) + inside(a, axis) + around(a, axis, d));
    }

    /// Whether what is known to have happened, `by` pixels of it, accounts for `d`. A pixel of
    /// rounding comes with something that was rounded: by itself it is a change like any other,
    /// and three such cells would make a container that is three pixels wider look accounted for.
    private static boolean isWithin(int d, long by) {
        return d == 0 || by > 0 && Math.abs(d) <= by + SLOP;
    }

    /// How much its own new words or style can change the size of a component by.
    private int ofItself(Change c, int axis) {
        Node b = c.beforeNode;
        Node a = c.afterNode;
        if (isRestyled(a, "uiid", "layout", "scroll")) {
            return UNLIMITED;
        }
        int by = isRestyled(a, "padding") ? insetChange(b.padding, a.padding, axis) : 0;
        if (isRestyled(a, "icon")) {
            by += Math.abs(picture(a, axis) - picture(b, axis));
            // The gap to the words beside it.
            by += picture(a, axis) == 0 || picture(b, axis) == 0 ? letter(a) : 0;
        }
        if (isRestyled(a, "font", "border")) {
            // A border asks for room of its own, which the capture does not say.
            by += Math.max(size(a, axis), size(b, axis)) / 2;
        }
        int line = (int) Math.ceil(LINE * Math.max(letter(a), letter(b)));
        int narrow = Math.max(1, Math.min(a.w, b.w));
        boolean words = isAsLargeAsItsWords(size(a, axis) > size(b, axis) ? a : b, axis);
        if (axis == 1 && words && isText(a) && a.w != b.w && settledOn.get(0).contains(c)) {
            // It wraps elsewhere: as much more of it as it is narrower, and words do not break.
            by += Math.max(a.h, b.h) * Math.abs(a.w - b.w) / narrow + 2 * line;
        }
        List<Change> l = own.get(a);
        for (int i = 0; l != null && i < l.size(); i++) {
            if (l.get(i).hasProperty("text") && roots.contains(l.get(i))) {
                if (words) {
                    by += axis == 0 ? wider(b, a) : isText(a) ? (wider(b, a) / narrow + 1) * line : 0;
                }
                // A label without words can be without a height as well.
                by += a.text.length() == 0 || b.text.length() == 0 ? axis == 0 ? line : Math.max(a.h, b.h) : 0;
            }
        }
        return by;
    }

    /// Whether a component can be of the width or height it has for its words. One that is larger
    /// is so for another reason, and other words would not have changed that.
    private static boolean isAsLargeAsItsWords(Node n, int axis) {
        int letter = letter(n);
        int around = sides(n.padding, axis) + picture(n, axis) + letter;
        double wide = Math.max(Wording.wide(n.text) * OFF, n.text.length() * EVEN) * letter;
        if (axis == 0) {
            return n.w <= wide * (1 + OFF_ALL) + around;
        }
        return n.h <= (wide / Math.max(1, n.w - sides(n.padding, 0)) + 2) * LINE * letter + around;
    }

    /// How much wider or narrower new words can make a component that is as wide as they are.
    private int wider(Node b, Node a) {
        double was = Wording.wide(b.text) * letter(b);
        double is = Wording.wide(a.text) * letter(a);
        double by = Math.max(Math.abs(is - was) * OFF + Math.max(is, was) * OFF_ALL, evenly(b, a));
        Node other = noise.rewordedFrom(a);
        if (other != null && !isText(a) && !noise.isOther(a, 0) && !isCut(a, 0)) {
            double then = Wording.wide(other.text) * letter(other);
            double least = Math.min(Math.abs(is - then) / OFF - Math.max(is, then) * OFF_ALL, evenly(other, a));
            // It is as wide with other words, so it is not the words that it is as wide as.
            by = least > by / 2 ? 0 : by;
        }
        return (int) Math.ceil(by);
    }

    /// As `wider`, in a font whose letters all are of one width.
    private static double evenly(Node b, Node a) {
        return Math.abs(a.text.length() * letter(a) - b.text.length() * letter(b)) * EVEN;
    }

    /// The width or height of a component's picture, which is `80x60:` and a checksum.
    private static int picture(Node n, int axis) {
        String[] f = n.icon.substring(0, n.icon.indexOf(':') + 1).split("[x:]");
        return f.length < 2 ? 0 : FormModel.number(f[axis]);
    }

    /// The size of a component's font, which is about as wide as a letter ever is.
    private static int letter(Node n) {
        int at = Math.max(n.font.lastIndexOf('@'), n.font.lastIndexOf(':')) + 1;
        try {
            return Math.max(1, (int) Math.ceil(Double.parseDouble(n.font.substring(at))));
        } catch (NumberFormatException unknown) {
            return UNKNOWN_FONT;
        }
    }

    private int inside(Node a, int axis) {
        if (a.children.isEmpty()) {
            return 0;
        }
        int[] by = among(a, a, axis, false);
        int sum = isAsTheLargest(a, axis) ? by[2] : by[0] + by[1];
        int[] across = isFlow(a) ? among(a, a, 1 - axis, false) : by;
        if (isFlow(a) && sum + across[0] + across[1] + Math.abs(grown(a, 1 - axis)) > 0) {
            // One more or one less fits in a line.
            int most = 0;
            for (Node n : a.children) {
                most = Math.max(most, extent(n, axis));
            }
            sum += most;
        }
        return sum;
    }

    /// How much what is around a component can have changed its size by `d`, more or less.
    private int around(Node a, int axis, int d) {
        Node p = a.parent;
        Node old = p == null ? null : diff.was(p);
        if (old == null) {
            return 0;
        }
        if (isRestyled(p, "layout", "scroll")) {
            return UNLIMITED;
        }
        int held = isRestyled(p, "padding") ? insetChange(old.padding, p.padding, axis) : 0;
        int margin = isRestyled(a, "margin") ? insetChange(diff.was(a).margin, a.margin, axis) : 0;
        int parent = isApart(a, p, axis, false) ? 0 : grown(p, axis);
        int[] by = pushes(p, axis) ? among(p, a, axis, false) : new int[3];
        if (stretches(p, axis)) {
            // A bar that has come or gone takes its width from everything in the list.
            int bar = 0;
            List<Change> l = own.get(p);
            for (int i = 0; l != null && i < l.size(); i++) {
                bar = overflows.contains(l.get(i)) ? size(p, axis) / BAR : bar;
            }
            return Math.abs(parent) + held + margin + bar + (isBox(p) ? 0 : by[0] + by[1]);
        }
        // It has the size it asks for, unless there is no room for that.
        boolean cut = d > 0 ? isCut(diff.was(a), axis) : isCut(a, axis);
        return !cut ? 0 : held + (d > 0 ? Math.max(0, parent) + by[1] : Math.max(0, -parent) + by[0]);
    }

    /// Whether a component ends where its container does, and that one cannot be any larger.
    private static boolean isCut(Node n, int axis) {
        Node p = n.parent;
        return p != null && place(n, axis) + size(n, axis) >= size(p, axis) - sides(p.padding, axis) - SLOP
                && isLimited(p, axis);
    }

    /// Whether what holds a container decides its width or height, and not what is in it.
    private static boolean isLimited(Node p, int axis) {
        if (p.scroll.indexOf(axis == 0 ? 'x' : 'y') >= 0) {
            return false;
        }
        return p.parent == null || (stretches(p.parent, axis) ? isLimited(p.parent, axis) : isCut(p, axis));
    }

    private boolean isMoveExplained(Change c) {
        Node b = c.beforeNode;
        Node a = c.afterNode;
        Node p = a.parent;
        if (p == null || isOwn(c)) {
            return false;
        }
        if (isRestyled(p, "layout", "scroll", "align")) {
            return true;
        }
        int[] by = new int[2];
        for (int axis = 0; axis < 2; axis++) {
            int was = b.parent == null ? 0 : edges(b, b.parent, axis);
            int is = edges(a, p, axis);
            if (p.layout.startsWith("Border") && was + is == BOTH && was != 0 && is != 0) {
                // It was at the top, with room below, and is at the bottom. What is new in between
                // is as high as that is far, and did not push it there.
                return false;
            }
            int[] others = pushes(p, axis) ? among(p, a, axis, true) : new int[3];
            by[axis] = others[0] + others[1] + (isApart(a, p, axis, true) ? 0 : Math.abs(grown(p, axis)))
                    + (isApart(a, a, axis, true) ? 0 : Math.abs(grown(a, axis)));
            if (isRestyled(p, "padding")) {
                by[axis] += insetChange(diff.was(p).padding, p.padding, axis);
            }
            if (isRestyled(a, "margin")) {
                by[axis] += insetChange(b.margin, a.margin, axis);
            }
        }
        if (isFlow(p) && by[0] > 0 || p.layout.startsWith("Grid") && isAnotherNumber(p)) {
            // It no longer fits in its line, or does now.
            return true;
        }
        return isWithin(place(a, 0) - place(b, 0), by[0]) && isWithin(place(a, 1) - place(b, 1), by[1]);
    }

    /// Whether something was put into a container or taken out of it, as far as that is known.
    private boolean isAnotherNumber(Node p) {
        for (Node n : p.children) {
            if (isArrived(n)) {
                return true;
            }
        }
        for (Change c : roots) {
            if (isGoneFrom(c, diff.was(p))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isGoneFrom(Change c, Node old) {
        Node gone = Change.REMOVED.equals(c.kind) || c.hasProperty("parent") ? c.beforeNode : null;
        return gone != null && old != null && gone.parent == old; // NOPMD CompareObjectsWithEquals - the same container
    }

    // ------------------------------------------------------------ which one it follows from

    private static Change closest(Change c, Set<Change> causes) {
        Change best = null;
        int bestRank = Integer.MAX_VALUE;
        for (Change d : causes) {
            int rank = d == c ? Integer.MAX_VALUE : rank(c, d); // NOPMD CompareObjectsWithEquals - the same change
            // The set has no order of its own, and two runs have to say the same.
            if (rank < bestRank || rank == bestRank && best != null && d.identity().compareTo(best.identity()) < 0) {
                best = d;
                bestRank = rank;
            }
        }
        return best;
    }

    /// Whether `d` can have changed the layout around its component. New wording in a label
    /// that kept its size cannot, and must not be named for a button somebody made taller.
    private static boolean pushes(Change d) {
        Node was = d.beforeNode;
        Node is = d.afterNode;
        return was == null || is == null || d.reordered || d.hasProperty("parent", "margin", "layout", "scroll")
                || !is.children.isEmpty() && d.hasProperty("padding", "border", "align") || was.w != is.w
                || was.h != is.h;
    }

    /// How closely `d` accounts for `c`, lower being closer; MAX_VALUE when it cannot.
    private static int rank(Change c, Change d) {
        if (Change.RESTYLED.equals(d.kind) && !d.hasProperty(SIZING)) {
            return Integer.MAX_VALUE;
        }
        Node other = d.afterNode == null ? d.beforeNode : d.afterNode;
        Node of = d.afterNode == null ? c.beforeNode : c.afterNode;
        if (of == other) {
            return 0;
        }
        if (!pushes(d)) {
            return Integer.MAX_VALUE;
        }
        if (of.contains(other)) {
            return 1;
        }
        int up = 0;
        for (Node n = of; n != null; n = n.parent, up++) {
            if (n.parent != null && (n.parent == other || n.parent.contains(other))) {
                return 2 + up;
            }
        }
        return Integer.MAX_VALUE;
    }
}
