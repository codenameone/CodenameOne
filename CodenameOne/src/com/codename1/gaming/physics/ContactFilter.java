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

package com.codename1.gaming.physics;

/// Decides, step by step, whether two touching bodies in a `PhysicsWorld` push
/// on each other. Install with `PhysicsWorld#setContactFilter(ContactFilter)`.
///
/// Returning false lets the bodies pass through each other for this step only;
/// the question is asked again on the next step while they still overlap. That
/// is how one-way platforms, team pass-through and "ghost" pickups are made --
/// `PhysicsWorld#setOneWay(PhysicsBody, boolean)` is the stock one-way rule.
///
/// Called from inside `PhysicsWorld#step(float)`. Do not create or destroy
/// bodies here.
public interface ContactFilter {
    /// Whether two bodies collide this step.
    ///
    /// #### Parameters
    ///
    /// - `a`: one body
    /// - `b`: the other
    /// - `normalX`: the contact normal from `a` to `b`, screen space
    /// - `normalY`: the contact normal from `a` to `b`, screen space (positive is
    ///   down)
    ///
    /// #### Returns
    ///
    /// false to let them pass through each other this step
    boolean shouldCollide(PhysicsBody a, PhysicsBody b, float normalX, float normalY);
}
