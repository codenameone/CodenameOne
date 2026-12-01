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
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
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

/// The picker: one card per game, each with its own art, what it shows off,
/// and buttons to play it or watch it play itself.
public final class GalleryForm {
    private GalleryForm() {
    }

    /// Shows the picker.
    public static void show() {
        show(null);
    }

    /// Shows the picker, coming back from `from` (or null).
    public static void show(Game from) {
        Form f = new Form("Platformer Gallery", BoxLayout.y());
        f.setName("gallery");
        f.setUIID("GalleryForm");
        // Span labels: on a phone both lines wrap rather than run off the edge.
        com.codename1.components.SpanLabel intro = new com.codename1.components.SpanLabel("Four games, one engine", "Intro");
        f.add(intro);
        com.codename1.components.SpanLabel sub = new com.codename1.components.SpanLabel(
                "Every game below runs on com.codename1.gaming.platformer", "IntroSub");
        f.add(sub);
        Button workshop = new Button("Open the Workshop", "Secondary");
        workshop.setName("workshop");
        FontImage.setMaterialIcon(workshop, FontImage.MATERIAL_BUILD, GameScreen.iconMm(3.5f));
        workshop.addActionListener(e -> com.codenameone.examples.gallery.workshop.WorkshopForm.show());
        f.add(FlowLayout.encloseIn(workshop));
        final Container grid = new Container(new GridLayout(1, 1));
        grid.setName("cards");
        Game[] games = Games.all();
        for (int i = 0; i < games.length; i++) {
            grid.add(card(games[i]));
        }
        f.add(grid);
        Runnable relayout = () -> {
            int w = CN.getDisplayWidth();
            int cols = Math.max(1, Math.min(games.length, w / CN.convertToPixels(70)));
            int rows = (games.length + cols - 1) / cols;
            grid.setLayout(new GridLayout(rows, cols));
            grid.revalidate();
        };
        relayout.run();
        f.addSizeChangedListener(e -> relayout.run());
        if (from != null) {
            f.setTransitionInAnimator(com.codename1.ui.animations.CommonTransitions.createFade(250));
        }
        f.show();
    }

    private static Component card(final Game g) {
        Container card = new Container(new BorderLayout(), "GameCard");
        card.setName("card-" + g.id());
        card.add(BorderLayout.NORTH, new Poster(g));
        Container text = new Container(BoxLayout.y());
        text.add(new Label(g.title(), "CardTitle"));
        com.codename1.components.SpanLabel tag = new com.codename1.components.SpanLabel(g.tagline());
        tag.setTextUIID("CardText");
        text.add(tag);
        Container chips = new Container(new FlowLayout());
        String[] f = g.features();
        for (int i = 0; i < f.length; i++) {
            chips.add(new Label(f[i], "Chip"));
        }
        text.add(chips);
        Button play = new Button("Play");
        play.setName("play-" + g.id());
        play.addActionListener(e -> new GameScreen(g, 1, false).show());
        Button watch = new Button("Watch", "Secondary");
        watch.setName("watch-" + g.id());
        watch.setEnabled(g.demo() != null);
        watch.addActionListener(e -> new GameScreen(g, 1, true).show());
        text.add(GridLayout.encloseIn(2, play, watch));
        card.add(BorderLayout.CENTER, text);
        return card;
    }

    /// The game's backdrops and hero, composed into a banner.
    private static final class Poster extends Component {
        private final Game game;

        Poster(Game game) {
            this.game = game;
            setUIID("Poster");
        }

        @Override
        protected Dimension calcPreferredSize() {
            return new Dimension(CN.convertToPixels(60), CN.convertToPixels(28));
        }

        @Override
        public void paint(Graphics g) {
            int w = getWidth();
            int h = getHeight();
            g.setAntiAliased(true);
            GameArt art = game.art();
            for (int i = 0; i < 3; i++) {
                Image bg = art.image("bg_" + i);
                if (bg != null) {
                    // Each backdrop is square; cover the banner with its lower part.
                    int size = Math.max(w, h * 2);
                    g.drawImage(bg, getX(), getY() + h - size + h / 3, size, size);
                }
            }
            Image cell = art.cell(1);
            if (cell != null) {
                int t = h / 4;
                for (int x = 0; x < w; x += t) {
                    g.drawImage(cell, getX() + x, getY() + h - t, t, t);
                }
            }
            String[] heroes = {"hero", "hero2"};
            int hx = getX() + w / 3;
            for (int k = 0; k < heroes.length; k++) {
                Image strip = art.image(heroes[k]);
                if (strip == null) {
                    continue;
                }
                int fh = strip.getHeight();
                Image frame = new SpriteSheet(strip, fh, fh).getFrame(0);
                int s = h * 3 / 5;
                g.drawImage(frame, hx + k * s * 2 / 3, getY() + h - h / 4 - s, s, s);
            }
        }
    }
}
