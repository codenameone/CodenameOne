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

import com.codename1.gaming.GameCamera;
import com.codename1.gaming.platformer.WorldEvent;

/// "Juice": what the player sees and hears when something happens, chosen per
/// `WorldEvent` type -- the role of Corgi Engine's MMFeedbacks.
///
/// A `Reaction` bundles a camera shake, a screen flash, a sound name and a
/// particle burst. `PlatformView` runs every event of every tick through
/// `#react`, which shakes the `GameCamera` and hands the sound and the burst
/// to a `Sink` the game supplies (a `com.codename1.gaming.SoundPool`, a
/// `com.codename1.gaming.ParticleEmitter`, a haptic tap). The defaults make a
/// level feel alive before any tuning: landings thud, stomps pop, hits shake.
public class Feedback {
    private final Reaction[] reactions = new Reaction[32];
    private int flashColor;
    private double flashTime;
    private double flashDuration;
    private double intensity = 1;

    /// Receives what a reaction plays.
    public interface Sink {
        /// Plays a named sound.
        ///
        /// #### Parameters
        ///
        /// - `name`: the reaction's sound name
        /// - `x`: where in the world, pixels
        /// - `y`: where in the world, pixels
        void sound(String name, double x, double y);

        /// Bursts particles.
        ///
        /// #### Parameters
        ///
        /// - `x`: where in the world, pixels
        /// - `y`: where in the world, pixels
        /// - `count`: how many
        /// - `color`: ARGB
        void burst(double x, double y, int count, int color);
    }

    /// What one kind of event does.
    public static final class Reaction {
        double shake;
        double shakeSeconds;
        int flash;
        double flashSeconds;
        String sound;
        int particles;
        int particleColor = 0xffffffff;
        boolean playerOnly;

        /// Shakes the camera.
        ///
        /// #### Parameters
        ///
        /// - `pixels`: the amplitude
        /// - `seconds`: the duration
        ///
        /// #### Returns
        ///
        /// this reaction
        public Reaction shake(double pixels, double seconds) {
            shake = pixels;
            shakeSeconds = seconds;
            return this;
        }

        /// Flashes the screen.
        ///
        /// #### Parameters
        ///
        /// - `argb`: the color; its alpha is the strongest opacity
        /// - `seconds`: the fade time
        ///
        /// #### Returns
        ///
        /// this reaction
        public Reaction flash(int argb, double seconds) {
            flash = argb;
            flashSeconds = seconds;
            return this;
        }

        /// Plays a sound.
        ///
        /// #### Parameters
        ///
        /// - `name`: passed to the `Sink`
        ///
        /// #### Returns
        ///
        /// this reaction
        public Reaction sound(String name) {
            sound = name;
            return this;
        }

        /// Bursts particles.
        ///
        /// #### Parameters
        ///
        /// - `count`: how many
        /// - `argb`: their color
        ///
        /// #### Returns
        ///
        /// this reaction
        public Reaction particles(int count, int argb) {
            particles = count;
            particleColor = argb;
            return this;
        }

        /// Limits the shake and flash to events about the player, so an enemy
        /// landing off screen does not rattle the camera.
        ///
        /// #### Returns
        ///
        /// this reaction
        public Reaction playerOnly() {
            playerOnly = true;
            return this;
        }
    }

