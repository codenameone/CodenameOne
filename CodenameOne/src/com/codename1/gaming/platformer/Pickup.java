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

/// A collectible: a coin or gem that scores, a heart that heals, a key, an extra
/// life, or a power-up that switches an ability on.
///
/// Only the player collects pickups. The kind is the entity type, and decides the
/// effect:
///
/// | Type | Effect |
/// |---|---|
/// | `coin` | +1 coin, + `value` score |
/// | `gem` | + `value` score, counted as a secret |
/// | `heart` | heals `value` |
/// | `life` | +1 life |
/// | `key` | adds key `name` to the inventory |
/// | `powerup` | enables the ability named `name` (`"dash"`, `"walljump"`, `"jetpack"`, ...) |
/// | anything else | + `value` score |
@com.codename1.impl.SharedWithBackend
public class Pickup extends Entity {
    private final int value;
    private final String name;

    /// Creates a pickup.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    /// - `type`: the kind, see the class description
    /// - `x`: left, fixed point
    /// - `y`: top, fixed point
    /// - `size`: width and height, fixed point
    /// - `value`: score or healing
    /// - `name`: the key or ability name, may be null
    public Pickup(String id, String type, int x, int y, int size, int value, String name) {
        super(id, type, x, y, size, size);
        this.value = value;
        this.name = name;
    }

    /// The pickup's value.
    ///
    /// #### Returns
    ///
    /// score or healing
    public int getValue() {
        return value;
    }

    /// The key or ability name.
    ///
    /// #### Returns
    ///
    /// the name, or null
    public String getName() {
        return name;
    }

    @Override
    public void onTouch(PlatformWorld world, Actor c) {
        if (c != world.getPlayer() || !isActive()) { // NOPMD CompareObjectsWithEquals - identity is intended
            return;
        }
        String t = getType();
        if ("coin".equals(t)) {
            world.addCoins(1);
            world.addScore(value);
        } else if ("gem".equals(t)) {
            world.addScore(value);
            world.addSecret();
        } else if ("heart".equals(t)) {
            if (c.getHealth() != null) {
                c.getHealth().heal(value);
            }
        } else if ("life".equals(t)) {
            world.addLife();
        } else if ("key".equals(t)) {
            world.addKey(name);
        } else if ("powerup".equals(t)) {
            world.enableAbility(c, name);
        } else {
            world.addScore(value);
        }
        world.emit(WorldEvent.PICKUP, x + w / 2, y + h / 2, getId(), t);
        deactivate();
    }
}
