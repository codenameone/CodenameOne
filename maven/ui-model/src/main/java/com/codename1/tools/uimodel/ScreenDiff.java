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
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import javax.imageio.ImageIO;

/// Everything known about one screen: how the two sides differ, in every captured variant.
final class ScreenDiff {
    static final String CHANGED = "changed";
    static final String ADDED = "added";
    static final String REMOVED = "removed";
    static final String UNCHANGED = "unchanged";
    /// Differs only where two captures of the same code differ too, or by the time of day.
    static final String UNSTABLE = "unstable";
    /// One side was captured and the other failed, or neither was tried, so nothing can be said.
    static final String UNCOMPARED = "uncompared";
    /// Neither side can be captured without a flow: a gap in coverage, not a difference.
    static final String UNCOVERED = "uncovered";

    /// A size and mode of the screen, with the pictures of it.
    static final class Shot {
        File before;
        File after;
        File diff;
        double fraction;
        Film filmBefore;
        Film filmAfter;
        /// Both films in one picture.
        File sheet;
        /// The problems of `filmAfter` that were there before.
        final Set<String> known = new LinkedHashSet<String>();
        /// What the comparison of the films cannot say.
        String filmNote = "";
    }

    final String name;
    /// What this is from one run to the next: a form is its class, on the side of the base when it is
    /// there. The name is the simple name only while no other form has it.
    String key;
    String cls = "";
    /// Only a flow can show it, on one side at least.
    boolean needsFlow;
    String source = "";
    String origin = "";
    String state = UNCHANGED;
    String reason = "";
    final Map<String, Shot> shots = new LinkedHashMap<String, Shot>();
    final List<Change> changes = new ArrayList<Change>();
    /// Sizes and modes that were asked for and could not be compared.
    final List<String> gaps = new ArrayList<String>();
    /// What was not looked at because a flow says so.
    private final Set<String> leftOut = new TreeSet<String>();
    /// What could have changed there, as `FormDiff.unseen` has it.
    final Set<String> unseen = new LinkedHashSet<String>();

    ScreenDiff(String name) {
        this.name = name;
        key = name;
    }

    /// Whether the change did something to this screen that is not noise.
    boolean isDifferent() {
        return CHANGED.equals(state) || ADDED.equals(state) || REMOVED.equals(state);
    }

    /// Whether `expected`, as a person writes it, means this screen: its name, its form
    /// class, or the shot of a flow without the flow's name.
    boolean isCalled(String expected) {
        String e = expected.trim();
        return name.equals(e) || cls.equals(e) || cls.endsWith("." + e) || name.endsWith("." + e)
                || "_start".equals(name) && "start".equals(e);
    }

    /// Compares one screen. `again` is a second capture of the current side, or null; a side
    /// that does not know the screen has null for its name there.
    static ScreenDiff compare(String name, String nameBefore, String nameAfter, Capture before, Capture after,
            Capture again, File diffDir) throws IOException {
        ScreenDiff d = new ScreenDiff(name);
        Capture.Screen b = nameBefore == null ? null : before.screens.get(nameBefore);
        Capture.Screen a = nameAfter == null ? null : after.screens.get(nameAfter);
        Capture.Screen known = a == null ? b : a;
        d.source = known.source;
        d.origin = known.origin;
        if ("form".equals(d.source)) {
            d.key = b == null ? a.origin : b.origin;
        }
        d.needsFlow = a != null && a.needsFlow() || b != null && b.needsFlow();
        // Asked for by its class, which this revision does not have yet, or not any more.
        b = b != null && b.isAbsent() ? null : b;
        a = a != null && a.isAbsent() ? null : a;
        if (a == null && b == null) {
            d.state = UNCOMPARED;
            d.reason = "there is no class " + d.origin + " on either side";
            return d;
        }
        List<String> inBefore = b == null ? Collections.<String>emptyList() : before.captured(nameBefore);
        List<String> inAfter = a == null ? Collections.<String>emptyList() : after.captured(nameAfter);
        if (inBefore.isEmpty() && inAfter.isEmpty()) {
            Capture.Screen why = a == null ? b : a;
            d.reason = Capture.OK.equals(why.state) ? "there is a picture and no component model beside it" : why.state;
            if (b == null && "form".equals(a.source) && !a.needsFlow() && !a.isLost()) {
                d.addedAndFails(after, a);
            } else {
                d.state = isGap(a, b) ? UNCOVERED : UNCOMPARED;
            }
            return d;
        }
        if (inBefore.isEmpty() || inAfter.isEmpty()) {
            boolean gone = inAfter.isEmpty();
            d.oneSided(gone ? before : after, gone, gone ? nameBefore : nameAfter, again, a, b);
            d.sayLeftOut();
            return d;
        }
        for (String variant : inAfter) {
            if (inBefore.contains(variant)) {
                d.variant(variant, before, nameBefore, after, nameAfter, again, diffDir);
            }
        }
        d.settle();
        d.gaps(before, nameBefore, inBefore, after, nameAfter, inAfter);
        d.sayLeftOut();
        return d;
    }

