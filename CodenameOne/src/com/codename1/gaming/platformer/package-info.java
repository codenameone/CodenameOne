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

/// A deterministic 2D platformer engine: the character controller, abilities and
/// level model behind the Ledge template, in the spirit of Unity's Corgi Engine.
///
/// The simulation is integer only (`Fx` fixed point, 60 ticks a second) and shared
/// with the backend, so a run recorded as an `InputLog` replays identically on the
/// server (`Replay`) -- leaderboards, ghosts and speedruns can be verified rather
/// than trusted.
///
/// - `TileGrid` and `Tile`: the collision map, written as rows of characters.
/// - `Body`: a kinematic box with slopes, one-way platforms, steps and riding.
/// - `MovingPlatform`: waypoint platforms that carry riders.
/// - `Actor` and `Ability`: a body driven by an ordered list of abilities --
///   `MoveAbility`, `JumpAbility` (coyote time, buffering, variable height,
///   multi-jump, drop-through), `CrouchAbility`, `LadderAbility`,
///   `WallJumpAbility` and `DashAbility`.
/// - `PlatformWorld`: steps everything one tick from `Input` bits.
/// - `LevelData` and `LevelJson`: the JSON level format.
///
/// `LevelData` is not a `com.codename1.gaming.level.GameLevel`, and
/// `PlatformWorld` is not a `com.codename1.gaming.level.GameWorld`. Those
/// are authoring data for any game -- layers, elements placed in doubles,
/// regions streamed in and out -- turned into sprites and models. This package
/// is a deterministic simulation the server replays, so it holds only whole
/// tiles and 16.16 fixed point and touches no image. A `GameLevel` drawn in the
/// game builder becomes a `LevelData` through
/// `com.codename1.gaming.platformer.view.GameLevelImport`.
/// - `InputLog` and `Replay`: recording and verifying runs.
package com.codename1.gaming.platformer;
