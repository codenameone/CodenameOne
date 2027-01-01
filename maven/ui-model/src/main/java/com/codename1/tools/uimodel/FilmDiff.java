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

    /// The property and the two values that differ, in the order they are to be read.
    private final Map<String, String[]> differ = new LinkedHashMap<String, String[]>();
    /// The frames that look different, with a checksum of what the new one shows there.
    private final Map<Integer, String> frames = new TreeMap<Integer, String>();
    private int compared;

    private FilmDiff() {
    }

    /// @param still whether the screen at rest is the same on both sides, pixel for pixel
    static FilmDiff of(Film before, Film after, Collection<String> ignoring, boolean still) throws IOException {
        FilmDiff d = new FilmDiff();
        if (!before.length().equals(after.length())) {
            d.differ.put("length", new String[]{before.length(), after.length()});
        }
        String was = String.join(", ", before.played);
        String is = String.join(", ", after.played);
        if (!was.equals(is)) {
            d.differ.put("transition", new String[]{was, is});
        }
        d.ways(before, after, ignoring);
        if (still) {
            d.pictures(before, after, ignoring);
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

    private void ways(Film before, Film after, Collection<String> ignoring) throws IOException {
        Map<String, Way> was = ways(before, ignoring);
        Map<String, Way> is = ways(after, ignoring);
        Set<String> started = new TreeSet<String>();
        Set<String> stopped = new TreeSet<String>();
        Set<String> other = new TreeSet<String>();
        for (Map.Entry<String, Way> e : is.entrySet()) {
            Way a = e.getValue();
            Way b = was.get(e.getKey());
            if (b == null) {
                continue;
            }
            int la = a.length();
            int lb = b.length();
            if (la >= SHORT && lb <= 1) {
                started.add(a.name);
            } else if (lb >= SHORT && la <= 1) {
                stopped.add(a.name);
            } else if (la >= SHORT && lb >= SHORT && before.length().equals(after.length())) {
                for (Integer ms : beats(before, after)) {
                    if (Math.abs(a.left(ms.intValue()) / (double) la - b.left(ms.intValue()) / (double) lb) > APART) {
                        other.add(a.name);
                        break;
                    }
                }
            }
        }
        put("moves now", started);
        put("no longer moves", stopped);
        put("moves another way", other);
    }

    private void put(String property, Set<String> names) {
        if (!names.isEmpty()) {
            List<String> some = new ArrayList<String>(names);
            int more = some.size() - 3;
            differ.put(property, new String[]{null, String.join(", ", some.subList(0, Math.min(3, some.size())))
                    + (more > 0 ? " and " + more + " more" : "")});
        }
    }

    private void pictures(Film before, Film after, Collection<String> ignoring) throws IOException {
        Map<String, Boolean> known = new HashMap<String, Boolean>();
        for (Integer ms : beats(before, after)) {
            int b = before.at(ms.intValue());
            int a = after.at(ms.intValue());
            compared++;
            Boolean same = known.get(b + " " + a);
            if (same == null) {
                BufferedImage is = after.image(a);
                PixelDiff d = PixelDiff.compare(before.image(b), is);
                FormModel mb = before.model(b, ignoring);
                FormModel ma = after.model(a, ignoring);
                for (FormModel m : new FormModel[]{mb, ma}) {
                    for (Node n : m == null ? Collections.<Node>emptyList() : m.nodes) {
                        if (n.ignored) {
                            ScreenDiff.clear(d, n.bounds());
                        }
                    }
                }
                // What a flow ignores cannot be found in a picture of a form transition.
                same = Boolean.valueOf(d.fraction() == 0 || !ignoring.isEmpty() && (mb == null || ma == null));
                known.put(b + " " + a, same);
            }
            if (!same.booleanValue()) {
                BufferedImage is = after.image(a);
                frames.put(ms, PixelDiff.checksum(is, new int[]{0, 0, is.getWidth(), is.getHeight()}));
            }
        }
    }

    /// Adds what differs to a sighting. `noise` is the difference between two films of the current code, or
    /// null: what those do not agree on says nothing.
    ///
    /// @return whether there is anything to say
    boolean into(Change.Sighting seen, FilmDiff noise) {
        boolean real = false;
        for (Map.Entry<String, String[]> e : differ.entrySet()) {
            if (noise == null || !noise.differ.containsKey(e.getKey())) {
                add(seen, e.getKey(), e.getValue());
                real = true;
            }
        }
        Map<Integer, String> left = new TreeMap<Integer, String>(frames);
        if (noise != null) {
            left.keySet().removeAll(noise.frames.keySet());
        }
        if (!left.isEmpty()) {
            // Of a longer one every frame is another, which its length says.
            if (!real) {
                String what = left.size() + " of " + compared + " frames look different, from " + left.keySet()
                        .iterator().next() + " ms";
                seen.values.add(Change.Value.painted(what, "frames"));
            }
            real = true;
            // Without the frames that are another every time, a verdict would say nothing of the others.
            seen.checksum = Hash.of(left.toString(), 12);
            seen.steadyChecksum = seen.checksum;
        }
        if (!real && !(differ.isEmpty() && frames.isEmpty())) {
            seen.unstable = true;
            for (Map.Entry<String, String[]> e : differ.entrySet()) {
                add(seen, e.getKey(), e.getValue());
            }
            if (differ.isEmpty()) {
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
