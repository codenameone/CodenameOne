/*
 * Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */

package com.codename1.gaming.platformer.view;

import com.codename1.gaming.SpriteSheet;
import com.codename1.gaming.platformer.Actor;
import com.codename1.gaming.platformer.LevelEntity;
import com.codename1.gaming.platformer.MovementState;
import com.codename1.gaming.platformer.MovingPlatform;
import com.codename1.gaming.platformer.Tile;
import com.codename1.gaming.platformer.TileGrid;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;

import java.util.HashMap;
import java.util.Map;

/// Art drawn from code: flat tiles with a lit top edge, rounded characters with
/// eyes and stepping feet, coins, keys, doors and springs. Every image is made
/// once and cached.
///
/// It makes a level playable and readable before any art exists, and it is the
/// fallback a game keeps for whatever it has not drawn yet: extend it and
/// override `#tile`, `#sheet` or `#entity` for the kinds you have art for. The
/// palette is set with `#setPalette`.
public class ProceduralArt implements PlatformArt {
    /// Frames in a generated actor sheet: 0-1 idle, 2-5 walk, 6 jump, 7 fall,
    /// 8 crouch, 9 climb, 10 hurt, 11 dash.
    public static final int FRAMES = 12;

    private final int tileSize;
    private int ground = 0xff5b4b8a;
    private int groundTop = 0xff9d8be0;
    private int accent = 0xffffd34d;
    private final Map<String, Image> cache = new HashMap<String, Image>();
    private final Map<String, SpriteSheet> sheets = new HashMap<String, SpriteSheet>();
    private final ActorAnimator animator;

    /// Creates the art for a tile size.
    ///
    /// #### Parameters
    ///
    /// - `tileSize`: pixels per tile
    public ProceduralArt(int tileSize) {
        this.tileSize = tileSize;
        animator = new ActorAnimator()
                .set(MovementState.IDLE, 30, true, 0, 1)
                .set(MovementState.WALKING, 7, true, 2, 3, 4, 5)
                .set(MovementState.RUNNING, 4, true, 2, 3, 4, 5)
                .set(MovementState.JUMPING, 1, false, 6)
                .set(MovementState.FALLING, 1, false, 7)
                .set(MovementState.CROUCHING, 1, false, 8)
                .set(MovementState.CRAWLING, 8, true, 8, 0)
                .set(MovementState.CLIMBING, 8, true, 9, 9)
                .set(MovementState.HURT, 1, false, 10)
                .set(MovementState.DASHING, 1, false, 11);
    }

    /// Sets the colors.
    ///
    /// #### Parameters
    ///
    /// - `ground`: solid tiles
    /// - `groundTop`: the lit top edge of solid tiles
    /// - `accent`: coins and highlights
    public void setPalette(int ground, int groundTop, int accent) {
        this.ground = ground;
        this.groundTop = groundTop;
        this.accent = accent;
        cache.clear();
    }

    /// The tile size.
    ///
    /// #### Returns
    ///
    /// pixels
    protected int getTileSize() {
        return tileSize;
    }

    @Override
    public Image tile(TileGrid grid, int col, int row) {
        int k = grid.get(col, row);
        if (k == Tile.EMPTY) {
            return null;
        }
        boolean open = k == Tile.SOLID && !isGround(grid.get(col, row - 1));
        String key = "t" + k + (open ? "o" : "");
        Image img = cache.get(key);
        if (img == null) {
            img = drawTile(k, open);
            cache.put(key, img);
        }
        return img;
    }

    private static boolean isGround(int k) {
        return k == Tile.SOLID || Tile.isSlope(k);
    }

