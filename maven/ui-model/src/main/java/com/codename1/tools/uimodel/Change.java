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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/// One difference on one screen: what happened to which component, in which of the
/// captured sizes and modes. The same change seen in several of them is one `Change`.
final class Change {
    static final String ADDED = "added";
    static final String REMOVED = "removed";
    static final String MOVED = "moved";
    static final String RESIZED = "resized";
    static final String RESTYLED = "restyled";
    static final String REWORDED = "reworded";
    static final String PAINTED = "painted";
    /// How a film of the screen moves.
    static final String ANIMATED = "animated";
    /// Something that is wrong with an animation now and was not at the base.
    static final String BROKEN = "broken";
    private static final String SCREEN = "screen";
    /// Every kind but `ADDED`.
    static final List<String> OF_WHAT_WAS_THERE = Collections.unmodifiableList(
            Arrays.asList(REMOVED, MOVED, RESIZED, RESTYLED, REWORDED, PAINTED));

    /// The values of one property on each side.
    static final class Value {
        final String property;
        final String before;
        final String after;
        /// The two without what depends on when they were captured, "Updated {time nn:nn}", and without
        /// what two captures of the same code do not agree on.
        private final String was;
        private final String is;
        Value(String property, String before, String after) {
            this(property, before, after, before, after);
        }

        /// What was painted, in words: there is no value on either side.
        static Value painted(String what, String steady) {
            return new Value("area", what, what, steady, steady);
        }

        boolean isPlain() {
            return "area".equals(property);
        }

        Value(String property, String before, String after, String was, String is) {
            this.property = property;
            this.before = before;
            this.after = after;
            this.was = was;
            this.is = is;
        }
    }

    /// The change as one size and mode shows it.
    static final class Sighting {
        final List<Value> values = new ArrayList<Value>();
        int[] before;
        int[] after;
        /// Of what the values cannot say: the pixels of the component, or all there is in one
        /// that is new or gone. Part of the print only, so a verdict does not outlive it.
        String checksum = "";
        /// As `checksum`, without what is different in every capture: with the texts like a date as
        /// `ClockText.dated` has them, and what `either` makes of two.
        String steadyChecksum = "";
        /// Which texts on the screen are the date or the time of the capture (`Unsteady.moment`).
        String moment = "";
        /// The size and the pixels of a component that is of another size every time, or empty. The
        /// second half leaves both out, and yet two of one size have to look the same.
        String sized = "";
        /// Where the component is in the tree on each side, for finding it again in the other mode.
        String place = "";
        /// Two captures of the same code disagree here, so it says nothing about the change.
        boolean unstable;

        /// Identifies what a verdict was given on, for `isSamePrint`. The size and mode are not
        /// in it, so the same change in one more of them is known for the same.
        ///
        /// It has two halves: all of what was seen, and what does not depend on the moment. One
        /// alone would not do. An approval of "Updated 10:01" has to hold a minute later, when
        /// only the second half is the same; and what `Noise` finds in one run it can miss in the
        /// next, when only the first is. `sized` comes after the two.
        ///
        /// A text that is like a date is in neither half but in a list of its own, last: "Open Mon
        /// to Fri" is the day's date on two days of the week, and the clock below it always is the
        /// time. Before that list is which of them were, and the second half for when others are.
        String print() {
            StringBuilder all = new StringBuilder(checksum);
            StringBuilder steady = new StringBuilder(steadyChecksum);
            for (Value v : values) {
                all.append('|').append(v.property).append('=').append(v.before).append('>').append(v.after);
                steady.append('|').append(v.property).append('=').append(v.was).append('>').append(v.is);
            }
            String now = EITHER.matcher(steady).replaceAll("$1");
            String any = EITHER.matcher(steady).replaceAll("$2");
            List<String> dates = ClockText.dates(any);
            String out = Hash.of(all.toString(), 12) + "." + Hash.of(ClockText.withoutDates(now), 12);
            if (dates.isEmpty() && now.equals(any)) {
                return out + (sized.length() == 0 ? "" : "." + sized);
            }
            return out + "." + sized + "." + Hash.of(moment, 4) + ":" + Hash.of(ClockText.withoutDates(any), 12) + ":"
                    + String.join(",", dates);
        }
    }

    private static final Pattern EITHER = Pattern.compile("\2([^\2\3]*)\3([^\2\3]*)\2");

    /// Text for `Sighting.steadyChecksum` or a steady value: what does not depend on the moment, and
    /// what would not if every text like a date did. Null for the second if there is none.
    static String either(String now, String any) {
        return any == null || any.equals(now) ? now : "\2" + now + "\3" + any + "\2";
    }

