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

/// Firing on `Input#FIRE`: projectiles (a blaster, a bow) or a melee swing, with a
/// cooldown, optional ammunition and eight-way aiming from the held directions.
///
/// A melee weapon (`speed` 0) is a short-lived projectile that does not move,
/// placed in front of the actor, so one mechanism covers both.
@com.codename1.impl.SharedWithBackend
public class WeaponAbility extends Ability {
    /// The projectile's art type.
    public String projectileType = "bullet";
    /// Projectile speed, fixed point per tick; 0 makes a melee weapon.
    public int speed = Fx.of(5);
    /// Projectile size, fixed point.
    public int size = Fx.of(4);
    /// Gravity on the projectile, 0 for straight shots.
    public int gravity;
    /// Damage per hit.
    public int damage = 1;
    /// Ticks between shots.
    public int cooldownTicks = 14;
    /// Ticks a projectile lives (its range).
    public int lifeTicks = 50;
    /// Rounds left; negative is unlimited.
    public int ammo = -1;
    /// Whether up/down aim the shot diagonally or vertically.
    public boolean eightWay = true;
    /// Whether the trigger can be held for automatic fire.
    public boolean automatic;
    /// Whether the shot is instant (a laser, a rifle): it travels `range` in
    /// the tick it is fired, stops at the first solid tile and hits the first
    /// actor of another team on the way. No projectile is made.
    public boolean hitscan;
    /// How far a hitscan shot reaches, fixed point.
    public int range = Fx.of(160);

    private int cooldown;
    private int shots;

    @Override
    public void process(Actor c, PlatformWorld world) {
        if (cooldown > 0) {
            cooldown--;
        }
        boolean trigger = automatic ? c.held(Input.FIRE) : c.pressed(Input.FIRE);
        if (!trigger || cooldown > 0 || ammo == 0 || !c.isAlive()
                || c.getState() == MovementState.CLIMBING) {
            return;
        }
        cooldown = cooldownTicks;
        if (ammo > 0) {
            ammo--;
        }
        Body b = c.getBody();
        int dx = c.getFacing();
        int dy = 0;
        if (eightWay) {
            int v = Input.vertical(c.getInput());
            int hdir = Input.horizontal(c.getInput());
            if (v != 0) {
                dy = v;
                dx = hdir;
                if (v > 0 && b.isGrounded()) {
                    dy = 0;
                    dx = c.getFacing();
                }
            }
        }
        int vx;
        int vy;
        if (dx != 0 && dy != 0) {
            int diag = Fx.mul(speed, 46341);
            vx = dx * diag;
            vy = dy * diag;
        } else {
            vx = dx * speed;
            vy = dy * speed;
        }
        int px;
        int py = b.y + b.h / 2 - size / 2;
        if (speed == 0) {
            px = dx >= 0 ? b.x + b.w : b.x - size;
            py = b.y + (b.h - size) / 2;
        } else {
            px = b.x + b.w / 2 - size / 2 + dx * (b.w / 2);
        }
        shots++;
        if (hitscan) {
            fireHitscan(c, world, b, dx, dy);
            return;
        }
        Projectile p = new Projectile(c.getId() + "#" + shots, projectileType, px, py, size, vx, vy,
                gravity, c.getTeam(), damage, lifeTicks);
        world.addEntity(p);
        world.emit(WorldEvent.FIRE, px, py, c.getId(), projectileType);
    }

    private void fireHitscan(Actor c, PlatformWorld world, Body b, int dx, int dy) {
        int ox = b.x + b.w / 2;
        int oy = b.y + b.h / 2;
        int stepLen = Math.max(Fx.ONE, world.getGrid().getTileSize() / 4);
        int sx = dx * stepLen;
        int sy = dy * stepLen;
        if (dx != 0 && dy != 0) {
            sx = Fx.mul(sx, 46341);
            sy = Fx.mul(sy, 46341);
        }
        int x = ox;
        int y = oy;
        int steps = Math.max(1, range / stepLen);
        java.util.List<Actor> actors = world.getActors();
        for (int i = 0; i < steps; i++) {
            x += sx;
            y += sy;
            if (world.getGrid().blocked(x - Fx.ONE, y - Fx.ONE, 2 * Fx.ONE, 2 * Fx.ONE)) {
                break;
            }
            for (int k = 0; k < actors.size(); k++) {
                Actor a = actors.get(k);
                if (a != c && a.isAlive() && a.getTeam() != c.getTeam() // NOPMD CompareObjectsWithEquals - identity
                        && a.getBody().overlaps(x - Fx.ONE, y - Fx.ONE, 2 * Fx.ONE, 2 * Fx.ONE)) {
                    world.damage(a, damage, ox);
                    world.emit(WorldEvent.FIRE, ox, oy, c.getId(), projectileType + ":" + (x >> 16) + "," + (y >> 16));
                    return;
                }
            }
        }
        world.emit(WorldEvent.FIRE, ox, oy, c.getId(), projectileType + ":" + (x >> 16) + "," + (y >> 16));
    }

    @Override
    public long hashState(long h) {
        return mix(mix(mix(h, cooldown), ammo), shots);
    }

    @Override
    public void reset() {
        // Ammo carries over a death; only the trigger cools.
        cooldown = 0;
    }
}
