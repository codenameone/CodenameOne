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

/// How a slide comes on screen in a slide show, and when the show moves on from it.
public final class Transition {
    /// The slide simply replaces the previous one.
    public static final String NONE = "none";

    /// The slide fades in over the previous one.
    public static final String FADE = "fade";

    /// The slide pushes the previous one off screen.
    public static final String PUSH = "push";

    /// The slide slides in over the previous one.
    public static final String COVER = "cover";

    /// The previous slide slides off, uncovering this one.
    public static final String UNCOVER = "uncover";

    /// The slide is revealed by an edge sweeping across.
    public static final String WIPE = "wipe";

    /// The slide grows from the centre.
    public static final String ZOOM = "zoom";

    /// Keynote's Magic Move, PowerPoint's Morph: what the two slides have in common moves,
    /// turns and fades from where it is on the old slide to where it is on the new one, while
    /// the rest fades out and in. See [SlideAnimation#paintTransition].
    public static final String MAGIC_MOVE = "magic-move";

    /// PowerPoint's dissolve: the new slide appears in scattered small squares.
    public static final String DISSOLVE = "dissolve";

    /// The slides are two faces of a cube that turns.
    public static final String CUBE = "cube";

    /// The slide flips over like a card, the new slide on its back.
    public static final String FLIP = "flip";

    /// The old slide curls away like a page, showing the new one.
    public static final String PAGE_FLIP = "page-flip";

    /// The old slide opens like two doors while the new one comes forward.
    public static final String DOORWAY = "doorway";

    /// The slides trade places, one passing behind the other.
    public static final String SWAP = "swap";

    /// The new slide swings in on a hinge at its edge.
    public static final String SWING = "swing";

    /// The old slide twists away in strips, showing the new one.
    public static final String TWIST = "twist";

    /// The old slide grows and fades while the new one settles in.
    public static final String SCALE = "scale";

    /// The new slide opens out of the centre.
    public static final String IRIS = "iris";

    /// The slides hang from a line that pulls them across.
    public static final String CLOTHESLINE = "clothesline";

    /// The old slide breaks into pieces that blow away.
    public static final String CONFETTI = "confetti";

    /// The new slide drops onto the old one and bounces.
    public static final String DROP = "drop";

    /// The old slide shrinks away tile by tile.
    public static final String GRID = "grid";

    /// The old slide fades out in scattered pieces.
    public static final String SHIMMER = "shimmer";

    /// The new slide appears in scattered pieces.
    public static final String SPARKLE = "sparkle";

    /// Tiles flip over one column after another.
    public static final String MOSAIC = "mosaic";

    /// The new slide pushes the old one away, with a lag between them.
    public static final String OBJECT_PUSH = "object-push";

    /// The new slide zooms in from in front of the screen.
    public static final String OBJECT_ZOOM = "object-zoom";

    /// The new slide turns in on a cube, the old one shrinking back.
    public static final String OBJECT_CUBE = "object-cube";

    /// From the left.
    public static final String FROM_LEFT = "left";

    /// From the right.
    public static final String FROM_RIGHT = "right";

    /// From the top.
    public static final String FROM_TOP = "up";

    /// From the bottom.
    public static final String FROM_BOTTOM = "down";

    /// No transition, advanced by a click.
    // set by the PPTX reader on the transition it read, the markup exactly as written, before anyone
    // else holds it. A change makes a copy without it.
    String source;

    public static final Transition DEFAULT = new Transition(NONE, 0, FROM_RIGHT, true, -1);

    /// The effect, one of the effect constants.
    public final String type;

    /// The duration in milliseconds.
    public final int duration;

    /// The direction the new slide comes from, one of the `FROM_` constants.
    public final String direction;

    /// True when a click, tap or key moves to the next slide.
    public final boolean advanceOnClick;

    /// Milliseconds after which the show moves on by itself, or -1 for never.
    public final int advanceAfter;

    /// A transition.
    ///
    /// #### Parameters
    ///
    /// - `type`: the effect
    ///
    /// - `duration`: milliseconds
    ///
    /// - `direction`: a `FROM_` constant
    ///
    /// - `advanceOnClick`: whether a click advances
    ///
    /// - `advanceAfter`: milliseconds before advancing by itself, or -1
    public Transition(String type, int duration, String direction, boolean advanceOnClick,
            int advanceAfter) {
        this.type = known(type) ? type : NONE;
        this.duration = Math.max(0, Math.min(60000, duration));
        this.direction = FROM_LEFT.equals(direction) || FROM_TOP.equals(direction)
                || FROM_BOTTOM.equals(direction) ? direction : FROM_RIGHT;
        this.advanceOnClick = advanceOnClick;
        this.advanceAfter = advanceAfter < 0 ? -1 : advanceAfter;
    }

