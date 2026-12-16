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

import com.codenameone.examples.ledge.ui.Ui;
import com.codename1.gaming.platformer.Actor;
import com.codename1.gaming.platformer.PlatformWorld;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Font;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.geom.Dimension;
import com.codenameone.examples.ledge.levels.LevelPack;
import com.codenameone.examples.ledge.levels.Scoring;

/// The strip over a run: hearts on the left, coins, the gem and the clock on
/// the right, all drawn with the game's own art so it reads as part of the
/// world rather than a form laid over it.
public final class Hud extends Component {
    private final LedgeView view;
    private final Image heart;
    private final Image coin;
    private final Image gem;
    private final Image key;
    private Font font;
    private int rightInset;
    private String banner;
    private long bannerUntil;
    private int paintedTick = -1;
    private boolean bannerShown;

    public Hud(LedgeView view) {
        this.view = view;
        setFocusable(false);
        heart = LedgeArt.image("item_heart");
        coin = LedgeArt.image("item_coin").subImage(0, 0, LedgeArt.CELL, LedgeArt.CELL, true);
        gem = LedgeArt.image("item_gem").subImage(0, 0, LedgeArt.CELL, LedgeArt.CELL, true);
        key = LedgeArt.image("item_key");
        setUIID("Hud");
    }

    // The clock and the banner change with time, not with an event, so the strip
    // asks to be repainted whenever the shown tick moves or the banner expires.
    // Nothing else repaints it while the player stands still.
    @Override
    protected void initComponent() {
        super.initComponent();
        if (getComponentForm() != null) {
            getComponentForm().registerAnimated(this);
        }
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
        int t = w == null ? -1 : w.getTick();
        boolean bannerNow = banner != null && System.currentTimeMillis() < bannerUntil;
        if (t != paintedTick || bannerNow != bannerShown) {
            paintedTick = t;
            bannerShown = bannerNow;
            return true;
        }
        return false;
    }

    /// Keeps the right-hand readouts clear of a button in that corner.
    public void setRightInset(int px) {
        rightInset = px;
    }

    /// Shows a line across the top for a few seconds, the level's name as it
    /// starts.
    public void banner(String text) {
        banner = text;
        bannerUntil = System.currentTimeMillis() + 2600;
        repaint();
    }