    /// Creates feedback with the stock reactions.
    public Feedback() {
        on(WorldEvent.JUMP).sound("jump").particles(4, 0xffd8d0c0).playerOnly();
        on(WorldEvent.LAND).sound("land").particles(6, 0xffd8d0c0).playerOnly();
        on(WorldEvent.PICKUP).sound("pickup").particles(8, 0xffffd34d);
        on(WorldEvent.HURT).sound("hurt").shake(5, 0.25).flash(0x38ff2020, 0.12).playerOnly();
        on(WorldEvent.DEATH).sound("death").shake(8, 0.4).particles(18, 0xffff5050);
        on(WorldEvent.STOMP).sound("stomp").shake(3, 0.12).particles(10, 0xffffffff);
        on(WorldEvent.FIRE).sound("fire");
        on(WorldEvent.IMPACT).sound("impact").particles(6, 0xffffe0a0);
        on(WorldEvent.CHECKPOINT).sound("checkpoint").flash(0x44ffffff, 0.3).particles(14, 0xff7cf0a0);
        on(WorldEvent.BOUNCE).sound("bounce").particles(6, 0xffffffff);
        on(WorldEvent.OPEN).sound("open").shake(2, 0.15);
        on(WorldEvent.CRUMBLE).sound("crumble").shake(2, 0.2).particles(10, 0xffa08060);
        on(WorldEvent.DASH).sound("dash").particles(6, 0xff9fd8ff).playerOnly();
        on(WorldEvent.COMPLETE).sound("complete").flash(0x88ffffff, 0.6).particles(30, 0xffffd34d);
        on(WorldEvent.GAME_OVER).sound("gameover").flash(0xaa000000, 1.2);
        on(WorldEvent.SWITCH).sound("switch").shake(1, 0.1);
    }

    /// The reaction to an event type, created empty if it had none.
    ///
    /// #### Parameters
    ///
    /// - `eventType`: a `WorldEvent` constant
    ///
    /// #### Returns
    ///
    /// the reaction to configure
    public final Reaction on(int eventType) {
        int i = eventType & 31;
        if (reactions[i] == null) {
            reactions[i] = new Reaction();
        }
        return reactions[i];
    }

    /// Removes the reaction to an event type.
    ///
    /// #### Parameters
    ///
    /// - `eventType`: a `WorldEvent` constant
    public void off(int eventType) {
        reactions[eventType & 31] = null;
    }

    /// Scales every shake and flash, for an accessibility "reduce motion" setting.
    ///
    /// #### Parameters
    ///
    /// - `intensity`: 0 for none, 1 for full
    public void setIntensity(double intensity) {
        this.intensity = Math.max(0, intensity);
    }

    /// How strong shakes, flashes and particle bursts are.
    ///
    /// #### Returns
    ///
    /// 0 for none, 1 for full
    public double getIntensity() {
        return intensity;
    }

    /// Plays an event.
    ///
    /// #### Parameters
    ///
    /// - `e`: the event
    /// - `aboutPlayer`: whether the player is its subject
    /// - `camera`: shaken, may be null
    /// - `sink`: receives sounds and particles, may be null
    public void react(WorldEvent e, boolean aboutPlayer, GameCamera camera, Sink sink) {
        Reaction r = reactions[e.getType() & 31];
        if (r == null) {
            return;
        }
        double x = e.getX() / 65536.0;
        double y = e.getY() / 65536.0;
        if (sink != null) {
            if (r.sound != null) {
                sink.sound(r.sound, x, y);
            }
            if (r.particles > 0) {
                sink.burst(x, y, r.particles, r.particleColor);
            }
        }
        if (r.playerOnly && !aboutPlayer) {
            return;
        }
        if (camera != null && r.shake > 0 && intensity > 0) {
            camera.shake(r.shake * intensity, r.shakeSeconds);
        }
        if (r.flashSeconds > 0 && intensity > 0) {
            flashColor = r.flash;
            flashDuration = r.flashSeconds;
            flashTime = r.flashSeconds;
        }
    }

    /// Fades the flash.
    ///
    /// #### Parameters
    ///
    /// - `seconds`: time since the last frame
    public void update(double seconds) {
        flashTime = Math.max(0, flashTime - seconds);
    }

    /// The flash color with its current opacity, 0 when none is showing.
    ///
    /// #### Returns
    ///
    /// ARGB
    public int getFlash() {
        if (flashTime <= 0 || flashDuration <= 0) {
            return 0;
        }
        int a = (int) (((flashColor >>> 24) & 0xff) * (flashTime / flashDuration) * Math.min(1, intensity));
        return (a << 24) | (flashColor & 0xffffff);
    }
}