    /// Whether two prints are of the same thing: all of it is, or all that does not depend on
    /// when it was captured.
    static boolean isSamePrint(String a, String b) {
        String[] f = a.split("\\.");
        String[] g = b.split("\\.");
        if (f[0].equals(g[0])) {
            return true;
        }
        if (f.length < 2 || g.length < 2) {
            return false;
        }
        String[] d = dates(f);
        String[] e = dates(g);
        if (!f[1].equals(g[1]) && (d[0].equals(e[0]) || !d[1].equals(e[1])) || !isSameDates(d[2], e[2])) {
            return false;
        }
        String[] p = f.length > 2 ? f[2].split("-") : new String[]{""};
        String[] q = g.length > 2 ? g[2].split("-") : new String[]{""};
        return p.length < 2 || q.length < 2 || !p[0].equals(q[0]) || p[1].equals(q[1]);
    }

    /// The three parts of the end of a print, with what they are for one that has none.
    private static String[] dates(String[] print) {
        String[] d = print.length > 3 ? print[3].split(":", -1) : new String[0];
        return d.length > 2 ? d : new String[]{"", print[1], ""};
    }

    private static boolean isSameDates(String a, String b) {
        String[] of = a.split(",");
        String[] in = b.split(",");
        boolean same = of.length == in.length;
        for (int i = 0; same && i < of.length; i++) {
            same = of[i].equals(in[i]) || ClockText.isPrinted(of[i], in[i]);
        }
        return same;
    }

    final String kind;
    /// The component's key (`Node.key`) on the side that does not move between runs: at the
    /// base, unless it is only there now. A label worded once more is still the same change. The
    /// words of one that is only there now are left out when they are others in every run.
    final String key;
    /// Its key as it is now, by which a second capture of the current side knows it.
    final String keyNow;
    final String component;
    String cls = "";
    String uiid = "";
    String name = "";
    String state = "";
    /// What the component says, where that is not what changed.
    String text = "";
    String textBefore = "";
    String textAfter = "";
    /// Variant (`phone-light`) to what it shows, in capture order.
    final Map<String, Sighting> sightings = new LinkedHashMap<String, Sighting>();
    /// Every sighting is unstable, or it only follows from a change that is.
    boolean unstable;
    /// The change this one only follows from: the button that grew and pushed it down.
    String follows;
    /// The identities this same change has in other sizes and modes; see `ScreenDiff.isOtherMode`.
    final Set<String> aliases = new HashSet<String>();
    /// A move that put the component on the other side of one it stood beside.
    boolean reordered;
    /// Of `BROKEN`, what was found.
    Film.Problem problem;
    /// Nodes of this pass, for finding what a layout change follows from and what is behind it; not kept.
    Node beforeNode;
    Node afterNode;
    final List<Cause> causes = new ArrayList<Cause>();

    /// @param n the component as it is now, or as it was if it is gone
    Change(String kind, String key, Node n) {
        this(kind, key, n.describe(), n);
    }

    /// A screen that is there on one side only; `root` is its form.
    static Change ofScreen(String kind, Node root) {
        return new Change(kind, SCREEN, "the screen", root);
    }

    /// What is different in a film; `component` is what it says of, in words.
    static Change ofFilm(String kind, String key, String component, Node root) {
        return new Change(kind, "film " + key, component, root);
    }

    boolean isOfFilm() {
        return ANIMATED.equals(kind) || BROKEN.equals(kind);
    }

    boolean isOfScreen() {
        return SCREEN.equals(key);
    }

    private Change(String kind, String key, String component, Node n) {
        this.kind = kind;
        this.key = key;
        this.keyNow = n.key;
        this.component = component;
        this.cls = n.cls;
        this.uiid = n.uiid;
        this.name = n.name;
        this.text = n.text;
        this.state = n.state;
    }

    /// What this change is told apart by across sizes and modes, and across runs.
    String identity() {
        return kind + " " + key;
    }

    /// Whether the change is only a new position or size.
    boolean isGeometry() {
        return MOVED.equals(kind) || RESIZED.equals(kind);
    }

    boolean hasProperty(String... names) {
        for (Sighting s : sightings.values()) {
            for (Value v : s.values) {
                for (String n : names) {
                    if (n.equals(v.property)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /// The first sighting's values: `bg 0a84ff -> 34c759, padding 12,16 -> 8,12`.
    String values() {
        return sightings.isEmpty() ? "" : values(sightings.values().iterator().next());
    }

    static String values(Sighting s) {
        StringBuilder b = new StringBuilder();
        for (Value v : s.values) {
            if (b.length() > 0) {
                b.append(", ");
            }
            if (v.isPlain()) {
                b.append(v.after);
            } else {
                b.append(v.property).append(' ').append(show(v.before)).append(" -> ").append(show(v.after));
            }
        }
        return b.toString();
    }

    private static String show(String s) {
        return s == null || s.length() == 0 ? "none" : Node.shorten(s);
    }
}
