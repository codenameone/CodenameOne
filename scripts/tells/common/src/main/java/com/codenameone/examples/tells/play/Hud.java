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
package com.codenameone.examples.tells.play;

import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Font;
import com.codename1.ui.Graphics;

/// The writing over the table: each seat's name plate with its stack and
/// what it just did, the bets, the pot, speech bubbles, the line across the
/// middle at a showdown, and a strip along the top for the blinds.
///
/// It is a transparent component layered over the [TableView] and painted
/// with `Graphics`, which is the simplest way to put crisp text over a GPU
/// view. Positions come from the view, which projects its 3D seats to the
/// screen every frame.
public final class Hud extends Component {
    /// Something more to paint: the trainer's face meter.
    public interface Overlay {
        void paint(Graphics g, int width, int height);
    }

    private final TableView view;
    private Font big;
    private Font mid;
    private Font name;
    private Font small;
    private String top;
    private String banner;
    private long bannerUntil;
    private Overlay overlay;

    public Hud(TableView view) {
        this.view = view;
        setFocusable(false);
        getAllStyles().setBgTransparency(0);
    }

    /// The strip along the top: "Blinds 10/20   Hand 7".
    public void setTop(String top) {
        this.top = top;
    }

    /// A word across the table for a couple of seconds.
    public void banner(String text) {
        banner = text;
        bannerUntil = System.currentTimeMillis() + 2000;
    }

    public void setOverlay(Overlay overlay) {
        this.overlay = overlay;
    }

    @Override
    public void paint(Graphics g) {
        if (big == null) {
            // A desktop window is read from arm's length, not a hand's.
            float k = CN.isDesktop() ? 1.45f : 1f;
            big = Art.title(4.4f * k);
            mid = Art.title(3.3f * k);
            name = Art.title(2.3f * k);
            small = Art.body(2.3f * k);
        }
        g.setAntiAliased(true);
        g.setAntiAliasedText(true);
        int ox = getX();
        int oy = getY();
        g.translate(ox, oy);
        try {
            paintSeats(g);
            paintCenter(g);
            paintBubbles(g);
            if (top != null) {
                g.setFont(small);
                int w = small.stringWidth(top) + CN.convertToPixels(4);
                int x = (getWidth() - w) / 2;
                int y = CN.convertToPixels(1.5f);
                int th = small.getHeight() + CN.convertToPixels(1.2f);
                g.setColor(Art.SURFACE);
                g.setAlpha(190);
                g.fillRoundRect(x, y, w, th, th, th);
                g.setAlpha(255);
                g.setColor(Art.LINE);
                g.drawRoundRect(x, y, w - 1, th - 1, th, th);
                g.setColor(Art.MUTED);
                g.drawString(top, x + CN.convertToPixels(2), y + (th - small.getHeight()) / 2);
            }
            if (banner != null && System.currentTimeMillis() < bannerUntil) {
                g.setFont(big);
                shadowed(g, banner, (getWidth() - big.stringWidth(banner)) / 2, getHeight() / 9, Art.TEXT);
            }
            if (overlay != null) {
                overlay.paint(g, getWidth(), getHeight());
            }
        } finally {
            g.translate(-ox, -oy);
        }
    }

    private void paintSeats(Graphics g) {
        int pad = CN.convertToPixels(1.2f);
        for (int i = 0; i < TableView.SEATS; i++) {
            TableView.SeatView s = view.seats[i];
            if (!s.present || s.name == null) {
                continue;
            }
            String label = i == 0 ? "You" : s.name;
            String chips = format(s.chips);
            g.setFont(name);
            int w = Math.max(name.stringWidth(label), small.stringWidth(chips)) + pad * 2;
            int h = name.getHeight() + small.getHeight() + pad;
            int x = (int) s.plateX - w / 2;
            int y = i == 0 ? (int) s.plateY - h / 2 : (int) s.plateY - h / 10;
            x = Math.max(2, Math.min(getWidth() - w - 2, x));
            y = Math.max(2, Math.min(getHeight() - h - 2, y));
            int r = CN.convertToPixels(2);
            g.setAlpha(s.folded || s.away ? 130 : 215);
            g.setColor(Art.SURFACE);
            g.fillRoundRect(x, y, w, h, r, r);
            g.setAlpha(255);
            if (s.turn) {
                // A gold ring that breathes while they think.
                g.setColor(Art.GOLD);
                g.setAlpha(170 + (int) (Math.sin(System.currentTimeMillis() / 220.0) * 70));
                g.drawRoundRect(x - 2, y - 2, w + 3, h + 3, r + 2, r + 2);
                g.drawRoundRect(x - 1, y - 1, w + 1, h + 1, r + 1, r + 1);
                g.setAlpha(255);
            } else {
                g.setColor(Art.LINE);
                g.drawRoundRect(x, y, w - 1, h - 1, r, r);
            }
            g.setAlpha(s.folded || s.away ? 120 : 255);
            g.setColor(Art.TEXT);
            g.drawString(label, x + (w - name.stringWidth(label)) / 2, y + pad / 2);
            g.setFont(small);
            g.setColor(Art.GOLD);
            g.drawString(chips, x + (w - small.stringWidth(chips)) / 2, y + pad / 2 + name.getHeight());
            g.setAlpha(255);
            String status = s.away ? "AWAY" : s.status;
            if (status != null) {
                g.setFont(small);
                int sw = small.stringWidth(status) + pad;
                int sx = x + (w - sw) / 2;
                int sy = y + h + 2;
                int sh = small.getHeight();
                g.setColor(statusColor(status));
                g.setAlpha(230);
                g.fillRoundRect(sx, sy, sw, sh, sh, sh);
                g.setAlpha(255);
                g.setColor(status.startsWith("RAISE") || status.startsWith("BET") ? Art.BG : Art.TEXT);
                g.drawString(status, sx + pad / 2, sy);
            }
            if (s.bet > 0) {
                String b = format(s.bet);
                g.setFont(small);
                shadowed(g, b, (int) s.betX - small.stringWidth(b) / 2, (int) s.betY, Art.TEXT);
            }
        }
    }

