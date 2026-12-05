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

import com.codename1.gaming.platformer.Actor;
import com.codename1.gaming.platformer.Body;
import com.codename1.gaming.platformer.LevelEntity;
import com.codename1.gaming.platformer.MovementState;
import com.codename1.gaming.platformer.PlatformWorld;
import com.codename1.gaming.platformer.TileGrid;
import com.codename1.gaming.platformer.view.ActorAnimator;
import com.codename1.gaming.platformer.view.PlatformArt;
import com.codename1.gaming.platformer.view.SheetImport;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Font;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.geom.Dimension;
import com.codenameone.examples.gallery.GameView;
import java.util.ArrayList;
import java.util.List;

/// The imported files as the Workshop shows them beside the running level,
/// each tied to it live: the sprite sheet with the frame the hero is showing
/// outlined, the Tiled map with the hero's place on it.
final class SourceViews {
    private static final int HILITE = 0xffc43d;

    private SourceViews() {
    }

    /// An ASCII fold: `toLowerCase` follows the device's locale.
    static String lower(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            sb.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
        }
        return sb.toString();
    }

    /// Repaints with the level, which in a film is stepped, not timed.
    abstract static class Live extends Component {
        final GameView view;

        Live(GameView view) {
            this.view = view;
            setFocusable(false);
        }

        @Override
        protected void initComponent() {
            super.initComponent();
            getComponentForm().registerAnimated(this);
        }

        @Override
        protected void deinitialize() {
            if (getComponentForm() != null) {
                getComponentForm().deregisterAnimated(this);
            }
            super.deinitialize();
        }

        @Override
        public boolean animate() {
            return true;
        }

        static Font font(float mm) {
            return Font.createSystemFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_SMALL)
                    .derive(Math.max(10, CN.convertToPixels(mm * 10) / 10f), Font.STYLE_BOLD);
        }
    }

    /// The sheet, every frame on its grid, the frames of the state the hero
    /// is in tinted and the one on screen outlined.
    static final class Sheet extends Live {
        private final SheetImport imp;
        private final Font font = font(2.4f);
        private MovementState last;
        private int ticks;
        private int lastTick = -1;

        Sheet(GameView view, SheetImport imp) {
            super(view);
            this.imp = imp;
        }

        private static final int PER_ROW = 6;

        private int width() {
            return CN.getDisplayWidth() > CN.getDisplayHeight() ? CN.getDisplayWidth() / 3
                    : CN.getDisplayWidth() - CN.convertToPixels(6);
        }

        @Override
        protected Dimension calcPreferredSize() {
            int w = width();
            int n = imp.getSheet().getFrameCount();
            int cell = w / PER_ROW;
            int rows = (n + PER_ROW - 1) / PER_ROW;
            boolean wide = CN.getDisplayWidth() > CN.getDisplayHeight();
            // Wide: the frame on screen enlarged under the grid. Tall: beside it.
            return new Dimension(w, rows * cell + font.getHeight() * 2 + (wide ? cell * 3 : 0));
        }

        @Override
        public void paint(Graphics g) {
            Actor p = view.getWorld().getPlayer();
            MovementState s = p == null ? null : p.getState();
            int tick = view.getWorld().getTick();
            if (s != last) {
                last = s;
                ticks = 0;
            } else if (tick != lastTick) {
                ticks += Math.max(1, tick - lastTick);
            }
            lastTick = tick;
            boolean wide = CN.getDisplayWidth() > CN.getDisplayHeight();
            int n = imp.getSheet().getFrameCount();
            int gridW = wide ? getWidth() : getWidth() * 2 / 3;
            int cell = gridW / PER_ROW;
            int x0 = getX();
            int y0 = getY();
            ActorAnimator.Clip clip = s == null ? null : imp.getAnimator().clipFor(s);
            List<Integer> frames = new ArrayList<Integer>();
            int now = -1;
            if (clip != null) {
                for (int t = 0; t < 600; t++) {
                    Integer f = Integer.valueOf(clip.frameAt(t));
                    if (!frames.contains(f)) {
                        frames.add(f);
                    }
                }
                now = clip.frameAt(ticks);
            }
            for (int i = 0; i < n; i++) {
                int cx = x0 + i % PER_ROW * cell;
                int cy = y0 + i / PER_ROW * cell;
                boolean in = frames.contains(Integer.valueOf(i));
                g.setColor(in ? 0x3a3320 : 0x1b2030);
                g.fillRect(cx + 1, cy + 1, cell - 2, cell - 2);
                g.drawImage(imp.getSheet().getFrame(i), cx + 2, cy + 2, cell - 4, cell - 4);
                if (i == now) {
                    g.setColor(HILITE);
                    for (int k = 0; k < 3; k++) {
                        g.drawRect(cx + k, cy + k, cell - 1 - 2 * k, cell - 1 - 2 * k);
                    }
                }
            }
            int rows = (n + PER_ROW - 1) / PER_ROW;
            String name = s == null ? "" : lower(s.name());
            if (clip != null) {
                name = name + "  -  frame " + (frames.indexOf(Integer.valueOf(now)) + 1) + " of " + frames.size();
            }
            g.setFont(font);
            g.setColor(0xe8ecf6);
            int ty = y0 + rows * cell + font.getHeight() / 3;
            g.drawString("state " + name, x0, ty);
            if (now >= 0) {
                int big = wide ? cell * 3 : getWidth() - gridW - CN.convertToPixels(2);
                int bx = wide ? x0 + (getWidth() - big) / 2 : x0 + gridW + CN.convertToPixels(2);
                int by = wide ? ty + font.getHeight() * 3 / 2 : y0;
                g.setColor(0x1b2030);
                g.fillRect(bx, by, big, big);
                g.drawImage(imp.getSheet().getFrame(now), bx, by, big, big);
                g.setColor(HILITE);
                g.drawRect(bx, by, big - 1, big - 1);
            }
        }
    }

    /// The map as Tiled draws it: its tiles, its objects as labelled boxes,
    /// and where the hero is on it now.
    static final class Map extends Live {
        private final Font font = font(1.8f);

        Map(GameView view) {
            super(view);
        }

        @Override
        protected Dimension calcPreferredSize() {
            TileGrid g = view.getWorld().getGrid();
            int w = CN.getDisplayWidth() > CN.getDisplayHeight() ? CN.getDisplayWidth() / 3 : CN.getDisplayWidth();
            return new Dimension(w, w * g.getRows() / Math.max(1, g.getCols()));
        }

        @Override
        public void paint(Graphics gr) {
            PlatformWorld world = view.getWorld();
            TileGrid g = world.getGrid();
            PlatformArt art = view.getArt();
            int cols = g.getCols();
            int rows = g.getRows();
            float cell = Math.min(getWidth() / (float) cols, getHeight() / (float) rows);
            int ox = getX() + (int) ((getWidth() - cell * cols) / 2);
            int oy = getY() + (int) ((getHeight() - cell * rows) / 2);
            gr.setColor(0x24293a);
            gr.fillRect(ox, oy, (int) (cell * cols), (int) (cell * rows));
            for (int r = 0; r < rows; r++) {
                for (int c = 0; c < cols; c++) {
                    Image t = art == null ? null : art.tile(g, c, r);
                    if (t != null) {
                        gr.drawImage(t, ox + (int) (c * cell), oy + (int) (r * cell),
                                (int) Math.ceil(cell), (int) Math.ceil(cell));
                    }
                }
            }
            float scale = cell / (g.getTileSize() >> 16);
            gr.setFont(font);
            List<LevelEntity> ents = world.getEntities();
            for (int i = 0; i < ents.size(); i++) {
                LevelEntity e = ents.get(i);
                if (!e.isActive()) {
                    continue;
                }
                int ex = ox + (int) ((e.x >> 16) * scale);
                int ey = oy + (int) ((e.y >> 16) * scale);
                int ew = Math.max(4, (int) ((e.w >> 16) * scale));
                int eh = Math.max(4, (int) ((e.h >> 16) * scale));
                box(gr, ex, ey, ew, eh, 0x7fd4ff, e.getType());
            }
            int[] goal = world.getGoal();
            if (goal != null && goal.length >= 2) {
                box(gr, ox + (int) ((goal[0] >> 16) * scale), oy + (int) ((goal[1] >> 16) * scale),
                        Math.max(4, (int) ((goal[2] >> 16) * scale)), Math.max(4, (int) ((goal[3] >> 16) * scale)),
                        0x7dff8a, "goal");
            }
            Actor p = world.getPlayer();
            if (p != null) {
                Body b = p.getBody();
                int px = ox + (int) ((b.x >> 16) * scale);
                int py = oy + (int) ((b.y >> 16) * scale);
                int pw = Math.max(5, (int) ((b.w >> 16) * scale));
                int ph = Math.max(5, (int) ((b.h >> 16) * scale));
                gr.setColor(HILITE);
                for (int k = 0; k < 3; k++) {
                    gr.drawRect(px - k, py - k, pw + 2 * k, ph + 2 * k);
                }
            }
        }

        private void box(Graphics g, int x, int y, int w, int h, int color, String label) {
            g.setColor(color);
            g.setAlpha(60);
            g.fillRect(x, y, w, h);
            g.setAlpha(255);
            g.drawRect(x, y, w, h);
            if (label != null && font.stringWidth(label) < w * 4) {
                g.drawString(label, x, y - font.getHeight());
            }
        }
    }
}