    private Image drawTile(int k, boolean open) {
        int s = tileSize;
        Image img = Image.createImage(s, s, 0);
        Graphics g = img.getGraphics();
        g.setAntiAliased(false);
        if (k == Tile.SOLID) {
            g.setColor(ground & 0xffffff);
            g.fillRect(0, 0, s, s);
            g.setColor(darker(ground));
            g.fillRect(0, s - Math.max(1, s / 8), s, Math.max(1, s / 8));
            if (open) {
                g.setColor(groundTop & 0xffffff);
                g.fillRect(0, 0, s, Math.max(2, s / 5));
            }
        } else if (Tile.isSlope(k)) {
            int[] xs = new int[s + 3];
            int[] ys = new int[s + 3];
            int fs = s << 16;
            for (int x = 0; x <= s; x++) {
                int lx = Math.min(x, s - 1) << 16;
                xs[x] = x;
                ys[x] = Tile.slopeDepth(k, lx, fs) >> 16;
            }
            xs[s + 1] = s;
            ys[s + 1] = s;
            xs[s + 2] = 0;
            ys[s + 2] = s;
            g.setColor(ground & 0xffffff);
            g.fillPolygon(xs, ys, s + 3);
            g.setColor(groundTop & 0xffffff);
            for (int x = 0; x < s; x++) {
                g.fillRect(x, ys[x], 1, Math.max(2, s / 6));
            }
        } else if (k == Tile.ONE_WAY) {
            g.setColor(0x8a6a4a);
            g.fillRect(0, 0, s, Math.max(3, s / 4));
            g.setColor(0xc9a27a);
            g.fillRect(0, 0, s, Math.max(1, s / 10));
        } else if (k == Tile.LADDER) {
            g.setColor(0xb08850);
            int rail = Math.max(1, s / 8);
            g.fillRect(s / 5, 0, rail, s);
            g.fillRect(s - s / 5 - rail, 0, rail, s);
            for (int y = s / 6; y < s; y += s / 3) {
                g.fillRect(s / 5, y, s - 2 * (s / 5), rail);
            }
        } else if (k == Tile.HAZARD) {
            g.setColor(0xd8dde8);
            int teeth = 3;
            int w = s / teeth;
            for (int i = 0; i < teeth; i++) {
                g.fillTriangle(i * w, s, i * w + w / 2, s / 3, i * w + w, s);
            }
        } else if (k == Tile.WATER) {
            g.setColor(0x3d7fd9);
            g.setAlpha(120);
            g.fillRect(0, 0, s, s);
            g.setAlpha(255);
        }
        return img;
    }

    private static int darker(int argb) {
        int r = ((argb >> 16) & 0xff) * 3 / 4;
        int gr = ((argb >> 8) & 0xff) * 3 / 4;
        int b = (argb & 0xff) * 3 / 4;
        return (r << 16) | (gr << 8) | b;
    }

    @Override
    public SpriteSheet sheet(Actor actor) {
        String kind = actor.getKind();
        int w = Math.max(4, actor.getBody().w >> 16);
        int h = Math.max(4, actor.getStandHeight() >> 16);
        String key = kind + w + "x" + h;
        SpriteSheet sheet = sheets.get(key);
        if (sheet == null) {
            sheet = drawActor(colorFor(actor), w, h, actor.getTeam() != 0);
            sheets.put(key, sheet);
        }
        return sheet;
    }

    /// The body color for an actor: the hero is the accent, others are derived
    /// from the kind name.
    ///
    /// #### Parameters
    ///
    /// - `actor`: the actor
    ///
    /// #### Returns
    ///
    /// RGB
    protected int colorFor(Actor actor) {
        if (actor.getTeam() == 0) {
            return 0x4fc3f7;
        }
        int h = actor.getKind().hashCode();
        int[] hues = {0xef5350, 0x66bb6a, 0xab47bc, 0xffa726, 0x8d6e63, 0x26a69a};
        return hues[(h & 0x7fffffff) % hues.length];
    }

