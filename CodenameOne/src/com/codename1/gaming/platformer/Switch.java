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

/// A lever or a pressure plate on a channel.
///
/// A lever toggles its channel when the player presses `Input#ACTIVATE` at it; a
/// plate (`plate = true`) holds the channel on while any actor stands on it.
@com.codename1.impl.SharedWithBackend
public class Switch extends LevelEntity {
    private final int channel;
    private final boolean plate;
    private boolean pressed;
    private boolean on;

    /// Creates a switch.
    ///
    /// #### Parameters
    ///
    /// - `id`: the id
    /// - `x`: left, fixed point
    /// - `y`: top, fixed point
    /// - `w`: width, fixed point
    /// - `h`: height, fixed point
    /// - `channel`: the channel, 0 to 31
    /// - `plate`: true for a pressure plate, false for a lever
    public Switch(String id, int x, int y, int w, int h, int channel, boolean plate) {
        super(id, plate ? "plate" : "lever", x, y, w, h);
        this.channel = channel;
        this.plate = plate;
    }

    @Override
    public int getPhase() {
        return on ? 1 : 0;
    }

    @Override
    public void step(PlatformWorld world) {
        if (plate) {
            if (!pressed) {
                java.util.List<LevelEntity> es = world.getEntities();
                for (int i = 0; i < es.size() && !pressed; i++) {
                    LevelEntity e = es.get(i);
                    if (e instanceof PushBlock && e.isActive() && !((PushBlock) e).isMoving()
                            && e.x < x + w && e.x + e.w > x && e.y < y + h && e.y + e.h > y) {
                        pressed = true;
                    }
                }
            }
            if (on != pressed) {
                on = pressed;
                // Plates on one channel are an OR: letting go of one leaves
                // the channel on while another plate of it is still held, so
                // two players can hand a gate over without it slamming shut.
                if (on || !otherPlateHeld(world)) {
                    world.setChannel(channel, on);
                }
                world.emit(WorldEvent.SWITCH, x + w / 2, y, getId(), on ? "on" : "off");
            }
            pressed = false;
        }
    }

    private boolean otherPlateHeld(PlatformWorld world) {
        java.util.List<LevelEntity> es = world.getEntities();
        for (int i = 0; i < es.size(); i++) {
            LevelEntity e = es.get(i);
            if (e != this && e instanceof Switch) { // NOPMD CompareObjectsWithEquals - identity: skip this very switch
                Switch o = (Switch) e;
                if (o.plate && o.channel == channel && o.on) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public void onTouch(PlatformWorld world, Actor c) {
        if (plate) {
            pressed = true;
        } else if (world.isPlayer(c) && c.pressed(Input.ACTIVATE)) {
            on = !on;
            world.setChannel(channel, on);
            world.emit(WorldEvent.SWITCH, x + w / 2, y, getId(), on ? "on" : "off");
        }
    }

    @Override
    public long hashState(long h) {
        return Ability.mix(Ability.mix(super.hashState(h), on ? 1 : 0), pressed ? 1 : 0);
    }
}