    private void paintCenter(Graphics g) {
        if (view.pot > 0) {
            String p = "Pot " + format(view.pot);
            g.setFont(small);
            shadowed(g, p, (int) view.potX - small.stringWidth(p) / 2, (int) view.potY, Art.GOLD_LIGHT);
        }
        String line = view.headline;
        if (line != null) {
            // The biggest face that fits across the screen with a margin.
            Font f = big;
            int room = getWidth() - CN.convertToPixels(8);
            if (f.stringWidth(line) > room) {
                f = mid;
            }
            if (f.stringWidth(line) > room) {
                f = name;
            }
            g.setFont(f);
            int w = f.stringWidth(line) + CN.convertToPixels(4);
            int x = (getWidth() - w) / 2;
            int y = getHeight() * 2 / 5;
            int lh = f.getHeight() + CN.convertToPixels(2);
            g.setColor(Art.BG);
            g.setAlpha(200);
            g.fillRoundRect(x, y, w, lh, lh, lh);
            g.setAlpha(255);
            g.setColor(Art.GOLD);
            g.drawRoundRect(x, y, w - 1, lh - 1, lh, lh);
            g.setColor(Art.TEXT);
            g.drawString(line, x + CN.convertToPixels(2), y + (lh - f.getHeight()) / 2);
        }
    }

    private void paintBubbles(Graphics g) {
        int pad = CN.convertToPixels(1.4f);
        int max = Math.max(CN.convertToPixels(30), getWidth() / 2);
        for (int i = 1; i < TableView.SEATS; i++) {
            TableView.SeatView s = view.seats[i];
            String text = s.bubble;
            if (text == null || !s.present) {
                continue;
            }
            g.setFont(name);
            String[] lines = wrap(text, name, max - pad * 2);
            int w = 0;
            for (String l : lines) {
                w = Math.max(w, name.stringWidth(l));
            }
            w += pad * 2;
            int h = lines.length * name.getHeight() + pad;
            int x = Math.max(4, Math.min(getWidth() - w - 4, (int) s.plateX - w / 2));
            int y = Math.max(4, (int) s.plateY - h - CN.convertToPixels(9));
            g.setColor(0xf6f5f2);
            g.fillRoundRect(x, y, w, h, pad * 2, pad * 2);
            int tail = (int) Math.max(x + 12, Math.min(x + w - 12, s.plateX));
            g.fillTriangle(tail - 8, y + h - 1, tail + 8, y + h - 1, tail, y + h + 12);
            g.setColor(Art.BG);
            for (int k = 0; k < lines.length; k++) {
                g.drawString(lines[k], x + pad, y + pad / 2 + k * name.getHeight());
            }
        }
    }

    private static int statusColor(String status) {
        if (status.startsWith("FOLD")) {
            return 0x3a4150;
        }
        if (status.startsWith("ALL")) {
            return Art.DANGER;
        }
        if (status.startsWith("RAISE") || status.startsWith("BET")) {
            return Art.GOLD;
        }
        if (status.startsWith("WIN")) {
            return Art.GOOD;
        }
        return 0x34507a;
    }

    static String[] wrap(String text, Font f, int width) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        StringBuilder line = new StringBuilder();
        int start = 0;
        while (start < text.length()) {
            int sp = text.indexOf(' ', start);
            String word = sp < 0 ? text.substring(start) : text.substring(start, sp);
            String tryLine = line.length() == 0 ? word : line + " " + word;
            if (f.stringWidth(tryLine) > width && line.length() > 0) {
                out.add(line.toString());
                line.setLength(0);
                line.append(word);
            } else {
                line.setLength(0);
                line.append(tryLine);
            }
            start = sp < 0 ? text.length() : sp + 1;
        }
        if (line.length() > 0) {
            out.add(line.toString());
        }
        return out.toArray(new String[out.size()]);
    }

    private static void shadowed(Graphics g, String s, int x, int y, int color) {
        g.setColor(0x000000);
        g.setAlpha(170);
        g.drawString(s, x + 2, y + 2);
        g.setAlpha(255);
        g.setColor(color);
        g.drawString(s, x, y);
    }

    /// 1234567 as "1,234,567".
    public static String format(long n) {
        String s = Long.toString(n);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            if (i > 0 && (s.length() - i) % 3 == 0 && s.charAt(i - 1) != '-') {
                b.append(',');
            }
            b.append(s.charAt(i));
        }
        return b.toString();
    }
}
