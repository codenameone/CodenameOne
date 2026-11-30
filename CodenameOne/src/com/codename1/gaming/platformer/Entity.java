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

/// Something in a level that is not a character: a coin, a spring, a door, a
/// projectile, a crumbling block.
///
/// An entity is a rectangle with a `getType()` name that the view maps to art.
/// Each tick the world calls `step`, and calls `onTouch` for every living
/// character that overlaps it. An entity that must block movement (a door, a
/// gate, a crumbling block) writes `Tile#SOLID` cells into the grid rather than
/// colliding itself, so the controller stays one fast tile scan.
///
/// Subclasses must be deterministic, like abilities, and fold any state that
/// changes play into `hashState`.
@com.codename1.impl.SharedWithBackend
public abstract class Entity {
    private final String id;
    private final String type;
    /// Left edge, fixed point.
    public int x;
    /// Top edge, fixed point.
    public int y;
    /// Width, fixed point.
    public int w;
    /// Height, fixed point.
    public int h;
    private boolean active = true;

    /// Creates an entity.
    ///
    /// #### Parameters
    ///
    /// - `id`: a name, unique in its world
    /// - `type`: the kind, which the view maps to art (`"coin"`, `"spring"`)
    /// - `x`: left, fixed point
    /// - `y`: top, fixed point
    /// - `w`: width, fixed point
    /// - `h`: height, fixed point
    protected Entity(String id, String type, int x, int y, int w, int h) {
        this.id = id;
        this.type = type;
        this.x = x;
        this.y = y;
        this.w = w;
        this.h = h;
    }

    /// The entity's id.
    ///
    /// #### Returns
    ///
    /// the id
    public String getId() {
        return id;
    }

    /// The entity's kind.
    ///
    /// #### Returns
    ///
    /// the type name
    public String getType() {
        return type;
    }

    /// Whether the entity still takes part. Inactive entities are skipped and not
    /// drawn; the world drops them at the end of the tick.
    ///
    /// #### Returns
    ///
    /// true while active
    public boolean isActive() {
        return active;
    }

    /// Removes the entity at the end of the tick.
    public void deactivate() {
        active = false;
    }

    /// A small number the view reads to pick a frame: open or closed, lit or not,
    /// how cracked. The default is 0.
    ///
    /// #### Returns
    ///
    /// the visual phase
    public int getPhase() {
        return 0;
    }

    /// How far outside its rectangle the entity still counts as touched. An entity
    /// that writes solid cells (a door) needs a margin, since a character can never
    /// overlap a solid cell. The default is 0.
    ///
    /// #### Returns
    ///
    /// the margin, fixed point
    public int getTouchMargin() {
        return 0;
    }

    /// Called once when the entity is added to a world, before the first step: the
    /// place to write solid cells. The default does nothing.
    ///
    /// #### Parameters
    ///
    /// - `world`: the world
    public void onAdded(PlatformWorld world) {
    }

    /// Advances one tick. The default does nothing.
    ///
    /// #### Parameters
    ///
    /// - `world`: the world
    public void step(PlatformWorld world) {
    }

    /// Called each tick a living character overlaps the entity.
    ///
    /// #### Parameters
    ///
    /// - `world`: the world
    /// - `c`: the character
    public void onTouch(PlatformWorld world, Actor c) {
    }

    /// Mixes the entity's play-relevant state into a hash. The default mixes the
    /// position and whether it is active.
    ///
    /// #### Parameters
    ///
    /// - `h`: the running hash
    ///
    /// #### Returns
    ///
    /// the updated hash
    public long hashState(long h) {
        return Ability.mix(Ability.mix(Ability.mix(h, x), y), active ? 1 : 0);
    }
}