    private SpriteSheet drawActor(int color, int w, int h, boolean enemy) {
        int fw = w + 4;
        int fh = h + 2;
        Image img = Image.createImage(fw * FRAMES, fh, 0);
        Graphics g = img.getGraphics();
        g.setAntiAliased(true);
        for (int f = 0; f < FRAMES; f++) {
            int ox = f * fw + 2;
            int bh = h;
            int bob = 0;
            int step = 0;
            if (f == 1) {
                bob = 1;
            } else if (f >= 2 && f <= 5) {
                step = (f & 1) == 0 ? 2 : -2;
                bob = (f & 1);
            } else if (f == 8) {
                bh = h * 2 / 3;
            } else if (f == 6) {
                bob = -1;
            }
            int top = fh - bh + bob - 1;
            int footH = Math.max(2, h / 8);
            g.setColor(darker(color));
            g.fillRect(ox + w / 4 - 1 + step, fh - footH, Math.max(2, w / 4), footH);
            g.setColor(darker(color));
            g.fillRect(ox + w * 3 / 4 - Math.max(2, w / 4) + 1 - step, fh - footH, Math.max(2, w / 4), footH);
            g.setColor(f == 10 ? 0xffffff : color);
            int arc = Math.max(3, w / 2);
            g.fillRoundRect(ox, top, w, bh - footH + 1, arc, arc);
            int eyeY = top + Math.max(2, bh / 4);
            int eyeW = Math.max(2, w / 5);
            g.setColor(0xffffff);
            g.fillRect(ox + w / 2, eyeY, eyeW + 1, eyeW + 1);
            g.fillRect(ox + w / 2 + eyeW + 2, eyeY, eyeW + 1, eyeW + 1);
            g.setColor(enemy ? 0x400000 : 0x1a1a40);
            g.fillRect(ox + w / 2 + 1, eyeY + 1, Math.max(1, eyeW - 1), Math.max(1, eyeW - 1));
            g.fillRect(ox + w / 2 + eyeW + 3, eyeY + 1, Math.max(1, eyeW - 1), Math.max(1, eyeW - 1));
            if (f == 9) {
                g.setColor(darker(color));
                g.fillRect(ox - 1, top + bh / 3, 2, bh / 4);
                g.fillRect(ox + w - 1, top + bh / 4, 2, bh / 4);
            }
            if (f == 11) {
                g.setColor(0x9fd8ff);
                g.fillRect(ox - 2, top + bh / 2, 2, 1);
            }
        }
        return new SpriteSheet(img, fw, fh);
    }

    @Override
    public ActorAnimator animator(Actor actor) {
        return animator;
    }

    @Override
    public Image entity(LevelEntity e, int tick) {
        int w = Math.max(2, e.w >> 16);
        int h = Math.max(2, e.h >> 16);
        String type = e.getType();
        int phase = e.getPhase();
        int spin = 0;
        if ("coin".equals(type)) {
            spin = (tick / 8) % 4;
        }
        String key = type + phase + ":" + w + "x" + h + ":" + spin;
        Image img = cache.get(key);
        if (img == null) {
            img = drawEntity(type, phase, w, h, spin);
            cache.put(key, img);
        }
        return img;
    }

