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
package com.codenameone.examples.ledge.admin;

import com.codename1.gaming.platformer.TileGrid;
import com.codename1.ui.CN;
import com.codenameone.examples.ledge.ui.Ui;
import com.codename1.ui.Component;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.geom.Dimension;
import com.codenameone.examples.ledge.api.HeatmapDto;
import com.codenameone.examples.ledge.levels.LevelPack;
import com.codenameone.examples.ledge.play.LedgeArt;

/// A level drawn small with its own tiles, and a glow on every tile where
/// players died: the brighter, the more deaths.
final class HeatView extends Component {
    private final TileGrid grid;
    private final LedgeArt art;
    private final int[] counts;
    private final int max;

    HeatView(HeatmapDto map) {
        int index = LevelPack.indexOf(map.level());
        grid = LevelPack.load(index).createWorld(1).getGrid();
        art = new LedgeArt(LevelPack.THEMES[index]);
        counts = new int[grid.getCols() * grid.getRows()];
        String cells = map.cells() == null ? "" : map.cells();
        int at = 0;
        int i = 0;
        while (at < cells.length() && i < counts.length) {
            int comma = cells.indexOf(',', at);
            String one = comma < 0 ? cells.substring(at) : cells.substring(at, comma);
            try {
                counts[i] = Integer.parseInt(one.trim());
            } catch (NumberFormatException e) {
                counts[i] = 0;
            }
            i++;
            at = comma < 0 ? cells.length() : comma + 1;
        }
        int m = 0;
        for (int c : counts) {
            m = Math.max(m, c);
        }
        max = m;
        setName("heatmap");
        setUIID("Container");
    }

    /// The first row with anything in it: the empty sky above a level is
    /// not drawn.
    private int top() {
        for (int r = 0; r < grid.getRows(); r++) {
            for (int c = 0; c < grid.getCols(); c++) {
                if (grid.get(c, r) != 0 || counts[r * grid.getCols() + c] > 0) {
                    return Math.max(0, r - 1);
                }
            }
        }
        return 0;
    }

    private int cell() {
        return Math.max(6, Ui.mm(2.2f));
    }

    /// Columns per strip: a long level is wrapped into strips stacked down
    /// the screen, so all of it is in view at a scale where a spike reads.
    private int perStrip() {
        int width = CN.isDesktop() ? Math.min(CN.getDisplayWidth(), Ui.desktopPage(CN.getDisplayWidth()))
                : CN.getDisplayWidth();
        return Math.max(8, (width - Ui.mm(4)) / cell());
    }

    private int strips() {
        return (grid.getCols() + perStrip() - 1) / perStrip();
    }

    private int stripHeight() {
        return (grid.getRows() - top()) * cell() + Ui.mm(2);
    }

    @Override
    protected Dimension calcPreferredSize() {
        return new Dimension(perStrip() * cell(), strips() * stripHeight());
    }

    @Override
    public void paint(Graphics g) {
        int ts = cell();
        int per = perStrip();
        int top = top();
        int rows = grid.getRows() - top;
        for (int s = 0; s < strips(); s++) {
            int c0 = s * per;
            int c1 = Math.min(grid.getCols(), c0 + per);
            int x0 = getX();
            int y0 = getY() + s * stripHeight();
            g.setColor(0x9fd0ea);
            g.fillRect(x0, y0, (c1 - c0) * ts, rows * ts);
            for (int r = top; r < grid.getRows(); r++) {
                for (int c = c0; c < c1; c++) {
                    Image img = art.tile(grid, c, r);
                    if (img != null) {
                        g.drawImage(img, x0 + (c - c0) * ts, y0 + (r - top) * ts, ts, ts);
                    }
                }
            }
            if (max == 0) {
                continue;
            }
            // a glow stays inside its own strip
            int[] clip = g.getClip();
            g.clipRect(x0, y0, (c1 - c0) * ts, rows * ts);
            g.setAntiAliased(true);
            for (int r = top; r < grid.getRows(); r++) {
                for (int c = c0; c < c1; c++) {
                    int n = counts[r * grid.getCols() + c];
                    if (n == 0) {
                        continue;
                    }
                    // a soft glow in two passes: a wide red halo, then a hot core
                    int halo = ts * (8 + 12 * n / max) / 10;
                    int cx = x0 + (c - c0) * ts + ts / 2;
                    int cy = y0 + (r - top) * ts + ts / 2;
                    g.setColor(0xff3b2f);
                    g.setAlpha(70 + 90 * n / max);
                    g.fillArc(cx - halo, cy - halo, halo * 2, halo * 2, 0, 360);
                    g.setColor(0xffd23f);
                    g.setAlpha(140 + 115 * n / max);
                    g.fillArc(cx - halo / 2, cy - halo / 2, halo, halo, 0, 360);
                }
            }
            g.setAlpha(255);
            g.setClip(clip);
        }
    }
}
