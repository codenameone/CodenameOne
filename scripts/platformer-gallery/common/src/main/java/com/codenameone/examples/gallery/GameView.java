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

import com.codename1.gaming.platformer.InputLog;
import com.codename1.gaming.platformer.Input;
import com.codename1.gaming.platformer.PlatformWorld;
import com.codename1.gaming.platformer.WorldEvent;
import com.codename1.gaming.platformer.view.Feedback;
import com.codename1.gaming.platformer.view.PlatformView;
import com.codename1.ui.CN;
import com.codename1.ui.Image;

/// The engine's `PlatformView` with what every game here shares: the
/// game's backdrops, sound, on-screen controls on a touch screen, a recorded
/// demo that can play the game, and the screen's callbacks.
public class GameView extends PlatformView {
    /// What the screen hears from the view.
    public interface Host {
        /// The HUD's numbers changed.
        void hudChanged(GameView view);

        /// The run ended, won or lost.
        void finished(GameView view);

        /// A tick ran; the screen refreshes what follows the devices.
        default void ticked(GameView view) {
        }
    }

    /// Presses real device inputs -- keys, touches, a controller -- just
    /// before a tick reads them. Captures use it to play a recorded run
    /// through the same input path a player's hands take.
    public interface Driver {
        /// Sets the devices for `tick`.
        void drive(GameView view, int tick);
    }

    private final Game game;
    private final long seed;
    private final InputLog log = new InputLog();
    private Host host;
    private Driver driver;
    private int[][] demo;
    private boolean reported;
    private String lastHud;

    /// A run of `game` with `seed`.
    public GameView(Game game, long seed) {
        super(game.createWorld(seed), game.art());
        this.game = game;
        this.seed = seed;
        setArtScale(GameArt.ART_SCALE);
        setVisibleRows(game.visibleRows());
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
        GameArt art = game.art();
        double levelHeight = getWorld().getGrid().getRows() * (getWorld().getGrid().getTileSize() >> 16);
        Image far = art.image("bg_0");
        if (far != null) {
            // Clear to the far backdrop's own top colour, so a camera that
            // looks above the backdrops sees more sky rather than black.
            setClearColor(0xff000000 | far.subImage(0, 0, 1, 1, false).getRGB()[0]);
        }
        float[] factors = game.parallax();
        for (int i = 0; i < factors.length; i++) {
            Image bg = art.image("bg_" + i);
            if (bg != null) {
                // Rest each backdrop's bottom on the level's floor.
                addBackground(bg, factors[i], levelHeight - bg.getHeight() / (double) GameArt.ART_SCALE);
            }
        }
        game.configure(this);
        setInputSource(new InputSource() {
            @Override
            public int[] next(PlatformWorld world, int local) {
                int[] in;
                if (demo != null) {
                    int t = world.getTick();
                    in = new int[demo.length];
                    for (int i = 0; i < demo.length; i++) {
                        in[i] = t < demo[i].length ? demo[i][t] : 0;
                    }
                } else {
                    in = GameView.this.game.input(GameView.this, local);
                }
                lastInput = in[0];
                log.add(in[0]);
                return in;
            }
        });
        if (touchScreen()) {
            float unit = Math.min(CN.getDisplayWidth(), CN.getDisplayHeight()) / 10f;
            game.touchControls(this, getControls(), unit);
        }
    }

    /// Whether to show on-screen controls: on a phone or tablet, or when the
    /// `gallery.touch` property says so (to show them on a desktop).
    public static boolean touchScreen() {
        String forced = CN.getProperty("gallery.touch", null);
        if (forced != null) {
            return "true".equals(forced);
        }
        return !CN.isDesktop();
    }

    /// The game this view plays.
    public Game getGame() {
        return game;
    }

    /// The seed of this run.
    public long getSeed() {
        return seed;
    }

    /// Player one's input so far.
    public InputLog getLog() {
        return log;
    }

    /// Plays recorded runs instead of reading the devices, one per player.
    public void setDemo(InputLog[] runs) {
        if (runs == null) {
            demo = null;
        } else {
            demo = new int[runs.length][];
            for (int i = 0; i < runs.length; i++) {
                demo[i] = runs[i].toArray();
            }
        }
        if (demo == null) {
            getControls().stopReplay();
        }
    }

    /// True while a recorded run plays.
    public boolean isDemo() {
        return demo != null;
    }

