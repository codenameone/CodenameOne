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
package com.codenameone.examples.ledge.play;

import com.codename1.gaming.TouchControls;
import com.codename1.gaming.platformer.InputLog;
import com.codename1.gaming.platformer.LevelData;
import com.codename1.gaming.platformer.PlatformWorld;
import com.codename1.gaming.platformer.WeaponAbility;
import com.codename1.gaming.platformer.WorldEvent;
import com.codename1.gaming.platformer.view.Feedback;
import com.codename1.gaming.platformer.view.PlatformView;
import com.codename1.ui.CN;
import com.codename1.ui.Image;
import com.codenameone.examples.ledge.levels.LevelPack;

/// One level being played: the engine's `PlatformView` with Ledge's art, its
/// sounds, its touch controls, and a recorder.
///
/// Every tick's input is written to an `InputLog`. That log is the run: the
/// server replays it to verify the score, and it becomes the ghost other
/// players race. An autopilot log can drive the hero instead of the player --
/// the title screen's attract mode and the screenshot tests use the demo log
/// `LevelPack` ships for every level.
public class LedgeView extends PlatformView {
    /// Told about a run as it goes.
    public interface Host {
        /// The score, coins, lives or keys changed. Called on the EDT.
        void hudChanged(LedgeView view);

        /// The level was finished or the last life lost. Called on the EDT.
        void finished(LedgeView view);
    }

    /// Rows of tiles the screen shows top to bottom.
    public static final double VISIBLE_ROWS = 11.5;

    private final int index;
    private final long seed;
    private final InputLog log = new InputLog();
    private Host host;
    private int[] autopilot;
    private boolean reported;
    private int lastScore = -1;
    private int lastCoins = -1;
    private int lastLives = -1;
    private int lastHealth = -1;
    private int lastKeys = -1;

    /// Creates the view for a level.
    ///
    /// #### Parameters
    ///
    /// - `index`: the level index in `LevelPack`
    /// - `seed`: the run's seed, from the server's ticket
    public LedgeView(int index, long seed) {
        this(index, seed, LevelPack.load(index), LevelPack.THEMES[index], LevelPack.DEPTH[index]);
    }

    /// Creates the view for a level that is not in the pack, such as one
    /// being play-tested in the editor.
    ///
    /// #### Parameters
    ///
    /// - `level`: the level
    /// - `theme`: the world it is drawn as
    /// - `depth`: true for 2.5D
    /// - `seed`: the run's seed
    public LedgeView(LevelData level, String theme, boolean depth, long seed) {
        this(-1, seed, level, theme, depth);
    }

    private LedgeView(int index, long seed, LevelData level, String theme, boolean depth) {
        super(level.createWorld(seed), new LedgeArt(theme));
        this.index = index;
        this.seed = seed;
        setArtScale(LedgeArt.ART_SCALE);
        setVisibleRows(VISIBLE_ROWS);
        setFeedbackSink(new Feedback.Sink() {
            @Override
            public void sound(String name, double x, double y) {
                if (!"pickup".equals(name)) {
                    // pickups are voiced by onEvent, which knows what was picked up
                    Sfx.play(name);
                }
            }

            @Override
            public void burst(double x, double y, int count, int color) {
                // The view draws its own sprite particles for every burst.
            }
        });
        double levelHeight = getWorld().getGrid().getRows() * (getWorld().getGrid().getTileSize() >> 16);
        Image far = LedgeArt.image("bg_" + theme + "_0");
        if (far != null) {
            // Clear to the far backdrop's own top colour, so a camera that
            // looks above the backdrops -- the 2.5D view does, climbing --
            // sees more sky rather than black.
            setClearColor(0xff000000 | far.subImage(0, 0, 1, 1, false).getRGB()[0]);
        }
        float[] factors = {0.08f, 0.3f, 0.55f};
        for (int i = 0; i < factors.length; i++) {
            Image bg = LedgeArt.image("bg_" + theme + "_" + i);
            if (bg != null) {
                // Each backdrop is 1024 art pixels tall; rest its bottom on the
                // level's floor so the far hills never show a gap under them.
                addBackground(bg, factors[i], levelHeight - bg.getHeight() / (double) LedgeArt.ART_SCALE);
            }
        }
        if (depth) {
            // Blocks wear the world's own tiles: grass-topped ground (open on
            // top only) and a ledge with both ends. Spikes and ladders are
            // thin shapes that read better in flat colour.
            LedgeArt a = (LedgeArt) getArt();
            // The ledge tile is a plank across the top quarter of the cell
            // with pegs hanging under it; a ledge block is that quarter tall,
            // so it wears the plank alone. The whole cell, squeezed onto it,
            // drew the pegs as dark streaks.
            Image ledge = a.cell(25);
            if (ledge != null) {
                ledge = ledge.subImage(0, 0, ledge.getWidth(), Math.max(1, ledge.getHeight() / 4), true);
            }
            setDepthTextures(a.cell(1), ledge, null, null);
            setDepthColors(0xffffffff, 0xffffffff, 0xffe8ecf4, 0xffc9945a);
        }
        setDepth(depth);
        setInputSource(new InputSource() {
            private final int[] one = new int[1];

            @Override
            public int[] next(PlatformWorld world, int local) {
                int t = world.getTick();
                int bits = autopilot != null ? (t < autopilot.length ? autopilot[t] : 0) : local;
                log.add(bits);
                one[0] = bits;
                return one;
            }
        });
        if (!CN.isDesktop()) {
            addTouchControls();
        }
    }

