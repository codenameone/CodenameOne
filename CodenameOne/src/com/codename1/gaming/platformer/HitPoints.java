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

/// Hit points, invulnerability frames and knock-back for a `Actor`.
///
/// `PlatformWorld#damage` is the one way to hurt something: it checks the
/// invulnerability window, knocks the actor away from the source, locks its
/// control briefly and, at zero, hands it to `PlatformWorld#onDeath`.
@com.codename1.impl.SharedWithBackend
public final class HitPoints {
    /// Hit points when full.
    public int max;
    /// Ticks of invulnerability after a hit.
    public int invulnerableTicks = 60;
    /// Horizontal knock-back speed, fixed point per tick.
    public int knockbackX = Fx.of(2);
    /// Upward knock-back speed, fixed point per tick.
    public int knockbackY = Fx.of(3);
    /// Ticks control is locked after a hit.
    public int stunTicks = 14;

    private int current;
    private int invulnerable;

    /// Creates a full health pool.
    ///
    /// #### Parameters
    ///
    /// - `max`: hit points
    public HitPoints(int max) {
        this.max = max;
        this.current = max;
    }

    /// Current hit points.
    ///
    /// #### Returns
    ///
    /// the hit points
    public int getCurrent() {
        return current;
    }

    /// Whether hits are currently ignored.
    ///
    /// #### Returns
    ///
    /// true during invulnerability
    public boolean isInvulnerable() {
        return invulnerable > 0;
    }

    /// Ticks of invulnerability left, which a view flickers the sprite by.
    ///
    /// #### Returns
    ///
    /// the remaining ticks
    public int getInvulnerableRemaining() {
        return invulnerable;
    }

    /// Removes hit points and starts invulnerability.
    ///
    /// #### Parameters
    ///
    /// - `amount`: hit points to remove
    ///
    /// #### Returns
    ///
    /// true if the hit landed
    boolean hit(int amount) {
        if (invulnerable > 0 || current <= 0) {
            return false;
        }
        current = Math.max(0, current - amount);
        invulnerable = invulnerableTicks;
        return true;
    }

    /// Restores hit points, up to the maximum.
    ///
    /// #### Parameters
    ///
    /// - `amount`: hit points to add
    public void heal(int amount) {
        current = Math.min(max, current + amount);
    }

    /// Refills and clears invulnerability, on respawn.
    public void reset() {
        current = max;
        invulnerable = 0;
    }

    /// Makes the owner invulnerable for a while, as a power-up or respawn does.
    ///
    /// #### Parameters
    ///
    /// - `ticks`: how long
    public void grantInvulnerability(int ticks) {
        invulnerable = Math.max(invulnerable, ticks);
    }

    void tick() {
        if (invulnerable > 0) {
            invulnerable--;
        }
    }

    long hash(long h) {
        return Ability.mix(Ability.mix(h, current), invulnerable);
    }
}
