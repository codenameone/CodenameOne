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
import com.codename1.gaming.platformer.view.SheetImport;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import java.util.HashMap;
import java.util.Map;

/// One game's look: every file it draws starts with the game's prefix
/// (`hd_`, `ss_`, ...), all drawn by the scripts in `tools/` to one
/// layout, so the games share this class and differ only in their files.
///
/// - `P_tiles.png` is an 8 x 4 atlas of 64 px cells (see `tile`).
/// - `P_hero.png` and `P_hero.json` are a sprite sheet in Aseprite's
///   format, read by the engine's `SheetImport`: its tags (`idle`, `run`,
///   `jump`...) become the animations. A second player is `P_hero2`.
/// - `P_enemy_<kind>.png` is one row of square frames, looped.
/// - `P_item_<name>.png` is an item; `P_shot.png` a projectile.
///
/// Art is drawn at `ART_SCALE` art pixels per world pixel.
public class GameArt implements PlatformArt {
    /// Art pixels per world pixel.
    public static final int ART_SCALE = 4;
    /// An atlas cell, in art pixels.
    public static final int CELL = 64;

    private final String prefix;
    private final Image[] cells = new Image[32];
    private final Map<String, SpriteSheet> sheets = new HashMap<String, SpriteSheet>();
    private final Map<String, ActorAnimator> animators = new HashMap<String, ActorAnimator>();
    private final Map<String, Image> platforms = new HashMap<String, Image>();
    private final Map<String, SpriteSheet> strips = new HashMap<String, SpriteSheet>();

    /// The art whose files start with `prefix` and an underscore.
    public GameArt(String prefix) {
        this.prefix = prefix + "_";
        Image atlas = Res.image(this.prefix + "tiles");
        for (int i = 0; i < cells.length; i++) {
            int x = (i % 8) * CELL;
            int y = (i / 8) * CELL;
            if (atlas != null && y + CELL <= atlas.getHeight()) {
                cells[i] = atlas.subImage(x, y, CELL, CELL, true);
            }
        }
    }

    /// One of this game's images, by its name without the prefix.
    public Image image(String name) {
        return Res.image(prefix + name);
    }

    /// An atlas cell (see `tile` for the layout).
    public Image cell(int i) {
        return i >= 0 && i < cells.length ? cells[i] : null;
    }

    private static boolean ground(int k) {
        return k == Tile.SOLID || Tile.isSlope(k);
    }

    /// Cells 0-15 are ground by which sides are open (1 top, 2 right, 4
    /// bottom, 8 left), 16-21 the slopes in `Tile` order, 22-25 one-way ledges
    /// (middle, left end, right end, both), 26 ladder, 27 hazard, 28 water's
    /// surface and 29 water.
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

    private SheetImport hero(String kind) {
        String json = Res.text("/" + prefix + kind + ".json");
        Image img = image(kind);
        if (json == null || img == null) {
            return null;
        }
        return SheetImport.read(img, json);
    }

    private void load(String kind) {
        if (sheets.containsKey(kind)) {
            return;
        }
        if (kind.startsWith("hero")) {
            SheetImport s = hero(kind);
            if (s == null && !"hero".equals(kind)) {
                s = hero("hero");
            }
            if (s != null) {
                sheets.put(kind, s.getSheet());
                animators.put(kind, s.getAnimator());
                return;
            }
        }
        Image img = image("enemy_" + kind);
        if (img == null) {
            img = Image.createImage(CELL, CELL, 0);
        }
        int h = img.getHeight();
        SpriteSheet sheet = new SpriteSheet(img, h, h);
        sheets.put(kind, sheet);
        animators.put(kind, loop(sheet.getFrameCount()));
    }

    private static ActorAnimator loop(int frames) {
        int[] all = new int[frames];
        for (int i = 0; i < frames; i++) {
            all[i] = i;
        }
        return new ActorAnimator()
                .set(MovementState.IDLE, 14, true, all)
                .set(MovementState.WALKING, 8, true, all)
                .set(MovementState.RUNNING, 5, true, all)
                .set(MovementState.JUMPING, 8, true, all)
                .set(MovementState.HURT, 1, false, 0);
    }

    @Override
    public SpriteSheet sheet(Actor actor) {
        load(actor.getKind());
        return sheets.get(actor.getKind());
    }

    @Override
    public ActorAnimator animator(Actor actor) {
        load(actor.getKind());
        return animators.get(actor.getKind());
    }

    /// A row of square frames, for animated items such as a spinning coin.
    protected SpriteSheet strip(String name) {
        SpriteSheet s = strips.get(name);
        if (s == null && !strips.containsKey(name)) {
            Image img = image(name);
            s = img == null ? null : new SpriteSheet(img, img.getHeight(), img.getHeight());
            strips.put(name, s);
        }
        return s;
    }

    @Override
    public Image entity(LevelEntity e, int tick) {
        String t = e.getType();
        int phase = e.getPhase();
        if ("coin".equals(t) || "gem".equals(t)) {
            SpriteSheet s = strip("item_" + t);
            if (s != null && s.getFrameCount() > 1) {
                return s.getFrame((tick / 5) % s.getFrameCount());
            }
            return image("item_" + t);
        }
        if ("heart".equals(t) || "life".equals(t) || "key".equals(t) || "crate".equals(t)) {
            return image("item_" + t);
        }
        if ("powerup".equals(t)) {
            String name = e instanceof Pickup ? ((Pickup) e).getName() : null;
            Image img = name == null ? null : image("item_power_" + name);
            return img != null ? img : image("item_power_dash");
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
            return image("shot");
        }
        return image("item_" + t);
    }

    @Override
    public Image platform(MovingPlatform p) {
        int w = Math.max(CELL, (p.getWidth() >> 16) * ART_SCALE);
        int h = Math.max(8, (p.getHeight() >> 16) * ART_SCALE);
        String key = w + "x" + h;
        Image img = platforms.get(key);
        if (img == null) {
            Image src = image("platform");
            img = Image.createImage(w, h, 0);
            if (src != null) {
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
            }
            platforms.put(key, img);
        }
        return img;
    }

    @Override
    public Image goal(int width, int height, int tick) {
        return image("item_goal");
    }
}
