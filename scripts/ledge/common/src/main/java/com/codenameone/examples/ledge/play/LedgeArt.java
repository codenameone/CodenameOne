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

import com.codename1.gaming.SpriteSheet;
import com.codename1.gaming.platformer.Actor;
import com.codename1.gaming.platformer.LevelEntity;
import com.codename1.gaming.platformer.MovementState;
import com.codename1.gaming.platformer.MovingPlatform;
import com.codename1.gaming.platformer.Pickup;
import com.codename1.gaming.platformer.Projectile;
import com.codename1.gaming.platformer.Tile;
import com.codename1.gaming.platformer.TileGrid;
import com.codename1.gaming.platformer.view.ActorAnimator;
import com.codename1.gaming.platformer.view.PlatformArt;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/// Ledge's look: the images `tools/make-art.py` draws, bound to the engine.
///
/// This is the only class that knows file names and atlas layouts, so a new
/// skin is a new set of PNGs (or a subclass of this). Every image is in art
/// pixels -- `ART_SCALE` per world pixel -- and the view scales it down.
public class LedgeArt implements PlatformArt {
    /// Art pixels per world pixel: a 16 px tile is drawn from a 64 px cell.
    public static final int ART_SCALE = 4;
    /// The side of an atlas cell.
    public static final int CELL = 64;

    private static final int HERO_IDLE = 0;
    private static final int HERO_RUN = 2;
    private static final int HERO_JUMP = 6;
    private static final int HERO_FALL = 7;
    private static final int HERO_CROUCH = 8;
    private static final int HERO_CLIMB = 9;
    private static final int HERO_HURT = 11;
    private static final int HERO_DASH = 12;
    private static final int HERO_CLING = 13;
    private static final int HERO_GLIDE = 14;
    private static final int HERO_JET = 15;
    private static final int HERO_SWIM = 16;
    /// The hero's cheering frame, for the result screen.
    public static final int HERO_CHEER = 17;

    private static final Map<String, Image> FILES = new HashMap<String, Image>();

    private final String theme;
    private final Image[] cells = new Image[32];
    private final Map<String, SpriteSheet> sheets = new HashMap<String, SpriteSheet>();
    private final Map<String, ActorAnimator> animators = new HashMap<String, ActorAnimator>();
    private final Map<String, Image> platforms = new HashMap<String, Image>();
    private final SpriteSheet coin;
    private final SpriteSheet gem;
    private final SpriteSheet goal;

    /// Creates the art for a world.
    ///
    /// #### Parameters
    ///
    /// - `theme`: `meadow`, `cavern`, `foundry`, `sky` or `forge`
    public LedgeArt(String theme) {
        this.theme = theme;
        Image atlas = image("tiles_" + theme);
        for (int i = 0; i < cells.length; i++) {
            int x = (i % 8) * CELL;
            int y = (i / 8) * CELL;
            if (atlas != null && y + CELL <= atlas.getHeight()) {
                cells[i] = atlas.subImage(x, y, CELL, CELL, true);
            }
        }
        coin = new SpriteSheet(image("item_coin"), CELL, CELL);
        gem = new SpriteSheet(image("item_gem"), CELL, CELL);
        goal = new SpriteSheet(image("item_goal"), 96, 160);
    }

    /// One cell of the world's tile atlas, in the order `tools/make-art.py`
    /// lays it out: 0 to 15 solid ground by open sides, 16 to 21 slopes, 22
    /// to 25 ledges, then ladder, spikes and water.
    ///
    /// #### Parameters
    ///
    /// - `i`: the cell
    ///
    /// #### Returns
    ///
    /// the image, or null when the atlas is missing
    public Image cell(int i) {
        return i >= 0 && i < cells.length ? cells[i] : null;
    }

    /// The world this art draws.
    public String getTheme() {
        return theme;
    }

