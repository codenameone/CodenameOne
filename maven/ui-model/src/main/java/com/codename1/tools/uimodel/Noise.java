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
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// What one screen, at one size and mode, shows differently though its code is the same: where
/// two captures of the current side disagree.
final class Noise {
    /// Around a caret, in a field that is the same otherwise.
    private static final int AROUND = 8;

    /// Pixels that say nothing about the change, or null.
    PixelDiff pixels;
    /// Where a component does not look the same every time, in its own coordinates.
    private final Map<Node, Rectangle> own = new IdentityHashMap<Node, Rectangle>();
    /// What another row of a list is expected to have of its own, besides its words.
    private static final List<String> CONTENT = Arrays.asList("icon", "value", "bg-image");
    /// The other capture against this one, or null when there is none.
    private FormDiff twins;
    /// What differs between the two, by the component of this one and by kind.
    private final Map<Node, Map<String, Change>> changes = new IdentityHashMap<Node, Map<String, Change>>();
    /// What only the other capture has: its words by its key.
    private final Map<String, String> gone = new HashMap<String, String>();
    /// Which properties are not the same every time in some component of a kind.
    private final Set<String> loose = new HashSet<String>();
    /// Containers whose content stands in another order every time.
    private final Set<Node> shuffled = Collections.newSetFromMap(new IdentityHashMap<Node, Boolean>());
    /// Containers that do not hold as many every time: by what they hold more or fewer of, how
    /// many more or fewer it was.
    private final Map<Node, Map<String, Integer>> counts = new IdentityHashMap<Node, Map<String, Integer>>();
    /// Components with words that both captures have.
    private final Set<Node> steady = Collections.newSetFromMap(new IdentityHashMap<Node, Boolean>());
    private String variant = "";

    private Noise() {
    }

    /// The noise of a screen that was captured once.
    static Noise none() {
        return new Noise();
    }

    static Noise of(FormModel now, BufferedImage picture, Capture again, String screen, String variant)
            throws IOException {
        Noise n = new Noise();
        n.variant = variant;
        if (again != null && again.has(screen, variant)) {
            n.collect(now, picture, again.model(screen, variant), again.image(screen, variant));
        }
        return n;
    }

    private void collect(FormModel now, BufferedImage picture, FormModel other, BufferedImage otherPicture) {
        // From the second capture to the first, so that what comes after is the screen compared.
        FormDiff diff = FormDiff.of(other, now, variant, none());
        twins = diff;
        for (Change c : diff.changes) {
            if (c.afterNode == null) {
                gone.put(c.keyNow, words(c.beforeNode));
                continue;
            }
            Map<String, Change> own = changes.get(c.afterNode);
            if (own == null) {
                own = new HashMap<String, Change>();
                changes.put(c.afterNode, own);
            }
            own.put(c.kind, c);
            for (Change.Value v : c.sightings.get(variant).values) {
                loose.add(kindOf(c.afterNode) + " " + v.property);
            }
            if (c.reordered) {
                shuffled.add(c.afterNode.parent);
            }
        }
        count(now, diff);
        PixelDiff differ = PixelDiff.compare(picture, otherPicture);
        pixels = differ.spread();
        Set<Node> drawn = Collections.newSetFromMap(new IdentityHashMap<Node, Boolean>());
        List<Node> nodes = now.nodes;
        for (int i = nodes.size() - 1; i >= 0; i--) {
            Node node = nodes.get(i);
            Rectangle box = node.isInvisible() ? null : different(diff, differ, picture, otherPicture, node, drawn);
            if (box == null) {
                continue;
            }
            drawn.add(node);
            // Bars that are of another height every time leave nothing in a chart to go by; a
            // caret says nothing about the rest of its field.
            if ((long) box.width * box.height * 4 >= (long) node.w * node.h && node.parent != null) {
                own.put(node, all(node));
                pixels.fill(node.bounds());
            } else {
                box.grow(AROUND, AROUND);
                own.put(node, box);
            }
        }
    }

    private void count(FormModel now, FormDiff diff) {
        for (Node n : now.nodes) {
            Node twin = diff.was(n);
            if (twin == null) {
                continue;
            }
            if (words(n).length() > 0 && words(n).equals(words(twin))) {
                steady.add(n);
            }
            Map<String, Integer> by = new HashMap<String, Integer>();
            for (Map.Entry<String, Integer> e : kinds(n).entrySet()) {
                by.put(e.getKey(), Integer.valueOf(Math.abs(e.getValue().intValue() - number(twin, e.getKey()))));
            }
            for (Map.Entry<String, Integer> e : kinds(twin).entrySet()) {
                if (!by.containsKey(e.getKey())) {
                    by.put(e.getKey(), e.getValue());
                }
            }
            counts.put(n, by);
        }
    }

