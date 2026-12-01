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
package com.codenameone.examples.gallery.workshop;

import com.codename1.gaming.SpriteSheet;
import com.codename1.gaming.platformer.Actor;
import com.codename1.gaming.platformer.Entity;
import com.codename1.gaming.platformer.MovingPlatform;
import com.codename1.gaming.platformer.TileGrid;
import com.codename1.gaming.platformer.view.ActorAnimator;
import com.codename1.gaming.platformer.view.ProceduralArt;
import com.codename1.ui.Image;
import com.codenameone.examples.gallery.GameArt;

/// Art with no files: everything comes from the engine's `ProceduralArt`,
/// drawn at the gallery's art scale, in one of a few palettes.
final class CodeArt extends GameArt {
    /// Ground, its lit top edge, the accent and the sky, per palette.
    static final int[][] PALETTES = {
        {0x3d5a80, 0x98c1d9, 0xffd166, 0x1b2a41},
        {0x6a994e, 0xa7c957, 0xf28482, 0xd8f0dc},
        {0x7b2cbf, 0xc77dff, 0x80ffdb, 0x240046},
        {0x9c6644, 0xddb892, 0x4cc9f0, 0xf3e3c8},
    };
    private final ProceduralArt art = new ProceduralArt(16 * ART_SCALE);

    CodeArt() {
        super("none");
        palette(0);
    }

    void palette(int i) {
        int[] p = PALETTES[i % PALETTES.length];
        art.setPalette(p[0], p[1], p[2]);
    }

    @Override
    public Image tile(TileGrid g, int c, int r) {
        return art.tile(g, c, r);
    }

    @Override
    public SpriteSheet sheet(Actor a) {
        return art.sheet(a);
    }

    @Override
    public ActorAnimator animator(Actor a) {
        return art.animator(a);
    }

    @Override
    public Image entity(Entity e, int tick) {
        return art.entity(e, tick);
    }

    @Override
    public Image platform(MovingPlatform p) {
        return art.platform(p);
    }

    @Override
    public Image goal(int width, int height, int tick) {
        return art.goal(width, height, tick);
    }
}