    /// Loads a PNG from the resources once; later calls share it.
    ///
    /// #### Parameters
    ///
    /// - `name`: the file name without `.png`
    ///
    /// #### Returns
    ///
    /// the image, or null if there is no such file
    public static Image image(String name) {
        Image img = FILES.get(name);
        if (img == null && !FILES.containsKey(name)) {
            // CN, not Class: on ParparVM (iOS) Class.getResourceAsStream does not
            // read the application's bundled files and answers null.
            InputStream in = com.codename1.ui.CN.getResourceAsStream("/" + name + ".png");
            if (in != null) {
                try {
                    img = Image.createImage(in);
                } catch (IOException e) {
                    com.codename1.io.Log.e(e);
                    img = null;
                } finally {
                    try {
                        in.close();
                    } catch (IOException ignored) {
                        // nothing more to do
                    }
                }
            } else {
                com.codename1.io.Log.p("LedgeArt: no resource /" + name + ".png");
            }
            FILES.put(name, img);
        }
        return img;
    }

    private static boolean ground(int k) {
        return k == Tile.SOLID || Tile.isSlope(k);
    }

    @Override
    public Image tile(TileGrid g, int c, int r) {
        int k = g.get(c, r);
        switch (k) {
            case Tile.SOLID: {
                int mask = 0;
                if (!ground(g.get(c, r - 1))) {
                    mask |= 1;
                }
                if (!ground(g.get(c + 1, r))) {
                    mask |= 2;
                }
                if (g.get(c, r + 1) != Tile.SOLID && r + 1 < g.getRows()) {
                    mask |= 4;
                }
                if (!ground(g.get(c - 1, r))) {
                    mask |= 8;
                }
                return cells[mask];
            }
            case Tile.SLOPE_UP:
                return cells[16];
            case Tile.SLOPE_DOWN:
                return cells[17];
            case Tile.SLOPE_UP_LOW:
                return cells[18];
            case Tile.SLOPE_UP_HIGH:
                return cells[19];
            case Tile.SLOPE_DOWN_HIGH:
                return cells[20];
            case Tile.SLOPE_DOWN_LOW:
                return cells[21];
            case Tile.ONE_WAY: {
                int ends = (g.get(c - 1, r) != Tile.ONE_WAY ? 1 : 0) | (g.get(c + 1, r) != Tile.ONE_WAY ? 2 : 0);
                return cells[22 + ends];
            }
            case Tile.LADDER:
                return cells[26];
            case Tile.HAZARD:
                return cells[27];
            case Tile.WATER:
                return cells[g.get(c, r - 1) == Tile.WATER ? 29 : 28];
            default:
                return null;
        }
    }

    @Override
    public SpriteSheet sheet(Actor actor) {
        String kind = actor.getKind();
        SpriteSheet s = sheets.get(kind);
        if (s == null) {
            Image img = image("hero".equals(kind) ? "hero" : "enemy_" + kind);
            if (img == null) {
                img = image("enemy_slime");
            }
            int h = img.getHeight();
            s = new SpriteSheet(img, h, h);
            sheets.put(kind, s);
        }
        return s;
    }

    @Override
    public ActorAnimator animator(Actor actor) {
        String kind = actor.getKind();
        ActorAnimator a = animators.get(kind);
        if (a == null) {
            a = "hero".equals(kind) ? heroAnimator() : enemyAnimator(kind, sheet(actor).getFrameCount());
            animators.put(kind, a);
        }
        return a;
    }

    private static ActorAnimator heroAnimator() {
        return new ActorAnimator()
                .set(MovementState.IDLE, 32, true, HERO_IDLE, HERO_IDLE + 1)
                .set(MovementState.WALKING, 7, true, HERO_RUN, HERO_RUN + 1, HERO_RUN + 2, HERO_RUN + 3)
                .set(MovementState.RUNNING, 4, true, HERO_RUN, HERO_RUN + 1, HERO_RUN + 2, HERO_RUN + 3)
                .set(MovementState.JUMPING, 1, false, HERO_JUMP)
                .set(MovementState.FALLING, 1, false, HERO_FALL)
                .set(MovementState.CROUCHING, 1, false, HERO_CROUCH)
                .set(MovementState.CRAWLING, 10, true, HERO_CROUCH, HERO_IDLE)
                .set(MovementState.WALL_CLINGING, 1, false, HERO_CLING)
                .set(MovementState.DASHING, 1, false, HERO_DASH)
                .set(MovementState.CLIMBING, 9, true, HERO_CLIMB, HERO_CLIMB + 1)
                .set(MovementState.JETPACKING, 1, false, HERO_JET)
                .set(MovementState.GLIDING, 1, false, HERO_GLIDE)
                .set(MovementState.SWIMMING, 12, true, HERO_SWIM, HERO_FALL)
                .set(MovementState.GRIPPING, 1, false, HERO_CLING)
                .set(MovementState.PUSHING, 6, true, HERO_RUN, HERO_RUN + 1, HERO_RUN + 2, HERO_RUN + 3)
                .set(MovementState.HURT, 1, false, HERO_HURT);
    }

