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
package com.codenameone.examples.gallery.duo;

import com.codename1.gaming.TouchControls;
import com.codename1.gaming.platformer.Actor;
import com.codename1.gaming.platformer.Body;
import com.codename1.gaming.platformer.GameRules;
import com.codename1.gaming.platformer.LevelData;
import com.codename1.gaming.platformer.PlatformWorld;
import com.codename1.gaming.platformer.view.InputMapper;
import com.codenameone.examples.gallery.Game;
import com.codenameone.examples.gallery.GameView;
import com.codenameone.examples.gallery.Res;

/// Two robots, one screen: push crates onto plates, hold a gate for each
/// other, and get both to the flag.
///
/// What it shows of the engine: `"players": 2` in the level, a camera that
/// frames both players (`setFrameAllPlayers`), `InputMapper.forPlayer` to
/// split one keyboard (WASD and the arrows) or two gamepads, `PushBlock`
/// crates that hold `Switch` plates down, and `GameRules` deciding the win.
/// On a touch screen one set of controls drives the robot picked with SWAP.
public class CrateDuo extends Game {
    private static final String LEVEL = "/cd_level.json";
    private LevelData level;
    private int active;
    private boolean swapHeld;

    @Override
    public String id() {
        return "duo";
    }

    @Override
    public String title() {
        return "Crate Duo";
    }

    @Override
    public String tagline() {
        return "Two players, one screen. Push, hold the gate, reach the flag together.";
    }

    @Override
    public String[] features() {
        return new String[] {"2 players", "Shared camera", "Crates + plates", "Puzzle"};
    }

    @Override
    public String prefix() {
        return "cd";
    }

    @Override
    public PlatformWorld createWorld(long seed) {
        if (level == null) {
            level = LevelData.parse(Res.text(LEVEL));
        }
        PlatformWorld w = level.createWorld(seed);
        w.setRules(new BothHome());
        active = 0;
        return w;
    }

    @Override
    public double visibleRows() {
        return 10;
    }

    @Override
    public void configure(GameView view) {
        view.setFrameAllPlayers(true);
        if (!GameView.touchScreen()) {
            view.setPlayerMappers(InputMapper.forPlayer(0), InputMapper.forPlayer(1));
        }
    }

    @Override
    public void touchControls(GameView view, TouchControls tc, float unit) {
        tc.addJoystick(unit * 1.15f, TouchControls.LEFT, TouchControls.BOTTOM, unit * 0.5f);
        tc.addButton(' ', unit * 0.85f, TouchControls.RIGHT, TouchControls.BOTTOM, unit * 0.45f, unit * 0.5f)
                .setLabel("JUMP");
        tc.addButton('q', unit * 0.6f, TouchControls.RIGHT, TouchControls.BOTTOM, unit * 2.4f, unit * 0.35f)
                .setLabel("SWAP");
    }

    @Override
    public int[] input(GameView view, int local) {
        if (!GameView.touchScreen()) {
            int[] both = view.getPlayerInputs();
            return new int[] {both[0], both[1]};
        }
        boolean swap = view.getInput().isKeyDown('q');
        if (swap && !swapHeld) {
            active = 1 - active;
        }
        swapHeld = swap;
        int[] in = new int[2];
        in[active] = local;
        return in;
    }

    @Override
    public String hud(PlatformWorld w) {
        return "Stars " + w.getCoins() + "/8   " + (GameView.touchScreen()
                ? "Driving " + (active == 0 ? "Red" : "Blue")
                : "Red: WASD + Space   Blue: arrows + Enter");
    }

    @Override
    public String finishLine(PlatformWorld w) {
        return "Both home in " + (w.getTick() / 60) + "s with " + w.getCoins() + " of 8 stars";
    }

    /// The level is won when both robots stand in the flag's rectangle at once.
    static final class BothHome extends GameRules {
        @Override
        public boolean reachesGoal(PlatformWorld world, Actor actor) {
            return false;
        }

        @Override
        public void onStep(PlatformWorld world) {
            int[] g = world.getGoal();
            int home = 0;
            java.util.List<Actor> actors = world.getActors();
            for (int i = 0; i < actors.size(); i++) {
                Actor a = actors.get(i);
                if (world.isPlayer(a) && a.isAlive() && inside(a.getBody(), g)) {
                    home++;
                }
            }
            if (home >= world.getPlayerCount()) {
                world.complete(world.getPlayer());
            }
        }

        private static boolean inside(Body b, int[] g) {
            return b.x < g[0] + g[2] && b.x + b.w > g[0] && b.y < g[1] + g[3] && b.y + b.h > g[1];
        }
    }
}
