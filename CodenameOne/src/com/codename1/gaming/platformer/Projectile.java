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

/// A bullet, arrow or fireball: flies at a fixed velocity, optionally falls, and
/// damages the first actor of another team it touches. It disappears on a
/// solid tile, on a hit, or when its range runs out.
@com.codename1.impl.SharedWithBackend
public class Projectile extends LevelEntity {
    private final int team;
    private final int damage;
    private final int gravity;
    private int vx;
    private int vy;
    private int life;

    /// Creates a projectile.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    /// - `type`: the kind, for the art (`"bullet"`, `"arrow"`, `"slash"`)
    /// - `x`: left, fixed point
    /// - `y`: top, fixed point
    /// - `size`: width and height, fixed point
    /// - `vx`: horizontal speed, fixed point per tick
    /// - `vy`: vertical speed, fixed point per tick
    /// - `gravity`: downward acceleration, 0 for a straight shot
    /// - `team`: the shooter's team; it never hurts its own
    /// - `damage`: hit points removed on a hit
    /// - `lifeTicks`: ticks before it expires
    public Projectile(String id, String type, int x, int y, int size, int vx, int vy, int gravity,
                      int team, int damage, int lifeTicks) {
        super(id, type, x, y, size, size);
        this.vx = vx;
        this.vy = vy;
        this.gravity = gravity;
        this.team = team;
        this.damage = damage;
        this.life = lifeTicks;
    }

    /// The horizontal speed, which the view uses to flip the sprite.
    ///
    /// #### Returns
    ///
    /// the speed, fixed point per tick
    public int getVx() {
        return vx;
    }

    @Override
    public void step(PlatformWorld world) {
        life--;
        if (life <= 0) {
            deactivate();
            return;
        }
        vy += gravity;
        x += vx;
        y += vy;
        TileGrid g = world.getGrid();
        if (g.blocked(x, y, w, h)) {
            world.emit(WorldEvent.IMPACT, x + w / 2, y + h / 2, getId(), null);
            deactivate();
        }
    }

    @Override
    public void onTouch(PlatformWorld world, Actor c) {
        if (!isActive() || c.getTeam() == team) {
            return;
        }
        // A shot is spent on whatever it hits, even a target that is still
        // invulnerable from the last hit: passing through would read as a miss.
        world.damage(c, damage, x + w / 2);
        world.emit(WorldEvent.IMPACT, x + w / 2, y + h / 2, getId(), c.getId());
        deactivate();
    }

    @Override
    public long hashState(long h) {
        return Ability.mix(Ability.mix(super.hashState(h), vy), life);
    }
}
