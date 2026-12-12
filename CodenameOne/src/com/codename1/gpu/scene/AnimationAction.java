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
    AnimationMixer.Pose[] poses = new AnimationMixer.Pose[0];
    /// The playback position in seconds.
    public float time;
    /// Playback speed; negative plays backward.
    public float timeScale = 1f;
    /// Blend weight, 0 to 1. Actions on the same objects blend by weight; a
    /// fade scales it rather than replacing it, as in three.js.
    public float weight = 1f;
    /// Whether the action is paused in place.
    public boolean paused;
    /// Whether a finished action holds its last frame. When false, as in
    /// three.js, a finished action stops and stops contributing to the pose.
    public boolean clampWhenFinished;
    private int loop = LOOP_REPEAT;
    private int repetitions = Integer.MAX_VALUE;
    private boolean running;
    private float fade = 1f;
    float sampleTime;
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
    /// - `repetitions`: how many passes before the action finishes; 0 or less
    ///   is unlimited, as three.js `Infinity`. Ignored by `LOOP_ONCE`. In
    ///   `LOOP_PING_PONG` each direction is one pass, as in three.js.
    ///
    /// #### Returns
    ///
    /// this action
    public AnimationAction setLoop(int mode, int repetitions) {
        loop = mode;
        this.repetitions = repetitions <= 0 ? Integer.MAX_VALUE : repetitions;
        return this;
    }

    /// Sets the loop mode with unlimited repetitions.
    ///
    /// #### Parameters
    ///
    /// - `mode`: `LOOP_ONCE`, `LOOP_REPEAT` or `LOOP_PING_PONG`
    ///
    /// #### Returns
    ///
    /// this action
    public AnimationAction setLoop(int mode) {
        return setLoop(mode, 0);
    }

    /// Ramps the action in from nothing to its `weight` over some seconds.
    ///
    /// #### Parameters
    ///
    /// - `seconds`: the fade length
    ///
    /// #### Returns
    ///
    /// this action
    public AnimationAction fadeIn(float seconds) {
        return fadeTo(0f, 1f, seconds);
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
        return fadeTo(fade, 0f, seconds);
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

    private AnimationAction fadeTo(float from, float to, float seconds) {
        fadeFrom = from;
        fadeTo = to;
        fadeLength = Math.max(0.0001f, seconds);
        fadeLeft = fadeLength;
        fade = from;
        return this;
    }

    /// The weight this action contributes now: `weight` scaled by any fade,
    /// and 0 when it is not running, as three.js `getEffectiveWeight`.
    ///
    /// #### Returns
    ///
    /// the effective weight
    public float getEffectiveWeight() {
        return running ? Math.max(0f, weight * fade) : 0f;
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

    /// Advances time and the fade, and stores the sample time in the clip in
    /// `sampleTime`. Paused actions keep their pose and their fade.
    void advance(float dt) {
        if (!running || paused) {
            return;
        }
        if (fadeLeft > 0f) {
            fadeLeft = Math.max(0f, fadeLeft - dt);
            float k = 1f - fadeLeft / fadeLength;
            fade = fadeFrom + (fadeTo - fadeFrom) * k;
            if (fadeLeft == 0f && fadeTo == 0f) {
                running = false;
                fade = 1f;
                return;
            }
        }
        time += dt * timeScale;
        float d = clip.getDuration();
        if (d <= 0f) {
            sampleTime = 0f;
            return;
        }
        int passes = loop == LOOP_ONCE ? 1 : repetitions;
        float end = passes == Integer.MAX_VALUE ? Float.MAX_VALUE : passes * d;
        if (time >= end || time < 0f) {
            time = time < 0f ? 0f : end;
            boolean backward = loop == LOOP_PING_PONG && passes % 2 == 0;
            sampleTime = time == 0f || backward ? 0f : d;
            if (!clampWhenFinished) {
                running = false;
            }
            return;
        }
        if (loop == LOOP_PING_PONG) {
            float t = time % (2 * d);
            sampleTime = t > d ? 2 * d - t : t;
        } else {
            sampleTime = loop == LOOP_ONCE ? time : time % d;
        }
    }
}
