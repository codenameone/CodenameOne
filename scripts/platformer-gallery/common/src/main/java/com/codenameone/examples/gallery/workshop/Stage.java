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

import com.codename1.gaming.platformer.LevelData;
import com.codename1.gaming.platformer.PlatformWorld;
import com.codenameone.examples.gallery.Game;
import com.codenameone.examples.gallery.GameArt;
import com.codenameone.examples.gallery.GameView;

/// One Workshop page's level: a game made of parts -- a level, art, a setup
/// for the view, a script that plays it and a line for the HUD -- so each
/// page shows one engine feature on its own.
final class Stage extends Game {
    /// Sets the view up.
    interface Setup {
        void configure(GameView view);
    }

    /// Plays the stage: the input for a tick.
    interface Script {
        int input(GameView view, int tick);
    }

    /// The HUD line.
    interface Hud {
        String line(GameView view);
    }

    private final String id;
    private final String prefix;
    private final LevelData level;
    private final GameArt art;
    private final double rows;
    private Setup setup;
    private Script script;
    private Hud hud;
    private GameView view;

    Stage(String id, String prefix, LevelData level, GameArt art, double rows) {
        this.id = id;
        this.prefix = prefix;
        this.level = level;
        this.art = art;
        this.rows = rows;
    }

    Stage setup(Setup s) {
        setup = s;
        return this;
    }

    Stage script(Script s) {
        script = s;
        return this;
    }

    Stage hud(Hud h) {
        hud = h;
        return this;
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public String title() {
        return "Workshop";
    }

    @Override
    public String tagline() {
        return "";
    }

    @Override
    public String[] features() {
        return new String[0];
    }

    @Override
    public String prefix() {
        return prefix;
    }

    @Override
    protected GameArt createArt() {
        return art != null ? art : super.createArt();
    }

    @Override
    public double visibleRows() {
        return rows;
    }

    @Override
    public PlatformWorld createWorld(long seed) {
        return level.createWorld(seed);
    }

    @Override
    public void configure(GameView v) {
        view = v;
        if (setup != null) {
            setup.configure(v);
        }
    }

    @Override
    public void touchControls(GameView v, com.codename1.gaming.TouchControls tc, float unit) {
        // A stage plays itself; there is nothing for a thumb to do.
    }

    @Override
    public int[] input(GameView v, int local) {
        return new int[] {script == null ? local : script.input(v, v.getWorld().getTick())};
    }

    @Override
    public String hud(PlatformWorld w) {
        return hud == null || view == null ? "" : hud.line(view);
    }

    @Override
    public String finishLine(PlatformWorld w) {
        return "";
    }
}
