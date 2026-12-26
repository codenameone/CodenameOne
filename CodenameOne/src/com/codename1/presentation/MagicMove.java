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
package com.codename1.presentation;

import com.codename1.wordprocessing.Picture;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/// The in-between slides of a Magic Move (PowerPoint's Morph): the elements the two slides
/// share move, resize, turn and change opacity from the old slide's frame to the new one's;
/// what only the old slide has fades out, and what only the new one has fades in. A text box
/// that is on both slides with other words in it moves as one box while its old words fade
/// into the new ones.
///
/// Keynote's transition archive holds no pairing (its descriptors name none); it matches
/// objects when the show plays, by what they are. So does this, in order of certainty, each element taken at most once:
///
/// 1. the same element in every respect but where it is (a shape, a chart, a group);
/// 2. a picture of the same image data;
/// 3. a text box with the same words, or an empty box drawn the same way;
/// 4. a text box filling the same placeholder, or the same kind of box at the same place,
///    whose words changed -- the crossfade.
///
/// The plan is made once per transition (comparing images reads their data) and asked for
/// a frame at each tick.
final class MagicMove {
    // the largest image compared byte for byte; a larger one only matches itself
    private static final int MAX_COMPARED = 32 * 1024 * 1024;

    private final Slide from;
    private final Slide to;
    // pairs of elements, back to front by the new slide's order: from and to, either null
    private final List<SlideElement[]> pairs = new ArrayList<SlideElement[]>();
    // whether a pair's words changed, so both are drawn and crossfade
    private final List<Boolean> crossfade = new ArrayList<Boolean>();

    private MagicMove(Slide from, Slide to) {
        this.from = from;
        this.to = to;
    }

    /// Matches the elements of two slides.
    ///
    /// #### Parameters
    ///
    /// - `from`: the slide being left
    ///
    /// - `to`: the slide arriving
    ///
    /// #### Returns
    ///
    /// the plan
    static MagicMove plan(Slide from, Slide to) {
        MagicMove m = new MagicMove(from, to);
        m.match();
        return m;
    }

    private void match() {
        List<SlideElement> a = from.elements;
        List<SlideElement> b = to.elements;
        SlideElement[] partner = new SlideElement[b.size()];
        boolean[] changed = new boolean[b.size()];
        boolean[] taken = new boolean[a.size()];
        Map<Picture, byte[]> data = new HashMap<Picture, byte[]>();
        for (int tier = 0; tier < 4; tier++) {
            for (int j = 0; j < b.size(); j++) {
                if (partner[j] != null) {
                    continue;
                }
                for (int i = 0; i < a.size(); i++) {
                    if (!taken[i] && matches(tier, a.get(i), b.get(j), data)) {
                        taken[i] = true;
                        partner[j] = a.get(i);
                        changed[j] = tier == 3;
                        break;
                    }
                }
            }
        }
        // what leaves goes underneath, in its own order, so the arriving slide stays on top
        for (int i = 0; i < a.size(); i++) {
            if (!taken[i]) {
                pairs.add(new SlideElement[] {a.get(i), null});
                crossfade.add(Boolean.FALSE);
            }
        }
        for (int j = 0; j < b.size(); j++) {
            pairs.add(new SlideElement[] {partner[j], b.get(j)});
            crossfade.add(Boolean.valueOf(changed[j]));
        }
    }

    private static boolean matches(int tier, SlideElement a, SlideElement b,
            Map<Picture, byte[]> data) {
        if (a.getClass() != b.getClass()) {
            return false;
        }
        if (tier == 0) {
            return placed(a).equals(placed(b));
        }
        if (tier == 1) {
            if (!(a instanceof PictureElement)) {
                return false;
            }
            PictureElement pa = (PictureElement) a;
            PictureElement pb = (PictureElement) b;
            return !pa.isMedia() && !pb.isMedia() && sameImage(pa.picture, pb.picture, data);
        }
        if (!(a instanceof ShapeElement)) {
            return false;
        }
        ShapeElement sa = (ShapeElement) a;
        ShapeElement sb = (ShapeElement) b;
        String ta = sa.plainText().trim();
        String tb = sb.plainText().trim();
        if (tier == 2) {
            // an empty box (a highlight, a band of colour) is the same box drawn the same way,
            // whatever its size: Keynote moves a highlight from one word to the next
            return ta.length() > 0 ? ta.equals(tb) : tb.length() == 0 && sameLook(sa, sb);
        }
        if (sa.text == null || sb.text == null) {
            return false;
        }
        if (sa.placeholder != null) {
            return sa.placeholder.equals(sb.placeholder);
        }
        return sb.placeholder == null && sa.geometry.equals(sb.geometry)
                && Math.abs(sa.x - sb.x) < 1 && Math.abs(sa.y - sb.y) < 1
                && Math.abs(sa.width - sb.width) < 1 && Math.abs(sa.height - sb.height) < 1;
    }

