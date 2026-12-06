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

import com.codename1.ui.Font;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codenameone.examples.tells.poker.Card;

/// Paints every texture the table uses: card faces and backs, the felt,
/// the venue's wall and floor, and the characters' portraits.
///
/// All of it is drawn with [Graphics] into mutable images, which keeps the
/// template free of binary art and lets a card back or a venue be a few
/// lines of code. The view uploads each image once as a texture. The style
/// is quiet on purpose: clean type, flat shapes with one soft light, gold
/// only where the eye should go.
public final class Paint {
    /// Card texture size; a card is 5:7.
    public static final int CARD_W = 200;
    public static final int CARD_H = 280;
    /// Portrait texture size.
    public static final int AVATAR = 256;
    private static final String[] RANKS = {"2", "3", "4", "5", "6", "7", "8", "9", "10", "J", "Q", "K", "A"};
    private static final int RED = 0xd23b42;
    private static final int BLACK = 0x16181d;

    private Paint() {
    }

    private static Graphics smooth(Image img) {
        Graphics g = img.getGraphics();
        g.setAntiAliased(true);
        g.setAntiAliasedText(true);
        return g;
    }

    // ---- cards ---------------------------------------------------------------

    /// The face of a card: index top left and bottom right, one large pip
    /// (or the court letter) in the middle. Nothing else.
    public static Image face(Card c) {
        Image img = Image.createImage(CARD_W, CARD_H, 0);
        Graphics g = smooth(img);
        g.setColor(0xfbfbf9);
        g.fillRoundRect(0, 0, CARD_W, CARD_H, 30, 30);
        g.setColor(0xdcdcd6);
        g.drawRoundRect(1, 1, CARD_W - 3, CARD_H - 3, 28, 28);
        int color = c.isRed() ? RED : BLACK;
        String r = RANKS[c.rank() - 2];
        Font idx = Art.titlePx(46);
        g.setColor(color);
        g.setFont(idx);
        int rx = 16 + (34 - idx.stringWidth(r)) / 2;
        g.drawString(r, Math.max(10, rx), 12);
        suit(g, c.suit(), 17, 14 + idx.getHeight(), 32, color);
        // The bottom-right index, for a fanned hand.
        g.drawString(r, CARD_W - 16 - Math.max(34, idx.stringWidth(r)) + (Math.max(34, idx.stringWidth(r))
                - idx.stringWidth(r)) / 2, CARD_H - 12 - idx.getHeight() - 36);
        suit(g, c.suit(), CARD_W - 17 - 32, CARD_H - 14 - 32, 32, color);
        if (c.rank() >= 11 && c.rank() <= 13) {
            // A court card: its letter in a fine gold frame.
            int fx = 52;
            int fy = 62;
            int fw = CARD_W - 104;
            int fh = CARD_H - 124;
            g.setColor(c.isRed() ? 0xfbeeee : 0xeff0f3);
            g.fillRoundRect(fx, fy, fw, fh, 14, 14);
            g.setColor(0xc9a65a);
            g.drawRoundRect(fx, fy, fw, fh, 14, 14);
            g.drawRoundRect(fx + 4, fy + 4, fw - 8, fh - 8, 10, 10);
            Font big = Art.titlePx(84);
            g.setFont(big);
            g.setColor(color);
            g.drawString(r, fx + (fw - big.stringWidth(r)) / 2, fy + (fh - big.getHeight()) / 2 - 12);
            suit(g, c.suit(), CARD_W / 2 - 14, fy + fh - 44, 28, color);
        } else {
            int s = c.rank() == 14 ? 96 : 76;
            suit(g, c.suit(), (CARD_W - s) / 2, (CARD_H - s) / 2, s, color);
        }
        return img;
    }

