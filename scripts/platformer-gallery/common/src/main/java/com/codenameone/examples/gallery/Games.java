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

import com.codenameone.examples.gallery.cliffside.Cliffside;
import com.codenameone.examples.gallery.duo.CrateDuo;
import com.codenameone.examples.gallery.hollowdeep.Hollowdeep;
import com.codenameone.examples.gallery.skyline.SkylineSprint;

/// The games, in picker order.
public final class Games {
    private static Game[] all;

    private Games() {
    }

    /// Every game.
    public static Game[] all() {
        if (all == null) {
            all = new Game[] {new Hollowdeep(), new SkylineSprint(), new Cliffside(), new CrateDuo()};
        }
        return all;
    }

    /// The game with `id`, or null.
    public static Game byId(String id) {
        Game[] g = all();
        for (int i = 0; i < g.length; i++) {
            if (g[i].id().equals(id)) {
                return g[i];
            }
        }
        return null;
    }
}