    /// Every effect, in the order an inspector lists them.
    public static String[] types() {
        return new String[] {NONE, DISSOLVE, FADE, PUSH, COVER, UNCOVER, WIPE, ZOOM, MAGIC_MOVE, CUBE, FLIP, PAGE_FLIP, DOORWAY, SWAP, SWING, TWIST, SCALE, IRIS, CLOTHESLINE, CONFETTI, DROP, GRID, SHIMMER, SPARKLE, MOSAIC, OBJECT_PUSH, OBJECT_ZOOM, OBJECT_CUBE};
    }

    /// The Keynote name of each of [#types()], in the same order.
    public static String[] names() {
        return new String[] {"None", "Pixel Dissolve", "Dissolve", "Push", "Move In", "Reveal", "Wipe", "Zoom", "Magic Move", "Cube", "Flip", "Page Flip", "Doorway", "Swap", "Swing", "Twist", "Scale", "Iris", "Clothesline", "Confetti", "Drop", "Grid", "Shimmer", "Sparkle", "Mosaic", "Object Push", "Object Zoom", "Object Cube"};
    }

    /// True when the effect takes a direction.
    ///
    /// #### Parameters
    ///
    /// - `type`: an effect
    ///
    /// #### Returns
    ///
    /// whether [#direction] changes it
    public static boolean isDirectional(String type) {
        return !(NONE.equals(type) || FADE.equals(type) || DISSOLVE.equals(type) || ZOOM.equals(type)
                || MAGIC_MOVE.equals(type) || SCALE.equals(type) || IRIS.equals(type)
                || CONFETTI.equals(type) || GRID.equals(type) || SHIMMER.equals(type)
                || SPARKLE.equals(type) || DOORWAY.equals(type) || OBJECT_ZOOM.equals(type)
                || DROP.equals(type));
    }

    static boolean known(String type) {
        if (type == null) {
            return false;
        }
        for (String t : types()) {
            if (t.equals(type)) {
                return true;
            }
        }
        return false;
    }

    /// How each effect beyond PowerPoint's original set is written to PPTX: the effect, the
    /// namespace prefix of its element (`p`, `p14` or `p15`), the element and, for `p15`'s
    /// preset transition, its `prst`. Where PowerPoint has no exact equal the nearest of its
    /// own is used; reading maps the same element back, so a deck round trips.
    static final String[][] PPTX_KINDS = {
        {DISSOLVE, "p", "dissolve", null},
        {CUBE, "p14", "prism", null},
        {FLIP, "p14", "flip", null},
        {PAGE_FLIP, "p15", "prstTrans", "pageCurlSingle"},
        {DOORWAY, "p14", "doors", null},
        {SWAP, "p14", "switch", null},
        {SWING, "p14", "window", null},
        {TWIST, "p14", "vortex", null},
        {SCALE, "p14", "warp", null},
        {IRIS, "p", "circle", null},
        {CLOTHESLINE, "p14", "conveyor", null},
        {CONFETTI, "p14", "shred", null},
        {DROP, "p15", "prstTrans", "fallOver"},
        {GRID, "p", "checker", null},
        {SHIMMER, "p14", "glitter", null},
        {SPARKLE, "p14", "flash", null},
        {MOSAIC, "p14", "honeycomb", null},
        {OBJECT_PUSH, "p14", "pan", null},
        {OBJECT_ZOOM, "p14", "flythrough", null},
        {OBJECT_CUBE, "p15", "prstTrans", "origami"}
    };

    /// A transition advanced by a click.
    ///
    /// #### Parameters
    ///
    /// - `type`: the effect
    ///
    /// - `duration`: milliseconds
    ///
    /// #### Returns
    ///
    /// the transition
    public static Transition of(String type, int duration) {
        return new Transition(type, duration, FROM_RIGHT, true, -1);
    }

    /// This transition from another direction.
    ///
    /// #### Parameters
    ///
    /// - `value`: a `FROM_` constant
    ///
    /// #### Returns
    ///
    /// the transition
    public Transition withDirection(String value) {
        return new Transition(type, duration, value, advanceOnClick, advanceAfter);
    }

    /// This transition advancing by itself.
    ///
    /// #### Parameters
    ///
    /// - `ms`: milliseconds, or -1 for never
    ///
    /// #### Returns
    ///
    /// the transition
    public Transition withAdvanceAfter(int ms) {
        return new Transition(type, duration, direction, advanceOnClick, ms);
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Transition)) {
            return false;
        }
        Transition t = (Transition) o;
        return type.equals(t.type) && duration == t.duration && direction.equals(t.direction)
                && advanceOnClick == t.advanceOnClick && advanceAfter == t.advanceAfter;
    }

    @Override
    public int hashCode() {
        return type.hashCode() * 31 + duration + direction.hashCode() * 7;
    }
}