    private static boolean sameLook(ShapeElement a, ShapeElement b) {
        Shadow sa = a.getShadow();
        Shadow sb = b.getShadow();
        return a.geometry.equals(b.geometry) && a.fill.equals(b.fill) && a.line.equals(b.line)
                && (sa == null ? sb == null : sa.equals(sb));
    }

    // an element with its place taken away, so two compare by what they are
    private static SlideElement placed(SlideElement e) {
        return e.withTransform(0, 0, 1, 1, 0, false, false).withId("m").withOpacity(1);
    }

    private static boolean sameImage(Picture a, Picture b, Map<Picture, byte[]> data) {
        if (a.equals(b)) {
            return true;
        }
        if (!a.mimeType.equals(b.mimeType) || a.dataLength() != b.dataLength()
                || a.dataLength() <= 0 || a.dataLength() > MAX_COMPARED) {
            return false;
        }
        return Arrays.equals(bytes(a, data), bytes(b, data));
    }

    private static byte[] bytes(Picture p, Map<Picture, byte[]> data) {
        byte[] d = data.get(p);
        if (d == null) {
            d = p.data();
            data.put(p, d);
        }
        return d;
    }

    /// The slide `progress` of the way through, eased in and out: no background (the caller
    /// paints the two slides' backgrounds) and every element where it is at that moment.
    /// Elements are named after the slide and element they come from, `0:` the old slide's
    /// and `1:` the new one's, so builds' states can be found for them.
    ///
    /// #### Parameters
    ///
    /// - `progress`: from 0, the old slide, to 1, the new one
    ///
    /// #### Returns
    ///
    /// the in-between slide
    Slide frame(float progress) {
        float t = SlideAnimation.ease(progress);
        List<SlideElement> out = new ArrayList<SlideElement>();
        for (int i = 0; i < pairs.size(); i++) {
            SlideElement[] p = pairs.get(i);
            SlideElement a = p[0];
            SlideElement b = p[1];
            if (b == null) {
                out.add(a.withId("0:" + a.id).withOpacity(a.getOpacity() * (1 - t)));
            } else if (a == null) {
                out.add(b.withId("1:" + b.id).withOpacity(b.getOpacity() * t));
            } else if (crossfade.get(i).booleanValue()) {
                out.add(moved(a, a, b, t).withId("0:" + a.id)
                        .withOpacity(a.getOpacity() * (1 - t)));
                out.add(moved(b, a, b, t).withId("1:" + b.id).withOpacity(b.getOpacity() * t));
            } else {
                boolean early = t < 0.5f;
                SlideElement base = early ? a : b;
                String id = early ? "0:" + a.id : "1:" + b.id;
                out.add(moved(base, a, b, t).withId(id)
                        .withOpacity(a.getOpacity() + (b.getOpacity() - a.getOpacity()) * t));
            }
        }
        return new Slide("magic-move", null, Fill.NO_FILL, out, null, null, null, false);
    }

    // e placed between a's frame and b's, t of the way
    private static SlideElement moved(SlideElement e, SlideElement a, SlideElement b, float t) {
        // the short way round
        float turn = (b.rotation - a.rotation) % 360;
        if (turn > 180) {
            turn -= 360;
        } else if (turn < -180) {
            turn += 360;
        }
        float r = a.rotation + turn * t;
        r = r < 0 ? r + 360 : r >= 360 ? r - 360 : r;
        return e.withTransform(lerp(a.x, b.x, t), lerp(a.y, b.y, t), lerp(a.width, b.width, t),
                lerp(a.height, b.height, t), r, e.flipH, e.flipV);
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    /// The build states of the frame's elements, from the two slides' states by element id.
    ///
    /// #### Parameters
    ///
    /// - `fromStates`: the old slide's, or null
    ///
    /// - `toStates`: the new slide's, or null
    ///
    /// #### Returns
    ///
    /// the states keyed by the frame's element ids, or null when neither slide has any
    Map<String, SlideRenderer.ElementState> states(
            Map<String, SlideRenderer.ElementState> fromStates,
            Map<String, SlideRenderer.ElementState> toStates) {
        if (fromStates == null && toStates == null) {
            return null;
        }
        Map<String, SlideRenderer.ElementState> out =
                new HashMap<String, SlideRenderer.ElementState>();
        for (SlideElement[] p : pairs) {
            if (p[0] != null && fromStates != null && fromStates.get(p[0].id) != null) {
                out.put("0:" + p[0].id, fromStates.get(p[0].id));
            }
            if (p[1] != null && toStates != null && toStates.get(p[1].id) != null) {
                out.put("1:" + p[1].id, toStates.get(p[1].id));
            }
        }
        return out;
    }

    /// Whether this plan was made for these two slides.
    boolean isFor(Slide a, Slide b) {
        // the very slides, not equal ones: an edit makes new slides and a new plan
        return from == a && to == b; // NOPMD CompareObjectsWithEquals - identity is the point
    }
}
