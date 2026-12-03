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
package com.codename1.components;

import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Font;
import com.codename1.ui.Graphics;
import com.codename1.ui.Image;
import com.codename1.ui.geom.Dimension;
import com.codename1.ui.plaf.Style;

/// A round picture of a person, or their initials on a coloured circle when there is
/// no picture, with an optional presence dot.
///
/// ```java
/// Avatar a = new Avatar("Ada Lovelace", null);   // "AL" on a colour from the name
/// a.setImage(Image.createImage(200, 120, 0xff8899aa)); // a photo, cropped to a circle
/// a.setStatusColor(0x2e7d32);                      // a green "online" dot
/// ```
///
/// The colour of the initials circle is derived from the name, so a person keeps the
/// same colour everywhere. The size is `setSize` millimetres (8 by default). The UIID
/// is `Avatar`; its font, when themed, is used for the initials.
public class Avatar extends Component {
    private static final int[] COLORS = {
        0x5c6bc0, 0x26a69a, 0xef5350, 0xab47bc, 0xffa726, 0x42a5f5, 0x8d6e63, 0x66bb6a
    };
    private String personName;
    private Image image;
    private Image masked;
    private int maskedFor = -1;
    private float sizeMM = 8f;
    private int statusColor = -1;
    private int ringColor = -1;
    /// Ring color that means "whatever is painted behind me", resolved at paint time
    /// from the nearest opaque ancestor. AvatarGroup uses it: a group sits on a card
    /// or a list row far more often than on the bare form, and a ring in the form's
    /// color vanished against such a row, letting the circles run into one another.
    static final int RING_BEHIND = -2;
    private String shownText;

    /// An avatar with neither a name nor a picture.
    public Avatar() {
        this(null, null);
    }

    /// An avatar.
    ///
    /// #### Parameters
    ///
    /// - `name`: the person's name, for the initials and accessibility text
    ///
    /// - `image`: the picture, or null for initials
    public Avatar(String name, Image image) {
        setUIID(Palette.uiid(this, "Avatar", "Container"));
        this.personName = name;
        this.image = image;
    }

    /// The initials of a name: the first letters of its first and last words.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name
    ///
    /// #### Returns
    ///
    /// one or two upper-case letters, or an empty string
    public static String initials(String name) {
        if (name == null) {
            return "";
        }
        String t = name.trim();
        if (t.length() == 0) {
            return "";
        }
        int lastSpace = t.lastIndexOf(' ');
        StringBuilder b = new StringBuilder(2);
        b.append(Character.toUpperCase(t.charAt(0)));
        if (lastSpace > 0 && lastSpace + 1 < t.length()) {
            b.append(Character.toUpperCase(t.charAt(lastSpace + 1)));
        }
        return b.toString();
    }

    /// Sets the person's name.
    ///
    /// #### Parameters
    ///
    /// - `name`: the person's name
    public void setPersonName(String name) {
        this.personName = name;
        repaint();
    }

    /// The person's name.
    ///
    /// #### Returns
    ///
    /// the name, or null
    public String getPersonName() {
        return personName;
    }

    /// Replaces the initials with other short text, such as a count.
    ///
    /// #### Parameters
    ///
    /// - `text`: up to three characters, or null for the initials of the name
    public void setInitials(String text) {
        shownText = text;
        repaint();
    }

    /// Sets the picture.
    ///
    /// #### Parameters
    ///
    /// - `image`: the picture, or null for initials
    public void setImage(Image image) {
        this.image = image;
        masked = null;
        maskedFor = -1;
        repaint();
    }

    /// The picture.
    ///
    /// #### Returns
    ///
    /// the picture, or null
    public Image getImage() {
        return image;
    }

    /// Sets the diameter.
    ///
    /// #### Parameters
    ///
    /// - `millimeters`: the size in millimetres
    public void setSize(float millimeters) {
        sizeMM = millimeters;
        setShouldCalcPreferredSize(true);
    }

    /// Shows a presence dot at the bottom right.
    ///
    /// #### Parameters
    ///
    /// - `rgb`: the dot colour, or -1 for none
    public void setStatusColor(int rgb) {
        statusColor = rgb;
        repaint();
    }

    /// Draws a ring around the avatar, as `AvatarGroup` does to separate overlapping ones.
    ///
    /// #### Parameters
    ///
    /// - `rgb`: the ring colour, or -1 for none
    public void setRingColor(int rgb) {
        ringColor = rgb;
        repaint();
    }