    /// A suit symbol in a `size` box at (x, y), drawn from shapes so no
    /// font has to carry it.
    public static void suit(Graphics g, int suit, int x, int y, int size, int color) {
        g.setColor(color);
        int s = size;
        switch (suit) {
            case 0:
                g.fillArc(x + s * 29 / 100, y, s * 42 / 100, s * 42 / 100, 0, 360);
                g.fillArc(x + s * 3 / 100, y + s * 33 / 100, s * 42 / 100, s * 42 / 100, 0, 360);
                g.fillArc(x + s * 55 / 100, y + s * 33 / 100, s * 42 / 100, s * 42 / 100, 0, 360);
                g.fillTriangle(x + s / 2, y + s * 40 / 100, x + s * 34 / 100, y + s, x + s * 66 / 100, y + s);
                break;
            case 1:
                g.fillPolygon(new int[] {x + s / 2, x + s * 88 / 100, x + s / 2, x + s * 12 / 100},
                        new int[] {y, y + s / 2, y + s, y + s / 2}, 4);
                break;
            case 2:
                g.fillArc(x, y + s * 4 / 100, s * 54 / 100, s * 54 / 100, 0, 360);
                g.fillArc(x + s * 46 / 100, y + s * 4 / 100, s * 54 / 100, s * 54 / 100, 0, 360);
                g.fillTriangle(x + s * 2 / 100, y + s * 40 / 100, x + s * 98 / 100, y + s * 40 / 100,
                        x + s / 2, y + s);
                break;
            default:
                g.fillArc(x, y + s * 38 / 100, s * 54 / 100, s * 46 / 100, 0, 360);
                g.fillArc(x + s * 46 / 100, y + s * 38 / 100, s * 54 / 100, s * 46 / 100, 0, 360);
                g.fillTriangle(x + s * 2 / 100, y + s * 60 / 100, x + s * 98 / 100, y + s * 60 / 100,
                        x + s / 2, y);
                g.fillTriangle(x + s / 2, y + s * 62 / 100, x + s * 32 / 100, y + s, x + s * 68 / 100, y + s);
                break;
        }
    }

    /// The back of a card, in one of the shop's styles: a deep ground, a
    /// fine pattern and a thin inset border, like a good deck.
    public static Image back(String style) {
        String s = style == null ? "back-red" : style;
        int ground;
        int ground2;
        int ink;
        int pattern;
        if ("back-midnight".equals(s)) {
            ground = 0x101a33;
            ground2 = 0x1b2a4d;
            ink = 0x8ea6d6;
            pattern = 0;
        } else if ("back-doily".equals(s)) {
            ground = 0xf2efe8;
            ground2 = 0xffffff;
            ink = 0xa8894a;
            pattern = 1;
        } else if ("back-leopard".equals(s)) {
            ground = 0x17130d;
            ground2 = 0x2a2116;
            ink = 0xc9a65a;
            pattern = 2;
        } else if ("back-neon".equals(s)) {
            ground = 0x07090d;
            ground2 = 0x111722;
            ink = 0x3ee6d8;
            pattern = 3;
        } else if ("back-gold".equals(s)) {
            ground = 0x0e0d0b;
            ground2 = 0x1d1a14;
            ink = 0xd6b46a;
            pattern = 1;
        } else {
            ground = 0x5a1620;
            ground2 = 0x7a2230;
            ink = 0xe6b9a6;
            pattern = 0;
        }
        Image img = Image.createImage(CARD_W, CARD_H, 0);
        Graphics g = smooth(img);
        g.setColor(0xfbfbf9);
        g.fillRoundRect(0, 0, CARD_W, CARD_H, 30, 30);
        int m = 10;
        g.setColor(ground);
        g.fillRoundRect(m, m, CARD_W - m * 2, CARD_H - m * 2, 20, 20);
        g.fillRadialGradient(ground2, ground, m, m + 20, CARD_W - m * 2, CARD_H - m * 2 - 40);
        g.setColor(ink);
        // Coarse and soft on purpose: a texture has no mipmaps here, and a
        // fine 1 px pattern shimmers once the card is small on the felt.
        g.setAlpha(64);
        int x0 = m + 8;
        int y0 = m + 8;
        int w = CARD_W - (m + 8) * 2;
        int h = CARD_H - (m + 8) * 2;
        g.setClip(x0, y0, w, h);
        if (pattern == 0) {
            // A fine diamond lattice.
            for (int k = -h; k < w + h; k += 26) {
                g.drawLine(x0 + k, y0, x0 + k + h, y0 + h);
                g.drawLine(x0 + k + 1,y0,x0 + k + h + 1,y0 + h);
                g.drawLine(x0 + k, y0 + h, x0 + k + h, y0);
                g.drawLine(x0 + k + 1,y0 + h,x0 + k + h + 1,y0);
            }
        } else if (pattern == 1) {
            // Concentric rays from the middle: a sunburst.
            int cx = CARD_W / 2;
            int cy = CARD_H / 2;
            for (int a = 0; a < 360; a += 12) {
                double r = Math.toRadians(a);
                g.drawLine(cx, cy, cx + (int) (Math.cos(r) * 200), cy + (int) (Math.sin(r) * 200));
                g.drawLine(cx + 1,cy,cx + (int) (Math.cos(r) * 200) + 1,cy + (int) (Math.sin(r) * 200));
            }
        } else if (pattern == 2) {
            // Scattered rosettes.
            for (int i = 0; i < 46; i++) {
                int px = x0 + (i * 37) % w;
                int py = y0 + (i * 53) % h;
                int d = 8 + (i * 7) % 8;
                g.drawArc(px, py, d, d * 3 / 4, 20, 300);
                g.fillArc(px + d / 3, py + d / 4, d / 3, d / 4, 0, 360);
            }
        } else {
            // A grid in light.
            for (int k = 0; k < w; k += 30) {
                g.drawLine(x0 + k, y0, x0 + k, y0 + h);
                g.drawLine(x0 + k + 1,y0,x0 + k + 1,y0 + h);
            }
            for (int k = 0; k < h; k += 30) {
                g.drawLine(x0, y0 + k, x0 + w, y0 + k);
                g.drawLine(x0 + 1,y0 + k,x0 + w + 1,y0 + k);
            }
        }
        g.setClip(0, 0, CARD_W, CARD_H);
        g.setAlpha(255);
        g.drawRoundRect(x0 - 2, y0 - 2, w + 3, h + 3, 14, 14);
        // The monogram in the middle.
        int d = 64;
        g.setColor(ground);
        g.fillArc((CARD_W - d) / 2, (CARD_H - d) / 2, d, d, 0, 360);
        g.setColor(ink);
        g.drawArc((CARD_W - d) / 2, (CARD_H - d) / 2, d, d, 0, 360);
        Font f = Art.titlePx(30);
        g.setFont(f);
        g.drawString("T", (CARD_W - f.stringWidth("T")) / 2, (CARD_H - f.getHeight()) / 2);
        return img;
    }

