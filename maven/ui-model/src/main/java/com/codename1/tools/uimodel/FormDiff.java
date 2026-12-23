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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/// Compares two component trees of one screen at one size and mode.
///
/// Components are paired by name, then parent by parent by type, UIID and words, then by the
/// words without the time in them, by type and UIID, and by type: first with what stands between
/// the same two neighbours, then with any other, and in the last two with what has the most
/// words in common. What is left over is looked for elsewhere on the screen before it is called
/// added or removed. Positions are compared relative to the parent, so a panel that moved is one
/// change and not one for everything inside it.
final class FormDiff {
    /// Child lists whose product is larger are paired in order instead of optimally.
    private static final long LCS_LIMIT = 4_000_000L;
    /// What a pair is worth, more than all the words that two components can have in common.
    private static final int PAIR = 1000;
    private static final int MOST_TOKENS = 100;
    private static final Pattern TOKEN = Pattern.compile("[^\\p{L}\\p{M}\\p{N}]+");

    private static final int EXACT = 0;
    private static final int STEADY = 1;
    private static final int STYLE = 2;
    private static final int TYPE = 3;
    /// The same in everything but its name.
    private static final int RENAMED = 4;

    final FormModel before;
    final FormModel after;
    /// What of each side depends on when it was captured.
    final Unsteady unsteadyBefore;
    final Unsteady unsteadyAfter;
    private final Noise noise;
    private final Map<Node, Node> toAfter = new IdentityHashMap<Node, Node>();
    private final Map<Node, Node> toBefore = new IdentityHashMap<Node, Node>();
    /// Components whose children have been paired.
    private final Set<Node> entered = Collections.newSetFromMap(new IdentityHashMap<Node, Boolean>());
    /// By the key without the number, how many there are only now.
    private final Map<String, Integer> added = new HashMap<String, Integer>();
    final List<Change> changes = new ArrayList<Change>();

    private FormDiff(FormModel before, FormModel after, Noise noise) {
        this.before = before;
        this.after = after;
        this.noise = noise;
        unsteadyBefore = new Unsteady(before, Noise.none());
        unsteadyAfter = new Unsteady(after, noise);
    }

    /// The differences, each with one sighting under `variant`.
    static List<Change> compare(FormModel before, FormModel after, String variant) {
        return of(before, after, variant, Noise.none()).changes;
    }

    /// The component before that `after` was paired with, or null.
    Node was(Node after) {
        return toBefore.get(after);
    }

    /// The component `before` was paired with now, or null.
    Node is(Node before) {
        return toAfter.get(before);
    }

    /// The same component on the other side, for one of either side; or null.
    Node other(Node n) {
        Node b = toBefore.get(n);
        return b == null ? toAfter.get(n) : b;
    }

    /// @param noise what a second capture of the current side showed
    static FormDiff of(FormModel before, FormModel after, String variant, Noise noise) {
        FormDiff d = new FormDiff(before, after, noise);
        d.pairNamed();
        d.pair(before.root, after.root);
        for (Node b : before.nodes) {
            // Named, in a container that is gone.
            if (d.toAfter.containsKey(b)) {
                d.pair(b, d.toAfter.get(b));
            }
        }
        d.pairMovedElsewhere();
        d.collect(variant);
        d.markReordered(variant);
        for (Change c : d.changes) {
            Change.Sighting s = c.sightings.get(variant);
            s.unstable = noise.covers(d, c, s);
        }
        Layout.link(d, variant, noise);
        return d;
    }

    // ------------------------------------------------------------ pairing

    private void pairNamed() {
        Map<String, Node> old = unique(before);
        for (Map.Entry<String, Node> e : unique(after).entrySet()) {
            Node b = old.get(e.getKey());
            if (b != null && b.type.equals(e.getValue().type) && b != before.root && e.getValue() != after.root) {
                link(b, e.getValue());
            }
        }
    }

    /// Components whose name is on the screen once.
    private static Map<String, Node> unique(FormModel m) {
        Map<String, Node> out = new HashMap<String, Node>();
        Set<String> twice = new HashSet<String>();
        for (Node n : m.nodes) {
            if (n.name.length() > 0 && out.put(n.name, n) != null) {
                twice.add(n.name);
            }
        }
        out.keySet().removeAll(twice);
        return out;
    }