    /// Says what a change to would not be seen here.
    private void sayLeftOut() {
        if (!leftOut.isEmpty()) {
            reason = (reason.length() == 0 ? "" : reason + "; ") + "ignored in a flow and not compared: "
                    + String.join(", ", leftOut);
        }
    }

    /// Whether a screen with no picture on either side is a gap in what the captures reach, and
    /// not something this comparison should have seen: only a flow gets there, or it fails the
    /// same way with the change as without it.
    private static boolean isGap(Capture.Screen a, Capture.Screen b) {
        for (Capture.Screen s : new Capture.Screen[]{a, b}) {
            // A flow is written to be reached, so one that is not is a failure to look at. So is
            // a screen the capture did not get to, about which nothing at all is known.
            if (s != null && ("flow".equals(s.source) || s.isLost() || Capture.OK.equals(s.state))) {
                return false;
            }
        }
        if (b == null) {
            return a.needsFlow();
        }
        return a == null || a.needsFlow() || a.failure().equals(b.failure()) || a.isStuck() && b.isStuck();
    }

    /// A form that is new and cannot be shown has nothing to be compared with, and is all the
    /// same what the change did: it is listed as added, with what it failed on to decide about.
    private void addedAndFails(Capture after, Capture.Screen a) {
        Node form = new Node();
        form.cls = a.origin;
        cls = a.origin;
        reason = "it cannot be shown: " + a.state;
        state = ADDED;
        Change c = Change.ofScreen(Change.ADDED, form);
        for (String variant : after.variants) {
            Change.Sighting seen = new Change.Sighting();
            seen.checksum = Hash.shortHash(a.failure());
            c.sightings.put(variant, seen);
        }
        changes.add(c);
    }

