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

package com.codename1.gaming.platformer;

/// A game's own rules over a `PlatformWorld`: when it is won, when it is lost,
/// what happens when an actor dies and what is checked every tick. The engine
/// knows how things move and collide; a game built on it says what they mean.
///
/// With no rules set, a world plays a classic platformer: the first actor is
/// the player, reaching the goal rectangle completes the level, and a death
/// costs a life and respawns at the last checkpoint. Override only what your
/// game changes:
///
/// - a race won by whoever reaches the exit first: override `onStep`, call
///   `PlatformWorld.complete` with the winner;
/// - an endless runner lost on the first hit: return true from `onDeath` after
///   `PlatformWorld.endGame`;
/// - a puzzle won when every block is on a target: count in `onStep` and keep
///   the count in a game counter (`PlatformWorld.setCounter`) so the HUD and
///   the replay hash both see it.
///
/// Rules run inside the simulation, so they must be as deterministic as the
/// rest of it: fixed point only, no clock, randomness only from
/// `PlatformWorld.getRng`.
@com.codename1.impl.SharedWithBackend
public class GameRules {
    /// Called once, before the first tick.
    ///
    /// #### Parameters
    ///
    /// - `world`: the world
    public void onStart(PlatformWorld world) {
    }

    /// Called at the end of every tick, after everything moved and touched.
    ///
    /// #### Parameters
    ///
    /// - `world`: the world
    public void onStep(PlatformWorld world) {
    }

    /// Whether reaching the goal rectangle completes the level for this actor.
    /// The default lets only the first actor (the player) finish.
    ///
    /// #### Parameters
    ///
    /// - `world`: the world
    /// - `actor`: the actor overlapping the goal
    ///
    /// #### Returns
    ///
    /// true to complete the level
    public boolean reachesGoal(PlatformWorld world, Actor actor) {
        return world.isPlayer(actor);
    }

    /// Called when an actor runs out of health or falls out of the level.
    ///
    /// #### Parameters
    ///
    /// - `world`: the world
    /// - `actor`: the actor
    ///
    /// #### Returns
    ///
    /// true if the rules handled it; false for the default (a life lost and a
    /// respawn for the player, death for anyone else)
    public boolean onDeath(PlatformWorld world, Actor actor) {
        return false;
    }
}