    private Image drawEntity(String type, int phase, int w, int h, int spin) {
        Image img = Image.createImage(w, h, 0);
        Graphics g = img.getGraphics();
        g.setAntiAliased(true);
        if ("coin".equals(type)) {
            int cw = spin == 1 || spin == 3 ? w / 2 : spin == 2 ? Math.max(2, w / 6) : w;
            g.setColor(accent & 0xffffff);
            g.fillArc((w - cw) / 2, 0, cw, h, 0, 360);
            g.setColor(0xfff3b0);
            g.fillArc((w - cw) / 2 + cw / 4, h / 4, Math.max(1, cw / 3), h / 3, 0, 360);
        } else if ("gem".equals(type)) {
            g.setColor(0x4dd0e1);
            g.fillPolygon(new int[] {w / 2, w, w / 2, 0}, new int[] {0, h / 2, h, h / 2}, 4);
        } else if ("heart".equals(type) || "life".equals(type)) {
            g.setColor("life".equals(type) ? 0x66bb6a : 0xef5350);
            g.fillArc(0, 0, w / 2 + 1, h / 2 + 1, 0, 360);
            g.fillArc(w / 2 - 1, 0, w / 2 + 1, h / 2 + 1, 0, 360);
            g.fillTriangle(0, h / 4 + 1, w, h / 4 + 1, w / 2, h);
        } else if ("key".equals(type)) {
            g.setColor(accent & 0xffffff);
            g.fillArc(0, 0, h / 2, h / 2, 0, 360);
            g.fillRect(h / 4, h / 4 - 1, w - h / 4, 3);
            g.fillRect(w - 3, h / 4, 2, h / 3);
        } else if ("powerup".equals(type)) {
            g.setColor(0xab47bc);
            g.fillRoundRect(0, 0, w, h, w / 2, h / 2);
            g.setColor(0xffffff);
            g.fillArc(w / 4, h / 4, w / 2, h / 2, 0, 360);
        } else if ("spring".equals(type)) {
            g.setColor(0x9e9e9e);
            int coil = phase == 1 ? h / 3 : h * 2 / 3;
            for (int y = h - 2; y > h - coil; y -= 3) {
                g.fillRect(w / 4, y, w / 2, 1);
            }
            g.setColor(0xef5350);
            g.fillRect(0, h - coil - 2, w, 3);
            g.fillRect(0, h - 2, w, 2);
        } else if ("checkpoint".equals(type)) {
            g.setColor(0xbdbdbd);
            g.fillRect(w / 2 - 1, 0, 2, h);
            g.setColor(phase == 1 ? 0x66bb6a : 0x757575);
            g.fillTriangle(w / 2 + 1, 1, w, h / 6, w / 2 + 1, h / 3);
        } else if ("door".equals(type) || "gate".equals(type)) {
            if (phase == 0) {
                g.setColor("door".equals(type) ? 0x8d6e63 : 0x78909c);
                g.fillRect(0, 0, w, h);
                g.setColor(accent & 0xffffff);
                if ("door".equals(type)) {
                    g.fillRect(w * 2 / 3, h / 2, 2, 2);
                } else {
                    for (int x = 2; x < w; x += 4) {
                        g.fillRect(x, 0, 1, h);
                    }
                }
            } else {
                g.setColor(0x3e2723);
                g.setAlpha(90);
                g.fillRect(0, 0, w, h);
                g.setAlpha(255);
            }
        } else if ("lever".equals(type) || "plate".equals(type)) {
            g.setColor(0x757575);
            g.fillRect(0, h - Math.max(2, h / 4), w, Math.max(2, h / 4));
            if ("lever".equals(type)) {
                g.setColor(phase == 1 ? 0x66bb6a : 0xef5350);
                int bx = phase == 1 ? w * 3 / 4 : w / 4;
                g.drawLine(w / 2, h - 2, bx, h / 3);
                g.fillArc(bx - 2, h / 3 - 2, 5, 5, 0, 360);
            } else if (phase == 1) {
                g.setColor(0x66bb6a);
                g.fillRect(1, h - Math.max(2, h / 4), w - 2, 1);
            }
        } else if ("crumble".equals(type)) {
            if (phase != 3) {
                g.setColor(phase == 2 ? 0x6d4c41 : 0xa1887f);
                g.fillRect(0, 0, w, h);
                g.setColor(0x4e342e);
                for (int x = tileSize; x < w; x += tileSize) {
                    g.fillRect(x, 0, 1, h);
                }
                if (phase > 0) {
                    g.drawLine(w / 4, 0, w / 2, h);
                    g.drawLine(w * 3 / 4, 0, w / 2 + 2, h / 2);
                }
            }
        } else {
            g.setColor(0xfff176);
            g.fillArc(0, 0, w, h, 0, 360);
        }
        return img;
    }

    @Override
    public Image platform(MovingPlatform p) {
        int w = Math.max(2, p.getWidth() >> 16);
        int h = Math.max(2, p.getHeight() >> 16);
        String key = "p" + w + "x" + h;
        Image img = cache.get(key);
        if (img == null) {
            img = Image.createImage(w, h, 0);
            Graphics g = img.getGraphics();
            g.setColor(0x607d8b);
            g.fillRect(0, 0, w, h);
            g.setColor(0x90a4ae);
            g.fillRect(0, 0, w, Math.max(1, h / 4));
            cache.put(key, img);
        }
        return img;
    }

    @Override
    public Image goal(int width, int height, int tick) {
        int w = Math.max(2, width);
        int h = Math.max(2, height);
        String key = "g" + w + "x" + h + "_" + ((tick / 8) % 4);
        Image img = cache.get(key);
        if (img == null) {
            img = Image.createImage(w, h, 0);
            Graphics g = img.getGraphics();
            g.setAntiAliased(true);
            g.setColor(0x4527a0);
            g.fillRoundRect(0, 0, w, h, w, w);
            g.setColor(accent & 0xffffff);
            int inset = 2 + (tick / 8) % 4;
            g.drawRoundRect(inset, inset, w - inset * 2 - 1, h - inset * 2 - 1, w / 2, w / 2);
            cache.put(key, img);
        }
        return img;
    }
}