    private void oneSided(Capture side, boolean onlyBefore, String nameThere, Capture again, Capture.Screen a,
            Capture.Screen b) throws IOException {
        Change whole = null;
        for (String variant : side.captured(nameThere)) {
            Shot s = new Shot();
            s.fraction = 1;
            if (onlyBefore) {
                s.before = side.picture(nameThere, variant);
            } else {
                s.after = side.picture(nameThere, variant);
            }
            shots.put(variant, s);
            FormModel m = side.model(nameThere, variant);
            leftOut.addAll(m.leftOut);
            cls = m.root.cls;
            if (whole == null) {
                whole = Change.ofScreen(onlyBefore ? Change.REMOVED : Change.ADDED, m.root);
            }
            BufferedImage picture = side.image(nameThere, variant);
            Noise noise = onlyBefore ? Noise.none() : Noise.of(m, picture, again, nameThere, variant);
            Change.Sighting seen = new Change.Sighting();
            seen.checksum = Unsteady.everything(m.root, picture);
            Unsteady unsteady = new Unsteady(m, noise);
            seen.steadyChecksum = unsteady.content(m.root, picture);
            seen.moment = unsteady.moment();
            whole.sightings.put(variant, seen);
            if (onlyBefore) {
                s.filmBefore = side.film(nameThere, variant);
            } else {
                s.filmAfter = side.film(nameThere, variant);
                broken(s, variant, m.root);
            }
        }
        if (onlyBefore) {
            state = a == null ? REMOVED : UNCOMPARED;
            reason = a == null ? "" : "captured before, not now: " + a.state;
        } else if (b == null) {
            state = ADDED;
        } else if (b.isLost() || b.isStuck()) {
            state = UNCOMPARED;
            reason = "captured now, not at the base: " + b.state;
        } else {
            // A flow written with the change usually cannot get through the code before it, and a
            // form that crashed there is seen for the first time.
            state = ADDED;
            reason = "flow".equals(b.source) ? "the flow does not reach it at the base: " + b.state
                    : "it cannot be shown at the base: " + b.state;
        }
        if (whole != null && isDifferent()) {
            changes.add(0, whole);
        }
    }

    private void variant(String variant, Capture before, String nameBefore, Capture after, String nameAfter,
            Capture again, File diffDir) throws IOException {
        FormModel mb = before.model(nameBefore, variant);
        FormModel ma = after.model(nameAfter, variant);
        cls = ma.root.cls;
        BufferedImage ib = before.image(nameBefore, variant);
        BufferedImage ia = after.image(nameAfter, variant);
        Noise noise = Noise.of(ma, ia, again, nameAfter, variant);
        PixelDiff pixels = PixelDiff.compare(ib, ia);
        PixelDiff noisy = noise.pixels == null ? null : pixels.subtract(noise.pixels);
        for (FormModel m : new FormModel[]{mb, ma}) {
            leftOut.addAll(m.leftOut);
            for (Node n : m.nodes) {
                if (n.ignored) {
                    clear(pixels, n.bounds());
                    clear(noisy, n.bounds());
                }
            }
        }
        FormDiff diff = FormDiff.of(mb, ma, variant, noise);
        unseen.addAll(diff.unseen());
        for (Change c : diff.changes) {
            Change.Sighting s = c.sightings.get(variant);
            Node n = c.afterNode;
            if (Change.REMOVED.equals(c.kind)) {
                s.checksum = Unsteady.everything(c.beforeNode, null);
                s.steadyChecksum = diff.unsteadyBefore.content(c.beforeNode, null);
            } else if (Change.ADDED.equals(c.kind)) {
                s.checksum = Unsteady.everything(n, ia) + diff.standing(n, true);
                s.steadyChecksum = diff.unsteadyAfter.content(n, ia) + diff.standing(n, false);
            } else if (n.children.isEmpty() && !Change.MOVED.equals(c.kind)
                    && (c.follows == null || !Shown.isModelled(n))) {
                // Its pixels are accounted for by this change, so they are what was looked at.
                s.checksum = PixelDiff.checksum(ia, n.bounds());
                s.steadyChecksum = diff.unsteadyAfter.pixels(n, n.bounds(), ia);
                s.sized = diff.unsteadyAfter.sized(n, ia);
            }
        }
        painted(diff, pixels, noisy, noise, ib, ia, variant);
        Shot s = new Shot();
        s.before = before.picture(nameBefore, variant);
        s.after = after.picture(nameAfter, variant);
        s.fraction = pixels.fraction();
        if (s.fraction > 0) {
            File out = new File(diffDir, name + "." + variant + ".diff.png");
            if (!diffDir.isDirectory() && !diffDir.mkdirs() && !diffDir.isDirectory()) {
                throw new IOException("cannot create " + diffDir);
            }
            ImageIO.write(pixels.picture(ia), "png", out);
            s.diff = out;
        }
        shots.put(variant, s);
        s.filmBefore = before.film(nameBefore, variant);
        s.filmAfter = after.film(nameAfter, variant);
        broken(s, variant, ma.root);
        filmed(s, variant, ma, again == null ? null : again.film(nameAfter, variant),
                diff.changes.isEmpty() && s.fraction == 0, diffDir);
        String moment = diff.unsteadyBefore.moment() + "/" + diff.unsteadyAfter.moment();
        for (Change c : diff.changes) {
            c.sightings.get(variant).moment = moment;
            c.sightings.get(variant).place = place(c.beforeNode) + "/" + place(c.afterNode);
            merge(c, variant);
        }
    }

