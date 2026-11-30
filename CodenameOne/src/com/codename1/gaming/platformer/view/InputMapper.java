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

import com.codename1.gaming.GameInput;
import com.codename1.gaming.Gamepad;
import com.codename1.gaming.platformer.Input;
import com.codename1.ui.Display;

/// Reads the keyboard, a gamepad and the on-screen controls of a
/// `com.codename1.gaming.GameInput` into the `Input` bits a `PlatformWorld` steps
/// with. Keyboard: arrows or WASD move, space/K jump, R run, Z/J dash, X/L
/// fire, E activate, C alternate (jetpack, glide). Gamepad: stick or d-pad move,
/// A jump, B dash, X fire, Y activate, right shoulder run, left shoulder
/// alternate. On-screen buttons send the key codes above.
///
/// Subclass it or set other key codes to remap; the world only ever sees bits,
/// so a replay is the same whichever device produced it.
public class InputMapper {
    private int[] jumpKeys = {' ', 'k', 'K'};
    private int[] runKeys = {'r', 'R'};
    private int[] dashKeys = {'z', 'Z', 'j', 'J'};
    private int[] fireKeys = {'x', 'X', 'l', 'L'};
    private int[] activateKeys = {'e', 'E'};
    private int[] altKeys = {'c', 'C'};
    private float stickDeadZone = 0.35f;
    private boolean alwaysRun;

    /// The keys that jump. On-screen buttons should send the first.
    ///
    /// #### Parameters
    ///
    /// - `keys`: key codes
    public void setJumpKeys(int... keys) {
        jumpKeys = copy(keys);
    }

    /// The keys that fire.
    ///
    /// #### Parameters
    ///
    /// - `keys`: key codes
    public void setFireKeys(int... keys) {
        fireKeys = copy(keys);
    }

    /// The keys that dash.
    ///
    /// #### Parameters
    ///
    /// - `keys`: key codes
    public void setDashKeys(int... keys) {
        dashKeys = copy(keys);
    }

    /// Runs without holding a key, as touch players expect.
    ///
    /// #### Parameters
    ///
    /// - `alwaysRun`: true to always run
    public void setAlwaysRun(boolean alwaysRun) {
        this.alwaysRun = alwaysRun;
    }

    /// The key code an on-screen jump button should send.
    ///
    /// #### Returns
    ///
    /// a key code
    public int getJumpKey() {
        return jumpKeys.length == 0 ? ' ' : jumpKeys[0];
    }

    /// The key code an on-screen fire button should send.
    ///
    /// #### Returns
    ///
    /// a key code
    public int getFireKey() {
        return fireKeys.length == 0 ? 'x' : fireKeys[0];
    }

    /// The key code an on-screen dash button should send.
    ///
    /// #### Returns
    ///
    /// a key code
    public int getDashKey() {
        return dashKeys.length == 0 ? 'z' : dashKeys[0];
    }

    private static int[] copy(int[] a) {
        int[] c = new int[a.length];
        System.arraycopy(a, 0, c, 0, a.length);
        return c;
    }

    /// Reads the current input.
    ///
    /// #### Parameters
    ///
    /// - `in`: the view's input state
    ///
    /// #### Returns
    ///
    /// `Input` bits
    public int read(GameInput in) {
        int bits = 0;
        float ax = in.getAxisX();
        float ay = in.getAxisY();
        if (in.isGameKeyDown(Display.GAME_LEFT) || any(in, 'a', 'A') || ax < -stickDeadZone
                || in.isGamepadButtonDown(Gamepad.BUTTON_DPAD_LEFT)) {
            bits |= Input.LEFT;
        }
        if (in.isGameKeyDown(Display.GAME_RIGHT) || any(in, 'd', 'D') || ax > stickDeadZone
                || in.isGamepadButtonDown(Gamepad.BUTTON_DPAD_RIGHT)) {
            bits |= Input.RIGHT;
        }
        if (in.isGameKeyDown(Display.GAME_UP) || any(in, 'w', 'W') || ay < -stickDeadZone
                || in.isGamepadButtonDown(Gamepad.BUTTON_DPAD_UP)) {
            bits |= Input.UP;
        }
        if (in.isGameKeyDown(Display.GAME_DOWN) || any(in, 's', 'S') || ay > stickDeadZone
                || in.isGamepadButtonDown(Gamepad.BUTTON_DPAD_DOWN)) {
            bits |= Input.DOWN;
        }
        if (any(in, jumpKeys) || in.isGamepadButtonDown(Gamepad.BUTTON_A)) {
            bits |= Input.JUMP;
        }
        if (alwaysRun || any(in, runKeys) || in.isGamepadButtonDown(Gamepad.BUTTON_RIGHT_SHOULDER)) {
            bits |= Input.RUN;
        }
        if (any(in, dashKeys) || in.isGamepadButtonDown(Gamepad.BUTTON_B)) {
            bits |= Input.DASH;
        }
        if (any(in, fireKeys) || in.isGameKeyDown(Display.GAME_FIRE) || in.isGamepadButtonDown(Gamepad.BUTTON_X)) {
            bits |= Input.FIRE;
        }
        if (any(in, activateKeys) || in.isGamepadButtonDown(Gamepad.BUTTON_Y)) {
            bits |= Input.ACTIVATE;
        }
        if (any(in, altKeys) || in.isGamepadButtonDown(Gamepad.BUTTON_LEFT_SHOULDER)) {
            bits |= Input.ALT;
        }
        return bits;
    }

    private static boolean any(GameInput in, int... keys) {
        for (int i = 0; i < keys.length; i++) { // NOPMD ForLoopCanBeForeach - indexed: no iterator per tick, list may grow
            if (in.isKeyDown(keys[i])) {
                return true;
            }
        }
        return false;
    }
}
