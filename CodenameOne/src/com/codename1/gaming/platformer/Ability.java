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

/// One thing a `Actor` can do -- walk, jump, dash, climb -- as a small,
/// separately tunable unit, in the manner of Corgi Engine's character abilities.
///
/// An actor runs its abilities in the order they were added, three times a tick:
/// `earlyProcess` before anything moves, `process` to set velocity and state, and
/// `lateProcess` after the body has moved and its contacts are known. Order matters
/// where two abilities read the same button: an ability that consumes the jump
/// press (a wall jump, a ladder jump) belongs before `JumpAbility`.
///
/// Abilities must be deterministic: they read only the actor, the world and
/// the tick's input, use `Fx` arithmetic and the world's `Rng`, and keep their
/// state in fields so `Actor#hash` can fold it in through `hashState`.
@com.codename1.impl.SharedWithBackend
public abstract class Ability {
    private boolean enabled = true;

    /// Whether the ability runs. A disabled ability is skipped, which is how a
    /// power-up grants it mid-level.
    ///
    /// #### Returns
    ///
    /// true when enabled
    public boolean isEnabled() {
        return enabled;
    }

    /// Enables or disables the ability.
    ///
    /// #### Parameters
    ///
    /// - `enabled`: true to run it
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    /// Runs before any ability sets velocity: timers and input edges.
    ///
    /// #### Parameters
    ///
    /// - `c`: the actor
    /// - `world`: the world
    public void earlyProcess(Actor c, PlatformWorld world) {
    }

    /// Sets velocity and claims a `MovementState`.
    ///
    /// #### Parameters
    ///
    /// - `c`: the actor
    /// - `world`: the world
    public abstract void process(Actor c, PlatformWorld world);

    /// Forgets what the ability was in the middle of, when its actor
    /// respawns: a dash, a buffered jump or a grip does not outlive a death.
    /// The default does nothing; an ability with per-run state overrides it.
    public void reset() {
    }

    /// Runs after the body moved, with the new contacts.
    ///
    /// #### Parameters
    ///
    /// - `c`: the actor
    /// - `world`: the world
    public void lateProcess(Actor c, PlatformWorld world) {
    }

    /// Mixes the ability's own state into a hash, so two runs that diverge inside
    /// an ability are caught. The default mixes nothing.
    ///
    /// #### Parameters
    ///
    /// - `h`: the running hash
    ///
    /// #### Returns
    ///
    /// the updated hash
    public long hashState(long h) {
        return h;
    }

    /// FNV-1a step used by `hashState` implementations.
    ///
    /// #### Parameters
    ///
    /// - `h`: the running hash
    /// - `v`: the value to mix in
    ///
    /// #### Returns
    ///
    /// the updated hash
    protected static long mix(long h, long v) {
        long r = h;
        for (int i = 0; i < 8; i++) {
            r ^= (v >>> (i * 8)) & 0xff;
            r *= 0x100000001B3L;
        }
        return r;
    }
}