    private static String words(Node n) {
        StringBuilder b = new StringBuilder(n.text);
        for (Node c : n.children) {
            b.append(words(c));
        }
        return b.toString();
    }

    private static String kindOf(Node n) {
        return n.type + " " + n.uiid;
    }

    private static Map<String, Integer> kinds(Node p) {
        Map<String, Integer> out = new HashMap<String, Integer>();
        for (Node n : p.children) {
            Integer have = out.get(kindOf(n));
            out.put(kindOf(n), Integer.valueOf(have == null ? 1 : have.intValue() + 1));
        }
        return out;
    }

    private static int number(Node p, String kind) {
        Integer n = kinds(p).get(kind);
        return n == null ? 0 : n.intValue();
    }

    private static Rectangle all(Node node) {
        return new Rectangle(0, 0, node.w, node.h);
    }

    private static Rectangle different(FormDiff diff, PixelDiff differ, BufferedImage picture,
            BufferedImage otherPicture, Node node, Set<Node> drawn) {
        Node twin = diff.was(node);
        if (node.cls.length() > 0 && twin != null && twin.w == node.w && twin.h == node.h) {
            return Shown.difference(diff, otherPicture, picture, node, drawn, null);
        }
        if (twin != null && (!node.children.isEmpty() || !Shown.isModelled(node))) {
            // Of another size it is drawn anew, and is the same as long as its colours are.
            boolean another = node.cls.length() > 0 && Shown.isAnother(diff, otherPicture, picture, node, drawn, true);
            return another ? all(node) : null;
        }
        boolean touched = false;
        for (int y = node.y; node.children.isEmpty() && !touched && y < node.y + node.h; y++) {
            for (int x = node.x; !touched && x < node.x + node.w; x++) {
                touched = differ.has(x, y);
            }
        }
        return touched ? all(node) : null;
    }

    /// Where `n` does not look the same every time, in its own coordinates; null for nowhere.
    Rectangle in(Node n) {
        return own.get(n);
    }

    /// Whether all of a component is different every time.
    boolean isAllOf(Node n) {
        Rectangle box = own.get(n);
        return box != null && box.contains(all(n));
    }

    private Change change(Node n, String kind) {
        Map<String, Change> own = changes.get(n);
        return own == null ? null : own.get(kind);
    }

    private static boolean isWords(String property) {
        return "text".equals(property) || "hint".equals(property);
    }

    /// Whether `n` has another value of `property` every time.
    boolean varies(Node n, String property) {
        Change c = change(n, isWords(property) ? Change.REWORDED : Change.RESTYLED);
        return c != null && c.hasProperty(property);
    }

    /// `value`, a value of `property` that `n` or what it was has, without what is another every
    /// time: "ERROR 345" is "ERROR #" when the other capture has "ERROR 921".
    String steady(Node n, String property, String value) {
        if (!varies(n, property)) {
            return value;
        }
        String other = value(twins.was(n), property);
        String own = value(n, property);
        String part = part(property, value);
        return part.length() > 0 && part(property, own).equals(part(property, other)) ? part : "~";
    }

    private static String value(Node n, String property) {
        return "text".equals(property) ? n.steady : "hint".equals(property) ? n.steadyHint
                : "icon".equals(property) ? n.icon : "";
    }

    /// What of a value can be the same though it is another: all but the numbers in a text, and
    /// the size of a picture. Empty for a property that has no such thing.
    private static String part(String property, String value) {
        return isWords(property) ? Wording.unnumbered(value)
                : "icon".equals(property) ? value.substring(0, value.indexOf(':') + 1) : "";
    }

    /// Whether what `b` had can be one more of the values `a` has: a label that says "ERROR 345"
    /// and "ERROR 921" was not the same label when it said "Visitors: 812".
    private boolean isAnotherOf(Node b, Node a, String property) {
        if (isWords(property)) {
            String is = value(a, property);
            return !Wording.isWorded(is, value(twins.was(a), property)) || Wording.isWorded(is, value(b, property));
        }
        String same = steady(a, property, value(a, property));
        return "~".equals(same) || same.equals(part(property, value(b, property)));
    }

    /// Whether `n` is of another width (axis 0) or height every time it is there.
    boolean isResized(Node n, int axis) {
        return change(n, Change.RESIZED) != null && isOther(n, axis);
    }

    /// Whether `n` is further to a side (axis 0) or down every time it is there.
    boolean isMoved(Node n, int axis) {
        return change(n, Change.MOVED) != null && isElsewhere(n, axis);
    }

    /// Whether the other capture has `n` in another width (axis 0) or height, or not at all.
    boolean isOther(Node n, int axis) {
        Node o = twins == null ? n : twins.was(n);
        return o == null || (axis == 0 ? o.w != n.w : o.h != n.h);
    }

