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
package com.codename1.impl.html5;

import com.codename1.impl.PushAudioOutput;
import com.codename1.media.audio.AudioRenderCallback;

/// Real-time output for `com.codename1.media.audio.AudioContext` in the
/// browser. The graph renders in Java like on every other port, so a graph
/// sounds the same here as on a device; the browser only plays the result.
///
/// Web Audio exists on the page alone and the application runs in a worker, so
/// the browser's context is behind the `__cn1_audio_*` functions of
/// `browser_bridge.js` and known here by number.
///
/// Each rendered block becomes a browser `AudioBuffer` started at the exact
/// end of the previous one on the browser's own clock, which joins them
/// without a seam. The render thread stays [#AHEAD_SECONDS] ahead of what the
/// browser is playing. A browser that blocks audio until the user interacts
/// keeps the context suspended; it starts with the first tap or key, as all
/// Web Audio does.
final class HTML5AudioOutput extends PushAudioOutput {
    private static final double AHEAD_SECONDS = 0.06;
    private final int id;
    /// How far ahead the page said the sound was, in seconds, and when it said so.
    private double ahead;
    private long at;
    /// How often in a row the page had no room.
    private int refused;

    private HTML5AudioOutput(int id, int rate, int channels, AudioRenderCallback cb) {
        super(rate, channels, cb);
        this.id = id;
    }

    static HTML5AudioOutput open(int sampleRate, int channels, AudioRenderCallback cb) {
        int id = openContext(sampleRate);
        if (id == 0) {
            return null;
        }
        HTML5AudioOutput out = new HTML5AudioOutput(id, (int) ask(id, "rate"), channels == 1 ? 1 : 2, cb);
        out.startThread();
        return out;
    }

    @Override
    protected int offer(float[] pcm, int offset, int frames) {
        // Asking the page takes a message there and back, so it is asked only when there may be room.
        long since = System.currentTimeMillis() - at;
        // The clock of the device can be set back, and then only the page knows.
        if (since >= 0 && ahead - since / 1000.0 > AHEAD_SECONDS) {
            return 0;
        }
        // A context the browser holds back stands still, and is asked less and less often.
        if (since >= 0 && refused > 1 && since < Math.min(100, 5 << Math.min(refused, 5))) {
            return 0;
        }
        double is = push(id, pcm, offset, frames, getChannels(), AHEAD_SECONDS);
        at = System.currentTimeMillis();
        ahead = Math.abs(is);
        // Below 0 it had no room after all, as while the browser holds audio back.
        refused = is < 0 ? refused + 1 : 0;
        return is < 0 ? 0 : frames;
    }

    @Override
    protected int idleSleepMillis() {
        return 5;
    }

    @Override
    protected void nativeStart() {
        control(id, "resume");
    }

    @Override
    protected void nativeStop() {
        control(id, "pause");
    }

    @Override
    protected void nativeClose() {
        control(id, "close");
    }

    @Override
    public double getOutputLatency() {
        return AHEAD_SECONDS + ask(id, "latency");
    }

    // ---- The page's side, see port.js and browser_bridge.js --------------------

    /// The number of a new context, or 0 where the browser has none.
    private static native int openContext(int rate);

    /// Its sample rate or its latency in seconds.
    private static native double ask(int id, String what);

    /// Queues a block and answers how many seconds of sound are queued then. Where more than `most` are queued
    /// already it is not taken, and the answer is that number below 0.
    private static native double push(int id, float[] pcm, int offset, int frames, int channels, double most);

    private static native void control(int id, String what);
}
