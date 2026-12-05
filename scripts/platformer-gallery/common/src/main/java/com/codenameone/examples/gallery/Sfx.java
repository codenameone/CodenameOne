/*
 * Copyright (c) 2026, Codename One and/or its affiliates.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package com.codenameone.examples.gallery;

import com.codename1.gaming.SoundEffect;
import com.codename1.gaming.SoundPool;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/// The game's sounds, by the names `com.codename1.gaming.platformer.view.Feedback`
/// asks for. They are the Ledge template's sounds, synthesised by its
/// `tools/make-art.py`; every game here shares them.
public final class Sfx {
    private static final String[] NAMES = {"jump", "land", "coin", "gem", "hurt", "death", "stomp", "fire",
        "impact", "checkpoint", "bounce", "open", "crumble", "dash", "complete", "gameover", "switch",
        "pickup", "ui"};
    /// The shortest gap between two plays of one sound, in milliseconds, so a
    /// row of coins sounds like a run of notes and not a buzz.
    private static final int MIN_GAP = 45;
    private static final Map<String, SoundEffect> EFFECTS = new HashMap<String, SoundEffect>();
    private static final Map<String, Long> LAST = new HashMap<String, Long>();
    private static SoundPool pool;
    private static boolean muted;

    private Sfx() {
    }

    /// Loads every sound once. Harmless to call again, and silent where the port
    /// has no low-latency audio.
    public static void load() {
        if (pool != null) {
            return;
        }
        try {
            SoundPool created = SoundPool.create(12);
            if (!created.isNativeAccelerated()) {
                return;
            }
            for (String n : NAMES) {
                // CN, not Class: on ParparVM (iOS) Class.getResourceAsStream does not
                // read the application's bundled files and answers null.
                InputStream in = com.codename1.ui.CN.getResourceAsStream("/sfx_" + n + ".wav");
                if (in != null) {
                    EFFECTS.put(n, created.load(in, "audio/wav"));
                }
            }
            pool = created;
        } catch (Throwable unavailable) {
            pool = null;
        }
    }

    public static boolean isMuted() {
        return muted;
    }

    public static void setMuted(boolean m) {
        muted = m;
    }

    /// Plays a sound at full volume.
    public static void play(String name) {
        play(name, 1f, 1f);
    }

    /// Plays a sound. Unknown names are ignored.
    public static void play(String name, float volume, float rate) {
        if (muted || pool == null) {
            return;
        }
        SoundEffect fx = EFFECTS.get(name);
        if (fx == null) {
            return;
        }
        long now = System.currentTimeMillis();
        Long last = LAST.get(name);
        if (last != null && now - last.longValue() < MIN_GAP) {
            return;
        }
        LAST.put(name, Long.valueOf(now));
        try {
            pool.play(fx, volume, 0f, rate, 0);
        } catch (Throwable ignored) {
            // Sound is decoration; a failure must never stop a run.
        }
    }
}