    // ---- chips ---------------------------------------------------------------

    /// A chip face: the body colour, six edge inserts in white, a fine inlay
    /// ring and a lighter centre, like a weighted clay casino chip.
    public static Image chip(int color) {
        int n = 128;
        Image img = Image.createImage(n, n, 0xff000000 | color);
        Graphics g = smooth(img);
        g.setColor(color);
        g.fillRect(0, 0, n, n);
        g.setColor(0xf2efe8);
        for (int i = 0; i < 6; i++) {
            int a = i * 60 - 12;
            g.fillArc(2, 2, n - 4, n - 4, a, 24);
        }
        g.setColor(color);
        g.fillArc(16, 16, n - 32, n - 32, 0, 360);
        g.setColor(brighten(color, 40));
        g.drawArc(22, 22, n - 44, n - 44, 0, 360);
        g.setColor(brighten(color, 18));
        g.fillArc(30, 30, n - 60, n - 60, 0, 360);
        return img;
    }

    /// The dealer button: an ivory puck with a black "D".
    public static Image dealer() {
        int n = 128;
        Image img = Image.createImage(n, n, 0xfff3f0e8);
        Graphics g = smooth(img);
        g.setColor(0xc9c3b6);
        g.drawArc(10, 10, n - 20, n - 20, 0, 360);
        Font f = Art.titlePx(64);
        g.setFont(f);
        g.setColor(BLACK);
        g.drawString("D", (n - f.stringWidth("D")) / 2, (n - f.getHeight()) / 2);
        return img;
    }

    // ---- the room ------------------------------------------------------------