    /// Whether `keyCode` is held on the keyboard.
    public boolean isKeyHeld(int keyCode) {
        return getInput().isKeyDown(keyCode);
    }

    /// Sets who presses the devices for captures; null for a player.
    public void setDriver(Driver driver) {
        this.driver = driver;
    }

    /// Sets who hears about the HUD and the end of the run.
    public void setHost(Host host) {
        this.host = host;
    }

    private static boolean film;
    private boolean filmStepping;

    /// Film mode, for the gallery's videos: the views stop following the
    /// clock and move only when `#filmStep()` says so, one sixtieth of a
    /// second at a time, so each captured picture is exactly one frame
    /// however slowly the machine paints.
    public static void setFilm(boolean on) {
        film = on;
    }

    /// Advances this view by exactly one frame while in film mode.
    public void filmStep() {
        filmStepping = true;
        try {
            super.frame(1.0 / 60);
        } finally {
            filmStepping = false;
        }
    }

    @Override
    public void frame(double deltaSeconds) {
        super.frame(film && !filmStepping ? 0 : deltaSeconds);
    }

    @Override
    protected void update(double deltaSeconds) {
        if (driver != null && demo == null && !getWorld().isComplete() && !getWorld().isGameOver()) {
            driver.drive(this, getWorld().getTick());
        }
        super.update(deltaSeconds);
    }

    private int lastInput;
    private boolean touchHidden;

    /// Keeps the on-screen controls hidden, as when another display stands
    /// for the input device.
    public void setTouchHidden(boolean hidden) {
        touchHidden = hidden;
        getControls().setVisible(!hidden);
    }

    /// Player one's input on the last tick: what a live player pressed or
    /// what the recording played.
    public int getLastInput() {
        return lastInput;
    }

    private final int[] held = new int[3];

    private void showReplayed(int bits) {
        float ax = (bits & Input.RIGHT) != 0 ? 1 : (bits & Input.LEFT) != 0 ? -1 : 0;
        float ay = (bits & Input.DOWN) != 0 ? 1 : (bits & Input.UP) != 0 ? -1 : 0;
        if (ax != 0 && ay != 0) {
            ax *= 0.7f;
            ay *= 0.7f;
        }
        held[0] = (bits & Input.JUMP) != 0 ? ' ' : 0;
        held[1] = (bits & Input.DASH) != 0 ? 'z' : 0;
        held[2] = (bits & Input.FIRE) != 0 ? 'x' : 0;
        getControls().showReplayed(ax * 0.8f, ay * 0.8f, held);
    }

    @Override
    protected void onTick(int localInput) {
        game.onTick(this);
        // A controller takes over from the on-screen controls, as on a console.
        // A controller takes over from the on-screen controls; a replay
        // keeps them, pressed as the recording presses them, so a viewer
        // sees how the run is played.
        boolean showTouch = !touchHidden && (demo != null || !com.codename1.gaming.Gamepads.isAnyConnected());
        if (getControls().isVisible() != showTouch) {
            getControls().setVisible(showTouch);
        }
        if (demo != null && demo.length > 0) {
            int t = getWorld().getTick();
            int bits = t < demo[0].length ? demo[0][t] : 0;
            showReplayed(bits);
        }
        if (host != null) {
            host.ticked(this);
        }
        PlatformWorld w = getWorld();
        String hud = game.hud(w);
        if (!hud.equals(lastHud)) {
            lastHud = hud;
            if (host != null) {
                CN.callSerially(new Runnable() {
                    @Override
                    public void run() {
                        host.hudChanged(GameView.this);
                    }
                });
            }
        }
        if (!reported && (w.isComplete() || w.isGameOver())) {
            reported = true;
            if (host != null) {
                CN.callSerially(new Runnable() {
                    @Override
                    public void run() {
                        host.finished(GameView.this);
                    }
                });
            }
        }
    }

    /// The HUD's current line.
    public String getHud() {
        return lastHud == null ? game.hud(getWorld()) : lastHud;
    }

    @Override
    protected void onEvent(WorldEvent e) {
        if (e.getType() == WorldEvent.PICKUP && "coin".equals(e.getDetail())) {
            // A rising pitch over a row of coins, as the genre expects.
            Sfx.play("coin", 0.8f, 1f + (getWorld().getCoins() % 8) * 0.06f);
        } else if (e.getType() == WorldEvent.PICKUP) {
            Sfx.play("pickup");
        }
    }
}