    private void addTouchControls() {
        TouchControls tc = getControls();
        float unit = Math.min(CN.getDisplayWidth(), CN.getDisplayHeight()) / 10f;
        tc.addJoystick(unit * 1.15f, TouchControls.LEFT, TouchControls.BOTTOM, unit * 0.5f);
        tc.addButton(' ', unit * 0.85f, TouchControls.RIGHT, TouchControls.BOTTOM, unit * 0.45f, unit * 0.5f)
                .setLabel("JUMP");
        tc.addButton('z', unit * 0.6f, TouchControls.RIGHT, TouchControls.BOTTOM, unit * 2.4f, unit * 0.35f)
                .setLabel("DASH");
        if (getWorld().getPlayer().getAbility(WeaponAbility.class) != null) {
            tc.addButton('x', unit * 0.6f, TouchControls.RIGHT, TouchControls.BOTTOM, unit * 0.6f, unit * 2.25f)
                    .setLabel("FIRE");
        }
    }

    /// Hands the hero to a recorded input instead of the player.
    ///
    /// #### Parameters
    ///
    /// - `encoded`: an `InputLog` encoding, or null to give control back
    public void setAutopilot(String encoded) {
        autopilot = encoded == null || encoded.length() == 0 ? null
                : InputLog.decode(encoded, 1 << 20).toArray();
        getControls().setVisible(autopilot == null);
    }

    /// Races a recorded run: the ghost plays the same level, from the same
    /// seed, tick for tick beside the live hero. Add it before the run starts.
    ///
    /// #### Parameters
    ///
    /// - `seed`: the seed the ghost's run was played with
    /// - `encoded`: its input, in `InputLog` encoding
    public void race(long seed, String encoded) {
        if (encoded == null || encoded.length() == 0 || index < 0) {
            return;
        }
        addGhost(LevelPack.load(index).createWorld(seed), InputLog.decode(encoded, 1 << 20).toArray(), 110);
    }

    public boolean isAutopilot() {
        return autopilot != null;
    }

    public void setHost(Host host) {
        this.host = host;
    }

    /// The level's index in `LevelPack`, or -1 for a level from the editor.
    public int getLevelIndex() {
        return index;
    }

    public long getSeed() {
        return seed;
    }

    /// The input recorded so far.
    public InputLog getLog() {
        return log;
    }

    private static boolean film;
    private boolean filmStepping;

    /// Film mode, for the template's videos: views stop following the clock
    /// and move only when `#filmStep(double)` says so, so a capture that
    /// takes half a second still shows exactly the next moment of the game.
    public static void setFilm(boolean on) {
        film = on;
    }

    /// Advances this view by `seconds` while in film mode.
    public void filmStep(double seconds) {
        filmStepping = true;
        try {
            super.frame(seconds);
        } finally {
            filmStepping = false;
        }
    }

    @Override
    public void frame(double deltaSeconds) {
        super.frame(film && !filmStepping ? 0 : deltaSeconds);
    }

    @Override
    protected void onTick(int localInput) {
        PlatformWorld w = getWorld();
        int health = w.getPlayer() != null && w.getPlayer().getHealth() != null
                ? w.getPlayer().getHealth().getCurrent() : 0;
        if (w.getScore() != lastScore || w.getCoins() != lastCoins || w.getLives() != lastLives
                || health != lastHealth || w.getKeys().size() != lastKeys) {
            lastScore = w.getScore();
            lastCoins = w.getCoins();
            lastLives = w.getLives();
            lastHealth = health;
            lastKeys = w.getKeys().size();
            if (host != null) {
                CN.callSerially(() -> host.hudChanged(this));
            }
        }
        if (!reported && (w.isComplete() || w.isGameOver())) {
            reported = true;
            if (host != null) {
                CN.callSerially(() -> host.finished(this));
            }
        }
    }

    @Override
    protected void onEvent(WorldEvent e) {
        if (e.getType() != WorldEvent.PICKUP) {
            return;
        }
        String what = e.getDetail();
        if ("coin".equals(what)) {
            // A rising pitch over a row of coins, as the genre expects.
            Sfx.play("coin", 0.8f, 1f + (getWorld().getCoins() % 8) * 0.06f);
        } else if ("gem".equals(what)) {
            Sfx.play("gem");
        } else {
            Sfx.play("pickup");
        }
    }
}