    /// Adds what is wrong with the animation now. What was wrong at the base too is only noted.
    private void broken(Shot s, String variant, Node root) {
        if (s.filmAfter == null) {
            return;
        }
        if (s.filmBefore != null) {
            s.known.addAll(s.filmAfter.known(s.filmBefore));
        }
        boolean blind = s.filmBefore != null && !s.filmBefore.trace;
        for (Film.Problem p : s.filmAfter.problems) {
            if (p.isHint() || s.known.contains(p.key())) {
                continue;
            }
            if (blind && p.needsTrace()) {
                s.filmNote = "the base has a release that cannot tell who laid something out, so whether this was wrong "
                        + "there too is not known";
            }
            Change c = Change.ofFilm(Change.BROKEN, p.key(), p.component, root);
            c.problem = p;
            Change.Sighting seen = new Change.Sighting();
            String what = p.what + ", at " + p.ms + " ms";
            seen.values.add(Change.Value.painted(what, p.what));
            c.sightings.put(variant, seen);
            merge(c, variant);
        }
    }

    private void filmed(Shot s, String variant, FormModel now, Film again, boolean still, File diffDir)
            throws IOException {
        if (s.filmBefore == null && s.filmAfter != null) {
            // A release that stops no clock is not filmed: it would be another film on every run.
            s.filmNote = "the base was not filmed: its release has no animation clock, or the film failed there. How "
                    + "things moved, and whether what is broken was broken there too, is not known";
        } else if (s.filmBefore != null && s.filmAfter == null) {
            s.filmNote = "only the base was filmed, so how things move now was not compared";
        }
        if (s.filmBefore == null || s.filmAfter == null) {
            return;
        }
        FilmDiff d = FilmDiff.of(s.filmBefore, s.filmAfter, now.ignoring, still);
        FilmDiff noise = again == null ? null : FilmDiff.of(s.filmAfter, again, now.ignoring, true);
        Change.Sighting seen = new Change.Sighting();
        if (!still) {
            s.filmNote += (s.filmNote.length() == 0 ? "" : "; ") + "the screen it ends on is different too, so only how "
                    + "things move was compared and not each frame";
        }
        if (!d.into(seen, noise)) {
            return;
        }
        Change c = Change.ofFilm(Change.ANIMATED, "motion", "the animation", now.root);
        c.sightings.put(variant, seen);
        merge(c, variant);
        if (!diffDir.isDirectory() && !diffDir.mkdirs() && !diffDir.isDirectory()) {
            throw new IOException("cannot create " + diffDir);
        }
        s.sheet = new File(diffDir, name + "." + variant + ".film.diff.png");
        FilmDiff.sheet(s.filmBefore, s.filmAfter, s.sheet);
    }

    /// Where a component is in its tree, by position alone.
    private static String place(Node n) {
        return n == null ? "" : n.parent == null ? "0" : place(n.parent) + "." + n.parent.children.indexOf(n);
    }