    private void link(Node b, Node a) {
        toAfter.put(b, a);
        toBefore.put(a, b);
    }

    private void pair(Node b, Node a) {
        if (!toAfter.containsKey(b) && !toBefore.containsKey(a)) {
            link(b, a);
        }
        if (!entered.add(b)) {
            return;
        }
        for (int pass = EXACT; pass <= RENAMED; pass++) {
            List<Node> old = free(b.children, toAfter);
            List<Node> now = free(a.children, toBefore);
            if (old.isEmpty() || now.isEmpty()) {
                break;
            }
            if (pass > STEADY) {
                if (pass == STYLE) {
                    matchWords(old, now, EXACT);
                    matchWords(old, now, STEADY);
                }
                matchBetween(b.children, a.children, pass);
                old = free(old, toAfter);
                now = free(now, toBefore);
            }
            match(old, now, pass);
        }
        for (Node c : b.children) {
            Node other = toAfter.get(c);
            if (other != null) {
                pair(c, other);
            }
        }
    }

    /// Pairs what says the same, in whatever order it stands now: two rows that changed places
    /// were not both worded anew.
    private void matchWords(List<Node> old, List<Node> now, int pass) {
        for (Node a : now) {
            for (int i = 0; !toBefore.containsKey(a) && i < old.size(); i++) {
                Node b = old.get(i);
                if (!toAfter.containsKey(b) && alike(b, a, pass) && hasWords(a, pass)) {
                    link(b, a);
                }
            }
        }
    }

    private static boolean hasWords(Node n, int pass) {
        return words(n, pass).replace("|", "").length() > 0;
    }

    /// The words and numbers in each of `nodes`, as many as tell a row from the next, without what
    /// the second capture has another of: a tip that shares a word with a row does so by chance.
    private List<List<String>> tokens(List<Node> nodes, boolean now) {
        List<List<String>> out = new ArrayList<List<String>>();
        for (Node n : nodes) {
            List<String> l = new ArrayList<String>();
            for (Node t : texts(n)) {
                String words = now ? ClockText.loose(noise.steady(t, "text", t.steady)) : words(t, STEADY);
                for (String s : TOKEN.split(words)) {
                    if (s.length() > 0 && l.size() < MOST_TOKENS) {
                        l.add(s);
                    }
                }
            }
            out.add(l);
        }
        return out;
    }

    private static int common(List<String> b, List<String> a) {
        List<String> left = new ArrayList<String>(b);
        int common = 0;
        for (String s : a) {
            for (int i = 0; i < left.size(); i++) {
                if (left.get(i).equalsIgnoreCase(s)) {
                    left.remove(i);
                    common++;
                    break;
                }
            }
        }
        return common;
    }

    /// The components in one, or itself, that have a text or nothing in them.
    private static List<Node> texts(Node n) {
        List<Node> out = new ArrayList<Node>();
        if (n.children.isEmpty() || n.text.length() > 0) {
            out.add(n);
            return out;
        }
        for (Node c : n.children) {
            out.addAll(texts(c));
        }
        return out;
    }

    /// Pairs what stands between the same two neighbours on both sides. A row put in at the top
    /// is not the one further down whose words changed, though it is the first without a twin.
    private void matchBetween(List<Node> old, List<Node> now, int pass) {
        Map<Node, Integer> index = new IdentityHashMap<Node, Integer>();
        for (int i = 0; i < now.size(); i++) {
            index.put(now.get(i), Integer.valueOf(i));
        }
        List<Integer> places = new ArrayList<Integer>();
        for (Node n : old) {
            Integer at = index.get(toAfter.get(n));
            if (at != null) {
                places.add(at);
            }
        }
        Set<Integer> stayed = Layout.longestRise(places, Collections.<Integer>emptySet());
        int from = 0;
        int fromNow = 0;
        for (int i = 0; i <= old.size(); i++) {
            Integer at = i == old.size() ? Integer.valueOf(now.size()) : index.get(toAfter.get(old.get(i)));
            if (at != null && (i == old.size() || stayed.contains(at))) {
                match(free(old.subList(from, i), toAfter), free(now.subList(fromNow, at.intValue()), toBefore), pass);
                from = i + 1;
                fromNow = at.intValue() + 1;
            }
        }
    }