    /// The table top: an oval of felt lit from above, a fine gold betting
    /// line, and a padded leather rail. Outside the oval is transparent.
    public static Image felt(Venue v, int w, int h) {
        int felt = v.felt & 0xffffff;
        Image img = Image.createImage(w, h, 0xff000000 | felt);
        Graphics g = smooth(img);
        // The cloth is lit by the scene now; the gradient only keeps the
        // middle a touch warmer than the edges, as a lamp overhead does.
        g.fillRadialGradient(brighten(felt, 14), darken(felt, 22), -w / 6, -h / 6, w * 4 / 3, h * 4 / 3);
        // Nap: a fine scatter of lighter and darker fibres, so the cloth
        // reads as cloth up close instead of a plastic sheet.
        java.util.Random r = new java.util.Random(7);
        for (int i = 0; i < w * h / 6; i++) {
            g.setColor(r.nextBoolean() ? brighten(felt, 22) : darken(felt, 26));
            g.setAlpha(18 + r.nextInt(20));
            g.fillRect(r.nextInt(w), r.nextInt(h), 1 + r.nextInt(2), 1);
        }
        // The betting line: a thin gold racetrack inside the rail.
        g.setColor(0xd6b46a);
        g.setAlpha(150);
        int steps = 180;
        int px = 0;
        int py = 0;
        for (int i = 0; i <= steps; i++) {
            float[] p = TableMesh.outline(w * 0.37f, h * 0.37f, 2 * Math.PI * i / steps, 0);
            int x = Math.round(w / 2f + p[0]);
            int y = Math.round(h / 2f + p[1]);
            if (i > 0) {
                g.drawLine(px, py, x, y);
                g.drawLine(px, py + 1, x, y + 1);
            }
            px = x;
            py = y;
        }
        g.setAlpha(34);
        Font f = Art.titlePx(Math.max(12, w / 13));
        g.setFont(f);
        g.setColor(0xffffff);
        String mark = "T E L L S";
        g.drawString(mark, (w - f.stringWidth(mark)) / 2, h * 61 / 100);
        g.setAlpha(255);
        return img;
    }

    /// The same picture inside a transparent margin of `pad` pixels. A quad
    /// textured edge to edge has a hard, stair-stepped border once it is
    /// turned at an angle; with the margin the texture's own filtering fades
    /// the edge out, which antialiases it.
    public static Image padded(Image src, int pad) {
        Image img = Image.createImage(src.getWidth() + pad * 2, src.getHeight() + pad * 2, 0);
        Graphics g = img.getGraphics();
        g.drawImage(src, pad, pad);
        return img;
    }

    /// A player's token at the table: a lacquered disc with a gold rim and
    /// their monogram, which the view stands up on its edge and lights like
    /// the chips. The ring from 0.44 to 0.5 of the radius is the rim, and
    /// it is also what wraps round the disc's edge.
    public static Image token(Cast.Character c) {
        int n = AVATAR;
        Image img = Image.createImage(n, n, 0xff000000 | 0xb8964f);
        Graphics g = smooth(img);
        int cx = n / 2;
        // The rim: brushed gold, brighter at the top where the lamp is.
        g.fillRadialGradient(0xf0d79a, 0x8a6a2c, -n / 3, -n / 2, n * 5 / 3, n * 5 / 3);
        int in = n * 6 / 100;
        int lacquer = darken(c.jacket & 0xffffff, 28);
        g.setColor(lacquer);
        g.fillArc(in, in, n - in * 2, n - in * 2, 0, 360);
        g.fillRadialGradient(brighten(lacquer, 34), darken(lacquer, 30), in - n / 5, in - n / 4,
                n - in * 2 + n / 3, n - in * 2 + n / 3);
        // A hairline of gold just inside the rim.
        g.setColor(0xd6b46a);
        g.setAlpha(170);
        int line = n * 11 / 100;
        g.drawArc(line, line, n - line * 2, n - line * 2, 0, 360);
        g.setAlpha(255);
        String mono = monogram(c.name);
        Font f = Art.titlePx(n * (mono.length() > 1 ? 30 : 40) / 100f);
        g.setFont(f);
        g.setColor(0x2a2010);
        g.setAlpha(140);
        g.drawString(mono, cx - f.stringWidth(mono) / 2 + 2, cx - f.getHeight() / 2 + 3);
        g.setAlpha(255);
        g.setColor(0xe9cf8e);
        g.drawString(mono, cx - f.stringWidth(mono) / 2, cx - f.getHeight() / 2);
        return img;
    }