    /// Notes the sizes and modes only one side has a picture in. What they show is not known, so
    /// the screen cannot be called unchanged. One that neither side has is a gap in what is
    /// covered, as long as both fail the same way.
    private void gaps(Capture before, String nameBefore, List<String> inBefore, Capture after, String nameAfter,
            List<String> inAfter) throws IOException {
        List<String> neither = new ArrayList<String>();
        String why = "";
        // A size only one of the captures was made in is one the other knows nothing about.
        Set<String> variants = new LinkedHashSet<String>(after.variants);
        variants.addAll(before.variants);
        for (String variant : variants) {
            if (!(inBefore.contains(variant) && inAfter.contains(variant))) {
                Capture.Screen was = before.in(variant, nameBefore);
                Capture.Screen is = after.in(variant, nameAfter);
                if (inBefore.contains(variant) || inAfter.contains(variant) || !isGap(is, was)) {
                    gaps.add(variant);
                } else {
                    neither.add(variant);
                }
                String at = Capture.OK.equals(is.state) ? "at the base: " + was.state : is.state;
                why = why.length() == 0 ? at : why;
            }
        }
        if (shots.isEmpty()) {
            state = UNCOMPARED;
            reason = "the two captures have no size or mode in common: " + String.join(", ", inBefore) + " and "
                    + String.join(", ", inAfter);
        } else if (!gaps.isEmpty()) {
            state = CHANGED.equals(state) ? CHANGED : UNCOMPARED;
            reason = "not compared in " + String.join(", ", gaps) + ": " + why;
        } else if (!neither.isEmpty()) {
            reason = "neither side can be captured in " + String.join(", ", neither) + ": " + why;
        }
    }

    /// Whether `c` is the change `have` is, on a screen that gives its dark components styles of
    /// their own: `Field` in light mode and `FieldDark` in dark. The style is part of what a
    /// component and all that is in it are known by, so the one change was two. They have to be in the same place in the
    /// tree, in one size, and the same has to have become of them; how far one moved can be another
    /// distance in each, as it is in each size. Not a new look: the rule behind that is another one
    /// in each mode.
    private static boolean isOtherMode(Change have, Change c, String variant) {
        int dash = variant.lastIndexOf('-');
        if (dash < 0 || !have.kind.equals(c.kind) || !have.cls.equals(c.cls) || !have.name.equals(c.name)
                || Change.RESTYLED.equals(c.kind) || Change.PAINTED.equals(c.kind)
                || have.sightings.containsKey(variant)) {
            return false;
        }
        Change.Sighting is = c.sightings.get(variant);
        if (have.isOfFilm()) {
            return false;
        }
        for (Map.Entry<String, Change.Sighting> e : have.sightings.entrySet()) {
            if (e.getKey().startsWith(variant.substring(0, dash + 1)) && e.getValue().place.equals(is.place)
                    && e.getValue().unstable == is.unstable
                    && (c.isGeometry() || Change.values(e.getValue()).equals(Change.values(is)))) {
                return true;
            }
        }
        return false;
    }

    private void merge(Change c, String variant) {
        Change have = find(c.identity());
        for (Change other : changes) {
            if (have == null && isOtherMode(other, c, variant)) {
                have = other;
            }
        }
        if (have == null) {
            changes.add(c);
            return;
        }
        boolean noise = true;
        for (Change.Sighting s : have.sightings.values()) {
            noise &= s.unstable;
        }
        if (!c.sightings.get(variant).unstable && (noise || c.follows == null)) {
            have.follows = c.follows;
        }
        have.aliases.add(c.identity());
        have.sightings.put(variant, c.sightings.get(variant));
    }