    /// The colour a name's initials are drawn on.
    ///
    /// #### Parameters
    ///
    /// - `name`: the name
    ///
    /// #### Returns
    ///
    /// an RGB colour, the same for the same name
    public static int colorFor(String name) {
        if (name == null) {
            return COLORS[0];
        }
        int h = 0;
        for (int i = 0; i < name.length(); i++) {
            h = h * 31 + name.charAt(i);
        }
        return COLORS[(h & 0x7fffffff) % COLORS.length];
    }

    @Override
    protected Dimension calcPreferredSize() {
        int d = CN.convertToPixels(sizeMM);
        Style s = getStyle();
        return new Dimension(d + s.getHorizontalPadding(), d + s.getVerticalPadding());
    }

    private Image maskedImage(int d) {
        if (masked != null && maskedFor == d) {
            return masked;
        }
        Image m = Image.createImage(d, d, 0);
        Graphics mg = m.getGraphics();
        mg.setAntiAliased(true);
        mg.setColor(0xffffff);
        mg.fillArc(0, 0, d, d, 0, 360);
        int iw = image.getWidth();
        int ih = image.getHeight();
        // cover: scale the short side to the circle and crop the long one
        float scale = Math.max(d / (float) iw, d / (float) ih);
        int sw = Math.max(d, Math.round(iw * scale));
        int sh = Math.max(d, Math.round(ih * scale));
        Image cropped = image.scaled(sw, sh).subImage((sw - d) / 2, (sh - d) / 2, d, d, true);
        masked = cropped.applyMask(m.createMask());
        maskedFor = d;
        return masked;
    }

    private int colorBehind() {
        Component c = getParent();
        while (c != null) {
            Style cs = c.getStyle();
            if ((cs.getBgTransparency() & 0xff) == 0xff) {
                return cs.getBgColor();
            }
            c = c.getParent();
        }
        return Palette.background(this);
    }

    @Override
    public void paint(Graphics g) {
        Style s = getStyle();
        int w = getWidth() - s.getHorizontalPadding();
        int h = getHeight() - s.getVerticalPadding();
        int d = Math.min(w, h);
        if (d <= 0) {
            return;
        }
        int x = getX() + s.getPaddingLeftNoRTL() + (w - d) / 2;
        int y = getY() + s.getPaddingTop() + (h - d) / 2;
        int r = 0;
        int ring = ringColor == RING_BEHIND ? colorBehind() : ringColor;
        if (ring != -1) {
            // the ring is drawn inside the bounds, so shrink the face to make room
            r = Math.max(2, d / 12);
            if (d - 2 * r <= 0) {
                r = 0;
            }
            x += r;
            y += r;
            d -= 2 * r;
        }
        boolean aa = g.isAntiAliased();
        g.setAntiAliased(true);
        int oldColor = g.getColor();
        int alpha = g.concatenateAlpha(s.getFgAlpha());
        if (r > 0) {
            g.setColor(ring);
            g.fillArc(x - r, y - r, d + 2 * r, d + 2 * r, 0, 360);
        }
        if (image != null) {
            g.drawImage(maskedImage(d), x, y);
        } else {
            g.setColor(colorFor(personName));
            g.fillArc(x, y, d, d, 0, 360);
            String text = shownText != null ? shownText : initials(personName);
            if (text.length() > 0) {
                Font f = s.getFont();
                if (f == null || !f.isTTFNativeFont()) {
                    f = Font.createTrueTypeFont(Font.NATIVE_MAIN_BOLD, Font.NATIVE_MAIN_BOLD);
                }
                f = f.derive(d * 0.4f, Font.STYLE_BOLD);
                Font oldFont = g.getFont();
                g.setFont(f);
                g.setColor(0xffffff);
                g.drawString(text, x + (d - f.stringWidth(text)) / 2, y + (d - f.getHeight()) / 2);
                g.setFont(oldFont);
            }
        }
        if (statusColor != -1) {
            int dot = Math.max(4, d / 4);
            int dx = isRTL() ? x : x + d - dot;
            int dy = y + d - dot;
            g.setColor(Palette.background(this));
            g.fillArc(dx - 1, dy - 1, dot + 2, dot + 2, 0, 360);
            g.setColor(statusColor);
            g.fillArc(dx, dy, dot, dot, 0, 360);
        }
        g.setColor(oldColor);
        g.setAlpha(alpha);
        g.setAntiAliased(aa);
    }

    @Override
    public String getAccessibilityText() {
        String t = super.getAccessibilityText();
        if (t != null && t.length() > 0) {
            return t;
        }
        return personName;
    }
}
