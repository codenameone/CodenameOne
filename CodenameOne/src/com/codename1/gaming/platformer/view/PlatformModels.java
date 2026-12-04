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

import com.codename1.gaming.AnimatedModel;
import com.codename1.gaming.platformer.Actor;
import com.codename1.gpu.GraphicsDevice;

/// 3D models for actors in 2.5D (`PlatformView#setDepth(boolean)`). Without
/// one, depth mode stands each actor up as a flat billboard of its sprite;
/// with one, an actor whose kind has a model is drawn as that skinned glTF
/// model instead, turned to face where it walks and playing the clip its
/// state asks for. The simulation is untouched: the same level and the same
/// replay, drawn with models.
///
/// ```java
/// import com.codename1.gaming.platformer.*;
/// import com.codename1.gaming.platformer.view.*;
/// import com.codename1.gaming.AnimatedModel;
/// import com.codename1.gpu.*;
///
/// LevelData level = LevelData.parse("{\"tileSize\":16,\"spawn\":[1,1],\"tiles\":[\"........\",\"........\",\"########\"]}");
/// PlatformView view = new PlatformView(level.createWorld(1), new ProceduralArt(16));
/// GltfScene heroScene = GltfLoader.loadScene(Display.getInstance().getResourceAsStream(null, "/hero.glb"));
/// view.setModels(new PlatformModels() {
///     public AnimatedModel model(GraphicsDevice d, Actor a) {
///         return "hero".equals(a.getKind()) ? new AnimatedModel(d, heroScene) : null;
///     }
///     public String clip(Actor a) {
///         return a.getState() == MovementState.RUNNING ? "Run" : "Idle";
///     }
///     public float height(Actor a) {
///         return 1.1f;
///     }
/// });
/// ```
public interface PlatformModels {
    /// Makes the model for an actor, once per actor. Called on the render
    /// thread after the GPU device exists.
    ///
    /// #### Parameters
    ///
    /// - `device`: the device the model will draw on
    /// - `actor`: the actor; `Actor#getKind()` says which model
    ///
    /// #### Returns
    ///
    /// a new model, or null to keep the billboard for this actor
    AnimatedModel model(GraphicsDevice device, Actor actor);

    /// The animation clip for an actor's current state.
    ///
    /// #### Parameters
    ///
    /// - `actor`: the actor
    ///
    /// #### Returns
    ///
    /// a clip name in the model's scene, or null to keep the current one
    String clip(Actor actor);

    /// How tall the model stands, in tiles. The model is scaled so its bounds
    /// are this tall and placed standing on the actor's feet.
    ///
    /// #### Parameters
    ///
    /// - `actor`: the actor
    ///
    /// #### Returns
    ///
    /// the height in tiles
    float height(Actor actor);
}