    /// Adds a change for everything that differs and no component difference accounts for: a
    /// background picture, a gradient, a custom `paint`. `noisy` is what two captures of the
    /// current side disagree on, or null; it is listed as well, marked as such.
    private static void painted(FormDiff diff, PixelDiff pixels, PixelDiff noisy, Noise noise, BufferedImage was,
            BufferedImage picture, String variant) {
        PixelDiff left = pixels.copy();
        Set<Node> said = identitySet();
        for (Change c : diff.changes) {
            // A parent's new padding says nothing about a picture inside it that changed.
            Node n = c.afterNode == null ? c.beforeNode : c.afterNode;
            if (n.children.isEmpty() || isPainting(c)) {
                Change.Sighting s = c.sightings.get(variant);
                for (int[] box : new int[][]{s.before, s.after}) {
                    clear(left, box);
                    clear(noisy, box);
                }
            }
            if (!c.isGeometry() && (n.children.isEmpty() || isPainting(c))) {
                said.add(c.afterNode);
            }
        }
        Map<Node, Change> painted = new LinkedHashMap<Node, Change>();
        Set<Node> unsteady = identitySet();
        repainted(painted, unsteady, said, diff, noise, was, picture, variant);
        for (Change c : painted.values()) {
            clear(left, c.sightings.get(variant).after);
            clear(noisy, c.sightings.get(variant).after);
        }
        for (Node n : diff.after.nodes) {
            for (int[] bar : Shown.bars(diff, n)) {
                clear(left, bar);
                clear(noisy, bar);
            }
        }
        // What is left could not be told apart from what is around it, or is of a component that
        // has a change already. The one in the middle of it is the best guess there is.
        areas(left, painted, painted.keySet(), diff, picture, variant);
        if (noisy != null) {
            Set<Node> before = identitySet();
            before.addAll(painted.keySet());
            areas(noisy, painted, before, diff, picture, variant);
            for (Node n : painted.keySet()) {
                if (!before.contains(n)) {
                    unsteady.add(n);
                }
            }
        }
        for (Map.Entry<Node, Change> e : painted.entrySet()) {
            e.getValue().sightings.get(variant).unstable = unsteady.contains(e.getKey());
            diff.changes.add(e.getValue());
        }
    }

    /// Whether `c` accounts for what the background of its component looks like now.
    private static boolean isPainting(Change c) {
        return !Change.RESTYLED.equals(c.kind) || c.hasProperty("bg", "bg-image", "border", "opacity", "uiid");
    }

    /// Adds every area in `pixels` to the component in its middle, unless that is in `known`.
    private static void areas(PixelDiff pixels, Map<Node, Change> painted, Set<Node> known, FormDiff diff,
            BufferedImage picture, String variant) {
        Set<Node> skip = identitySet();
        skip.addAll(known);
        for (int[] box : pixels.boxes()) {
            Node n = diff.after.at(box[0] + box[2] / 2, box[1] + box[3] / 2);
            if (!n.ignored && !skip.contains(n)) {
                paint(painted, n, diff, box, picture, variant);
            }
        }
    }

    /// Compares what each component shows by itself, wherever it went: the areas of a row that
    /// pushed everything down are left out of the picture as a whole. A container comes after
    /// all it holds, which may be what painted.
    private static void repainted(Map<Node, Change> painted, Set<Node> unsteady, Set<Node> said, FormDiff diff,
            Noise noise, BufferedImage was, BufferedImage picture, String variant) {
        Set<Node> drawn = identitySet();
        Set<Node> swaying = identitySet();
        for (Change c : diff.changes) {
            if (Change.RESIZED.equals(c.kind) && c.sightings.get(variant).unstable) {
                swaying.add(c.afterNode);
            }
        }
        for (int i = diff.after.nodes.size() - 1; i >= 0; i--) {
            Node n = diff.after.nodes.get(i);
            Node b = diff.was(n);
            if (b == null || n.ignored || n.cls.length() == 0 || said.contains(n) || n.isInvisible()) {
                continue;
            }
            if (b.w != n.w || b.h != n.h) {
                if (Shown.isAnother(diff, was, picture, n, drawn, swaying.contains(n))) {
                    drawn.add(n);
                    drawn.add(b);
                    paint(painted, n, diff, n.bounds(), picture, variant);
                    // In two sizes the pixels cannot be held against each other, only looked at.
                    List<Change.Value> values = painted.get(n).sightings.get(variant).values;
                    values.clear();
                    String what = "another picture in another size";
                    String steady = diff.unsteadyAfter.area(n, n.bounds());
                    values.add(Change.Value.painted(what, steady));
                    if (noise.isAllOf(n)) {
                        unsteady.add(n);
                    }
                }
                continue;
            }
            Rectangle box = Shown.difference(diff, was, picture, n, drawn, noise.in(n));
            if (box == null && noise.in(n) != null) {
                box = Shown.difference(diff, was, picture, n, drawn, null);
                if (box != null) {
                    unsteady.add(n);
                }
            }
            if (box != null) {
                drawn.add(n);
                drawn.add(b);
                paint(painted, n, diff, new int[]{n.x + box.x, n.y + box.y, box.width, box.height}, picture, variant);
            }
        }
        // A label without a background shows what the panel under it paints.
        for (Node n : new ArrayList<Node>(painted.keySet())) {
            for (Node p = n.parent; p != null; p = p.parent) {
                if (Shown.isModelled(n) && !n.isSolid() && painted.containsKey(p)
                        && (unsteady.contains(n) || !unsteady.contains(p))) {
                    Change.Sighting panel = painted.get(p).sightings.get(variant);
                    panel.after = union(panel.after, painted.remove(n).sightings.get(variant).after);
                    panel.before = panel.after;
                    break;
                }
            }
        }
    }

