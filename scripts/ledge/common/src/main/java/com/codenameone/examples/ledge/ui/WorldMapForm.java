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
package com.codenameone.examples.ledge.ui;

import com.codename1.ui.plaf.UIManager;
import com.codename1.ui.plaf.Style;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Container;
import com.codename1.ui.FontImage;
import com.codename1.ui.Form;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.Label;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.layouts.BorderLayout;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.layouts.GridLayout;
import com.codenameone.examples.ledge.levels.LevelPack;
import com.codenameone.examples.ledge.play.LedgeArt;

/// The map: one card per world, painted with that world's far backdrop, and
/// a tile per level showing its stars. A level opens once the one before it
/// is cleared.
public final class WorldMapForm {
    private static final String[] WORLD_NAMES = {
        "Meadow", "Cavern", "Foundry", "Sky", "Forge"
    };
    private static final String[] WORLD_THEMES = {
        "meadow", "cavern", "foundry", "sky", "forge"
    };

    private WorldMapForm() {
    }

    public static void show() {
        Form f = Ui.form("Worlds", "worlds");
        Ui.back(f, Nav::home);
        Label total = new Label(Runs.totalStars() + " / " + LevelPack.IDS.length * 3, "Accent");
        FontImage.setMaterialIcon(total, FontImage.MATERIAL_STAR, 3.5f);
        f.add(FlowLayout.encloseRight(total));
        for (int w = 0; w < WORLD_THEMES.length; w++) {
            f.add(world(w));
        }
        Ui.desktopColumn(f);
        f.show();
    }

    private static Container world(int w) {
        final Image bg = LedgeArt.image("bg_" + WORLD_THEMES[w] + "_0");
        Container card = new Container(BoxLayout.y(), "WorldCard") {
            @Override
            public void paintBackground(Graphics g) {
                super.paintBackground(g);
                if (bg != null) {
                    // Cover-fit the far backdrop, then let the card's own
                    // rounded style draw over its edge.
                    int cw = getWidth();
                    int ch = getHeight();
                    float s = Math.max(cw / (float) bg.getWidth(), ch / (float) bg.getHeight());
                    int iw = (int) (bg.getWidth() * s);
                    int ih = (int) (bg.getHeight() * s);
                    g.drawImage(bg, getX() + (cw - iw) / 2, getY() + (ch - ih) / 2, iw, ih);
                }
            }
        };
        card.setName("world-" + WORLD_THEMES[w]);
        card.add(new Label((w + 1) + "  " + WORLD_NAMES[w], "WorldTitle"));
        Container tiles = new Container(new GridLayout(1, 4));
        for (int i = 0; i < LevelPack.IDS.length; i++) {
            if (WORLD_THEMES[w].equals(LevelPack.THEMES[i])) {
                tiles.add(tile(i));
            }
        }
        // Keep tiles the same width in a world with fewer levels.
        while (tiles.getComponentCount() < 4) {
            tiles.add(new Label());
        }
        card.add(tiles);
        return card;
    }

    private static Container tile(final int index) {
        boolean open = Runs.unlocked(index);
        int stars = Runs.stars(index);
        Button b = new Button(open ? LevelPack.IDS[index] : "", open ? "LevelTile" : "LevelTileLocked");
        b.setName("level-" + LevelPack.IDS[index]);
        if (!open) {
            b.setIcon(FontImage.createMaterial(FontImage.MATERIAL_LOCK, clear(b.getUnselectedStyle()), 4));
            b.setDisabledIcon(b.getIcon());
            b.setEnabled(false);
        }
        b.addActionListener(e -> Runs.play(LevelPack.IDS[index]));
        Container stack = BoxLayout.encloseY(b, new StarStrip(stars));
        stack.setUIID("LevelCell");
        return stack;
    }

    /// Three small stars under a tile, drawn rather than laid out so the row
    /// stays the tile's width at every density.
    /// A copy of `style` with no background, so an icon drawn with it is the
    /// glyph alone and never a square of the style's colour.
    static Style clear(Style style) {
        Style s = new Style(style);
        s.setBgTransparency(0);
        s.setBorder(null);
        return s;
    }

    private static final class StarStrip extends com.codename1.ui.Component {
        private final int stars;
        private int cachedSize = -1;
        private Image on;
        private Image off;

        StarStrip(int stars) {
            this.stars = stars;
        }

        @Override
        public void paint(Graphics g) {
            int size = Math.min(getHeight(), getWidth() / 3);
            if (size <= 0) {
                return;
            }
            if (size != cachedSize) {
                // Made once per size, not on every paint.
                cachedSize = size;
                float mm = size * 25.4f / CN.convertToPixels(25.4f);
                UIManager m = UIManager.getInstance();
                on = FontImage.createMaterial(FontImage.MATERIAL_STAR, clear(m.getComponentStyle("StarOn")), mm);
                off = FontImage.createMaterial(FontImage.MATERIAL_STAR, clear(m.getComponentStyle("StarOff")), mm);
            }
            int x = getX() + (getWidth() - size * 3) / 2;
            for (int i = 0; i < 3; i++) {
                g.drawImage(i < stars ? on : off, x + i * size, getY());
            }
        }

        @Override
        protected Dimension calcPreferredSize() {
            return new Dimension(CN.convertToPixels(12), CN.convertToPixels(3.5f));
        }
    }
}
