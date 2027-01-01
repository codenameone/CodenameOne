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

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import javax.imageio.ImageIO;

/// How two films of one action differ: how long they are, which transition they play, what moves and
/// how. Frames are compared at the same millisecond.
///
/// A screen that looks different at rest looks different in every frame as well, which its other changes
/// say. Only the way things move is compared then: each component's way to where it ends, as a part of
/// that way.
final class FilmDiff {
    /// Shorter ways say nothing of how something moves: whole pixels are too coarse.
    private static final int SHORT = 8;
    /// How far apart two are on their ways before they move differently.
    private static final double APART = 0.12;
    private static final int COLUMNS = 8;
    private static final int COLUMN = 180;
    private static final int CAPTION = 20;

    private static final String STARTED = "moves now";
    private static final String STOPPED = "no longer moves";
    private static final String OTHERWISE = "moves another way";

    /// The property and the two values that differ, in the order they are to be read.
    private final Map<String, String[]> differ = new LinkedHashMap<String, String[]>();
    /// The ways of moving that differ: by property, the keys of the components and what they are called.
    private final Map<String, Map<String, String>> moves = new LinkedHashMap<String, Map<String, String>>();
    /// The frames that look different, with a checksum of what the new one shows there.
    private final Map<Integer, String> frames = new TreeMap<Integer, String>();
    private final Film before;
    private final Film after;
    private final Collection<String> ignoring;
    private int compared;

    private FilmDiff(Film before, Film after, Collection<String> ignoring) {
        this.before = before;
        this.after = after;
        this.ignoring = ignoring;
    }

    /// @param still whether the screen at rest is the same on both sides, pixel for pixel
    static FilmDiff of(Film before, Film after, Collection<String> ignoring, boolean still) throws IOException {
        FilmDiff d = new FilmDiff(before, after, ignoring);
        if (!before.length().equals(after.length())) {
            d.differ.put("length", new String[]{before.length(), after.length()});
        }
        String was = String.join(", ", before.played);
        String is = String.join(", ", after.played);
        if (!was.equals(is)) {
            d.differ.put("transition", new String[]{was, is});
        }
        d.ways();
        if (still) {
            d.pictures();
        }
        return d;
    }

    private static List<Integer> beats(Film before, Film after) {
        List<Integer> out = new ArrayList<Integer>();
        for (int ms = 0; ms < Math.max(before.end, after.end) + Film.BEAT; ms += Film.BEAT) {
            out.add(Integer.valueOf(ms));
        }
        return out;
    }

    /// Where a component is at a frame, relative to what it is in.
    private static final class Way {
        final String name;
        final TreeMap<Integer, int[]> at = new TreeMap<Integer, int[]>();

        Way(String name) {
            this.name = name;
        }

        /// How far it is from where it ends, on the axis it is furthest on.
        int left(int ms) {
            Integer f = at.floorKey(Integer.valueOf(ms));
            int[] is = at.get(f == null ? at.firstKey() : f);
            int[] end = at.lastEntry().getValue();
            int most = 0;
            for (int i = 0; i < is.length; i++) {
                most = Math.max(most, Math.abs(is[i] - end[i]));
            }
            return most;
        }

        int length() {
            int most = 0;
            for (Integer ms : at.keySet()) {
                most = Math.max(most, left(ms.intValue()));
            }
            return most;
        }
    }

    private static Map<String, Way> ways(Film film, Collection<String> ignoring) throws IOException {
        Map<String, Way> out = new LinkedHashMap<String, Way>();
        Set<String> last = new HashSet<String>();
        for (Integer f : film.frames) {
            FormModel m = film.model(f.intValue(), ignoring);
            if (m == null) {
                continue;
            }
            last.clear();
            for (Node n : m.nodes) {
                if (n.parent == null || n.ignored) {
                    continue;
                }
                Way w = out.get(n.key);
                if (w == null) {
                    w = new Way(n.describe());
                    out.put(n.key, w);
                }
                w.at.put(f, new int[]{n.relX(), n.relY(), n.w, n.h});
                last.add(n.key);
            }
        }
        // One that is gone at the end went nowhere that is known.
        out.keySet().retainAll(last);
        return out;
    }