    private static Set<Node> identitySet() {
        return Collections.newSetFromMap(new IdentityHashMap<Node, Boolean>());
    }

    private static void paint(Map<Node, Change> painted, Node n, FormDiff diff, int[] box, BufferedImage picture,
            String variant) {
        Change c = painted.get(n);
        if (c == null) {
            Node b = diff.was(n);
            c = new Change(Change.PAINTED, b == null ? n.key : b.key, n);
            c.sightings.put(variant, new Change.Sighting());
            painted.put(n, c);
        }
        Change.Sighting s = c.sightings.get(variant);
        s.before = s.before == null ? box : union(s.before, box);
        s.after = s.before;
        String area = "area " + box[2] + "x" + box[3] + " at " + (box[0] - n.x) + "," + (box[1] - n.y);
        String steady = diff.unsteadyAfter.area(n, box);
        s.values.add(Change.Value.painted(area, steady));
        s.checksum += PixelDiff.checksum(picture, box);
        s.steadyChecksum += diff.unsteadyAfter.pixels(n, box, picture);
        s.sized = diff.unsteadyAfter.sized(n, picture);
    }

    static void clear(PixelDiff pixels, int[] box) {
        if (pixels != null && box != null) {
            // Smoothed edges reach a pixel or two outside a component.
            pixels.clear(box[0] - 2, box[1] - 2, box[2] + 4, box[3] + 4);
        }
    }

    private static int[] union(int[] a, int[] b) {
        int x = Math.min(a[0], b[0]);
        int y = Math.min(a[1], b[1]);
        return new int[]{x, y, Math.max(a[0] + a[2], b[0] + b[2]) - x, Math.max(a[1] + a[3], b[1] + b[3]) - y};
    }

    /// Marks what is noise and decides the screen's state.
    private void settle() {
        for (Change c : changes) {
            c.unstable = true;
            for (Change.Sighting s : c.sightings.values()) {
                c.unstable &= s.unstable;
            }
        }
        boolean real = false;
        for (Change c : changes) {
            real |= !c.unstable;
        }
        state = real ? CHANGED : changes.isEmpty() ? UNCHANGED : UNSTABLE;
    }

    /// The components are of no use once the causes are known, and every screen has a tree of them.
    void letGo() {
        for (Change c : changes) {
            c.beforeNode = null;
            c.afterNode = null;
        }
    }

    Change find(String identity) {
        if (identity != null) {
            for (Change c : changes) {
                if (c.identity().equals(identity) || c.aliases.contains(identity)) {
                    return c;
                }
            }
        }
        return null;
    }
}
