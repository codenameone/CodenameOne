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

/// Something that happened in a tick that a view should show or play: a jump, a
/// coin, a hit. The simulation never calls into a view; it records events, and the
/// view reads `PlatformWorld#getEvents()` after each step to trigger sounds,
/// particles and screen shake.
@com.codename1.impl.SharedWithBackend
public final class WorldEvent {
    /// A character jumped.
    public static final int JUMP = 1;
    /// A character landed.
    public static final int LAND = 2;
    /// A pickup was collected; `detail` is its kind name.
    public static final int PICKUP = 3;
    /// A character was hurt.
    public static final int HURT = 4;
    /// A character died.
    public static final int DEATH = 5;
    /// The player stomped an enemy.
    public static final int STOMP = 6;
    /// A weapon fired.
    public static final int FIRE = 7;
    /// A projectile hit something.
    public static final int IMPACT = 8;
    /// A checkpoint was reached.
    public static final int CHECKPOINT = 9;
    /// A spring launched a character.
    public static final int BOUNCE = 10;
    /// A door opened or a gate changed.
    public static final int OPEN = 11;
    /// A block crumbled.
    public static final int CRUMBLE = 12;
    /// A character dashed.
    public static final int DASH = 13;
    /// The level was completed.
    public static final int COMPLETE = 14;
    /// The player ran out of lives.
    public static final int GAME_OVER = 15;
    /// A switch was activated.
    public static final int SWITCH = 16;

    private final int type;
    private final int x;
    private final int y;
    private final String subject;
    private final String detail;

    /// Creates an event.
    ///
    /// #### Parameters
    ///
    /// - `type`: one of the constants
    /// - `x`: where, fixed point
    /// - `y`: where, fixed point
    /// - `subject`: the id of the character or entity involved, may be null
    /// - `detail`: extra information such as a pickup kind, may be null
    public WorldEvent(int type, int x, int y, String subject, String detail) {
        this.type = type;
        this.x = x;
        this.y = y;
        this.subject = subject;
        this.detail = detail;
    }

    /// The event type.
    ///
    /// #### Returns
    ///
    /// one of the constants
    public int getType() {
        return type;
    }

    /// Where it happened.
    ///
    /// #### Returns
    ///
    /// x, fixed point
    public int getX() {
        return x;
    }

    /// Where it happened.
    ///
    /// #### Returns
    ///
    /// y, fixed point
    public int getY() {
        return y;
    }

    /// The id of the character or entity involved.
    ///
    /// #### Returns
    ///
    /// the id, or null
    public String getSubject() {
        return subject;
    }

    /// Extra information.
    ///
    /// #### Returns
    ///
    /// the detail, or null
    public String getDetail() {
        return detail;
    }
}
