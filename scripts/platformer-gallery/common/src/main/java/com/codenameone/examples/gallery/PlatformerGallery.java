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

import com.codename1.system.Lifecycle;
import com.codename1.ui.CN;

/// Four games on one engine.
///
/// Every game is a few classes under its own package -- a level, its rules,
/// its camera and controls -- over the core `com.codename1.gaming.platformer`
/// engine. The rest is shared: `GameArt` loads any game's art by its file
/// prefix, `GameView` hosts the engine's view, `GameScreen` is the play
/// screen and `GalleryForm` the picker.
///
/// - `hollowdeep` -- a Metroidvania: a connected map, rooms the camera locks
///   to, a minimap, relics that open new areas and an aimed gun.
/// - `skyline` -- an auto-runner: one button, a procedural city, portrait.
/// - `cliffside` -- 2.5D: glTF characters in a perspective world.
/// - `duo` -- two players on one screen pushing crates onto plates.
///
/// `-Dgallery.game=<id>` opens a game straight away and `-Dgallery.demo=true`
/// plays its recorded run, for captures. On the web the same works as a link:
/// `?game=<id>&demo=1`.
public class PlatformerGallery extends Lifecycle {
    @Override
    public void runApp() {
        Sfx.load();
        String search = CN.getProperty("browser.window.location.search", null);
        String id = CN.getProperty("gallery.game", query(search, "game"));
        Game g = id == null ? null : Games.byId(id);
        if (g != null) {
            boolean demo = "true".equals(CN.getProperty("gallery.demo", null)) || "1".equals(query(search, "demo"));
            new GameScreen(g, 1, demo).show();
        } else {
            GalleryForm.show();
        }
    }

    /// The value of `name` in a URL query string, or null.
    static String query(String search, String name) {
        if (search == null) {
            return null;
        }
        String s = search.startsWith("?") ? search.substring(1) : search;
        int at = 0;
        while (at <= s.length()) {
            int end = s.indexOf('&', at);
            if (end < 0) {
                end = s.length();
            }
            String pair = s.substring(at, end);
            int eq = pair.indexOf('=');
            if (eq > 0 && pair.substring(0, eq).equals(name)) {
                return pair.substring(eq + 1);
            }
            at = end + 1;
        }
        return null;
    }
}
