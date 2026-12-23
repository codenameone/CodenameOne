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
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/// One captured screen without what depends on when it was captured: a clock, the line it makes
/// a digit wider and what that moves, and whatever a second capture showed differently.
///
/// It is the half of a print (`Change.Sighting.print`) by which an approval outlives the hour.
final class Unsteady {
    private static final String ANY = "~";

    private static final int EDGE = 2;

    private final FormModel model;
    private final Noise noise;
    /// The same with every text that can be the day's or the minute's taken for it: "Open Mon to Fri"
    /// is, on two days of the week. What follows from that is another every day, so both are in a
    /// print. Null if there is no such text, and in that other one itself.
    private final Unsteady any;
    private final boolean wide;
    /// Width, height, x and y, in that order.
    private final Set<Node>[] varies;
    /// Components that would be of another width, or height, if they were given what they ask
    /// for: a text with the time in it fills what holds it, which is what gets wider.
    private final List<Set<Node>> wants = Arrays.asList(
            Collections.newSetFromMap(new IdentityHashMap<Node, Boolean>()),
            Collections.newSetFromMap(new IdentityHashMap<Node, Boolean>()));

    /// @param noise what two captures of this side disagree on
    Unsteady(FormModel model, Noise noise) {
        this(model, noise, false);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Unsteady(FormModel model, Noise noise, boolean wide) {
        this.model = model;
        this.noise = noise;
        this.wide = wide;
        any = wide || moment().indexOf('0') < 0 ? null : new Unsteady(model, noise, true);
        varies = new Set[4];
        for (int i = 0; i < varies.length; i++) {
            varies[i] = Collections.newSetFromMap(new IdentityHashMap<Node, Boolean>());
        }
        for (int i = model.nodes.size() - 1; i >= 0; i--) {
            Node n = model.nodes.get(i);
            boolean text = !isSteadyText(n);
            for (int axis = 0; axis < 2; axis++) {
                boolean asks = text && (axis == 0 || n.type.startsWith("Text")) || n.ignored;
                for (Node c : n.children) {
                    asks |= wants.get(axis).contains(c);
                }
                if (asks) {
                    wants.get(axis).add(n);
                }
                if (asks && !isStretched(n, axis) || noise.isResized(n, axis)) {
                    varies[axis].add(n);
                }
                if (noise.isMoved(n, axis)) {
                    varies[2 + axis].add(n);
                }
            }
        }
        while (spread()) { // NOPMD EmptyControlStatement - until nothing is added
            continue;
        }
    }

    private boolean isSteadyText(Node n) {
        return n.steady.equals(n.text) && n.steadyHint.equals(n.hint) && !noise.varies(n, "text")
                && !(wide && (ClockText.isDateLike(n.text) || ClockText.isDateLike(n.hint)));
    }

    /// Which of the texts that can be a date or a time are the ones of the capture, as a 1 for each
    /// that is and a 0 for the others.
    String moment() {
        StringBuilder b = new StringBuilder();
        for (Node n : model.nodes) {
            if (ClockText.isDateLike(n.text) || ClockText.isDateLike(n.hint)) {
                b.append(n.steady.equals(n.text) && n.steadyHint.equals(n.hint) ? '0' : '1');
            }
        }
        return b.toString();
    }

    private boolean spread() {
        boolean more = false;
        for (Node p : model.nodes) {
            for (int axis = 0; axis < 2; axis++) {
                Node one = null;
                boolean two = false;
                for (Node n : p.children) {
                    if (varies[axis].contains(n)) {
                        two = one != null;
                        one = one == null ? n : one;
                    }
                }
                if (one != null && !isStretched(p, axis) && p.parent != null) {
                    more |= varies[axis].add(p);
                }
                boolean parent = varies[axis].contains(p);
                for (Node n : p.children) {
                    boolean pushed = Layout.pushes(p, axis)
                            && (two || one != null && one != n); // NOPMD CompareObjectsWithEquals - another component
                    if (parent || pushed) {
                        more |= varies[2 + axis].add(n);
                    }
                    if (parent && isStretched(n, axis) || pushed && Layout.isGivenTheRest(n, p, axis)) {
                        more |= varies[axis].add(n);
                    }
                }
            }
            if (varies[0].contains(p) && p.type.startsWith("Text")) {
                more |= varies[1].add(p);
            }
        }
        return more;
    }

    /// Whether a component has the width or height its container gave it, whatever is in it.
    private static boolean isStretched(Node n, int axis) {
        Node p = n.parent;
        if (p == null) {
            return true;
        }
        int size = axis == 0 ? n.w : n.h;
        int room = (axis == 0 ? p.w : p.h) - Layout.sides(p.padding, axis) - Layout.sides(n.margin, axis);
        return Layout.stretches(p, axis) && size >= room - 1;
    }

    String size(Node n) {
        return Change.either(sizeOf(n), any == null ? null : any.sizeOf(n));
    }

    private String sizeOf(Node n) {
        return measure(n, 0, n.w) + "x" + measure(n, 1, n.h);
    }

    String place(Node n) {
        String place = place(n, 0) + "," + place(n, 1);
        return any == null ? place : Change.either(place, any.place(n));
    }

    /// Where that varies, by what stands beside it: a button after a clock is wherever the clock
    /// ends, and one that was moved away from it is not where it was.
    private String place(Node n, int axis) {
        if (!varies[2 + axis].contains(n)) {
            return String.valueOf(axis == 0 ? n.relX() : n.relY());
        }
        String beside = beside(n, axis);
        Node other = noise.movedFrom(n);
        return beside == null || other != null && !beside.equals(beside(other, axis)) ? ANY : beside;
    }

    /// How far from the component before it one is, or that it is at the end; null for neither.
    private static String beside(Node n, int axis) {
        Node p = n.parent;
        if (p == null) {
            return null;
        }
        boolean row = p.layout.startsWith("BoxLayout") || p.layout.startsWith("Flow");
        int start = axis == 0 ? n.relX() : n.relY();
        int end = start + (axis == 0 ? n.w : n.h) + Layout.sides(n.margin, axis);
        if (!row && end >= (axis == 0 ? p.w : p.h) - Layout.sides(p.padding, axis) - 1) {
            return "end";
        }
        int gap = Integer.MAX_VALUE;
        for (Node o : p.children) {
            if (o == n) { // NOPMD CompareObjectsWithEquals - this component and not one like it
                if (row) {
                    break;
                }
                continue;
            }
            int to = start - (axis == 0 ? o.relX() + o.w : o.relY() + o.h);
            // In a row it is the one before it, wherever that is.
            gap = row ? to : to >= 0 ? Math.min(gap, to) : gap;
        }
        return gap < 0 || gap == Integer.MAX_VALUE || Layout.isLayered(p) ? null : "+" + (gap <= 1 ? 0 : gap);
    }

    /// Where a component is in a container that does not put one after the other: how far from the
    /// nearer edge where they lie over one another, and elsewhere only at which edge, as there the
    /// others push it. Nothing for a row, where its neighbours say it.
    ///
    /// @param moment whether to say also what is another every time
    String edges(Node n, boolean moment) {
        String edges = edgesOf(n, moment);
        return any == null || moment ? edges : Change.either(edges, any.edgesOf(n, false));
    }

    private String edgesOf(Node n, boolean moment) {
        Node p = n.parent;
        if (Layout.isInOrder(p)) {
            return "";
        }
        StringBuilder b = new StringBuilder();
        for (int axis = 0; axis < 2; axis++) {
            int start = axis == 0 ? n.relX() : n.relY();
            int end = axis == 0 ? p.w - start - n.w : p.h - start - n.h;
            if (!Layout.isLayered(p)) {
                b.append(' ').append(Layout.edges(n, p, axis));
            } else if (!moment && (varies[axis].contains(n) || varies[axis].contains(p)
                    || varies[2 + axis].contains(n))) {
                b.append(' ').append(ANY);
            } else {
                b.append(Math.abs(start - end) <= 1 ? " middle" : start < end ? " " + start : " -" + end);
            }
        }
        return b.toString();
    }

    private String measure(Node n, int which, int value) {
        return varies[which].contains(n) ? ANY : String.valueOf(value);
    }

    /// All there is in `n` and how it looks, as captured.
    ///
    /// @param picture of the screen, or null to go by the model alone
    static String everything(Node n, BufferedImage picture) {
        StringBuilder b = new StringBuilder();
        describe(n, b);
        return Hash.shortHash(b + (picture == null ? "" : PixelDiff.checksum(picture, n.bounds())));
    }

    private static void describe(Node n, StringBuilder out) {
        for (String[] p : n.properties()) {
            out.append(p[1]).append('\t');
        }
        out.append(n.text).append('\t').append(n.w).append('x').append(n.h).append('\n');
        for (Node c : n.children) {
            describe(c, out);
        }
    }

    /// As `everything`, without what is different in every capture, and in full: `Change.Sighting`
    /// tells the dates in it from the rest.
    String content(Node n, BufferedImage picture) {
        return Change.either(contentOf(n, picture), any == null ? null : any.contentOf(n, picture));
    }

    private String contentOf(Node n, BufferedImage picture) {
        StringBuilder b = new StringBuilder();
        boolean whole = isSteady(n);
        content(n, whole ? null : picture, b);
        return b + (whole && picture != null ? PixelDiff.checksum(picture, n.bounds()) : "");
    }

    private void content(Node n, BufferedImage picture, StringBuilder out) {
        if (n.ignored || noise.comesAndGoes(n)) {
            return;
        }
        for (String[] p : n.properties()) {
            String value = noise.steady(n, p[0], p[1]);
            out.append("hint".equals(p[0]) ? ClockText.dated(value, noise.steady(n, p[0], n.steadyHint)) : value)
                    .append('\t');
        }
        out.append(ClockText.dated(noise.steady(n, "text", n.text), noise.steady(n, "text", n.steady))).append('\t')
                .append(sizeOf(n));
        if (picture != null) {
            out.append('\t').append(n.children.isEmpty() ? pixelsOf(n, n.bounds(), picture) : behind(n, picture));
        }
        out.append('\n');
        for (Node c : n.children) {
            if (!c.ignored && !noise.comesAndGoes(c)) {
                out.append(placeIn(c, 0)).append(',').append(placeIn(c, 1)).append('\t');
            }
            content(c, picture, out);
        }
    }

    /// Where a part is in what it is a part of. One in the middle or at the end is elsewhere when it is wider,
    /// as "10:00" is after "9:59".
    private String placeIn(Node c, int axis) {
        return varies[axis].contains(c) && !varies[2 + axis].contains(c) ? ANY : place(c, axis);
    }

    /// What a container paints behind what is in it. Empty where that ends somewhere else every time.
    private String behind(Node n, BufferedImage picture) {
        List<int[]> skip = new ArrayList<int[]>();
        for (Node c : n.children) {
            for (Set<Node> varying : varies) {
                if (varying.contains(c) || noise.comesAndGoes(c)) {
                    return "";
                }
            }
            // Of a long list only what can be seen.
            if (c.y < picture.getHeight() && c.y + c.h > 0 && c.x < picture.getWidth() && c.x + c.w > 0) {
                skip.add(c.bounds());
            }
        }
        return isSwaying(n) || isTouched(n) ? "" : PixelDiff.checksum(picture, n.bounds(), skip);
    }

    /// Whether the noise is where `n` is: in it, or under it and seen through it.
    private boolean isTouched(Node n) {
        return noise.in(n) != null || noise.pixels != null && noise.pixels.touches(n.bounds());
    }

    /// Whether nothing at all in `n` depends on when it was captured.
    private boolean isSteady(Node n) {
        if (n.ignored || !isSteadyText(n) || isTouched(n) || noise.comesAndGoes(n) || varies[0].contains(n)
                || varies[1].contains(n)) {
            return false;
        }
        for (Node c : n.children) {
            if (!isSteady(c)) {
                return false;
            }
        }
        return true;
    }

    /// A checksum of the part of `box` that `n` draws itself, or when that is not the same every
    /// time, about what colour it is. Empty when there is nothing to say about it.
    String pixels(Node n, int[] box, BufferedImage picture) {
        return Change.either(pixelsOf(n, box, picture), any == null ? null : any.pixelsOf(n, box, picture));
    }

    private String pixelsOf(Node n, int[] box, BufferedImage picture) {
        if (n.ignored || !isSteadyText(n) || noise.isAllOf(n)) {
            return "";
        }
        List<int[]> skip = unsteadyIn(n);
        if (!isSwaying(n) && !isTouched(n)) {
            return PixelDiff.checksum(picture, box, skip);
        }
        return Shown.isModelled(n) ? "" : PixelDiff.mainColour(picture, box, skip);
    }

    /// The size and the pixels of a component `pixels` says little about, as it is of another size
    /// every time: whenever it is of this one it looks like this. Empty for any other.
    String sized(Node n, BufferedImage picture) {
        return n.ignored || !isSteadyText(n) || !isSwaying(n) || isTouched(n) ? ""
                : n.w + "x" + n.h + "-" + Hash.shortHash(PixelDiff.checksum(picture, n.bounds(), unsteadyIn(n)));
    }

    private boolean isSwaying(Node n) {
        return varies[0].contains(n) || varies[1].contains(n);
    }

    /// The areas of `n` that are not the same every time.
    private List<int[]> unsteadyIn(Node n) {
        List<int[]> out = new ArrayList<int[]>();
        Rectangle own = noise.in(n);
        if (own != null) {
            out.add(new int[]{n.x + own.x, n.y + own.y, own.width, own.height});
        }
        for (Node c : n.children) {
            if (!isSteady(c)) {
                out.add(new int[]{c.x - EDGE, c.y - EDGE, c.w + 2 * EDGE, c.h + 2 * EDGE});
            }
        }
        return out;
    }

    /// An area of `n` that was painted, as far as it says something: when `n` is of another size
    /// every time, that decides whether the two can be laid over each other at all.
    String area(Node n, int[] box) {
        return Change.either(areaOf(n, box), any == null ? null : any.areaOf(n, box));
    }

    private String areaOf(Node n, int[] box) {
        return isSwaying(n) ? ANY
                : box[2] + "x" + box[3] + " at " + (box[0] - n.x) + "," + (box[1] - n.y);
    }
}