    private void ways() throws IOException {
        Map<String, Way> was = ways(before, ignoring);
        Map<String, Way> is = ways(after, ignoring);
        Map<String, String> started = new TreeMap<String, String>();
        Map<String, String> stopped = new TreeMap<String, String>();
        Map<String, String> other = new TreeMap<String, String>();
        for (Map.Entry<String, Way> e : is.entrySet()) {
            Way a = e.getValue();
            Way b = was.get(e.getKey());
            if (b == null) {
                continue;
            }
            int la = a.length();
            int lb = b.length();
            if (la >= SHORT && lb <= 1) {
                started.put(e.getKey(), a.name);
            } else if (lb >= SHORT && la <= 1) {
                stopped.put(e.getKey(), a.name);
            } else if (la >= SHORT && lb >= SHORT && before.length().equals(after.length())) {
                for (Integer ms : beats(before, after)) {
                    if (Math.abs(a.left(ms.intValue()) / (double) la - b.left(ms.intValue()) / (double) lb) > APART) {
                        other.put(e.getKey(), a.name);
                        break;
                    }
                }
            }
        }
        moves.put(STARTED, started);
        moves.put(STOPPED, stopped);
        moves.put(OTHERWISE, other);
    }

    /// The names of some components, and how many more there are.
    private static String[] some(Collection<String> names) {
        List<String> some = new ArrayList<String>(new TreeSet<String>(names));
        int more = some.size() - 3;
        return new String[]{null, String.join(", ", some.subList(0, Math.min(3, some.size())))
                + (more > 0 ? " and " + more + " more" : "")};
    }

    /// How the pictures at `ms` differ, without what the flow ignores. Null when nobody can tell.
    private PixelDiff at(int ms) throws IOException {
        int b = before.at(ms);
        int a = after.at(ms);
        FormModel mb = before.model(b, ignoring);
        FormModel ma = after.model(a, ignoring);
        if (!ignoring.isEmpty() && (mb == null || ma == null)) {
            // What a flow ignores cannot be found in a picture of a form transition.
            return null;
        }
        PixelDiff d = PixelDiff.compare(before.image(b), after.image(a));
        for (FormModel m : new FormModel[]{mb, ma}) {
            for (Node n : m == null ? Collections.<Node>emptyList() : m.nodes) {
                if (n.ignored) {
                    ScreenDiff.clear(d, n.bounds());
                }
            }
        }
        return d;
    }

    private void pictures() throws IOException {
        Map<String, String> known = new HashMap<String, String>();
        for (Integer ms : beats(before, after)) {
            int a = after.at(ms.intValue());
            String pair = before.at(ms.intValue()) + " " + a;
            compared++;
            if (!known.containsKey(pair)) {
                PixelDiff d = at(ms.intValue());
                known.put(pair, d == null || d.count() == 0 ? null : d.checksum(after.image(a)));
            }
            if (known.get(pair) != null) {
                frames.put(ms, known.get(pair));
            }
        }
    }

    /// The frames that differ past what `noise` has there: only the part of the picture that is another every
    /// time says nothing, and not the frame.
    private Map<Integer, String> without(FilmDiff noise) throws IOException {
        Map<Integer, String> left = new TreeMap<Integer, String>(frames);
        for (Integer ms : noise == null ? Collections.<Integer>emptySet() : noise.frames.keySet()) {
            if (left.containsKey(ms)) {
                PixelDiff d = at(ms.intValue());
                d.subtract(noise.at(ms.intValue()).spread());
                elsewhere(d, noise, ms.intValue());
                if (d.count() == 0) {
                    left.remove(ms);
                } else {
                    left.put(ms, d.checksum(after.image(after.at(ms.intValue()))));
                }
            }
        }
        return left;
    }

    /// Forgets what is elsewhere every time, also where it was before: that it is gone from there says no more.
    private void elsewhere(PixelDiff d, FilmDiff noise, int ms) throws IOException {
        FormModel one = noise.before.model(noise.before.at(ms), ignoring);
        FormModel two = noise.after.model(noise.after.at(ms), ignoring);
        FormModel was = before.model(before.at(ms), ignoring);
        if (one == null || two == null) {
            // Nobody knows what is where in a form transition that looks different every time.
            d.clear(0, 0, d.width, d.height);
            return;
        }
        Map<String, Node> there = new HashMap<String, Node>();
        for (Node n : two.nodes) {
            there.put(n.key, n);
        }
        Set<String> restless = new HashSet<String>();
        for (Node n : one.nodes) {
            Node o = there.get(n.key);
            // What holds others is as large as they make it, and says nothing of each.
            if (n.children.isEmpty() && (o == null || !Arrays.equals(n.bounds(), o.bounds()))) {
                restless.add(n.key);
            }
        }
        for (FormModel m : new FormModel[]{one, two, was}) {
            for (Node n : m == null ? Collections.<Node>emptyList() : m.nodes) {
                if (restless.contains(n.key)) {
                    ScreenDiff.clear(d, n.bounds());
                }
            }
        }
    }

