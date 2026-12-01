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
package com.codenameone.examples.gallery.hollowdeep;

import com.codename1.gaming.platformer.Actor;
import com.codename1.gaming.platformer.Body;
import com.codename1.gaming.platformer.PlatformWorld;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Graphics;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.LayeredLayout;
import com.codenameone.examples.gallery.GameView;

/// The rooms the hero has seen, drawn small in the corner, with the room
/// they are in lit and a dot where they stand.
final class Minimap extends Component {
    private final Hollowdeep game;
    private final GameView view;
    private int lastRoom = -2;
    private int lastCol = -1;
    private int lastRow = -1;

    Minimap(Hollowdeep game, GameView view) {
        this.game = game;
        this.view = view;
        setName("minimap");
        setUIID("Container");
        setFocusable(false);
    }

    @Override
    protected void initComponent() {
        super.initComponent();
        if (getParent() != null && getParent().getLayout() instanceof LayeredLayout) {
            ((LayeredLayout) getParent().getLayout()).setInsets(this, "12mm 1mm auto auto");
        }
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
        PlatformWorld w = view.getWorld();
        Actor p = w.getPlayer();
        if (p == null) {
            return false;
        }
        int ts = w.getGrid().getTileSize();
        Body b = p.getBody();
        int col = (b.x + b.w / 2) / ts;
        int row = (b.y + b.h / 2) / ts;
        boolean changed = game.getRoom() != lastRoom || col / 3 != lastCol || row / 3 != lastRow;
        lastRoom = game.getRoom();
        lastCol = col / 3;
        lastRow = row / 3;
        return changed;
    }

    @Override
    protected Dimension calcPreferredSize() {
        return new Dimension(CN.convertToPixels(22), CN.convertToPixels(12));
    }

    @Override
    public void paint(Graphics g) {
        int[][] rooms = game.getRooms();
        if (rooms == null) {
            return;
        }
        int cols = 0;
        int rows = 0;
        for (int i = 0; i < rooms.length; i++) {
            cols = Math.max(cols, rooms[i][0] + rooms[i][2]);
            rows = Math.max(rows, rooms[i][1] + rooms[i][3]);
        }
        int pad = CN.convertToPixels(1);
        double s = Math.min((getWidth() - pad * 2) / (double) cols, (getHeight() - pad * 2) / (double) rows);
        int ox = getX() + pad;
        int oy = getY() + pad;
        g.setAntiAliased(true);
        g.setColor(0x0a1020);
        g.setAlpha(170);
        g.fillRoundRect(getX(), getY(), getWidth(), getHeight(), pad * 2, pad * 2);
        int gap = Math.max(1, (int) Math.round(s * 0.6));
        for (int i = 0; i < rooms.length; i++) {
            if (!game.isSeen(i)) {
                continue;
            }
            int[] r = rooms[i];
            int x = ox + (int) (r[0] * s) + gap;
            int y = oy + (int) (r[1] * s) + gap;
            int w = (int) (r[2] * s) - gap * 2;
            int h = (int) (r[3] * s) - gap * 2;
            boolean here = i == game.getRoom();
            g.setAlpha(here ? 235 : 150);
            g.setColor(here ? 0x3fd9d0 : 0x2b5f7a);
            g.fillRect(x, y, w, h);
            g.setAlpha(255);
            g.setColor(0x7ff5ee);
            g.drawRect(x, y, w, h);
        }
        PlatformWorld world = view.getWorld();
        Actor p = world.getPlayer();
        if (p != null) {
            int ts = world.getGrid().getTileSize();
            Body b = p.getBody();
            int px = ox + (int) ((b.x + b.w / 2) / (double) ts * s);
            int py = oy + (int) ((b.y + b.h / 2) / (double) ts * s);
            int d = Math.max(4, pad);
            g.setColor(0xffffff);
            g.fillArc(px - d / 2, py - d / 2, d, d, 0, 360);
        }
        int[] goal = world.getGoal();
        int ts = world.getGrid().getTileSize();
        if (game.isSeen(0)) {
            int gx = ox + (int) ((goal[0] + goal[2] / 2) / (double) ts * s);
            int gy = oy + (int) ((goal[1] + goal[3] / 2) / (double) ts * s);
            g.setColor(0xff5cf0);
            int d = Math.max(5, pad + 2);
            g.fillArc(gx - d / 2, gy - d / 2, d, d, 0, 360);
        }
    }
}
