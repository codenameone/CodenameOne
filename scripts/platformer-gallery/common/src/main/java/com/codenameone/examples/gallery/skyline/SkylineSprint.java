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
package com.codenameone.examples.gallery.skyline;

import com.codename1.gaming.TouchControls;
import com.codename1.gaming.platformer.Actor;
import com.codename1.gaming.platformer.GameRules;
import com.codename1.gaming.platformer.Input;
import com.codename1.gaming.platformer.LevelData;
import com.codename1.gaming.platformer.PlatformWorld;
import com.codenameone.examples.gallery.Game;
import com.codenameone.examples.gallery.GameView;

/// An auto-runner across a night city's rooftops: the runner never stops,
/// and the one thing you do is jump (and, holding down, slide).
///
/// What it shows of the engine: a level generated from a seed (`City`),
/// `GameRules` keeping the distance in a counter and ending the run on the
/// first hit (`endGame`), input that is not a joystick at all, and a
/// camera for a phone held upright (`setMinVisibleColumns`).
public class SkylineSprint extends Game {
    /// The counter holding the distance, in tiles.
    public static final int DISTANCE = 0;
    private static final int LENGTH = 900;

    @Override
    public String id() {
        return "skyline";
    }

    @Override
    public String title() {
        return "Skyline Sprint";
    }

    @Override
    public String tagline() {
        return "One button. A city that is never the same twice. How far can you run?";
    }

    @Override
    public String[] features() {
        return new String[] {"Auto-runner", "Procedural", "One button", "Portrait"};
    }

    @Override
    public String prefix() {
        return "ss";
    }

    @Override
    public boolean portrait() {
        return true;
    }

    @Override
    public PlatformWorld createWorld(long seed) {
        PlatformWorld w = LevelData.parse(City.build(seed, LENGTH)).createWorld(seed);
        w.setRules(new Distance());
        return w;
    }

    @Override
    public double visibleRows() {
        return 10;
    }

    @Override
    public float[] parallax() {
        return new float[] {0.05f, 0.25f, 0.5f};
    }

    @Override
    public void configure(GameView view) {
        // Upright, the screen is narrow: always show enough of what is coming.
        view.setMinVisibleColumns(13);
        view.getPlatformCamera().setLookAhead(0.3);
    }

    @Override
    public void touchControls(GameView view, TouchControls tc, float unit) {
        tc.addButton('s', unit * 0.9f, TouchControls.LEFT, TouchControls.BOTTOM, unit * 0.5f, unit * 0.5f)
                .setLabel("SLIDE");
        tc.addButton(' ', unit * 1.1f, TouchControls.RIGHT, TouchControls.BOTTOM, unit * 0.5f, unit * 0.5f)
                .setLabel("JUMP");
    }

    @Override
    public int[] input(GameView view, int local) {
        int bits = Input.RIGHT | Input.RUN;
        if ((local & (Input.JUMP | Input.UP)) != 0) {
            bits |= Input.JUMP;
        }
        if ((local & Input.DOWN) != 0) {
            bits |= Input.DOWN;
        }
        return new int[] {bits};
    }

    @Override
    public String hud(PlatformWorld w) {
        return w.getCounter(DISTANCE) + " m   Chips " + w.getCoins();
    }

    @Override
    public String finishTitle(PlatformWorld w) {
        return w.isComplete() ? "Made it across!" : "Wiped out";
    }

    @Override
    public String finishLine(PlatformWorld w) {
        return w.getCounter(DISTANCE) + " m and " + w.getCoins() + " chips";
    }

    /// Distance in a counter, and the first hit ends the run.
    static final class Distance extends GameRules {
        @Override
        public void onStep(PlatformWorld world) {
            Actor p = world.getPlayer();
            if (p != null && p.isAlive()) {
                int col = (p.getBody().x / world.getGrid().getTileSize());
                if (col > world.getCounter(DISTANCE)) {
                    world.setCounter(DISTANCE, col);
                }
            }
        }

        @Override
        public boolean onDeath(PlatformWorld world, Actor actor) {
            if (world.isPlayer(actor)) {
                actor.kill();
                world.endGame();
                return true;
            }
            return false;
        }
    }
}
