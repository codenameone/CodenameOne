/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.gpu.scene;

/// Playback state of one clip in an `AnimationMixer`, as three.js
/// `AnimationAction`.
public final class AnimationAction {
    /// Play the clip once and stop on its last frame (three.js `LoopOnce`).
    public static final int LOOP_ONCE = 2200;
    /// Play the clip repeatedly (three.js `LoopRepeat`).
    public static final int LOOP_REPEAT = 2201;
    /// Play forward then backward repeatedly (three.js `LoopPingPong`).
    public static final int LOOP_PING_PONG = 2202;

    final AnimationClip clip;
    /// The playback position in seconds.
    public float time;
    /// Playback speed; negative plays backward.
    public float timeScale = 1f;
    /// Blend weight, 0 to 1. Actions on the same objects blend by weight.
    public float weight = 1f;
    /// Whether the action is paused in place.
    public boolean paused;
    /// Whether a `LOOP_ONCE` action holds its last frame when done.
    public boolean clampWhenFinished = true;
    private int loop = LOOP_REPEAT;
    private boolean running;
    private float fadeFrom;
    private float fadeTo;
    private float fadeLeft;
    private float fadeLength;

    AnimationAction(AnimationClip clip) {
        this.clip = clip;
    }

    /// Starts playing.
    ///
    /// #### Returns
    ///
    /// this action
    public AnimationAction play() {
        running = true;
        paused = false;
        return this;
    }

    /// Stops and rewinds.
    ///
    /// #### Returns
    ///
    /// this action
    public AnimationAction stop() {
        running = false;
        time = 0f;
        return this;
    }

    /// Rewinds without stopping.
    ///
    /// #### Returns
    ///
    /// this action
    public AnimationAction reset() {
        time = 0f;
        paused = false;
        return this;
    }

    /// Sets the loop mode.
    ///
    /// #### Parameters
    ///
    /// - `mode`: `LOOP_ONCE`, `LOOP_REPEAT` or `LOOP_PING_PONG`
    ///
    /// - `repetitions`: ignored; kept for the three.js signature
    ///
    /// #### Returns
    ///
    /// this action
    public AnimationAction setLoop(int mode, int repetitions) {
        loop = mode;
        return this;
    }

    /// Ramps the weight from 0 to its value over some seconds.
    ///
    /// #### Parameters
    ///
    /// - `seconds`: the fade length
    ///
    /// #### Returns
    ///
    /// this action
    public AnimationAction fadeIn(float seconds) {
        return fade(0f, 1f, seconds);
    }

    /// Ramps the weight to 0 over some seconds, then stops.
    ///
    /// #### Parameters
    ///
    /// - `seconds`: the fade length
    ///
    /// #### Returns
    ///
    /// this action
    public AnimationAction fadeOut(float seconds) {
        return fade(weight, 0f, seconds);
    }

    /// Fades this action out and another in over the same time.
    ///
    /// #### Parameters
    ///
    /// - `other`: the action to fade in; it is started
    ///
    /// - `seconds`: the fade length
    ///
    /// #### Returns
    ///
    /// this action
    public AnimationAction crossFadeTo(AnimationAction other, float seconds) {
        other.reset().play().fadeIn(seconds);
        return fadeOut(seconds);
    }

    private AnimationAction fade(float from, float to, float seconds) {
        fadeFrom = from;
        fadeTo = to;
        fadeLength = Math.max(0.0001f, seconds);
        fadeLeft = fadeLength;
        weight = from;
        return this;
    }

    /// Whether the action is playing.
    ///
    /// #### Returns
    ///
    /// true while running
    public boolean isRunning() {
        return running && !paused;
    }

    /// The clip played.
    ///
    /// #### Returns
    ///
    /// the clip
    public AnimationClip getClip() {
        return clip;
    }

    /// Advances time and the fade; returns the sample time in the clip.
    float advance(float dt) {
        if (fadeLeft > 0f) {
            fadeLeft = Math.max(0f, fadeLeft - dt);
            float k = 1f - fadeLeft / fadeLength;
            weight = fadeFrom + (fadeTo - fadeFrom) * k;
            if (fadeLeft == 0f && fadeTo == 0f) {
                running = false;
            }
        }
        float d = clip.getDuration();
        if (!paused) {
            time += dt * timeScale;
        }
        if (d <= 0f) {
            return 0f;
        }
        if (loop == LOOP_ONCE) {
            if (time >= d || time < 0f) {
                time = Math.max(0f, Math.min(d, time));
                if (!clampWhenFinished) {
                    running = false;
                }
            }
            return time;
        }
        if (loop == LOOP_PING_PONG) {
            float t = time % (2 * d);
            if (t < 0f) {
                t += 2 * d;
            }
            return t > d ? 2 * d - t : t;
        }
        float t = time % d;
        return t < 0f ? t + d : t;
    }
}