    /// Of two films of the same code: the components of which `property` is not known. One that moves in only
    /// one of them may have begun to move or have stopped, whichever of the two it was. One that moves another
    /// way each time does move, which is news of one that stood still.
    private Set<String> undecided(String property) {
        Set<String> out = new HashSet<String>(moves.get(STARTED).keySet());
        out.addAll(moves.get(STOPPED).keySet());
        if (OTHERWISE.equals(property)) {
            out.addAll(moves.get(OTHERWISE).keySet());
        }
        return out;
    }

    /// Adds what differs to a sighting. `noise` is the difference between two films of the current code, or
    /// null: what those do not agree on says nothing.
    ///
    /// @return whether there is anything to say
    boolean into(Change.Sighting seen, FilmDiff noise) throws IOException {
        boolean real = false;
        for (Map.Entry<String, String[]> e : differ.entrySet()) {
            if (noise == null || !noise.differ.containsKey(e.getKey())) {
                add(seen, e.getKey(), e.getValue());
                real = true;
            }
        }
        boolean moving = false;
        for (Map.Entry<String, Map<String, String>> e : moves.entrySet()) {
            Map<String, String> left = new TreeMap<String, String>(e.getValue());
            moving |= !left.isEmpty();
            if (noise != null) {
                left.keySet().removeAll(noise.undecided(e.getKey()));
            }
            if (!left.isEmpty()) {
                add(seen, e.getKey(), some(left.values()));
                real = true;
            }
        }
        Map<Integer, String> left = without(noise);
        if (!left.isEmpty()) {
            // Of a longer one every frame is another, which its length says.
            if (!real) {
                String what = left.size() + " of " + compared + " frames look different, from " + left.keySet()
                        .iterator().next() + " ms";
                seen.values.add(Change.Value.painted(what, "frames"));
            }
            real = true;
            // Without what is another every time, a verdict would say nothing of the rest.
            seen.checksum = Hash.of(left.toString(), 12);
            seen.steadyChecksum = seen.checksum;
        }
        if (!real && !(differ.isEmpty() && !moving && frames.isEmpty())) {
            seen.unstable = true;
            for (Map.Entry<String, String[]> e : differ.entrySet()) {
                add(seen, e.getKey(), e.getValue());
            }
            for (Map.Entry<String, Map<String, String>> e : moves.entrySet()) {
                if (!e.getValue().isEmpty()) {
                    add(seen, e.getKey(), some(e.getValue().values()));
                }
            }
            if (differ.isEmpty() && !moving) {
                seen.values.add(Change.Value.painted("frames look different every time", "frames"));
            }
            return true;
        }
        return real;
    }

    private static void add(Change.Sighting seen, String property, String[] v) {
        seen.values.add(v[0] == null ? Change.Value.painted(property + ": " + v[1], property + ": " + v[1])
                : new Change.Value(property, v[0], v[1]));
    }

    /// One picture of both films, the one before above the one now, at the same times.
    static void sheet(Film before, Film after, File out) throws IOException {
        Film any = after == null ? before : after;
        int end = Math.max(before == null ? 0 : before.end, after == null ? 0 : after.end);
        TreeSet<Integer> times = new TreeSet<Integer>();
        for (int i = 0; i < COLUMNS; i++) {
            times.add(Integer.valueOf(end * i / (COLUMNS - 1)));
        }
        BufferedImage first = any.image(any.frames.first().intValue());
        int h = Math.max(1, first.getHeight() * COLUMN / first.getWidth());
        int rows = before == null || after == null ? 1 : 2;
        BufferedImage img = new BufferedImage(times.size() * (COLUMN + 4), rows * (h + CAPTION),
                BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
            int y = 0;
            for (Film f : new Film[]{before, after}) {
                if (f == null) {
                    continue;
                }
                int x = 0;
                for (Integer ms : times) {
                    g.setColor(Color.WHITE);
                    g.drawString((f.equals(before) ? "before " : "after ") + ms + " ms", x + 4, y + 14);
                    g.drawImage(f.image(f.at(ms.intValue())), x, y + CAPTION, COLUMN, h, null);
                    x += COLUMN + 4;
                }
                y += h + CAPTION;
            }
        } finally {
            g.dispose();
        }
        ImageIO.write(img, "png", out);
    }
}