    private static List<Node> free(List<Node> nodes, Map<Node, Node> taken) {
        List<Node> out = new ArrayList<Node>();
        for (Node n : nodes) {
            if (!taken.containsKey(n)) {
                out.add(n);
            }
        }
        return out;
    }

    private boolean alike(Node b, Node a, int pass) {
        if (pass == RENAMED) {
            // Nobody sees a name. What is still without a twin differs in that, or is another.
            return b.type.equals(a.type) && b.uiid.equals(a.uiid) && b.icon.equals(a.icon) && b.w == a.w && b.h == a.h
                    && words(b, EXACT).equals(words(a, EXACT));
        }
        if (!b.type.equals(a.type) || b.name.length() > 0 && a.name.length() > 0 && !b.name.equals(a.name)) {
            return false;
        }
        switch (pass) {
            case EXACT:
            case STEADY:
                // "Mon" in a row of the week's days is the time to a capture made on a Monday, and
                // another day's capture has that word too.
                return b.uiid.equals(a.uiid) && words(b, pass).equals(words(a, pass));
            case STYLE:
                return b.uiid.equals(a.uiid);
            default:
                return true;
        }
    }

    /// A container has no text of its own, so it is told apart by the words inside it.
    private static String words(Node n, int pass) {
        if (n.words[pass] == null) {
            n.words[pass] = read(n, pass);
        }
        return n.words[pass];
    }

    private static String read(Node n, int pass) {
        if (n.children.isEmpty() || n.text.length() > 0) {
            // "Updated 10:05" is the clock that said "Updated 9:58", and 12/12 the date after 11/12.
            return pass == EXACT ? n.text : ClockText.loose(n.steady);
        }
        StringBuilder b = new StringBuilder();
        for (Node c : n.children) {
            if (b.length() > 200) {
                break;
            }
            b.append(words(c, pass)).append('|');
        }
        return b.toString();
    }

