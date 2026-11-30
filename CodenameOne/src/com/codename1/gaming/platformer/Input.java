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

/// The buttons a character reads, as bits of one `int` per tick.
///
/// A tick's input is a single `int`, which is what makes a run cheap to record
/// (`InputLog`) and exact to replay. Touch controls, a keyboard and a gamepad all
/// produce the same bits, so the simulation never knows which one a player used.
@com.codename1.impl.SharedWithBackend
public final class Input {
    /// Move left.
    public static final int LEFT = 1;
    /// Move right.
    public static final int RIGHT = 1 << 1;
    /// Up: climb, look up, enter a door.
    public static final int UP = 1 << 2;
    /// Down: crouch, climb down, drop through a one-way platform with `JUMP`.
    public static final int DOWN = 1 << 3;
    /// Jump.
    public static final int JUMP = 1 << 4;
    /// Run while held.
    public static final int RUN = 1 << 5;
    /// Dash.
    public static final int DASH = 1 << 6;
    /// Use the weapon.
    public static final int FIRE = 1 << 7;
    /// Activate what the character stands at: a lever, a door, a sign.
    public static final int ACTIVATE = 1 << 8;
    /// Use the jetpack or glide while held (an ability decides which).
    public static final int ALT = 1 << 9;

    /// Every defined bit.
    public static final int ALL = (1 << 10) - 1;

    private Input() {
    }

    /// Whether a button is held this tick.
    ///
    /// #### Parameters
    ///
    /// - `bits`: this tick's input
    /// - `button`: one of the button constants
    ///
    /// #### Returns
    ///
    /// true while held
    public static boolean held(int bits, int button) {
        return (bits & button) != 0;
    }

    /// Whether a button went down this tick.
    ///
    /// #### Parameters
    ///
    /// - `bits`: this tick's input
    /// - `previous`: the previous tick's input
    /// - `button`: one of the button constants
    ///
    /// #### Returns
    ///
    /// true on the press edge
    public static boolean pressed(int bits, int previous, int button) {
        return (bits & button) != 0 && (previous & button) == 0;
    }

    /// The horizontal direction held.
    ///
    /// #### Parameters
    ///
    /// - `bits`: this tick's input
    ///
    /// #### Returns
    ///
    /// -1 for left, 1 for right, 0 for neither or both
    public static int horizontal(int bits) {
        int d = 0;
        if ((bits & LEFT) != 0) {
            d--;
        }
        if ((bits & RIGHT) != 0) {
            d++;
        }
        return d;
    }

    /// The vertical direction held.
    ///
    /// #### Parameters
    ///
    /// - `bits`: this tick's input
    ///
    /// #### Returns
    ///
    /// -1 for up, 1 for down, 0 for neither or both
    public static int vertical(int bits) {
        int d = 0;
        if ((bits & UP) != 0) {
            d--;
        }
        if ((bits & DOWN) != 0) {
            d++;
        }
        return d;
    }
}
