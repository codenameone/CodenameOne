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

import com.codename1.io.Util;
import com.codename1.media.CompletionAwareSoundPoolPeer;
import com.codename1.media.VoiceCompletionListener;
import com.codename1.ui.Display;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;

/// Low latency `com.codename1.media.SoundPoolPeer` for the JavaScript port, built on
/// the browser's WebAudio API.
///
/// WebAudio exists on the page alone and the application runs in a worker, so the
/// audio context, the decoded clips and the voices are all on the page, behind the
/// `__cn1_sound_*` functions of `browser_bridge.js`, and this class knows them by
/// number. Opening the pool and loading a clip wait for the page. Playing and changing
/// a voice are sent without waiting, so that a sound never holds up a frame of a game.
///
/// A clip is decoded once, when it is loaded, and each play is a source, gain and
/// stereo panner of its own. That is dramatically lower latency than the
/// `MediaSoundPoolPeer` fallback (which drives hidden `<audio>` elements), which is why
/// `com.codename1.gaming.SoundPool#isNativeAccelerated()` reports {@code true} here.
///
/// WebAudio voices are fire and forget: a source node cannot be paused and resumed
/// once started, so `#pauseVoice(int)` stops the voice and `#resumeVoice(int)` is a
/// no-op. Whole pool suspend/resume (`#autoPause()` / `#autoResume()`), used when the
/// tab is backgrounded, is supported.
class WebAudioSoundPool implements CompletionAwareSoundPoolPeer {
    private final HTML5Implementation impl;
    /// The number of this pool on the page.
    private final int pool;
    private final int maxStreams;
    private final Set<Integer> voices = new HashSet<Integer>();
    /// Voices that were told to stop, whose end is not reported.
    private final Set<Integer> stopped = new HashSet<Integer>();
    private int nextVoiceId = 1;
    private boolean listening;
    private boolean released;
    private VoiceCompletionListener completionListener;

    private WebAudioSoundPool(HTML5Implementation impl, int pool, int maxStreams) {
        this.impl = impl;
        this.pool = pool;
        this.maxStreams = maxStreams < 1 ? 1 : maxStreams;
    }

    /// Creates a WebAudio pool, or returns null if WebAudio is unavailable (in which
    /// case `com.codename1.gaming.SoundPool` uses the cross platform fallback).
    static WebAudioSoundPool tryCreate(HTML5Implementation impl, int maxStreams) {
        int pool = open();
        return pool == 0 ? null : new WebAudioSoundPool(impl, pool, maxStreams);
    }

    @Override
    public synchronized void setVoiceCompletionListener(VoiceCompletionListener listener) {
        this.completionListener = listener;
    }

    @Override
    public Object loadSound(InputStream data, String mimeType) throws IOException {
        final byte[] bytes = Util.readInputStream(data);
        Util.cleanup(data);
        final int[] is = new int[1];
        Runnable decode = new Runnable() {
            @Override
            public void run() {
                is[0] = load(pool, bytes);
            }
        };
        if (Display.getInstance().isEdt()) {
            // The page takes its time for a long clip, and what is on the screen goes on meanwhile.
            Display.getInstance().invokeAndBlock(decode);
        } else {
            decode.run();
        }
        int sound = is[0];
        if (sound == 0) {
            throw new IOException("WebAudio failed to decode sound");
        }
        return Integer.valueOf(sound);
    }

    @Override
    public Object loadSound(String uri) throws IOException {
        InputStream in = impl.getResourceAsStream(null, uri);
        if (in == null) {
            throw new IOException("Sound resource not found: " + uri);
        }
        return loadSound(in, null);
    }

    @Override
    public synchronized int play(Object soundHandle, float volume, float pan, float rate, int loop) {
        if (released || soundHandle == null || voices.size() >= maxStreams) {
            return -1;
        }
        int vid = nextVoiceId++;
        voices.add(Integer.valueOf(vid));
        start(pool, vid, ((Integer) soundHandle).intValue(), volume, pan, rate, loop);
        if (!listening) {
            listening = true;
            new Thread("CN1SoundPool-voices") {
                @Override
                public void run() {
                    while (hearEnds()) {
                        // hearEnds() waits for the page
                    }
                }
            }.start();
        }
        return vid;
    }

    /// Waits until voices ended, and says whether there are others to wait for.
    private boolean hearEnds() {
        String[] ids = Util.split(awaitEnds(pool), ",");
        for (int i = 0; i < ids.length; i++) {
            if (ids[i].length() > 0) {
                voiceEnded(Integer.valueOf(ids[i]));
            }
        }
        synchronized (this) {
            listening = !released && !voices.isEmpty();
            return listening;
        }
    }

    private void voiceEnded(Integer id) {
        VoiceCompletionListener notify;
        synchronized (this) {
            if (!voices.remove(id)) {
                return;
            }
            notify = stopped.remove(id) ? null : completionListener;
        }
        if (notify != null) {
            notify.onVoiceComplete(id.intValue());
        }
    }

    private synchronized void change(int voiceId, String what, float value) {
        if (voices.contains(Integer.valueOf(voiceId))) {
            set(pool, voiceId, what, value);
        }
    }

    @Override
    public void setVolume(int voiceId, float volume) {
        change(voiceId, "volume", volume);
    }

    @Override
    public void setRate(int voiceId, float rate) {
        change(voiceId, "rate", rate);
    }

    @Override
    public void setPan(int voiceId, float pan) {
        change(voiceId, "pan", pan);
    }

    @Override
    public void pauseVoice(int voiceId) {
        // WebAudio source nodes cannot pause/resume; stop the voice instead.
        stopVoice(voiceId);
    }

    @Override
    public void resumeVoice(int voiceId) {
        // no-op: a stopped one shot voice cannot be resumed
    }

    @Override
    public synchronized void stopVoice(int voiceId) {
        Integer id = Integer.valueOf(voiceId);
        if (voices.contains(id) && stopped.add(id)) {
            set(pool, voiceId, "stop", 0);
        }
    }

    @Override
    public synchronized void stopAll() {
        for (Integer id : voices) {
            if (stopped.add(id)) {
                set(pool, id.intValue(), "stop", 0);
            }
        }
    }

    @Override
    public void autoPause() {
        control(pool, "pause", 0);
    }

    @Override
    public void autoResume() {
        control(pool, "resume", 0);
    }

    @Override
    public void unloadSound(Object soundHandle) {
        if (soundHandle != null) {
            control(pool, "unload", ((Integer) soundHandle).intValue());
        }
    }

    @Override
    public synchronized void release() {
        released = true;
        voices.clear();
        stopped.clear();
        control(pool, "release", 0);
    }

    // ---- The page's side, see port.js and browser_bridge.js --------------------

    /// The number of a new pool, or 0 where the browser has no WebAudio.
    private static native int open();

    /// Decodes a clip and answers with its number, or 0 for one the browser cannot decode.
    private static native int load(int pool, byte[] data);

    private static native void start(int pool, int voice, int sound, double volume, double pan, double rate, int loop);

    private static native void set(int pool, int voice, String what, double value);

    private static native void control(int pool, String what, int sound);

    /// Waits until at least one voice has ended, and answers with their numbers, separated by commas.
    private static native String awaitEnds(int pool);
}