    /// "Slow-Roll Rhonda" as "SR", "The Accountant" as "A", "riley" as "R".
    static String monogram(String name) {
        if (name == null || name.length() == 0) {
            return "?";
        }
        StringBuilder b = new StringBuilder();
        boolean start = true;
        for (int i = 0; i < name.length() && b.length() < 2; i++) {
            char ch = name.charAt(i);
            boolean letter = (ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z');
            if (start && letter && !(b.length() == 0 && name.startsWith("The ") && i == 0)) {
                b.append(Character.toUpperCase(ch));
            }
            start = !letter && ch != '\'';
        }
        return b.length() == 0 ? "?" : b.toString();
    }

    /// The wall behind the far seats: a deep gradient, soft out-of-focus
    /// lights, and the venue's sign in thin neon.
    public static Image wall(Venue v, int w, int h) {
        Image img = Image.createImage(w, h, 0xff000000 | v.wallBottom);
        Graphics g = smooth(img);
        g.fillLinearGradient(v.wallTop & 0xffffff, v.wallBottom & 0xffffff, 0, 0, w, h, false);
        int neon = v.neon & 0xffffff;
        // A soft pool of light where the sign hangs.
        g.fillRadialGradient(brighten(v.wallTop & 0xffffff, 22), v.wallTop & 0xffffff, w / 4, 0, w / 2, h / 2);
        neon(g, v.sign, neon, w / 2, h / 9, Math.max(16, h / 9));
        return img;
    }

    /// Text in thin neon: a wide faint glow, a narrower one, the tube.
    static void neon(Graphics g, String text, int color, int cx, int y, int px) {
        Font f = Art.bodyPx(px);
        g.setFont(f);
        int x = cx - f.stringWidth(text) / 2;
        g.setColor(color);
        for (int r = 6; r >= 2; r -= 2) {
            g.setAlpha(18);
            for (int dx = -r; dx <= r; dx += 2) {
                for (int dy = -r; dy <= r; dy += 2) {
                    g.drawString(text, x + dx, y + dy);
                }
            }
        }
        g.setAlpha(255);
        g.setColor(brighten(color, 120));
        g.drawString(text, x, y);
    }

    /// The floor far below the table: dark, with a faint sheen.
    public static Image floor(Venue v, int w, int h) {
        Image img = Image.createImage(w, h, 0xff000000 | darken(v.floor & 0xffffff, 20));
        Graphics g = smooth(img);
        // A pool of lamplight under the table, falling away to the dark.
        g.fillRadialGradient(brighten(v.floor & 0xffffff, 18), darken(v.floor & 0xffffff, 30),
                w / 4, h / 4, w / 2, h / 2);
        return img;
    }

    // ---- portraits -----------------------------------------------------------

    /// A character's medallion: a circle with a lit backdrop in their color,
    /// a shaded head-and-shoulders bust, their hat or hair, their prop, and a
    /// thin ring around it all. Outside the circle is transparent.
    public static Image portrait(Cast.Character c) {
        int n = AVATAR;
        Image img = Image.createImage(n, n, 0);
        Graphics g = smooth(img);
        int jacket = c.jacket & 0xffffff;
        int skin = c.skin & 0xffffff;
        int hat = c.hat & 0xffffff;
        // Backdrop: the jacket's color, lit from the upper left.
        g.setColor(darken(jacket, 30));
        g.fillRect(0, 0, n, n);
        g.fillRadialGradient(brighten(jacket, 70), darken(jacket, 40), -n / 4, -n / 4, n * 3 / 2, n * 3 / 2);
        int cx = n / 2;
        // Shoulders and jacket, with a white shirt and a dark tie in the V.
        g.setColor(darken(jacket, 10));
        g.fillArc(cx - 104, 182, 208, 170, 0, 180);
        g.fillRect(cx - 104, 266, 208, 40);
        g.setColor(brighten(jacket, 18));
        g.fillArc(cx - 96, 188, 90, 120, 90, 90);
        g.setColor(0xf4f2ee);
        g.fillTriangle(cx - 30, 196, cx + 30, 196, cx, 262);
        g.setColor(darken(jacket, 50));
        g.fillTriangle(cx - 8, 204, cx + 8, 204, cx, 250);
        // Lapels.
        g.setColor(darken(jacket, 22));
        g.fillTriangle(cx - 30, 196, cx - 52, 210, cx - 4, 262);
        g.fillTriangle(cx + 30, 196, cx + 52, 210, cx + 4, 262);
        // Neck, in shadow.
        g.setColor(darken(skin, 34));
        g.fillRect(cx - 18, 168, 36, 36);
        // Head: an oval, shaded on the right, with ears.
        int hw = 92;
        int hh = 112;
        int hx = cx - hw / 2;
        int hy = 70;
        g.setColor(darken(skin, 14));
        g.fillArc(hx - 9, hy + 46, 20, 30, 0, 360);
        g.fillArc(hx + hw - 11, hy + 46, 20, 30, 0, 360);
        g.setColor(skin);
        g.fillArc(hx, hy, hw, hh, 0, 360);
        g.setColor(darken(skin, 18));
        g.setAlpha(150);
        g.fillArc(hx + hw / 2, hy + 6, hw / 2 - 2, hh - 12, 300, 120);
        g.setAlpha(255);
        g.setColor(brighten(skin, 24));
        g.setAlpha(110);
        g.fillArc(hx + 14, hy + 14, hw / 3, hh / 3, 0, 360);
        g.setAlpha(255);
        // Features: brows, eyes with a catch light, a nose shadow, a mouth.
        int ey = hy + 56;
        int brow = darken(hat == 0xdfe1e6 ? 0x9a9ca3 : hat, 0);
        g.setColor(darken(brow, 10));
        g.fillRoundRect(cx - 32, ey - 14, 22, 5, 4, 4);
        g.fillRoundRect(cx + 10, ey - 14, 22, 5, 4, 4);
        g.setColor(0x1b1a1c);
        g.fillArc(cx - 27, ey - 4, 13, 10, 0, 360);
        g.fillArc(cx + 14, ey - 4, 13, 10, 0, 360);
        g.setColor(0xffffff);
        g.fillArc(cx - 22, ey - 2, 4, 4, 0, 360);
        g.fillArc(cx + 19, ey - 2, 4, 4, 0, 360);
        g.setColor(darken(skin, 34));
        g.fillArc(cx - 4, ey + 8, 12, 22, 270, 180);
        g.setColor(darken(skin, 70));
        g.fillRoundRect(cx - 14, ey + 36, 28, 4, 4, 4);
        hair(g, c, hx, hy, hw, hh, hat);
        prop(g, c, cx, ey);
        // Cut to a circle and ring it.
        Image circle = Image.createImage(n, n, 0xff000000);
        Graphics cg = circle.getGraphics();
        cg.setAntiAliased(true);
        cg.setColor(0xffffff);
        cg.fillArc(2, 2, n - 4, n - 4, 0, 360);
        Image out = img.applyMask(circle.createMask());
        Graphics og = smooth(out);
        og.setColor(Art.GOLD);
        og.setAlpha(200);
        og.drawArc(3, 3, n - 7, n - 7, 0, 360);
        og.drawArc(4, 4, n - 9, n - 9, 0, 360);
        og.setAlpha(255);
        return out;
    }

    private static void hair(Graphics g, Cast.Character c, int hx, int hy, int hw, int hh, int hat) {
        int cx = hx + hw / 2;
        switch (c.headwear) {
            case 1:
                // Fedora: a crown with a pinch and a band, a wide brim.
                g.setColor(hat);
                g.fillRoundRect(cx - 50, hy - 26, 100, 52, 26, 26);
                g.setColor(darken(hat, 20));
                g.fillRoundRect(cx - 84, hy + 18, 168, 18, 18, 18);
                g.setColor(0x6e1f24);
                g.fillRect(cx - 50, hy + 6, 100, 10);
                break;
            case 2:
                // Swept-back hair with a side part.
                g.setColor(hat);
                g.fillArc(hx - 6, hy - 10, hw + 12, hh * 2 / 3, 0, 180);
                g.fillArc(hx - 8, hy + 10, 30, 70, 90, 180);
                g.fillArc(hx + hw - 22, hy + 10, 30, 70, 270, 180);
                g.setColor(brighten(hat, 30));
                g.fillArc(hx + 14, hy - 2, hw / 2, 18, 0, 180);
                break;
            case 3:
                // A silver bun.
                g.setColor(hat);
                g.fillArc(hx - 8, hy - 6, hw + 16, hh / 2 + 10, 0, 180);
                g.fillArc(cx - 26, hy - 40, 52, 46, 0, 360);
                g.setColor(darken(hat, 24));
                g.drawArc(cx - 18, hy - 32, 36, 30, 30, 240);
                break;
            case 4:
                // A slim top hat.
                g.setColor(hat);
                g.fillRect(cx - 40, hy - 62, 80, 82);
                g.setColor(darken(hat, 14));
                g.fillRoundRect(cx - 70, hy + 14, 140, 14, 14, 14);
                g.setColor(0x8a6a2a);
                g.fillRect(cx - 40, hy + 4, 80, 9);
                break;
            case 5:
                // A knit cap.
                g.setColor(hat);
                g.fillArc(hx - 6, hy - 22, hw + 12, hh * 3 / 4, 0, 180);
                g.setColor(darken(hat, 18));
                g.fillRoundRect(hx - 8, hy + 12, hw + 16, 20, 10, 10);
                break;
            default:
                // Short hair.
                g.setColor(hat);
                g.fillArc(hx - 2, hy - 8, hw + 4, hh / 2 + 6, 0, 180);
                g.fillRect(hx - 2, hy + 18, 10, 26);
                g.fillRect(hx + hw - 8, hy + 18, 10, 26);
                break;
        }
    }

    private static void prop(Graphics g, Cast.Character c, int cx, int ey) {
        switch (c.prop) {
            case 1:
                // A trim mustache.
                g.setColor(darken(c.hat & 0xffffff, 0));
                g.fillArc(cx - 22, ey + 26, 22, 10, 0, 180);
                g.fillArc(cx, ey + 26, 22, 10, 0, 180);
                break;
            case 2:
                // Dark glasses with a gloss.
                g.setColor(0x0d0e12);
                g.fillRoundRect(cx - 36, ey - 8, 32, 20, 10, 10);
                g.fillRoundRect(cx + 4, ey - 8, 32, 20, 10, 10);
                g.fillRect(cx - 4, ey - 3, 8, 3);
                g.setColor(0xffffff);
                g.setAlpha(70);
                g.fillRoundRect(cx - 32, ey - 6, 12, 5, 4, 4);
                g.fillRoundRect(cx + 8, ey - 6, 12, 5, 4, 4);
                g.setAlpha(255);
                break;
            case 3:
                // A gold monocle on a chain.
                g.setColor(Art.GOLD);
                g.drawArc(cx + 8, ey - 10, 26, 26, 0, 360);
                g.drawArc(cx + 9, ey - 9, 24, 24, 0, 360);
                g.drawLine(cx + 30, ey + 14, cx + 46, ey + 70);
                break;
            case 4:
                // A cigar at the corner of the mouth, its tip glowing.
                g.setColor(0x5a3a22);
                g.fillRoundRect(cx + 8, ey + 33, 54, 10, 8, 8);
                g.setColor(0xc9a65a);
                g.fillRect(cx + 18, ey + 33, 6, 10);
                g.setColor(0xff7a2a);
                g.fillArc(cx + 56, ey + 33, 10, 10, 0, 360);
                break;
            default:
                break;
        }
    }

    static int brighten(int rgb, int by) {
        return channel(rgb, 16, by) << 16 | channel(rgb, 8, by) << 8 | channel(rgb, 0, by);
    }

    static int darken(int rgb, int by) {
        return brighten(rgb, -by);
    }

    private static int channel(int rgb, int shift, int by) {
        return Math.max(0, Math.min(255, ((rgb >> shift) & 0xff) + by));
    }
}
