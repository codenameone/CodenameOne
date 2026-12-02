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

import com.codename1.gaming.TouchControls;
import com.codename1.gaming.platformer.DashAbility;
import com.codename1.gaming.platformer.InputLog;
import com.codename1.gaming.platformer.PlatformWorld;
import com.codename1.gaming.platformer.WeaponAbility;
import com.codename1.ui.Component;

/// One example game. Everything that makes it a different game lives in its
/// subclass -- its level, its rules, its camera and its controls -- and
/// everything else (the art loader, the view, the screen, the picker) is
/// shared. The engine itself is the core `com.codename1.gaming.platformer`
/// package; nothing here changes it.
public abstract class Game {
    private GameArt art;

    /// A short id, used in names and on the command line (`gallery.game`).
    public abstract String id();

    /// The game's name.
    public abstract String title();

    /// One line on the picker.
    public abstract String tagline();

    /// What the game shows off, as short chips on the picker.
    public abstract String[] features();

    /// The prefix of this game's art files.
    public abstract String prefix();

    /// A new world for a run.
    public abstract PlatformWorld createWorld(long seed);

    /// The art, made once.
    public GameArt art() {
        if (art == null) {
            art = createArt();
        }
        return art;
    }

    /// Makes the art; a game with its own drawing overrides this.
    protected GameArt createArt() {
        return new GameArt(prefix());
    }

    /// True for a game laid out for a phone held upright.
    public boolean portrait() {
        return false;
    }

    /// Tile rows the camera shows on a landscape screen.
    public double visibleRows() {
        return 11.5;
    }

    /// How fast each backdrop scrolls against the level, farthest first.
    public float[] parallax() {
        return new float[] {0.08f, 0.3f, 0.55f};
    }

    /// Sets the view up: camera, depth, models, players. Called once.
    public void configure(GameView view) {
    }

    /// Adds the on-screen controls, for a touch screen.
    public void touchControls(GameView view, TouchControls tc, float unit) {
        PlatformWorld w = view.getWorld();
        tc.addJoystick(unit * 1.15f, TouchControls.LEFT, TouchControls.BOTTOM, unit * 0.5f);
        tc.addButton(' ', unit * 0.85f, TouchControls.RIGHT, TouchControls.BOTTOM, unit * 0.45f, unit * 0.5f)
                .setLabel("JUMP");
        if (w.getPlayer() != null && w.getPlayer().getAbility(DashAbility.class) != null) {
            tc.addButton('z', unit * 0.6f, TouchControls.RIGHT, TouchControls.BOTTOM, unit * 2.4f, unit * 0.35f)
                    .setLabel("DASH");
        }
        if (w.getPlayer() != null && w.getPlayer().getAbility(WeaponAbility.class) != null) {
            tc.addButton('x', unit * 0.6f, TouchControls.RIGHT, TouchControls.BOTTOM, unit * 0.6f, unit * 2.25f)
                    .setLabel("FIRE");
        }
    }

    /// Whether a player can dash in this game, now or once an ability is found.
    public boolean usesDash() {
        return false;
    }

    /// Whether a player can fire in this game, now or once an ability is found.
    public boolean usesFire() {
        return false;
    }

    /// This tick's input for every player, from what the devices read.
    /// `local` is player one's; a shared-screen game reads the others from
    /// `GameView.getPlayerInputs`.
    public int[] input(GameView view, int local) {
        return new int[] {local};
    }

    /// Called after every tick.
    public void onTick(GameView view) {
    }

    /// The HUD line.
    public abstract String hud(PlatformWorld w);

    /// A component drawn over the level (a minimap, a meter), or null.
    public Component overlay(GameView view) {
        return null;
    }

    /// The heading when a run ends.
    public String finishTitle(PlatformWorld w) {
        return w.isComplete() ? "Cleared!" : "Game over";
    }

    /// The line under it.
    public abstract String finishLine(PlatformWorld w);

    /// A recorded run that plays the game by itself, one log per player, for
    /// the attract mode and the demo captures; null for none. The default
    /// reads `P_demo.txt`: `InputLog` encodings, one per line.
    public InputLog[] demo() {
        String text = Res.text("/" + prefix() + "_demo.txt");
        if (text == null) {
            return null;
        }
        java.util.List<InputLog> logs = new java.util.ArrayList<InputLog>();
        int start = 0;
        for (int i = 0; i <= text.length(); i++) {
            if (i == text.length() || text.charAt(i) == '\n') {
                String line = text.substring(start, i).trim();
                if (line.length() > 0) {
                    logs.add(InputLog.decode(line, 1 << 20));
                }
                start = i + 1;
            }
        }
        return logs.isEmpty() ? null : logs.toArray(new InputLog[logs.size()]);
    }
}