    /// Pairs the longest run of alike children that keeps their order. Where it is not all of what
    /// they say that makes them alike, it is the run with the most words in common of those: the
    /// "Orders" of a list is its "Orders and more", and not the new row above that.
    private void match(List<Node> old, List<Node> now, int pass) {
        int n = old.size();
        int m = now.size();
        if ((long) n * m > LCS_LIMIT) {
            for (int i = 0; i < Math.min(n, m); i++) {
                if (alike(old.get(i), now.get(i), pass)) {
                    link(old.get(i), now.get(i));
                }
            }
            return;
        }
        boolean byWords = (pass == STYLE || pass == TYPE) && (long) n * m <= LCS_LIMIT / 40;
        List<List<String>> of = byWords ? tokens(old, false) : null;
        List<List<String>> in = byWords ? tokens(now, true) : null;
        int[][] best = new int[n + 1][m + 1];
        int[][] worth = new int[n][m];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                Node b = old.get(i);
                Node a = now.get(j);
                if (alike(b, a, pass)) {
                    worth[i][j] = byWords ? PAIR + common(of.get(i), in.get(j)) : 1;
                }
                best[i][j] = Math.max(worth[i][j] == 0 ? 0 : best[i + 1][j + 1] + worth[i][j],
                        Math.max(best[i + 1][j], best[i][j + 1]));
            }
        }
        int i = 0;
        int j = 0;
        while (i < n && j < m) {
            if (worth[i][j] > 0 && best[i][j] == best[i + 1][j + 1] + worth[i][j]) {
                link(old.get(i++), now.get(j++));
            } else if (best[i + 1][j] >= best[i][j + 1]) {
                i++;
            } else {
                j++;
            }
        }
    }

    /// A component with words that vanished here and appeared there has moved. The words have to
    /// be on the screen once: the "Delete" of a row that is gone is not that of a new one.
    private void pairMovedElsewhere() {
        for (int pass = EXACT; pass <= STEADY; pass++) {
            pairMovedElsewhere(pass);
        }
    }

    private void pairMovedElsewhere(int pass) {
        Map<String, Node> old = bySignature(before, pass);
        Map<String, Node> now = bySignature(after, pass);
        for (Node a : after.nodes) {
            String s = signature(a, pass);
            Node b = now.get(s) == null ? null : old.get(s);
            if (b != null && !toBefore.containsKey(a) && !toAfter.containsKey(b)) {
                pair(b, a);
            }
        }
    }

    /// Components with words, by how they are told apart; null for one there are more of.
    private static Map<String, Node> bySignature(FormModel m, int pass) {
        Map<String, Node> out = new HashMap<String, Node>();
        for (Node n : m.nodes) {
            if (hasWords(n, pass)) {
                String s = signature(n, pass);
                out.put(s, out.containsKey(s) ? null : n);
            }
        }
        return out;
    }

    private static String signature(Node n, int pass) {
        return n.type + "|" + n.uiid + "|" + words(n, pass);
    }

    // ------------------------------------------------------------ differences

    private void collect(String variant) {
        for (Node b : before.nodes) {
            if (!toAfter.containsKey(b) && (b.parent == null || toAfter.containsKey(b.parent)) && !b.ignored) {
                Change c = add(Change.REMOVED, b, variant, b, null);
                c.textBefore = deepText(b);
                inside(c, b, variant, true);
            }
        }
        for (Node a : after.nodes) {
            Node b = toBefore.get(a);
            if (b == null) {
                if ((a.parent == null || toBefore.containsKey(a.parent)) && !a.ignored) {
                    Change c = add(Change.ADDED, a, variant, null, a);
                    c.textAfter = deepText(a);
                    inside(c, a, variant, false);
                }
            } else if (!a.ignored && !b.ignored) {
                compare(b, a, variant);
            }
        }
    }

    private static void inside(Change c, Node n, String variant, boolean gone) {
        int count = n.size() - 1;
        if (count > 0) {
            String s = count + (count == 1 ? " component" : " components");
            // How many there are is another number each time when one of them comes and goes, and a
            // verdict is on what they are, which is in the checksum.
            c.sightings.get(variant).values.add(new Change.Value("contents", gone ? s : null, gone ? null : s, "", ""));
        }
    }

    /// The first words in a subtree, which is what a search of the source can find.
    private static String deepText(Node n) {
        if (n.text.length() > 0) {
            return n.text;
        }
        for (Node c : n.children) {
            String t = deepText(c);
            if (t.length() > 0) {
                return t;
            }
        }
        return "";
    }

    /// Marks the moves of components that stand in another order than before among those that
    /// stayed. Nothing else on a screen puts two of them the other way round. One of the two can be
    /// where it was, with something new in the place of the other: that is a move as well.
    private void markReordered(String variant) {
        Map<Node, Change> moves = new IdentityHashMap<Node, Change>();
        Set<Node> parents = Collections.newSetFromMap(new IdentityHashMap<Node, Boolean>());
        for (Change c : changes) {
            if (Change.MOVED.equals(c.kind) && !c.hasProperty("parent") && c.afterNode.parent != null) {
                moves.put(c.afterNode, c);
                parents.add(c.afterNode.parent);
            }
        }
        for (Node p : parents) {
            Node old = was(p);
            Map<Node, Integer> index = new IdentityHashMap<Node, Integer>();
            for (int i = 0; old != null && i < old.children.size(); i++) {
                index.put(old.children.get(i), Integer.valueOf(i));
            }
            List<Node> stayed = new ArrayList<Node>();
            List<Integer> places = new ArrayList<Integer>();
            Set<Integer> still = new HashSet<Integer>();
            for (Node n : p.children) {
                Integer at = index.get(was(n));
                if (at != null) {
                    stayed.add(n);
                    places.add(at);
                    if (!moves.containsKey(n)) {
                        still.add(at);
                    }
                }
            }
            Set<Integer> inOrder = Layout.longestRise(places, still);
            for (int i = 0; i < stayed.size(); i++) {
                Node n = stayed.get(i);
                if (inOrder.contains(places.get(i))) {
                    continue;
                }
                Change c = moves.get(n);
                if (c == null && Layout.isInOrder(p) && !n.isInvisible() && n.w > 0 && n.h > 0) {
                    c = add(Change.MOVED, n, variant, was(n), n);
                    value(c, variant, new Change.Value("order", after(was(n), old), after(n, p)));
                }
                if (c != null) {
                    c.reordered = true;
                    // Beside a clock its place says only how far it is from what is before it.
                    c.sightings.get(variant).checksum = Hash.shortHash(among(n, p));
                    c.sightings.get(variant).steadyChecksum = c.sightings.get(variant).checksum;
                }
            }
        }
    }

    private static String after(Node n, Node p) {
        int at = p.children.indexOf(n);
        return at == 0 ? "first" : "after " + p.children.get(at - 1).describe();
    }

    private Change add(String kind, Node n, String variant, Node b, Node a) {
        Change c = new Change(kind, key(n, b), n);
        c.beforeNode = b;
        c.afterNode = a;
        Change.Sighting s = new Change.Sighting();
        s.before = b == null ? null : b.bounds();
        s.after = a == null ? null : a.bounds();
        c.sightings.put(variant, s);
        changes.add(c);
        return c;
    }

    /// What changes to the ignored components would be known by, `Change.identity`: that there are none
    /// says nothing. Of what is new only "added Label" or "added Container #tip", since its key has its
    /// words in it, and whether they vary is not known of what is ignored.
    Set<String> unseen() {
        Set<String> out = new LinkedHashSet<String>();
        for (Node b : before.nodes) {
            Node a = toAfter.get(b);
            if (b.ignored || a != null && a.ignored) {
                for (String kind : Change.OF_WHAT_WAS_THERE) {
                    out.add(kind + " " + b.key);
                }
            }
        }
        for (Node a : after.nodes) {
            if (a.ignored && !toBefore.containsKey(a)) {
                out.add(Change.ADDED + " " + a.type + (a.name.length() == 0 ? "" : " #" + a.name));
            }
        }
        return out;
    }

    /// What a change is known by in the next run as well. For what is only there now that is
    /// where in the base it was put, and which it is of those alike that are new there: its own
    /// key counts what is before it on the screen, and is another once something else is new.
    private String key(Node n, Node b) {
        if (b != null) {
            return b.key;
        }
        String own = path(n) + (noise.isByChance(this, n) ? "~any" : "");
        Integer count = added.get(own);
        added.put(own, Integer.valueOf(count == null ? 1 : count.intValue() + 1));
        return count == null ? own : own + "~" + (count.intValue() + 1);
    }

    private String path(Node n) {
        Node b = toBefore.get(n);
        if (b != null || n.parent == null) {
            return b == null ? n.key : b.key;
        }
        return n.name.length() > 0 ? "#" + FormModel.inKey(n.name) : path(n.parent) + ">" + n.type + "["
                + FormModel.inKey(n.uiid) + "]"
                + (n.children.isEmpty() ? FormModel.inKey(ClockText.maskAll(noise.steady(n, "text", n.text))) : "");
    }

    /// Where in what holds it a component is, by the one before it that was there already and how
    /// many that are new stand between the two. In a list that is of another length every time,
    /// also if that is by one tip, only whether it is the first or the last.
    private String among(Node n, Node p) {
        if (noise.isOfAnyNumber(p)) {
            return path(p) + (p.children.get(0) == n ? " first" // NOPMD CompareObjectsWithEquals - itself
                    : p.children.get(p.children.size() - 1) == n ? " last" : ""); // NOPMD CompareObjectsWithEquals
        }
        Node before = null;
        int between = 0;
        for (Node o : p.children) {
            if (o == n) { // NOPMD CompareObjectsWithEquals - this component and not one like it
                break;
            }
            if (o.ignored) {
                continue;
            }
            if (toBefore.containsKey(o)) {
                before = o;
                between = 0;
            } else {
                between++;
            }
        }
        return path(p) + " after " + (before == null ? "" : path(before)) + " and " + between;
    }

    /// Where a component that is new was put. A verdict on it is on that as well: "not up there"
    /// has been answered when it is the same component further down.
    ///
    /// @param moment whether to say also what is another every time
    String standing(Node n, boolean moment) {
        return n.parent == null ? "" : Hash.shortHash(among(n, n.parent)) + unsteadyAfter.edges(n, moment);
    }

    private void compare(Node b, Node a, String variant) {
        boolean text = !b.text.equals(a.text);
        boolean hint = !b.hint.equals(a.hint);
        if (text || hint) {
            Change c = add(Change.REWORDED, a, variant, b, a);
            c.textBefore = text ? b.text : b.hint;
            c.textAfter = text ? a.text : a.hint;
            if (text) {
                value(c, variant, new Change.Value("text", quote(b.text), quote(a.text),
                        ClockText.dated(noise.steady(a, "text", b.text), noise.steady(a, "text", b.steady)),
                        ClockText.dated(noise.steady(a, "text", a.text), noise.steady(a, "text", a.steady))));
            }
            if (hint) {
                value(c, variant, new Change.Value("hint", quote(b.hint), quote(a.hint),
                        ClockText.dated(noise.steady(a, "hint", b.hint), noise.steady(a, "hint", b.steadyHint)),
                        ClockText.dated(noise.steady(a, "hint", a.hint), noise.steady(a, "hint", a.steadyHint))));
            }
        }
        List<Change.Value> style = new ArrayList<Change.Value>();
        differ(style, "uiid", b.uiid, a.uiid);
        differ(style, "bg", b.bg, a.bg);
        differ(style, "border", b.border, a.border);
        differ(style, "state", b.state, a.state);
        if (b.cls.length() > 0 && a.cls.length() > 0) {
            differ(style, "fg", b.fg, a.fg);
            differ(style, "font", b.font, a.font);
            differ(style, "padding", b.padding, a.padding);
            differ(style, "margin", b.margin, a.margin);
            differ(style, "align", b.align, a.align);
            differ(style, "opacity", b.opacity, a.opacity);
            differ(style, "decoration", b.decoration, a.decoration);
            differ(style, "icon", b.icon, a.icon);
        }
        if (b.drawn && a.drawn) {
            if (b.border.equals(a.border)) {
                // The type is the same and what it draws is not: a radius, a colour, a shadow.
                differ(style, "border", b.border + " " + b.drawing, a.border + " " + a.drawing);
            }
            differ(style, "bg-image", b.image, a.image);
        }
        differ(style, "value", b.value, a.value);
        differ(style, "layout", b.layout, a.layout);
        differ(style, "scroll", b.scroll, a.scroll);
        if (!style.isEmpty()) {
            List<Change.Value> values = add(Change.RESTYLED, a, variant, b, a).sightings.get(variant).values;
            for (Change.Value v : style) {
                values.add(new Change.Value(v.property, v.before, v.after, noise.steady(a, v.property, v.before),
                        noise.steady(a, v.property, v.after)));
            }
        }
        if (b.w != a.w || b.h != a.h) {
            value(add(Change.RESIZED, a, variant, b, a), variant, new Change.Value("size", b.w + "x" + b.h,
                    a.w + "x" + a.h, unsteadyBefore.size(b), unsteadyAfter.size(a)));
        }
        boolean reparented = b.parent != null && a.parent != null && toAfter.get(b.parent) != a.parent;
        if (reparented) {
            Change c = add(Change.MOVED, a, variant, b, a);
            value(c, variant, new Change.Value("parent", b.parent.describe(), a.parent.describe()));
            // Two columns look the same in words, and so do the two ends of one.
            c.sightings.get(variant).checksum = Hash.shortHash(among(a, a.parent));
            c.sightings.get(variant).steadyChecksum = c.sightings.get(variant).checksum;
        } else if (b.relX() != a.relX() || b.relY() != a.relY()) {
            value(add(Change.MOVED, a, variant, b, a), variant, new Change.Value("position",
                    b.relX() + "," + b.relY(), a.relX() + "," + a.relY(), unsteadyBefore.place(b),
                    unsteadyAfter.place(a)));
        }
    }

    private static String quote(String s) {
        return "\"" + s + "\"";
    }

    private static void value(Change c, String variant, Change.Value v) {
        c.sightings.get(variant).values.add(v);
    }

    private static void differ(List<Change.Value> out, String property, String b, String a) {
        if (!b.equals(a)) {
            out.add(new Change.Value(property, b, a));
        }
    }
}
