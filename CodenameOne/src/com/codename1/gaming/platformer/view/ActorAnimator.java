/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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

package com.codename1.gaming.platformer.view;

import com.codename1.gaming.platformer.MovementState;

/// Chooses an `Actor`'s animation frame from its `MovementState`: the
/// presentation half of Corgi Engine's animator parameters.
///
/// Each state maps to a `Clip` of frame indices in a sprite sheet. A state with
/// no clip of its own borrows a related one -- running falls back to walking,
/// crawling to crouching, every airborne state to jumping or falling, and in the
/// end everything to idle -- so a character drawn with only idle, walk and jump
/// frames still animates sensibly. One animator can serve every actor of a kind;
/// the per-actor progress lives in a `Track`.
public class ActorAnimator {
    private final Clip[] clips = new Clip[MovementState.values().length];

    /// A run of frames.
    public static final class Clip {
        final int[] frames;
        final int ticksPerFrame;
        final boolean loop;

        /// Creates a clip.
        ///
        /// #### Parameters
        ///
        /// - `frames`: frame indices into the sheet, at least one
        /// - `ticksPerFrame`: world ticks (1/60 s) each frame shows
        /// - `loop`: whether it repeats; otherwise it holds the last frame
        public Clip(int[] frames, int ticksPerFrame, boolean loop) {
            if (frames.length == 0) {
                throw new IllegalArgumentException("A clip needs a frame");
            }
            this.frames = new int[frames.length];
            System.arraycopy(frames, 0, this.frames, 0, frames.length);
            this.ticksPerFrame = Math.max(1, ticksPerFrame);
            this.loop = loop;
        }

        /// The frame shown a number of ticks into the clip.
        ///
        /// #### Parameters
        ///
        /// - `ticks`: ticks since the clip started
        ///
        /// #### Returns
        ///
        /// a sheet frame index
        public int frameAt(int ticks) {
            int i = Math.max(0, ticks) / ticksPerFrame;
            i = loop ? i % frames.length : Math.min(i, frames.length - 1);
            return frames[i];
        }
    }

    /// One actor's place in its animation.
    public static final class Track {
        private MovementState state;
        private int ticks;

        /// Advances one world tick.
        ///
        /// #### Parameters
        ///
        /// - `s`: the actor's state this tick
        public void tick(MovementState s) {
            if (s != state) {
                state = s;
                ticks = 0;
            } else {
                ticks++;
            }
        }

        /// The state being shown.
        ///
        /// #### Returns
        ///
        /// the state, null before the first tick
        public MovementState getState() {
            return state;
        }

        /// Ticks spent in the state.
        ///
        /// #### Returns
        ///
        /// the tick count
        public int getTicks() {
            return ticks;
        }
    }

    /// Sets a state's clip.
    ///
    /// #### Parameters
    ///
    /// - `state`: the state
    /// - `clip`: its clip, or null to borrow a related one
    ///
    /// #### Returns
    ///
    /// this animator
    public ActorAnimator set(MovementState state, Clip clip) {
        clips[state.ordinal()] = clip;
        return this;
    }

    /// Sets a state's clip from frames.
    ///
    /// #### Parameters
    ///
    /// - `state`: the state
    /// - `ticksPerFrame`: ticks each frame shows
    /// - `loop`: whether it repeats
    /// - `frames`: the sheet frame indices
    ///
    /// #### Returns
    ///
    /// this animator
    public ActorAnimator set(MovementState state, int ticksPerFrame, boolean loop, int... frames) {
        return set(state, new Clip(frames, ticksPerFrame, loop));
    }

    /// The clip a state shows, borrowed if it has none.
    ///
    /// #### Parameters
    ///
    /// - `state`: the state
    ///
    /// #### Returns
    ///
    /// the clip, or null if not even idle has one
    public Clip clipFor(MovementState state) {
        MovementState s = state;
        for (int guard = 0; s != null && guard < 6; guard++) {
            Clip c = clips[s.ordinal()];
            if (c != null) {
                return c;
            }
            s = fallback(s);
        }
        return clips[MovementState.IDLE.ordinal()];
    }

    /// The frame for a track.
    ///
    /// #### Parameters
    ///
    /// - `track`: the actor's track
    ///
    /// #### Returns
    ///
    /// the sheet frame index, 0 if nothing is set
    public int frameFor(Track track) {
        Clip c = clipFor(track.state == null ? MovementState.IDLE : track.state);
        return c == null ? 0 : c.frameAt(track.ticks);
    }

    static MovementState fallback(MovementState s) {
        // An if chain rather than an enum switch, which would compile to a
        // synthetic lookup class per caller.
        if (s == MovementState.RUNNING || s == MovementState.PUSHING) {
            return MovementState.WALKING;
        }
        if (s == MovementState.CRAWLING) {
            return MovementState.CROUCHING;
        }
        if (s == MovementState.FALLING || s == MovementState.GLIDING || s == MovementState.JETPACKING
                || s == MovementState.DASHING) {
            return MovementState.JUMPING;
        }
        if (s == MovementState.WALL_CLINGING || s == MovementState.GRIPPING) {
            return MovementState.CLIMBING;
        }
        if (s == MovementState.CLIMBING || s == MovementState.SWIMMING || s == MovementState.HURT
                || s == MovementState.DEAD) {
            return MovementState.FALLING;
        }
        return s == MovementState.IDLE ? null : MovementState.IDLE;
    }
}
