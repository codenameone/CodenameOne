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

/// Creates the stock abilities by name, as level files, power-ups and the editor
/// refer to them.
@com.codename1.impl.SharedWithBackend
public final class Abilities {
    private static final String[] HERO_ORDER = {
        "move", "ladder", "swim", "walljump", "grip", "jump", "glide", "jetpack", "crouch", "dash", "look", "weapon"
    };

    /// Every stock ability name, in a sensible processing order for a hero.
    ///
    /// #### Returns
    ///
    /// a new array
    public static String[] heroOrder() {
        String[] copy = new String[HERO_ORDER.length];
        System.arraycopy(HERO_ORDER, 0, copy, 0, copy.length);
        return copy;
    }

    private Abilities() {
    }

    /// Creates an ability.
    ///
    /// #### Parameters
    ///
    /// - `name`: `move`, `jump`, `crouch`, `ladder`, `walljump`, `dash`, `jetpack`,
    ///   `glide`, `swim`, `fly`, `look`, `weapon`, `sword` or `grip`
    /// - `tileSize`: the level's tile size, fixed point, for size-relative tuning
    ///
    /// #### Returns
    ///
    /// the ability, or null for an unknown name
    public static Ability create(String name, int tileSize) {
        if ("move".equals(name)) {
            return new MoveAbility();
        }
        if ("jump".equals(name)) {
            return new JumpAbility();
        }
        if ("crouch".equals(name)) {
            CrouchAbility a = new CrouchAbility();
            a.crouchHeight = tileSize - Fx.of(2);
            return a;
        }
        if ("ladder".equals(name)) {
            return new LadderAbility();
        }
        if ("walljump".equals(name)) {
            return new WallJumpAbility();
        }
        if ("grip".equals(name)) {
            return new GripAbility();
        }
        if ("dash".equals(name)) {
            return new DashAbility();
        }
        if ("jetpack".equals(name)) {
            return new JetpackAbility();
        }
        if ("glide".equals(name)) {
            return new GlideAbility();
        }
        if ("swim".equals(name)) {
            return new SwimAbility();
        }
        if ("fly".equals(name)) {
            return new FlyAbility();
        }
        if ("look".equals(name)) {
            return new LookAbility();
        }
        if ("weapon".equals(name)) {
            return new WeaponAbility();
        }
        if ("sword".equals(name)) {
            WeaponAbility w = new WeaponAbility();
            w.projectileType = "slash";
            w.speed = 0;
            w.size = tileSize;
            w.lifeTicks = 8;
            w.cooldownTicks = 20;
            w.eightWay = false;
            return w;
        }
        return null;
    }

    /// The class of the ability a name creates, for `Actor#getAbility`.
    ///
    /// #### Parameters
    ///
    /// - `name`: an ability name
    ///
    /// #### Returns
    ///
    /// the class, or null
    public static Class<? extends Ability> typeOf(String name) {
        Ability a = create(name, Fx.of(16));
        return a == null ? null : a.getClass();
    }
}