    /// Formats a score with thin grouping, `12 345`.
    public static String format(long n) {
        String s = String.valueOf(Math.abs(n));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            if (i > 0 && (s.length() - i) % 3 == 0) {
                b.append(' ');
            }
            b.append(s.charAt(i));
        }
        return (n < 0 ? "-" : "") + b;
    }

    private Font font() {
        if (font == null) {
            int px = Math.max(14, CN.convertToPixels(4.2f));
            Font ttf = Font.isTrueTypeFileSupported() ? Font.createTrueTypeFont("Lilita One", "LilitaOne-Regular.ttf") : null;
            font = ttf != null ? ttf.derive(px, Font.STYLE_PLAIN) : Font.createSystemFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_LARGE);
        }
        return font;
    }

    @Override
    public void paint(Graphics g) {
        PlatformWorld w = view.getWorld();
        Actor p = w.getPlayer();
        Font f = font();
        g.setFont(f);
        g.setAntiAliased(true);
        g.setAntiAliasedText(true);
        int icon = (int) (f.getHeight() * 1.15);
        int pad = CN.convertToPixels(3f);
        int top = getY() + pad + safeTop();
        int x = getX() + pad;
        int hp = p != null && p.getHealth() != null ? p.getHealth().getCurrent() : 0;
        int max = p != null && p.getHealth() != null ? p.getHealth().max : 0;
        for (int i = 0; i < max; i++) {
            g.setAlpha(i < hp ? 255 : 70);
            g.drawImage(heart, x, top, icon, icon);
            x += icon * 9 / 10;
        }
        g.setAlpha(255);
        x += icon / 2;
        if (w.getLives() > 0 && w.getLives() < 100) {
            shadowed(g, "x" + w.getLives(), x, top + (icon - f.getHeight()) / 2);
        }
        for (int i = 0; i < w.getKeys().size(); i++) {
            g.drawImage(key, x + f.stringWidth("x00") + i * icon, top, icon, icon);
        }
        // right side, laid out from the edge in; the clock gets a line of its
        // own, centred, so a phone held upright never runs the two sides into
        // each other
        String time = Scoring.time(w.getTick());
        int rx = getX() + getWidth() - pad - rightInset;
        int gems = view.getLevelIndex() >= 0 ? LevelPack.GEMS[view.getLevelIndex()] : 0;
        if (gems > 0) {
            rx -= icon;
            g.setAlpha(w.getSecrets() > 0 ? 255 : 80);
            g.drawImage(gem, rx, top, icon, icon);
            g.setAlpha(255);
            rx -= pad;
        }
        String coins = String.valueOf(w.getCoins());
        rx -= f.stringWidth(coins) + pad;
        shadowed(g, coins, rx, top + (icon - f.getHeight()) / 2);
        rx -= icon + pad / 3;
        g.drawImage(coin, rx, top, icon, icon);
        int clockY = top + icon + pad / 2;
        shadowed(g, time, getX() + (getWidth() - f.stringWidth("0:00.00")) / 2, clockY);
        if (banner != null && System.currentTimeMillis() < bannerUntil) {
            int bw = f.stringWidth(banner);
            shadowed(g, banner, getX() + (getWidth() - bw) / 2, clockY + f.getHeight() + pad);
        } else {
            banner = null;
            String lead = lead(w);
            if (lead != null) {
                shadowed(g, lead, getX() + (getWidth() - f.stringWidth(lead)) / 2, clockY + f.getHeight() + pad);
            }
        }
    }

    /// How far the hero is ahead of the ghost being raced, in tiles, or null
    /// when there is no race. Distance rather than time: the two runs share a
    /// clock, so the gap between them is where each one is now.
    String lead(PlatformWorld w) {
        java.util.List<PlatformWorld> ghosts = view.getGhostWorlds();
        if (ghosts.isEmpty() || w.getPlayer() == null) {
            return null;
        }
        PlatformWorld gw = ghosts.get(0);
        if (gw.isComplete()) {
            return w.isComplete() ? null : "Ghost is home";
        }
        if (gw.getPlayer() == null) {
            return null;
        }
        int tile = w.getGrid().getTileSize();
        int gap = w.getPlayer().getBody().x - gw.getPlayer().getBody().x;
        // tenths of a tile, rounded half away from zero
        int tenths = (int) (((long) Math.abs(gap) * 10 + tile / 2) / tile);
        // a tile reads as a metre, the unit players think in
        String n = (tenths / 10) + "." + (tenths % 10) + " m";
        if (tenths == 0) {
            return "Level with the ghost";
        }
        return gap > 0 ? "Ahead of the ghost by " + n : "Ghost leads by " + n;
    }

    private int safeTop() {
        return getComponentForm() == null ? 0 : getComponentForm().getSafeArea().getY();
    }

    private static void shadowed(Graphics g, String s, int x, int y) {
        // An outline and a drop shadow, both at least two pixels: a one
        // pixel shadow left white text unreadable over the skyway's light
        // clouds.
        int o = Math.max(2, Ui.mm(0.4f));
        g.setColor(0x2a1e30);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                if (dx != 0 || dy != 0) {
                    g.drawString(s, x + dx * o / 2, y + dy * o / 2);
                }
            }
        }
        g.drawString(s, x + o, y + o);
        g.setColor(0xffffff);
        g.drawString(s, x, y);
    }

    @Override
    protected Dimension calcPreferredSize() {
        // icons, the clock and one line under it for the banner or the race,
        // below the safe area
        int icon = font().getHeight();
        return new Dimension(CN.getDisplayWidth(), safeTop() + icon * 4 + CN.convertToPixels(4));
    }
}
