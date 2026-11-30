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

/// What a `Actor` is doing this tick, which a renderer maps to an animation
/// clip (see `CharacterAnimator`) and abilities read to stay out of each other's
/// way.
@com.codename1.impl.SharedWithBackend
public enum MovementState {
    /// Standing still on the ground.
    IDLE,
    /// Walking.
    WALKING,
    /// Running.
    RUNNING,
    /// Crouched in place.
    CROUCHING,
    /// Moving while crouched.
    CRAWLING,
    /// Rising after a jump.
    JUMPING,
    /// In the air, going down.
    FALLING,
    /// Sliding down a wall.
    WALL_CLINGING,
    /// Mid dash.
    DASHING,
    /// On a ladder.
    CLIMBING,
    /// Thrust from a jetpack.
    JETPACKING,
    /// Gliding.
    GLIDING,
    /// In water.
    SWIMMING,
    /// Hanging from a ledge or a grip point.
    GRIPPING,
    /// Pushing a block.
    PUSHING,
    /// Knocked back after a hit.
    HURT,
    /// Out of health.
    DEAD
}