    /// Whether the other capture has `n` further to a side (axis 0) or down, or not at all.
    boolean isElsewhere(Node n, int axis) {
        Node o = twins == null ? n : twins.was(n);
        return o == null || (axis == 0 ? o.relX() != n.relX() : o.relY() != n.relY());
    }

    /// Whether there is not the same number of components in `p` every time.
    boolean isOfAnyNumber(Node p) {
        Map<String, Integer> by = counts.get(p);
        if (by != null) {
            for (Integer n : by.values()) {
                if (n.intValue() > 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /// The same component in the other capture, where it is in another place there; or null.
    Node movedFrom(Node n) {
        Change c = change(n, Change.MOVED);
        return c == null ? null : c.beforeNode;
    }

    /// The same component in the other capture where that says something else, or null.
    Node rewordedFrom(Node n) {
        Change c = change(n, Change.REWORDED);
        return c == null ? null : c.beforeNode;
    }

    /// Whether `n`, or what it is in, is there one time and not the next.
    boolean comesAndGoes(Node n) {
        for (Node p = n; p != null; p = p.parent) {
            if (change(p, Change.ADDED) != null) {
                return true;
            }
        }
        return false;
    }

    /// Whether it is by chance that `n`, which the other side does not have, is there.
    ///
    /// @param diff the comparison whose current side this is the noise of
    boolean isByChance(FormDiff diff, Node n) {
        return comesAndGoes(n) || isOneOfAnyNumber(diff, n, true);
    }

    /// Whether `c`, as `seen`, is nothing but noise. By its kind and its properties: a label
    /// whose text is a clock can still have been given another font. And a place or a size by how
    /// far it varies: a pixel of rounding does not excuse a button that is three times as wide.
    ///
    /// @param diff the comparison `c` is of, whose current side this is the noise of
    boolean covers(FormDiff diff, Change c, Change.Sighting seen) {
        Node a = c.afterNode;
        if (a == null) {
            String words = gone.get(c.keyNow);
            return words != null && words.equals(words(c.beforeNode)) || isOneOfAnyNumber(diff, c.beforeNode, false);
        }
        if (c.beforeNode == null) {
            return isByChance(diff, a);
        }
        if (Change.REWORDED.equals(c.kind) && ClockText.isSame(c.beforeNode.steady, a.steady)
                && ClockText.isSame(c.beforeNode.steadyHint, a.steadyHint)
                || c.reordered && shuffled.contains(a.parent)) {
            return true;
        }
        boolean parent = c.hasProperty("parent");
        if (comesAndGoes(a)) {
            // It was held against some row or other, and is not one that is always there.
            for (Change.Value v : seen.values) {
                if (Change.RESTYLED.equals(c.kind) && !CONTENT.contains(v.property)
                        && !loose.contains(kindOf(a) + " " + v.property)) {
                    return false;
                }
            }
            return !parent;
        }
        Change twin = change(a, c.kind);
        if (twin == null || c.reordered && !twin.reordered) {
            return false;
        }
        for (Change.Value v : seen.values) {
            if (!twin.hasProperty(v.property) || !isAnotherOf(c.beforeNode, a, v.property)) {
                return false;
            }
        }
        if (!c.isGeometry() || parent) {
            return true;
        }
        int[] by = shift(c);
        int[] usual = shift(twin);
        // The two captures are two of any number, and a third lies as far off again.
        return by[0] <= 2 * usual[0] + 1 && by[1] <= 2 * usual[1] + 1;
    }

    /// Whether `n` is one more or one less in a list that never is of one length. As with a place
    /// by how far that varies, and not for one with words both captures have: a row for a new
    /// setting is no accident among rows that are.
    private boolean isOneOfAnyNumber(FormDiff diff, Node n, boolean added) {
        if (added && steady.contains(n)) {
            return false;
        }
        Node now = added ? n.parent : diff.is(n.parent);
        Node was = now == null ? null : diff.was(now);
        Map<String, Integer> by = counts.get(now);
        Integer usual = by == null ? null : by.get(kindOf(n));
        if (was == null || usual == null || usual.intValue() == 0) {
            return false;
        }
        int more = number(now, kindOf(n)) - number(was, kindOf(n));
        for (Node o : now.children) {
            more -= kindOf(o).equals(kindOf(n)) && steady.contains(o) && diff.was(o) == null ? 1 : 0;
        }
        return Math.abs(more) <= 2 * usual.intValue();
    }

    private static int[] shift(Change c) {
        Node b = c.beforeNode;
        Node a = c.afterNode;
        return Change.RESIZED.equals(c.kind) ? new int[]{Math.abs(a.w - b.w), Math.abs(a.h - b.h)}
                : new int[]{Math.abs(a.relX() - b.relX()), Math.abs(a.relY() - b.relY())};
    }
}
