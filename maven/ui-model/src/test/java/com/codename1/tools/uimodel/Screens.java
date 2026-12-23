/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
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
package com.codename1.tools.uimodel;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Paint;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

/// Captures made by hand: a form model and its picture, as `UiShots.java` writes them.
final class Screens {
    static final int W = 200;
    static final int H = 300;

    /// One component; `style` stands for every field of an `S` line that is not set here.
    static final class C {
        String line;
        String style;
        final int x;
        final int y;
        final int w;
        final int h;
        Paint paint;

        C(int depth, String cls, String uiid, int x, int y, int w, int h, String name, String text, String bg,
                String padding, Color paint) {
            String type = cls.substring(Math.max(cls.lastIndexOf('.'), cls.lastIndexOf('$')) + 1);
            this.line = "C\t" + depth + "\t" + type + "\t" + uiid + "\t" + x + "\t" + y + "\t" + w + "\t" + h
                    + "\t0\t0\t1\t1\t" + bg + "\t255\tnone\t0\tBoxLayout-Y\t" + (name.length() == 0 ? "-" : name)
                    + "\t" + text;
            this.style = "S\t" + cls + "\t000000\tMainRegular:18\t" + padding + "\t0,0,0,0\tleft\t255\t-\t-\t-";
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.paint = paint;
        }
    }

    private Screens() {
    }

    /// `c` with checksums for what its border and its background image draw.
    static C drawn(C c, String border, String image) {
        c.style += "\t" + border + "\t" + image;
        return c;
    }

    /// `c` set to `value`: a switch, a slider, or `invisible`.
    static C value(C c, String value) {
        c.style += "\t-\t-\t" + value + "\t-";
        return c;
    }

    /// `c` drawn by the class `by`, or by a painter when that is "-".
    static C by(C c, String by) {
        c.style += "\t-\t-\t-\t-\t" + by;
        return c;
    }

    /// `c` with a name, which it is known by.
    static C named(C c, String name) {
        c.line = c.line.replace("\tBoxLayout-Y\t-\t", "\tBoxLayout-Y\t" + name + "\t");
        return c;
    }

    /// `c` with nothing painted behind what it shows.
    static C transparent(C c) {
        c.line = c.line.replace("\t255\tnone\t", "\t0\tnone\t");
        return c;
    }

    static C at(int depth, String cls, int x, int y, int w, int h, String text, Color paint) {
        return new C(depth, cls, cls.substring(cls.lastIndexOf('.') + 1), x, y, w, h, "", text, "ffffff", "0,0,0,0",
                paint);
    }

    static C form() {
        return form("com.example.CartForm");
    }

    static C form(String cls) {
        return new C(0, cls, "Form", 0, 0, W, H, "", "", "ffffff", "0,0,0,0", Color.WHITE);
    }

    static C box(int depth, String name, int y, int h) {
        return new C(depth, "com.codename1.ui.Container", "Container", 0, y, W, h, name, "", "ffffff", "0,0,0,0", null);
    }

    static C label(int depth, int y, String text) {
        return new C(depth, "com.codename1.ui.Label", "Label", 0, y, W, 20, "", text, "ffffff", "2,2,2,2",
                new Color(0xff000000 | text.hashCode()));
    }

    static C button(int y, int h, String text, String uiid, String bg, String padding) {
        return new C(1, "com.codename1.ui.Button", uiid, 0, y, W, h, "", text, bg, padding,
                new Color(Integer.parseInt(bg, 16)));
    }

    static C badge(int y, int color) {
        return new C(1, "com.example.CartForm$Badge", "", 0, y, W, 30, "", "", "ffffff", "0,0,0,0", new Color(color));
    }

    static String tsv(C... cs) {
        StringBuilder sb = new StringBuilder("# cn1-form-model v1\nDISPLAY\t" + W + "\t" + H + "\n");
        for (C c : cs) {
            sb.append(c.line).append('\n').append(c.style).append('\n');
        }
        return sb.toString();
    }

    static FormModel model(C... cs) throws IOException {
        return FormModel.parse(tsv(cs));
    }

    /// Every component as a filled box a little smaller than itself.
    static BufferedImage picture(C... cs) {
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        for (C c : cs) {
            if (c.paint != null) {
                g.setPaint(c.paint);
                g.fillRect(c.x + (c.w == W && c.h == H ? 0 : 4), c.y + (c.h == H ? 0 : 4), c.w == W && c.h == H ? W
                        : c.w - 8, c.h == H ? H : c.h - 8);
            }
        }
        g.dispose();
        return img;
    }

    /// When a capture was made that a test says nothing else of: 2026-12-14T03:37:00Z. No text of a
    /// test may say the time of its run, and this minute is in none, in whatever time zone.
    private static final long NIGHT = 1797219420000L;

    /// Writes captures of one side: names and what is on them, for `phone-light`.
    static final class Side {
        final File dir;
        private final List<String> list = new ArrayList<String>();

        Side(File dir) {
            this.dir = dir;
        }

        Side add(String name, C... cs) throws IOException {
            return add(name, "form", "ok", cs);
        }

        Side add(String name, String source, String state, C... cs) throws IOException {
            in("phone-light", name, cs);
            list.add(name + "\t" + source + "\tcom.example." + name + "\t" + state);
            Files.write(new File(dir, "screens.tsv").toPath(), list, StandardCharsets.UTF_8);
            return this;
        }

        /// A screen of another class than the one its name says.
        Side of(String cls, String name, String state, C... cs) throws IOException {
            in("phone-light", name, cs);
            list.add(name + "\tform\t" + cls + "\t" + state);
            Files.write(new File(dir, "screens.tsv").toPath(), list, StandardCharsets.UTF_8);
            return this;
        }

        /// What the screen shows in one size and mode; nothing leaves it out there.
        Side in(String mode, String name, C... cs) throws IOException {
            // UiShots compiles its tools there; it is not a size.
            Files.createDirectories(new File(dir, "tool-classes").toPath());
            File variant = new File(dir, mode);
            Files.createDirectories(variant.toPath());
            if (cs.length > 0) {
                File model = new File(variant, name + ".tsv");
                Files.write(model.toPath(), tsv(cs).getBytes(StandardCharsets.UTF_8));
                if (!model.setLastModified(NIGHT)) {
                    throw new IOException("cannot set the time of " + model);
                }
                ImageIO.write(picture(cs), "png", new File(variant, name + ".png"));
            }
            return this;
        }
    }
}
