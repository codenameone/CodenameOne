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

import com.codename1.gaming.SpriteSheet;
import com.codename1.gaming.platformer.Actor;
import com.codename1.gaming.platformer.LevelEntity;
import com.codename1.gaming.platformer.MovingPlatform;
import com.codename1.gaming.platformer.TileGrid;
import com.codename1.ui.Image;

/// Supplies the images a `PlatformView` draws. The simulation never sees any of
/// it, so art can change -- a skin, a seasonal theme, a 2.5D model set --
/// without changing how a level plays or what a replay hashes to.
///
/// `ProceduralArt` implements every method with generated shapes, so a level is
/// playable before any art exists; extend it and override what you have art for.
public interface PlatformArt {
    /// The image for one cell. Called when the view first draws a cell and again
    /// whenever the cell changes (a door opening, a block crumbling).
    ///
    /// #### Parameters
    ///
    /// - `grid`: the grid, to look at neighbors for auto-tiling
    /// - `col`: the column
    /// - `row`: the row
    ///
    /// #### Returns
    ///
    /// an image the size of a tile in pixels, or null to draw nothing
    Image tile(TileGrid grid, int col, int row);

    /// The sprite sheet for an actor; frames are chosen by `#animator(Actor)`.
    /// The frame is drawn centered on the body horizontally and standing on its
    /// bottom edge, so a sheet may be larger than the body.
    ///
    /// #### Parameters
    ///
    /// - `actor`: the actor; `Actor#getKind()` names its art
    ///
    /// #### Returns
    ///
    /// the sheet
    SpriteSheet sheet(Actor actor);

    /// The animator for an actor.
    ///
    /// #### Parameters
    ///
    /// - `actor`: the actor
    ///
    /// #### Returns
    ///
    /// the animator, typically shared by every actor of a kind
    ActorAnimator animator(Actor actor);

    /// The image for an entity this tick. Called every tick, so return cached
    /// images.
    ///
    /// #### Parameters
    ///
    /// - `entity`: the entity; `LevelEntity#getType()` and `LevelEntity#getPhase()` select
    ///   the image
    /// - `tick`: the world tick, for animating
    ///
    /// #### Returns
    ///
    /// the image, drawn centered on the entity, or null to draw nothing
    Image entity(LevelEntity entity, int tick);

    /// The image for a moving platform.
    ///
    /// #### Parameters
    ///
    /// - `platform`: the platform
    ///
    /// #### Returns
    ///
    /// an image the platform's size in pixels
    Image platform(MovingPlatform platform);

    /// The image for the level's goal this tick, drawn centered on the goal
    /// rectangle (`PlatformWorld#getGoal()`).
    ///
    /// #### Parameters
    ///
    /// - `width`: the goal's width in pixels
    /// - `height`: the goal's height in pixels
    /// - `tick`: the world tick, for animating
    ///
    /// #### Returns
    ///
    /// the image, or null to draw nothing
    Image goal(int width, int height, int tick);
}