    private static ActorAnimator enemyAnimator(String kind, int frames) {
        ActorAnimator a = new ActorAnimator();
        if ("frog".equals(kind)) {
            return a.set(MovementState.IDLE, 20, true, 0, 1)
                    .set(MovementState.WALKING, 20, true, 0, 1)
                    .set(MovementState.JUMPING, 1, false, 2)
                    .set(MovementState.FALLING, 1, false, 2)
                    .set(MovementState.HURT, 1, false, 1);
        }
        int walk = "golem".equals(kind) ? 4 : frames;
        int[] loop = new int[walk];
        for (int i = 0; i < walk; i++) {
            loop[i] = i;
        }
        int speed = "bat".equals(kind) ? 5 : "turret".equals(kind) ? 10 : 9;
        a.set(MovementState.IDLE, speed * 2, true, loop)
                .set(MovementState.WALKING, speed, true, loop)
                .set(MovementState.RUNNING, Math.max(3, speed / 2), true, loop)
                .set(MovementState.JUMPING, speed, true, loop)
                .set(MovementState.FALLING, speed, true, loop);
        a.set(MovementState.HURT, 1, false, "golem".equals(kind) ? 5 : 0);
        return a;
    }

    @Override
    public Image entity(LevelEntity e, int tick) {
        String t = e.getType();
        int phase = e.getPhase();
        if ("coin".equals(t)) {
            return coin.getFrame((tick / 5) % coin.getFrameCount());
        }
        if ("gem".equals(t)) {
            return gem.getFrame((tick / 9) % gem.getFrameCount());
        }
        if ("heart".equals(t) || "life".equals(t) || "key".equals(t)) {
            return image("item_" + t);
        }
        if ("powerup".equals(t)) {
            String name = e instanceof Pickup ? ((Pickup) e).getName() : null;
            Image img = name == null ? null : image("item_power_" + name);
            return img != null ? img : image("item_power_weapon");
        }
        if ("spring".equals(t) || "checkpoint".equals(t) || "lever".equals(t) || "plate".equals(t)) {
            return image("item_" + t + Math.min(1, phase));
        }
        if ("door".equals(t) || "gate".equals(t)) {
            return phase == 0 ? image("item_" + t) : null;
        }
        if ("crumble".equals(t)) {
            return phase >= 3 ? null : image("item_crumble" + phase);
        }
        if (e instanceof Projectile) {
            return image("orb".equals(t) ? "shot_orb" : "shot_bolt");
        }
        return null;
    }

    @Override
    public Image platform(MovingPlatform p) {
        int w = Math.max(CELL, (p.getWidth() >> 16) * ART_SCALE);
        int h = Math.max(8, (p.getHeight() >> 16) * ART_SCALE);
        String key = w + "x" + h;
        Image img = platforms.get(key);
        if (img == null) {
            Image src = image("platform_" + theme);
            img = Image.createImage(w, h, 0);
            Graphics g = img.getGraphics();
            g.setAntiAliased(true);
            int sh = src.getHeight();
            int cap = Math.min(CELL, w / 2);
            // a three-slice: the two ends at their own size, the middle stretched
            g.drawImage(src.subImage(0, 0, cap, sh, true), 0, 0, cap, h);
            g.drawImage(src.subImage(src.getWidth() - cap, 0, cap, sh, true), w - cap, 0, cap, h);
            if (w > cap * 2) {
                g.drawImage(src.subImage(CELL, 0, CELL, sh, true), cap, 0, w - cap * 2, h);
            }
            platforms.put(key, img);
        }
        return img;
    }

    @Override
    public Image goal(int width, int height, int tick) {
        return goal.getFrame((tick / 7) % goal.getFrameCount());
    }
}
